from __future__ import annotations

import json
import os
import tempfile
import threading
import time
import unittest
from pathlib import Path
from unittest.mock import patch

import ezdxf

import app
from cad_engine.contracts import ConvertRequest, Region
from cad_engine.entities import Drawing, Entity
from cad_engine.pipeline import run
from cad_engine.sheets import as_sheet
from cad_engine.symbols import Glyph, associate_labels, identifiers, identifier_rules


class RecognitionTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.directory = Path(self.temp.name)
        self.source = self.directory / "fixture.dxf"
        self.doc = ezdxf.new("R2013")
        self.doc.units = 4
        self.msp = self.doc.modelspace()

    def text(self, label, point, layer="0", rotation=0):
        return self.msp.add_text(label, dxfattribs={"insert": point, "height": 10, "layer": layer, "rotation": rotation})

    def rect(self, x, y, xx, yy, layer="0", lines=False):
        points = [(x, y), (xx, y), (xx, yy), (x, yy)]
        if lines:
            for a, b in zip(points, points[1:] + points[:1]):
                self.msp.add_line(a, b, dxfattribs={"layer": layer})
        else:
            self.msp.add_lwpolyline(points, close=True, dxfattribs={"layer": layer})

    def make_socket(self, name="DATA_SOCKET", second=False):
        block = self.doc.blocks.new(name)
        block.add_line((-10, 0), (10, 0))
        block.add_line((-8, 0), (0, -10))
        block.add_line((0, -10), (8, 0))
        block.add_attdef("POINT_ID", (15, 0), height=5)
        if second:
            block.add_attdef("POINT_ID_2", (15, 10), height=5)
        return block

    def frame(self, title="一层弱电平面图", dx=0, lines=False):
        self.rect(dx, 0, dx+1000, 800, lines=lines)
        self.text(title, (dx+750, 50))

    def analyze(self, binary=False, **settings):
        self.doc.saveas(self.source, fmt="bin" if binary else "asc")
        output = self.directory / "result"
        output.mkdir(exist_ok=True)
        payload = ConvertRequest(
            schemaVersion="2.0", jobId="1", parseToken="250689b9-e334-4b7e-9fa3-50da830449ed",
            sourcePath=str(self.source), outputDir=str(output), **settings,
        )
        response = run(payload, output).model_dump(mode="json")
        for sheet in response["sheets"]:
            sheet.update(json.loads((output / sheet["geometryFileName"]).read_text()))
            if not settings.get("selection"):
                svg = (output / sheet["previewFileName"]).read_text()
                self.assertIn("<svg", svg)
                self.assertNotIn("<script", svg)
        return response

    def test_frame_wins_over_title_cell_and_both_formats_work(self):
        self.frame(lines=True)
        self.rect(700, 10, 990, 90)
        self.text("D101", (250, 220))
        for binary in (False, True):
            with self.subTest(binary=binary):
                result = self.analyze(binary)
                self.assertEqual("BINARY_DXF" if binary else "ASCII_DXF", result["sourceFormat"])
                self.assertEqual(1, len(result["sheets"]))
                sheet = result["sheets"][0]
                self.assertEqual(1000, sheet["bounds"]["maxX"])
                self.assertEqual(25, sheet["points"][0]["xPercent"])
                self.assertEqual("LOW", sheet["points"][0]["confidenceLevel"])

    def test_rotated_nested_block_keeps_source_axes_and_handles(self):
        self.frame()
        self.make_socket()
        parent = self.doc.blocks.new("REFERENCE")
        parent.add_blockref("DATA_SOCKET", (20, 0)).add_auto_attribs({"POINT_ID": "D2"})
        self.msp.add_blockref("REFERENCE", (400, 300), dxfattribs={"rotation": 90, "xscale": 2, "yscale": 2})
        sheet = self.analyze()["sheets"][0]
        point = next(p for p in sheet["points"] if p["localId"] == "D2")
        self.assertAlmostEqual(400, point["sourceX"])
        self.assertAlmostEqual(340, point["sourceY"])
        self.assertEqual("INSERT_ATTRIB", point["evidence"]["identifier"])
        self.assertGreaterEqual(len(point["sourceHandles"]), 2)
        self.assertEqual(["reference", "data_socket"], point["sourceEntities"][0]["blockPath"])

    def test_attribute_labels_use_the_insert_for_crop_and_reuse(self):
        self.frame()
        self.make_socket()
        for x, code in [(990, "D1"), (1010, "D2"), (400, "D3")]:
            insert = self.msp.add_blockref("DATA_SOCKET", (x, 300))
            insert.add_auto_attribs({"POINT_ID": code})
        sheet = self.analyze()["sheets"][0]
        self.assertEqual({"D1", "D3"}, {p["localId"] for p in sheet["points"]})
        self.assertEqual({400., 990.}, {p["sourceX"] for p in sheet["points"]})

    def test_matching_and_multi_port_preserve_evidence_and_do_not_invent_ids(self):
        self.frame()
        self.rect(80, 110, 890, 650, "ROOM-BOUNDARY")
        self.text("办公室101", (300, 440), "ROOM-LABEL")
        self.make_socket("CUSTOM_BLOCK", second=True)
        self.msp.add_blockref("CUSTOM_BLOCK", (350, 330)).add_auto_attribs({"POINT_ID": "D1", "POINT_ID_2": ""})
        template = {
            "templateId": 17, "version": 2, "category": "INFORMATION_POINT", "portCount": 2,
            "serviceType": "DATA", "blockAliases": ["CUSTOM_BLOCK"],
        }
        sheet = self.analyze(symbolTemplates=[template])["sheets"][0]
        self.assertEqual(1, len(sheet["rooms"]))
        self.assertEqual(1, len(sheet["symbols"]))
        self.assertEqual({"D1", None}, {p["localId"] for p in sheet["points"]})
        self.assertEqual({"HIGH", "UNKNOWN"}, {p["confidenceLevel"] for p in sheet["points"]})
        self.assertTrue(all(p["templateVersion"] == 2 and p["evidence"]["room"] == "POINT_IN_POLYGON" for p in sheet["points"]))

    def test_building_rules_are_literal_except_for_the_numeric_placeholder(self):
        rules = identifier_rules([{"sourcePattern": "WL-#", "serviceType": "VOICE"}])
        self.assertEqual([("WL-81", "VOICE", "WL-#")], identifiers("WL-81", rules))
        self.assertFalse(identifiers("WL-ABC", rules))
        self.assertFalse(identifiers("WL-81 extra", rules))

    def test_oversized_label_cluster_does_not_affect_an_independent_match(self):
        template = {"category": "INFORMATION_POINT", "serviceType": "DATA"}
        glyphs = [Glyph(Entity(None, "INSERT", f"G{i}", f"G{i}", "0", "Model", (100, 100)), template=template)
                  for i in range(121)]
        labels = [Entity(None, "TEXT", f"L{i}", f"L{i}", "0", "Model", (101, 100), text=f"D{i+1}")
                  for i in range(121)]
        separate = Glyph(Entity(None, "INSERT", "G-separate", "G-separate", "0", "Model", (500, 500)),
                         template=template)
        glyphs.append(separate)
        labels.append(Entity(None, "TEXT", "L-separate", "L-separate", "0", "Model", (501, 500), text="D900"))
        _, consumed = associate_labels(glyphs, {}, labels, identifier_rules([]), (0, 0, 1000, 1000))
        self.assertEqual({"L-separate"}, consumed)
        self.assertEqual("LOCAL_OPTIMAL_MATCH", separate.label_method)

    def test_floor_types_duplicate_professions_and_unassigned_sheet(self):
        self.frame("B2监控平面图", 0)
        self.frame("B2监控平面图", 1300)
        self.frame("3～10层综合布线标准层平面图", 2600)
        self.frame("网络系统拓扑图", 3900)
        result = self.analyze()
        self.assertEqual(4, len(result["sheets"]))
        self.assertEqual(2, sum(s["floorNo"] == -2 for s in result["sheets"]))
        self.assertEqual([3, 10], next(s["floorRange"] for s in result["sheets"] if s["floorRange"]))
        system = next(s for s in result["sheets"] if s["professionalType"] == "SYSTEM_DIAGRAM")
        self.assertFalse(system["isPlan"])
        self.assertFalse(system["rooms"])
        self.assertEqual(1, as_sheet("1F平面图", "Model", (0, 0, 20, 10), "TITLE").floor_no)

    def test_missing_title_and_manual_region(self):
        self.rect(0, 0, 1000, 500)
        self.text("AP1", (900, 300))
        result = self.analyze()
        self.assertIsNone(result["sheets"][0]["floorNo"])
        self.assertIn("FLOOR_UNDETERMINED", result["qualityReport"]["issueCounts"])
        region = Region(title="三层架空层", floorNo=3, minX=200, minY=0, maxX=850, maxY=500)
        sheet = self.analyze(regions=[region])["sheets"][0]
        self.assertEqual(3, sheet["floorNo"])
        self.assertEqual([], sheet["points"])

    def test_arc_and_rotated_label_remain_geometric(self):
        self.frame()
        arc = self.msp.add_arc((100, 100), 50, 0, 90)
        label = self.text("D1", (250, 250), rotation=45)
        drawing = Drawing(self.doc, 20, 100)
        drawing.read(self.msp)
        items = {e.handle: e for e in drawing.layouts["Model"]}
        self.assertGreater(len(items[arc.dxf.handle].paths[0]), 2)
        self.assertNotEqual(items[arc.dxf.handle].paths[0][0], items[arc.dxf.handle].paths[0][-1])
        self.assertEqual(45, items[label.dxf.handle].rotation)

    def test_door_evidence_can_close_boundary(self):
        self.frame()
        for a, b in [((100, 100),(400, 100)), ((440,100),(800,100)), ((800,100),(800,600)),
                     ((800,600),(100,600)), ((100,600),(100,100))]:
            self.msp.add_line(a,b,dxfattribs={"layer":"WALL"})
        self.msp.add_arc((400,100),40,0,90,dxfattribs={"layer":"DOOR"})
        self.text("办公室1",(400,400),"ROOM-LABEL")
        result = self.analyze()
        self.assertIn("DOOR_BOUNDARY_BRIDGES", result["qualityReport"]["issueCounts"])
        self.assertTrue(result["sheets"][0]["rooms"][0]["geometry"]["coordinates"])

    def test_legend_and_unknown_groups_only_use_geometry_seen_in_the_drawing(self):
        self.frame()
        self.make_socket("SPECIAL")
        self.text("图例", (700, 720), "LEGEND")
        self.msp.add_blockref("SPECIAL", (700,680), dxfattribs={"layer":"LEGEND"})
        self.text("双口网络插座", (730,680), "LEGEND")
        self.text("D900", (695,660), "LEGEND")
        self.msp.add_blockref("SPECIAL", (250, 200))
        self.msp.add_blockref("SPECIAL", (290, 200))
        result = self.analyze()
        self.assertEqual(2, result["legends"][0]["portCount"])
        self.assertTrue(result["legends"][0]["geometry"])
        self.assertTrue(result["legends"][0]["confirmationRequired"])
        self.assertFalse(result["sheets"][0]["points"])
        self.assertTrue(any(g["count"] == 2 for g in result["unknownSymbolGroups"]))

    def test_routes_do_not_join_at_crossings_without_evidence(self):
        self.frame()
        self.msp.add_line((100, 250), (700, 250), dxfattribs={"layer":"CABLE-TRAY"})
        self.msp.add_line((350, 100), (350, 600), dxfattribs={"layer":"CONDUIT"})
        self.text("SW01:2 → PP01:7", (550, 500))
        sheet = self.analyze()["sheets"][0]
        self.assertEqual(2, sheet["topology"]["componentCount"])
        self.assertEqual(1, sheet["topology"]["crossingCount"])
        self.assertEqual("DECLARED_UNIT", sheet["routes"][0]["lengthState"])
        self.assertEqual(1, len(sheet["topologyCandidates"]))
        self.assertEqual(7, sheet["topologyCandidates"][0]["targetPort"])

    def test_rotated_and_scaled_exploded_glyph_matches_confirmed_vector_template(self):
        self.frame()
        source = [
            [(-10, 0), (10, 0)],
            [(-8, 0), (0, -10)],
            [(0, -10), (8, 0)],
        ]
        for first, second in source:
            xy = tuple((-y*2+350, x*2+400) for x, y in (first, second))
            self.msp.add_line(*xy, dxfattribs={"layer": "DATA-POINT"})
        self.text("D3", (370, 400))
        template = {
            "templateId": 3, "version": 1, "category":"INFORMATION_POINT", "serviceType":"DATA",
            "portCount":1, "geometry":source, "allowRotation":True, "allowScale":True,
        }
        result = self.analyze(symbolTemplates=[template])["sheets"][0]["points"]
        self.assertTrue(any(p.get("templateId") == 3 and p["evidence"]["symbol"] == "VECTOR_TEMPLATE" for p in result))

    def test_paper_viewport_has_priority_and_uses_model_coordinates(self):
        self.frame("1F弱电图")
        paper = self.doc.layouts.new("2F建筑图")
        paper.add_text("2F建筑图", dxfattribs={"insert": (25, 10)})
        paper.add_viewport(center=(25,25), size=(40,32), view_center_point=(500,400), view_height=800)
        result = self.analyze()
        self.assertEqual("PAPER_VIEWPORT", result["sheets"][0]["sheetEvidence"])
        self.assertEqual(2, result["sheets"][0]["floorNo"])

    def test_profile_exclusion_and_opt_in_region(self):
        self.frame()
        self.text("D1", (100, 150), "DROP")
        self.text("D2", (350, 400), "STAY")
        result = self.analyze(layerProfiles=[{"layerName": "DROP", "category": "IGNORE", "selected": False}])
        sheet = result["sheets"][0]
        self.assertEqual(["D2"], [p["localId"] for p in sheet["points"]])
        result = self.analyze(selection={"sheetKey":sheet["key"], "layers":["STAY"], "bounds":[20,30,50,90]})
        self.assertEqual(["D2"], [p["localId"] for p in result["sheets"][0]["points"]])


class RuntimeTest(unittest.TestCase):
    def setUp(self):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.root = Path(directory.name).resolve()
        self.source = self.root / "source.dxf"
        self.source.write_text("0\nSECTION\n2\nENTITIES\n0\nENDSEC\n0\nEOF\n")
        self.token = "250689b9-e334-4b7e-9fa3-50da830449ed"
        self.out = self.root / ".cad-runs" / "1" / self.token

    def payload(self, target=None, token=None):
        return ConvertRequest(schemaVersion="2.0", jobId="1", parseToken=token or self.token,
                              sourcePath=str(self.source), outputDir=str(target or self.out))

    def test_output_is_bound_to_run_and_no_artifacts_are_public(self):
        with patch.dict(os.environ, {"CAD_UPLOAD_ROOT":str(self.root)}):
            self.assertEqual(self.out, app.checked_paths(self.payload())[2])
            with self.assertRaises(ValueError):
                app.checked_paths(self.payload(self.root / "elsewhere"))
            self.out.parent.mkdir(parents=True)
            self.out.symlink_to(self.root, target_is_directory=True)
            with self.assertRaises(ValueError):
                app.checked_paths(self.payload())

    def test_status_is_reused_on_repeat_request_and_cancel_is_terminal(self):
        self.out.mkdir(parents=True)
        (self.out/"cancel").touch()
        self.assertEqual(409, app.supervise(self.payload(), self.root, self.source, self.out)["status"])
        (self.out/"cancel").unlink()
        self.assertEqual(409, app.supervise(self.payload(), self.root, self.source, self.out)["status"])

    def test_memory_budget_is_clamped_to_the_container_with_headroom(self):
        for version, path, limit, usage, inactive_file in (
            (2, self.root, "memory.max", "memory.current", "inactive_file"),
            (1, self.root / "memory", "memory.limit_in_bytes", "memory.usage_in_bytes", "total_inactive_file"),
        ):
            with self.subTest(version=version), patch.object(app, "CGROUP_ROOT", self.root):
                path.mkdir(exist_ok=True)
                (path / limit).write_text(str(2048 * app.MIB))
                (path / usage).write_text(str(1900 * app.MIB))
                (path / "memory.stat").write_text(f"{inactive_file} {200 * app.MIB}\n")
                budget, cgroup = app.memory_budget(3584 * app.MIB)
                self.assertEqual(1792 * app.MIB, budget)
                self.assertEqual(1700 * app.MIB, app.container_working_set(cgroup))
                (path / limit).unlink()

    def test_memory_limit_kills_the_worker_and_releases_the_lease(self):
        worker = self.root / "cad_engine"
        worker.mkdir()
        (worker / "worker.py").write_text("import time\ntime.sleep(30)\n")
        with patch.object(app, "APP_ROOT", self.root), patch.object(app, "group_rss", return_value=1024 * app.MIB):
            with patch.dict(os.environ, {"CAD_MAX_PROCESS_MEMORY_MB": "512"}):
                with self.assertLogs("uvicorn.error", level="WARNING") as captured:
                    outcome = app.supervise(self.payload(), self.root, self.source, self.out)
            self.assertEqual(422, outcome["status"])
            self.assertIn("内存预算", outcome["message"])
            self.assertIn("peakMiB=1024.0 budgetMiB=512.0", "\n".join(captured.output))
        with (self.root / ".cad-runs" / "converter.lock").open("a+b") as lease:
            app.fcntl.flock(lease, app.fcntl.LOCK_EX | app.fcntl.LOCK_NB)

    def test_recovery_allows_one_relaunch_and_stops_after_another_interruption(self):
        self.out.mkdir(parents=True)
        attempt = self.out / "attempt.json"
        app.write_json(attempt, {"launches": 1})
        (self.out / "process.log").write_text("first run log")
        with patch.object(app.subprocess, "Popen", side_effect=OSError("interrupted launch")) as spawn:
            with self.assertLogs("uvicorn.error", level="WARNING"):
                with self.assertRaises(OSError):
                    app.supervise(self.payload(), self.root, self.source, self.out)
                outcome = app.supervise(self.payload(), self.root, self.source, self.out)
            self.assertEqual(422, outcome["status"])
            self.assertEqual(outcome, app.supervise(self.payload(), self.root, self.source, self.out))
            spawn.assert_called_once()
        self.assertEqual("first run log", (self.out / "process.previous.log").read_text())

    def test_global_lease_refuses_a_second_process_and_cancel_kills_first(self):
        worker = self.root / "cad_engine"
        worker.mkdir()
        (worker/"worker.py").write_text("import time\ntime.sleep(30)\n")
        with patch.object(app, "APP_ROOT", self.root):
            answers = []
            thread = threading.Thread(target=lambda: answers.append(app.supervise(self.payload(), self.root, self.source, self.out)))
            thread.start()
            try:
                time_limit = time.monotonic() + 5
                while not (self.out / "heartbeat.json").exists() and time.monotonic() < time_limit:
                    time.sleep(.05)
                self.assertTrue((self.out / "heartbeat.json").exists())
                second = "01a12345-0000-0000-0000-000000000000"
                other = self.out.parent / second
                self.assertEqual(503, app.supervise(self.payload(other, second), self.root, self.source, other)["status"])
            finally:
                (self.out/"cancel").touch()
                thread.join(6)
            self.assertFalse(thread.is_alive())
            self.assertEqual(409, answers[0]["status"])

    def test_timeout_returns_gateway_timeout_after_termination(self):
        worker = self.root / "cad_engine"
        worker.mkdir()
        (worker/"worker.py").write_text("import time\ntime.sleep(30)\n")
        with patch.object(app, "APP_ROOT", self.root), patch.dict(os.environ, {"CAD_PARSE_TIMEOUT_SECONDS":"1"}):
            with self.assertLogs("uvicorn.error", level="WARNING"):
                self.assertEqual(504, app.supervise(self.payload(), self.root, self.source, self.out)["status"])


if __name__ == "__main__":
    unittest.main()
