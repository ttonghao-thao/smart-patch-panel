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
from cad_engine.symbols import Glyph, associate_labels, identifiers, identifier_rules, match_glyphs


class RecognitionTest(unittest.TestCase):
    def test_truncated_header_reports_premature_end(self):
        from cad_engine.ingestion import load
        self.source.write_bytes(b"0\nSECTION\n2\nHEADER\n9\n$ACADVER\n1\nAC1021\n9\n$INSBASE\n10\n0.0\n")
        with self.assertRaisesRegex(ValueError, "DXF 文件头读取提前结束"):
            load(self.source, self.directory, 1024, lambda *_: None)

    def test_recovery_requires_known_units_stable_label_and_preserves_holes(self):
        from cad_engine.spaces import enclosed_spaces
        from shapely import Point
        bounds = (0, 0, 20000, 20000)
        outer = ((1000, 1000), (19000, 1000), (19000, 18000), (1000, 18000), (1000, 1000))
        inner = ((2000, 2000), (4000, 2000), (4000, 4000), (2000, 4000), (2000, 2000))
        edges = [Entity(None, "LINE", str(i), str(i), "WALL", "Model", paths=((a,b),), bounds=bounds)
                 for i, (a,b) in enumerate(zip(outer, outer[1:]))]
        edges.append(Entity(None, "POLYLINE", "C", "C", "COLUMN", "Model", paths=(inner,), bounds=bounds))
        label = Entity(None, "TEXT", "T", "T", "0", "Model", (8000, 8000), text="大堂")
        def find(labels, units=4):
            return enclosed_spaces(edges, bounds, lambda e: e.layer, labels, units, [])
        self.assertFalse(find([label], 0))
        self.assertFalse(find([label, label]))
        [(room, evidence)] = find([label])
        self.assertFalse(room.contains(Point(3000, 3000)))
        self.assertTrue(room.contains(Point(8000, 8000)))
        self.assertEqual(evidence["gapChecksMm"], [200, 400])

    def test_instructions_are_not_names_and_shaft_survives(self):
        self.frame()
        for i, label in enumerate(["引至一层数据库房", "实验室排风", "实验室排风井", "大堂"]):
            self.text(label, (100+i*100, 300))
        result = self.analyze()
        names = {r["text"] for r in result["sheets"][0]["rooms"]}
        self.assertIn("实验室排风井", names)
        self.assertIn("大堂", names)
        self.assertNotIn("实验室排风", names)
        self.assertNotIn("引至一层数据库房", names)

    def test_two_separate_numbers_require_explicit_capacity(self):
        for ports in (1, 2):
            glyph = Glyph(Entity(None, "INSERT", "G", "G", "0", "Model", (100, 100)),
                          template={"category": "INFORMATION_POINT", "serviceType": "DATA", "portCount": ports})
            labels = [Entity(None, "TEXT", code, code, "0", "Model", xy, text=code)
                      for code, xy in [("D1", (99,100)), ("D2", (101,100))]]
            issues = []
            _, consumed = associate_labels([glyph], {}, labels, identifier_rules([]), (0,0,1000,1000), issues)
            self.assertEqual(len(consumed), 2 if ports == 2 else 0)
            if ports == 2:
                self.assertEqual({"D1","D2"}, {value[0] for value in glyph.linked_labels})
                self.assertIn("MULTIPORT_ORDER", [item["code"] for item in issues])

    def test_resume_scope_corrupt_checkpoint_and_local_reparse(self):
        from uuid import uuid4
        self.frame()
        self.frame("二层弱电平面图", dx=1500)
        self.doc.saveas(self.source)
        def attempt(previous=None, **settings):
            output = self.directory / "1" / str(uuid4())
            output.mkdir(parents=True)
            request = ConvertRequest(schemaVersion="2.0", jobId="1", parseToken=output.name,
                                     resumeToken=previous.name if previous else None, sourcePath=str(self.source),
                                     outputDir=str(output), **settings)
            data = run(request, output).model_dump(mode="json")
            files = {s["key"]: json.loads((output/s["geometryFileName"]).read_text()) for s in data["sheets"]}
            return output, data["performance"], files
        first, _, original = attempt()
        self.assertEqual(2, len(original))
        output, perf, restored = attempt(first, floorNumbers=[2,1])
        self.assertEqual(original, restored)
        progress = json.loads((output/"progress.json").read_text())
        self.assertEqual(2, progress["readyFloors"])
        for index, floor in enumerate(("F2", "F1"), 1):
            manifest = json.loads((output/f"ready-{index:03}.json").read_text())
            self.assertEqual(output.name, manifest["parseToken"])
            self.assertEqual({floor}, {row["floorKey"] for row in manifest["sheets"]})
            for row in manifest["sheets"]:
                self.assertEqual(restored[row["key"]], json.loads((output/row["geometryFileName"]).read_text()))
        self.assertEqual(2, perf["reusedSheets"])
        self.assertEqual(0, perf["expandedEntityCount"])
        self.assertEqual("F2", json.loads((output/"progress.json").read_text())["completed"][0]["floor"])
        _, perf, one = attempt(first, floorNumbers=[1])
        self.assertEqual(1, perf["reusedSheets"])
        self.assertEqual(original[next(iter(one))], next(iter(one.values())))
        with self.assertRaisesRegex(ValueError, "未找到"):
            attempt(first, floorNumbers=[3])
        next(first.glob("floor-S-*.cache")).write_bytes(b"incomplete")
        _, perf, retried = attempt(first)
        self.assertEqual(1, perf["reusedSheets"])
        self.assertEqual(original, retried)
        _, perf, _ = attempt(first, recognitionOptions={"detectRooms": False})
        self.assertEqual(0, perf["reusedSheets"])
        self.assertTrue(perf["indexReused"])
        _, perf, _ = attempt(first, selection={"sheetKey": next(iter(original))})
        self.assertLess(perf["expandedEntityCount"], perf["sourceEntityCount"])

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
        trace = {}
        _, consumed = associate_labels(glyphs, {}, labels, identifier_rules([]), (0, 0, 1000, 1000), [], trace)
        self.assertEqual({"L-separate"}, consumed)
        self.assertEqual("ADJACENT_TEXT", separate.label_method)
        self.assertEqual(1, trace["rejected"]["cluster_limit"])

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

    def test_layer_flags_restore_native_visibility_without_enabling_hidden_layers(self):
        from cad_engine.ingestion import restore_dwg_layers
        for name in ("墙体", "HIDDEN", "FROZEN", "EXTRA", "CONFLICT"):
            self.doc.layers.new(name).off()
        self.doc.layers.get("墙体").freeze()
        issues = []
        restore_dwg_layers(self.doc, " + \t墙体\n - \tHIDDEN\nf+l\tFROZEN\n + \tCONFLICT\n - \tCONFLICT\n".encode(), issues)
        self.assertTrue(self.doc.layers.get("墙体").is_on())
        self.assertFalse(self.doc.layers.get("墙体").is_frozen())
        self.assertTrue(self.doc.layers.get("FROZEN").is_frozen())
        for name in ("EXTRA", "HIDDEN", "CONFLICT"):
            self.assertTrue(self.doc.layers.get(name).is_off())
        self.assertEqual(["DWG_LAYER_RESTORED", "DWG_LAYER_UNVERIFIED"], [item["code"] for item in issues])

    def test_room_annotation_priority_preserves_numbers_and_unique_area_evidence(self):
        self.frame()
        for index, name in enumerate(["101", "B201", "301室", "办公区", "设备间", "配电间"]):
            self.text(name, (100+index*115, 430), "SPACE")
        self.text("36.51", (445, 417), "SPACE").dxf.height = 6
        self.text("面积：28.0㎡", (560, 417), "SPACE")
        self.text("65.2", (675, 417), "SPACE").dxf.height = 7
        self.text("14.3", (675, 415), "SPACE").dxf.height = 6
        for index, annotation in enumerate(["+3.600", "±0.000", "1500×800", "9.32", "12m²", "5.2m", "标高-0.150"]):
            self.text(annotation, (100+index*95, 180), "SPACE")
        sheet = self.analyze()["sheets"][0]
        rooms = {r["name"]: r["evidence"] for r in sheet["rooms"]}
        self.assertEqual({"101", "B201", "301室", "办公区", "设备间", "配电间"}, set(rooms))
        self.assertEqual("36.51", rooms["办公区"]["areaAnnotation"]["text"])
        self.assertFalse(rooms["办公区"]["areaAnnotation"]["explicit"])
        self.assertTrue(rooms["设备间"]["areaAnnotation"]["explicit"])
        self.assertNotIn("areaAnnotation", rooms["配电间"])

    def test_room_area_does_not_break_closed_boundary_or_cross_it(self):
        self.frame()
        self.rect(100, 100, 300, 300, "SPACE")
        self.text("会议室", (175, 160), "SPACE")
        self.text("28.67", (175, 148), "SPACE").dxf.height = 6
        self.rect(400, 100, 600, 300, "SPACE")
        self.text("茶水间", (475, 105), "SPACE")
        self.text("10.5㎡", (475, 92), "SPACE")
        rooms = self.analyze()["sheets"][0]["rooms"]
        self.assertEqual(2, len(rooms))
        by_name = {r["name"]: r for r in rooms}
        self.assertEqual("CLOSED_BOUNDARY", by_name["会议室"]["evidence"]["boundary"])
        self.assertEqual("28.67", by_name["会议室"]["evidence"]["areaAnnotation"]["text"])
        self.assertNotIn("areaAnnotation", by_name["茶水间"]["evidence"])

    def test_rotated_and_multiline_area_labels_on_general_text_layers(self):
        self.frame()
        self.text("办公室", (120, 180), "NOTES", 90)
        self.text("15.3㎡", (134, 180), "NOTES", 90)
        self.msp.add_mtext(r"会议室\P面积:16.58m²", dxfattribs={"insert": (500, 400), "char_height": 10})
        rooms = self.analyze()["sheets"][0]["rooms"]
        self.assertEqual({"办公室": "15.3㎡", "会议室": "面积:16.58m²"},
                         {r["name"]: r["evidence"]["areaAnnotation"]["text"] for r in rooms})

    def test_hidden_dxf_is_not_forced_on_and_empty_preview_is_diagnosed(self):
        self.frame()
        self.doc.layers.get("0").off()
        result = self.analyze()
        self.assertFalse(next(row["visible"] for row in result["layers"] if row["name"] == "0"))
        self.assertEqual(0, result["sheets"][0]["drawingPaths"])
        self.assertIn("EMPTY_PREVIEW", [issue["code"] for issue in result["issues"]])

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

    def test_identifier_priority_retains_all_evidence_without_creating_extra_ports(self):
        self.frame()
        cases = [
            ("D1", "D1", "D1", "INSERT_ATTRIB", False),
            ("D2", "D2", "D22", "INSERT_ATTRIB", True),
            ("D3", "D33", "D333", "INSERT_ATTRIB", True),
            (None, "D4", "D44", "LEADER", True),
            (None, None, "D5", "BLOCK_TEXT", False),
            (None, None, None, "MISSING", False),
        ]
        for index, (attr, leader, block_text, _, _) in enumerate(cases):
            x = 100 + index * 140
            block = self.make_socket(f"DATA_SOCKET_{index}")
            if block_text:
                block.add_text(block_text, dxfattribs={"insert": (0, 5), "height": 5})
            blockref = self.msp.add_blockref(block.name, (x, 250))
            if attr:
                blockref.add_auto_attribs({"POINT_ID": attr})
            if leader:
                self.msp.add_leader([(x, 250), (x + 26, 310), (x + 38, 310)])
                self.text(leader, (x + 38, 310))
        result = self.analyze()
        points = sorted(result["sheets"][0]["points"], key=lambda p: p["sourceX"])
        self.assertEqual(len(cases), len(points))
        for point, (attr, leader, inner, method, conflict) in zip(points, cases):
            evidence = point["evidence"]
            self.assertEqual(attr or leader or inner, point["localId"])
            self.assertEqual(method, evidence["identifier"])
            self.assertEqual(conflict, evidence.get("identifierConflict", False))
            self.assertEqual([value for value in (attr, leader, inner) if value],
                             [item["values"][0]["identifier"] for item in evidence.get("identifierEvidence", [])])
        issues = [issue for issue in result["issues"] if issue["code"] == "IDENTIFIER_CONFLICT"]
        self.assertEqual(3, len(issues))
        self.assertTrue(all(issue["requiresManualConfirmation"] for issue in issues))

    def test_unqualified_attribute_and_disconnected_leader_do_not_override_block_number(self):
        self.frame()
        block = self.make_socket()
        block.add_attdef("MODEL", (0, 10), height=5)
        block.add_text("D1", dxfattribs={"insert": (0, 5), "height": 5})
        self.msp.add_blockref(block.name, (250, 250)).add_auto_attribs({"POINT_ID": "", "MODEL": "D2"})
        self.msp.add_leader([(280, 250), (330, 300)])
        self.text("D3", (330, 300))
        result = self.analyze()
        points = {p["localId"]: p for p in result["sheets"][0]["points"]}
        self.assertEqual({"D1", "D3"}, points.keys())
        self.assertEqual("BLOCK_TEXT", points["D1"]["evidence"]["identifier"])
        self.assertEqual("LABEL_ONLY", points["D3"]["evidence"]["identifier"])

    def test_building_rules_are_literal_except_for_the_numeric_placeholder(self):
        rules = identifier_rules([{"sourcePattern": "WL-#", "serviceType": "VOICE"}])
        self.assertEqual([("WL-81", "VOICE", "WL-#")], identifiers("WL-81", rules))
        self.assertFalse(identifiers("WL-ABC", rules))
        self.assertFalse(identifiers("WL-81 extra", rules))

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

    def test_route_endpoint_on_main_line_forms_a_t_and_connects_explicit_ports(self):
        self.frame()
        self.msp.add_line((100, 250), (700, 250), dxfattribs={"layer": "CABLE-TRAY"})
        self.msp.add_line((350, 250), (350, 600), dxfattribs={"layer": "CONDUIT"})
        block = self.doc.blocks.new("ROUTE-ENDPOINT")
        block.add_attdef("DEVICE_ID", (0, 0), height=5)
        block.add_attdef("PORT_ID", (0, 5), height=5)
        for position, device, port in [((100, 250), "SW01", "2"), ((350, 600), "PP01", "7")]:
            self.msp.add_blockref(block.name, position).add_auto_attribs({"DEVICE_ID": device, "PORT_ID": port})
        self.text("SW01:2 → PP01:7", (550, 500))
        sheet = self.analyze()["sheets"][0]
        self.assertEqual(1, sheet["topology"]["componentCount"])
        self.assertIn({"coordinate": [35, 68.75], "degree": 3}, sheet["topology"]["nodes"])
        self.assertEqual([[10, 68.75], [35, 68.75], [35, 25]],
                         sheet["topologyCandidates"][0]["plannedPath"]["coordinates"])

    def test_local_range_intersects_room_and_clips_through_routes_with_external_vertices(self):
        self.frame()
        self.rect(80, 110, 890, 650, "ROOM-BOUNDARY")
        self.text("办公室101", (300, 440), "ROOM-LABEL")
        self.msp.add_line((100, 400), (700, 400), dxfattribs={"layer": "CABLE-TRAY"})
        self.msp.add_line((100, 500), (700, 500), dxfattribs={"layer": "CONDUIT"})
        full = self.analyze()["sheets"][0]
        local = self.analyze(selection={"sheetKey": full["key"], "bounds": [45, 40, 55, 60]})["sheets"][0]
        self.assertEqual(full["rooms"][0]["geometry"], local["rooms"][0]["geometry"])
        self.assertEqual(1, local["topology"]["edgeCount"])
        self.assertEqual([[45, 50], [55, 50]], local["routes"][0]["geometry"]["coordinates"])
        self.assertEqual([[450, 400], [550, 400]], local["routes"][0]["sourceGeometry"]["coordinates"])

    def test_symbol_transform_constraints_apply_to_alias_vector_and_image_matching(self):
        from cad_engine.entities import Entity

        paths = (((0, 0), (22, 0)), ((0, 0), (0, 8)), ((5, 0), (5, 5)))
        line = self.msp.add_line((0, 0), (22, 0))
        template = {"templateId": 31, "category": "INFORMATION_POINT", "geometry": paths,
                    "allowScale": False, "allowRotation": False, "allowMirror": False}
        variants = {
            "allowScale": (lambda x, y: (x * 1.5, y * 1.5), 0, (1.5, 1.5, 1)),
            "allowRotation": (lambda x, y: (-y, x), 90, (1, 1, 1)),
            "allowMirror": (lambda x, y: (-x, y), 0, (-1, 1, 1)),
        }
        for alias in (False, True):
            for flag, (change, rotation, scale) in variants.items():
                for allowed in (False, True):
                    with self.subTest(alias=alias, flag=flag, allowed=allowed):
                        glyph = Glyph(Entity(line, "INSERT" if alias else "EXPLODED_SYMBOL", "E", "E", "0", "Model",
                                             (0, 0), block="CUSTOM" if alias else "", rotation=rotation, scale=scale),
                                      tuple(tuple(change(*p) for p in path) for path in paths))
                        candidate = {**template, flag: allowed, "blockAliases": ["CUSTOM"] if alias else []}
                        match_glyphs([glyph], [candidate], True, [])
                        self.assertEqual(candidate if allowed else None, glyph.template)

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

    def test_raw_selection_extracts_unclassified_primitives_at_their_cad_scale(self):
        self.frame()
        line = self.msp.add_line((340, 390), (460, 390), dxfattribs={"layer": "CUSTOM-GRAPHICS"})
        self.msp.add_line((395, 390), (395, 430), dxfattribs={"layer": "CUSTOM-GRAPHICS"})
        self.msp.add_line((385, 395), (415, 395), dxfattribs={"layer": "IGNORE-THIS"})
        key = self.analyze()["sheets"][0]["key"]
        result = self.analyze(selection={"sheetKey": key, "layers": ["CUSTOM-GRAPHICS"], "bounds": [38, 45, 42, 55]})
        captured = result["selectionGeometry"]
        self.assertEqual("READY", captured["state"])
        self.assertEqual(2, len(captured["geometry"]))
        self.assertIn(line.dxf.handle, [source["sourceHandle"] for source in captured["sourceEntities"]])
        self.assertEqual(40.0, abs(captured["geometry"][0][1][0] - captured["geometry"][0][0][0]))

    def test_unambiguous_layer_synonyms_receive_categories(self):
        from cad_engine.sheets import layer_inventory
        names = {"P-线槽": "CABLE_TRAY", "建筑-轴线": "AXIS", "WLAN": "AP", "RJ45": "DATA_POINT",
                 "房间名": "ROOM_LABEL", "语音": "VOICE_POINT", "S-UNRECOGNIZED": "UNKNOWN"}
        for name in names:
            self.doc.layers.add(name)
            self.msp.add_line((0, 0), (5, 5), dxfattribs={"layer": name})
        drawing = Drawing(self.doc, 20, 1000)
        drawing.read(self.msp)
        categories = {row["name"]: row["category"] for row in layer_inventory(drawing, [])}
        self.assertEqual(names, categories)

    def columns(self, origin, positions):
        for x, y in positions:
            self.rect(origin + x, y, origin + x + 20, y + 20, "COLUMN")

    def test_same_size_frames_register_by_frame_offset_when_anchor_sets_differ(self):
        self.frame("1F弱电平面图")
        self.columns(0, [(100, 100), (300, 400), (500, 100), (700, 400)])
        self.frame("1F安防平面图", dx=2000)
        self.columns(2000, [(100, 100), (300, 400), (500, 100)])
        self.text("D9", (2500, 600))
        weak, security = self.analyze()["sheets"]
        self.assertEqual("WEAK_CURRENT", weak["professionalType"])
        registration = security["registration"]
        self.assertEqual("SIMILARITY_ARCHITECTURAL_ANCHORS", registration["method"])
        self.assertEqual(3, registration["matchedAnchorCount"])
        # The frame offset, not the median of two differently sized anchor sets, carried the alignment.
        self.assertEqual([[1.0, 0.0], [0.0, 1.0]], registration["matrix"])
        self.assertEqual([-2000.0, 0.0], registration["translation"])
        self.assertEqual(weak["key"], registration["targetSheetKey"])
        point = security["points"][0]
        self.assertEqual(500.0, point["floorX"])
        self.assertEqual(weak["key"], point["coordinateSheetKey"])

    def test_frame_offset_is_rejected_when_sheet_content_disagrees(self):
        # Same frame size, but the security plan's columns sit 50 units off from the weak-current plan.
        # Fewer anchors also rule out a pure median shift, so nothing may register.
        self.frame("1F弱电平面图")
        self.columns(0, [(100, 100), (300, 400), (500, 100), (700, 400)])
        self.frame("1F安防平面图", dx=2000)
        self.columns(2000, [(150, 100), (350, 400), (550, 100)])
        self.text("D9", (2500, 600))
        weak, security = self.analyze()["sheets"]
        self.assertNotIn("registration", security)
        self.assertNotIn("coordinateSheetKey", security["points"][0])
        self.assertTrue(any(issue["code"] == "REGISTRATION_UNCERTAIN" and issue["sheetKey"] == security["key"]
                            for issue in self.analyze()["issues"]))


class RuntimeTest(unittest.TestCase):
    def test_memory_budget_reserves_headroom_on_lower_cgroup_limits(self):
        mib = 1024**2
        paths = (self.root / "memory.max", self.root / "memory" / "memory.limit_in_bytes")
        with patch.object(app, "CGROUP_ROOT", self.root):
            for path in paths:
                with self.subTest(path=path.name):
                    path.parent.mkdir(exist_ok=True)
                    path.write_text(str(2048 * mib))
                    self.assertEqual(1792 * mib, app.memory_budget(3584 * mib))
                    path.write_text(str(8192 * mib))
                    self.assertEqual(3584 * mib, app.memory_budget(3584 * mib))
                    path.unlink()

    def test_memory_limit_terminates_worker_and_releases_lease(self):
        worker = self.root / "cad_engine"
        worker.mkdir()
        (worker / "worker.py").write_text("import time\ntime.sleep(30)\n")
        with patch.object(app, "APP_ROOT", self.root), patch.object(app, "group_rss", return_value=1024**3):
            with patch.dict(os.environ, {"CAD_MAX_PROCESS_MEMORY_MB": "512"}):
                with self.assertLogs("uvicorn.error", level="WARNING") as logged:
                    result = app.supervise(self.payload(), self.root, self.source, self.out)
            self.assertEqual(422, result["status"])
            self.assertIn("内存预算", result["message"])
            self.assertIn("peakMiB=1024.0 budgetMiB=512.0", "\n".join(logged.output))
        with (self.root / ".cad-runs" / "converter.lock").open("a+b") as lease:
            app.fcntl.flock(lease, app.fcntl.LOCK_EX | app.fcntl.LOCK_NB)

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

    def test_nested_configuration_rejects_strings_or_unrecognized_categories(self):
        from pydantic import ValidationError

        defaults = self.payload().model_dump(mode="json")
        for field, value in (
            ("recognitionOptions", {"detectRooms": "false"}),
            ("recognitionRules", [{"sourcePattern": "D##", "serviceType": "DATA"}]),
            ("layerProfiles", [{"layerName": "A", "category": "FLOOR"}]),
            ("symbolTemplates", [{"category": "INFORMATION_POINT", "geometry": [[["1", 2], [3, 4]]]}]),
        ):
            with self.subTest(field=field), self.assertRaises(ValidationError):
                ConvertRequest.model_validate({**defaults, field: value})

    def test_retention_removes_only_expired_unreferenceable_temporary_files(self):
        self.out.mkdir(parents=True)
        filenames = ("outcome.json", "result.json", "result.tmp", "geometry-001.json", "geometry-001.json.tmp", "process.log", "normalized.dxf")
        now = time.time()
        for name in filenames:
            path = self.out / name
            path.write_text("{}")
            os.utime(path, (now - 2 * 86400, now - 2 * 86400))
        active = self.out.with_name("00000000-0000-4000-8000-000000000000")
        active.mkdir()
        (active / "result.tmp").touch()
        app.prune_temporary_artifacts(self.root / ".cad-runs", active, now)
        self.assertEqual(set(filenames) - {"result.tmp", "geometry-001.json.tmp"}, {path.name for path in self.out.iterdir()})
        self.assertTrue((active / "result.tmp").is_file())

    def test_output_is_bound_to_run_and_no_artifacts_are_public(self):
        with patch.dict(os.environ, {"CAD_UPLOAD_ROOT":str(self.root)}):
            self.assertEqual(self.out, app.checked_paths(self.payload())[2])
            with self.assertRaises(ValueError):
                app.checked_paths(self.payload(self.root / "elsewhere"))
            self.out.parent.mkdir(parents=True)
            self.out.symlink_to(self.root, target_is_directory=True)
            with self.assertRaises(ValueError):
                app.checked_paths(self.payload())

    def test_converter_rejects_non_ascii_digits_in_run_token(self):
        from pydantic import ValidationError

        with self.assertRaises(ValidationError):
            self.payload(token=self.token.replace("2", "２", 1))

    def test_status_is_reused_on_repeat_request_and_cancel_is_terminal(self):
        self.out.mkdir(parents=True)
        (self.out/"cancel").touch()
        self.assertEqual(409, app.supervise(self.payload(), self.root, self.source, self.out)["status"])
        (self.out/"cancel").unlink()
        self.assertEqual(409, app.supervise(self.payload(), self.root, self.source, self.out)["status"])

    def test_attempts_exhausted_after_repeated_supervisor_interruption(self):
        self.out.mkdir(parents=True)
        (self.out / "attempts.json").write_text('{"started":3}')
        with patch("app.subprocess.Popen", side_effect=AssertionError("expired run started another process")):
            outcome = app.supervise(self.payload(), self.root, self.source, self.out)
        self.assertEqual(422, outcome["status"])
        self.assertEqual(outcome, json.loads((self.out / "outcome.json").read_text()))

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
