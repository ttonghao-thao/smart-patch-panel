import tempfile
import unittest
from pathlib import Path

from app import analyze, chinese_number, clean_text, floor_info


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


if __name__ == "__main__":
    unittest.main()
