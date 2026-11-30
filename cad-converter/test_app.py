import json
import subprocess
import tempfile
import threading
import unittest
from http.client import HTTPConnection
from http.server import ThreadingHTTPServer
from pathlib import Path
from unittest.mock import Mock, patch

from app import (
    TITLE_RE, Entity, Handler, Transform, analyze, chinese_number, choose_frames, clean_text,
    compile_recognition_rules, expand, floor_info, frame_candidates, point_candidate, primitive,
)


MINIMAL_DXF = """  0
SECTION
  2
HEADER
  9
$ACADVER
  1
AC1021
  9
$INSUNITS
 70
4
  0
ENDSEC
  0
SECTION
  2
ENTITIES
  0
LWPOLYLINE
  8
图框
 70
1
 10
0
 20
0
 10
100
 20
0
 10
100
 20
60
 10
0
 20
60
  0
TEXT
  8
文字
 10
5
 20
55
 40
3
  1
一层弱电平面图
  0
TEXT
  8
文字
 10
20
 20
20
 40
2
  1
会议室
  0
TEXT
  8
点位
 10
25
 20
25
 40
2
  1
D1
  0
ENDSEC
  0
EOF
"""


class CadConverterTest(unittest.TestCase):
    def test_sheet_frame_wins_over_title_cell_and_whole_building(self):
        titles = [{"point": (10, 10)}, {"point": (10, 10)}, {"point": (210, 10)}, {"point": (600, 10)}]
        outer, sheet, cell = (0, 0, 500, 500), (0, 0, 100, 100), (5, 5, 15, 15)
        chosen = choose_frames(titles, [outer, sheet, cell])
        self.assertEqual(sheet, chosen[(10, 10)])
        self.assertEqual(outer, chosen[(210, 10)])
        self.assertEqual(outer, chosen[(600, 10)])

    def test_four_lines_form_a_frame(self):
        points = [(0,0),(100,0),(100,60),(0,60)]
        lines = [{'kind':'line', 'points':[points[i],points[(i+1)%4]]} for i in range(4)]
        self.assertEqual([(0,0,100,60)], frame_candidates(lines))
    def test_basement_and_common_floor_titles(self):
        for title, floor in [('地下二层弱电平面图', -2), ('B1层平面图', -1), ('1F弱电平面图', 1), ('一层平面图', 1)]:
            self.assertEqual(floor, floor_info(TITLE_RE.search(title).group('floor'))[1])
        self.assertIsNone(floor_info('三至五层')[1])

    def test_arc_is_not_a_circle_and_transform_is_applied(self):
        arc = primitive(Entity('ARC', [(10, '0'), (20, '0'), (40, '10'), (50, '0'), (51, '90')]), Transform(a=0, b=2, c=-1, d=0))
        self.assertFalse(arc['closed'])
        self.assertAlmostEqual(20, arc['points'][0][1])
        self.assertAlmostEqual(-10, arc['points'][-1][0])

    def test_rotated_text_uses_transformed_height_axis(self):
        text = primitive(Entity('TEXT', [(1, 'A'), (10, '0'), (20, '0'), (40, '2'), (50, '90')]), Transform(a=2, d=3))
        self.assertAlmostEqual(4, text['height'])
        self.assertAlmostEqual(90, text['rotation'])

    def test_insert_attribute_uses_symbol_not_label_position(self):
        data = expand([Entity('INSERT', [(5, 'A'), (2, 'socket'), (66, '1'), (10, '10'), (20, '20')]), Entity('ATTRIB', [(5, 'B'), (1, 'D1'), (10, '18'), (20, '28')])], {})
        point = point_candidate(data[0], (0, 0, 100, 100))
        self.assertEqual(10, point['xPercent'])
        self.assertEqual(80, point['yPercent'])

    def test_sheet_crops_attribute_points_by_symbol_origin(self):
        attributes = '\n'.join((
            '0', 'INSERT', '2', 'socket', '66', '1', '10', '25', '20', '20',
            '0', 'ATTRIB', '1', 'D2', '10', '125', '20', '20', '0', 'SEQEND',
            '0', 'INSERT', '2', 'socket', '66', '1', '10', '125', '20', '20',
            '0', 'ATTRIB', '1', 'D3', '10', '25', '20', '20', '0', 'SEQEND',
        ))
        drawing = MINIMAL_DXF.replace('  0\nENDSEC\n  0\nEOF', attributes + '\n  0\nENDSEC\n  0\nEOF')
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            source = root / 'sheet.dxf'
            source.write_text(drawing, encoding='utf-8')
            result = analyze(source, root / 'out')
        self.assertEqual(['D1', 'D2'], [point['localId'] for point in result['sheets'][0]['points']])
        self.assertEqual(25, result['sheets'][0]['points'][1]['sourceX'])

    def test_reused_block_expands_attributes_without_mutating_the_definition(self):
        attached = Entity("ATTRIB", [(1, "D1"), (10, "18"), (20, "28")])
        children = [
            Entity("INSERT", [(2, "socket"), (66, "1"), (10, "10"), (20, "20")]),
            attached,
            Entity("ATTRIB", [(1, "D2")]),
            Entity("SEQEND", []),
            Entity("ATTRIB", [(1, "D3")]),
        ]
        original_pairs = attached.pairs.copy()
        source = [Entity("INSERT", [(2, "module"), (10, x)]) for x in ("0", "100")]
        expanded = expand(source, {"module": ((0, 0), children)})

        self.assertEqual(original_pairs, attached.pairs)
        self.assertEqual(
            [(10, 20), (10, 20), None, (110, 20), (110, 20), None],
            [item.get("symbolPoint") for item in expanded],
        )

    def test_building_rule_recognizes_custom_numbered_symbol(self):
        rules = compile_recognition_rules([{"sourcePattern": "WL-#", "serviceType": "DATA"}])
        point = point_candidate({"kind": "text", "text": "WL-023", "point": (25, 25)}, (0, 0, 100, 100), rules)
        self.assertEqual("DATA", point["serviceType"])
        self.assertIn("WL-#", point["issueMessage"])

    def test_building_rule_does_not_treat_hash_as_arbitrary_text(self):
        rules = compile_recognition_rules([{"sourcePattern": "WL#", "serviceType": "DATA"}])
        self.assertIsNone(point_candidate({"kind": "text", "text": "WLABC", "point": (25, 25)}, (0, 0, 100, 100), rules))

    def test_two_same_profession_sheets_are_preserved(self):
        extra = MINIMAL_DXF.split('ENTITIES\n', 1)[1].split('  0\nENDSEC', 1)[0]
        # Shift the complete second sheet, retaining its floor/profession title.
        lines = extra.splitlines()
        for i in range(0, len(lines) - 1, 2):
            if lines[i].strip() == '10': lines[i + 1] = str(float(lines[i + 1]) + 200)
        value = MINIMAL_DXF.replace('  0\nENDSEC\n  0\nEOF', '\n'.join(lines) + '\n  0\nENDSEC\n  0\nEOF')
        with tempfile.TemporaryDirectory() as directory:
            source = Path(directory) / 'two.dxf'
            source.write_text(value)
            result = analyze(source, Path(directory))
            self.assertEqual(2, result['summary']['sheetCount'])

    def test_missing_title_returns_manual_review_instead_of_failure(self):
        with tempfile.TemporaryDirectory() as directory:
            source = Path(directory) / 'untitled.dxf'
            source.write_text(MINIMAL_DXF.replace('一层弱电平面图', '建筑图'))
            result = analyze(source, Path(directory))
            self.assertIsNone(result['sheets'][0]['floorNo'])
            self.assertTrue(result['summary']['warnings'])

    def test_manual_regions_override_floor_and_crop(self):
        with tempfile.TemporaryDirectory() as directory:
            source = Path(directory) / 'manual.dxf'
            source.write_text(MINIMAL_DXF)
            result = analyze(source, Path(directory), [{'title': '地下平面', 'floorNo': -2, 'minX': 0, 'minY': 0, 'maxX': 50, 'maxY': 50}])
            self.assertEqual(-2, result['sheets'][0]['floorNo'])
            self.assertEqual(50, result['sheets'][0]['points'][0]['xPercent'])

    def test_explicit_standard_floor_range(self):
        with tempfile.TemporaryDirectory() as directory:
            source = Path(directory) / 'range.dxf'
            source.write_text(MINIMAL_DXF.replace('一层弱电平面图', '三至五层弱电平面图'))
            result = analyze(source, Path(directory))
            self.assertEqual([3,4,5], [sheet['floorNo'] for sheet in result['sheets']])

    def test_floor_labels_and_dxf_unicode_are_normalized(self):
        self.assertEqual(5, chinese_number("五"))
        self.assertEqual(-2, chinese_number("B2"))
        self.assertEqual(("F3", 3, "3层", 3), floor_info("三"))
        self.assertEqual("会议室", clean_text("会\\U+8BAE室"))

    def test_minimal_building_sheet_creates_review_candidates_and_svg(self):
        with tempfile.TemporaryDirectory() as directory:
            source = Path(directory) / "building.dxf"
            source.write_text(MINIMAL_DXF, encoding="utf-8")

            result = analyze(source, Path(directory))

            self.assertEqual("AC1021", result["dxfVersion"])
            self.assertEqual("MILLIMETER", result["units"])
            self.assertEqual(1, result["summary"]["floorCount"])
            self.assertEqual("F1", result["sheets"][0]["floorKey"])
            self.assertEqual("会议室", result["sheets"][0]["rooms"][0]["name"])
            self.assertEqual("DATA", result["sheets"][0]["points"][0]["serviceType"])
            self.assertTrue((Path(directory) / result["sheets"][0]["previewFileName"]).is_file())


class CadConverterHttpTest(unittest.TestCase):
    def test_parser_timeout_returns_504_and_logs_last_stage(self):
        def expire(command, *, stdout, stderr, timeout):
            stderr.write(b"stage=read_entities\nstage=expand_blocks\n")
            raise subprocess.TimeoutExpired(command, timeout)

        with tempfile.TemporaryDirectory() as directory, ThreadingHTTPServer(("127.0.0.1", 0), Handler) as server:
            source = Path(directory).resolve() / "drawing.dxf"
            source.write_text(MINIMAL_DXF, encoding="utf-8")
            body = json.dumps({"sourcePath": str(source), "outputDir": str(source.parent / "result")})
            thread = threading.Thread(target=server.serve_forever, kwargs={"poll_interval": 0.01}, daemon=True)
            thread.start()
            connection = HTTPConnection(*server.server_address, timeout=5)
            try:
                with patch.dict("os.environ", {"CAD_UPLOAD_ROOT": directory}), \
                     patch("app.subprocess.run", side_effect=expire), patch.object(Handler, "log_message") as log:
                    connection.request("POST", "/convert/building-dxf", body, {"Content-Type": "application/json"})
                    response = connection.getresponse()
                    self.assertEqual(504, response.status)
                    self.assertEqual(
                        {"message": "CAD 解析超过 10 分钟，任务已终止。请按楼层或专业拆分 DXF 后重试。"},
                        json.load(response),
                    )
                    log.assert_any_call("DXF parse timed out after %ds (%s/%s, %s)",
                                        600, source.parent.name, source.name, "stage=expand_blocks")
            finally:
                connection.close()
                server.shutdown()
                thread.join()

    def test_client_disconnect_is_logged_without_raising(self):
        handler = Handler.__new__(Handler)
        handler.request_version = "HTTP/1.1"
        handler.requestline = "POST /convert/building-dxf HTTP/1.1"
        handler.wfile = Mock()
        handler.wfile.write.side_effect = [None, BrokenPipeError()]
        handler.log_message = Mock()

        handler.respond(504, {"message": "timed out"})

        handler.log_message.assert_called_with("client disconnected while writing HTTP %d response", 504)


if __name__ == "__main__":
    unittest.main()
