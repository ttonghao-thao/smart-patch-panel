import gzip
import json
import tempfile
import unittest
from pathlib import Path
from xml.etree import ElementTree

import ezdxf

from cad_engine.contracts import ConvertRequest
from cad_engine.diagnostics import Diagnostics
from cad_engine.evaluate import evaluate, v2_predictions
from cad_engine.pipeline import dump, run


class DiagnosticTest(unittest.TestCase):
    def test_drawing_diagnostics_and_independent_annotation(self):
        with tempfile.TemporaryDirectory() as work:
            directory = Path(work)
            drawing = directory / "input.dxf"
            doc = ezdxf.new()
            model = doc.modelspace()
            model.add_lwpolyline([(0, 0), (1000, 0), (1000, 800), (0, 800)], close=True)
            model.add_text("一层弱电平面图", dxfattribs={"insert": (750, 50), "height": 10})
            model.add_text("D1", dxfattribs={"insert": (400, 200), "height": 10})
            doc.saveas(drawing)
            request = ConvertRequest(schemaVersion="2.0", jobId="1", parseToken="250689b9-e334-4b7e-9fa3-50da830449ed",
                                     sourcePath=str(drawing), outputDir=str(directory))
            result = run(request, directory, diagnostics=Diagnostics(directory)).model_dump(mode="json")
            dump(directory / "result.json", result)
            parsed = json.loads((directory / "diagnostics-001.json").read_text())
            self.assertEqual({"LOW": 1}, parsed["pointConfidenceCounts"])
            self.assertEqual(1, parsed["identifierMatching"]["labelCount"])
            self.assertTrue(ElementTree.parse(directory / "diagnostics-001.svg").getroot().tag.endswith("svg"))
            with gzip.open(directory / "entities.ndjson.gz", "rt", encoding="utf-8") as stream:
                self.assertTrue(any(json.loads(line)["text"] == "D1" for line in stream))

            key = result["sheets"][0]["key"]
            annotations = {"sourceSha256": result["summary"]["checksumSha256"], "purpose": "development", "sheets": {key: {
                "floor": 1, "profession": "WEAK_CURRENT", "objects": {
                    "points": [{"id": "point-1", "position": [400, 200], "code": "D1"},
                               {"id": "point-2", "position": [700, 250], "code": "D2"}]
                }}}}
            report = evaluate(annotations, v2_predictions(directory),
                              {"minimumRoomIoU": .8, "pointToleranceCad": 5, "routeToleranceCad": 5})
            self.assertEqual(1, report["metrics"]["points"]["tp"])
            self.assertEqual(.5, report["metrics"]["points"]["recall"])
            self.assertNotIn("rooms", report["metrics"])

    def test_split_merge_and_location_only_matching_keep_incorrect_codes_visible(self):
        def room(name, left, right):
            return {"id": name, "label": name, "geometry": {"type": "Polygon", "coordinates": [
                [[left, 0], [right, 0], [right, 10], [left, 10], [left, 0]]]}}
        one = room("A", 0, 10)
        parts = [room("B", 0, 5), room("C", 5, 10)]
        point = {"id": "p", "position": [2, 3], "code": "D1", "roomId": "A"}
        profile = {"minimumRoomIoU": .8, "pointToleranceCad": 1, "routeToleranceCad": 1}
        for truth, observed, metric in [([one], parts, "splitCandidates"), (parts, [one], "mergeCandidates")]:
            actual = dict(point, roomId=truth[0]["id"])
            labels = {"sourceSha256": "a"*64, "purpose": "development", "sheets": {"s": {
                "objects": {"rooms": truth, "points": [actual]}}}}
            predictions = {"sourceSha256": "a"*64, "sheets": {"s": {
                "rooms": observed, "points": [dict(point, code="D2")]}}}
            scores = evaluate(labels, predictions, profile)["sheets"]["s"]["metrics"]
            self.assertEqual(1, scores["rooms"][metric])
            self.assertEqual(0, scores["points"]["tp"])
            self.assertEqual(1, scores["points"]["positionOnly"]["tp"])
            self.assertEqual(0, scores["points"]["codeAccuracy"])
            self.assertEqual(0, scores["roomAssignment"]["suggestionCoverage"])
            self.assertIsNone(scores["roomAssignment"]["suggestionAccuracy"])
