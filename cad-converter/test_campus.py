import tempfile
import unittest
from pathlib import Path

import ezdxf

from cad_engine.campus import extract


class CampusTests(unittest.TestCase):
    def test_nested_geometry_layer_selection_and_unsupported_layer(self):
        with tempfile.TemporaryDirectory() as folder:
            root = Path(folder)
            source = root / "plan.dxf"
            doc = ezdxf.new()
            group = doc.blocks.new("parcel")
            group.add_lwpolyline([(0, 0), (20, 0), (20, 15), (0, 15)], close=True, dxfattribs={"layer": "建筑"})
            group.add_text("仓储楼").set_placement((5, 5))
            doc.modelspace().add_blockref("parcel", (100, 200), dxfattribs={"xscale": 2, "yscale": 2})
            doc.modelspace().add_line((140, 207), (175, 207), dxfattribs={"layer": "通信"})
            doc.modelspace().add_line((140, 211), (175, 211), dxfattribs={"layer": "弱电"})
            doc.saveas(source)
            result = extract(source, root)
            self.assertEqual(result["layer"], "通信")
            self.assertEqual(len(result["segments"]), 1)
            self.assertEqual(result["outlines"][0]["label"], "仓储楼")
            self.assertNotEqual(result["segments"], extract(source, root, "弱电")["segments"])
            with self.assertRaisesRegex(ValueError, "未找到"):
                extract(source, root, "missing")

    def test_no_detected_layer_does_not_turn_roads_into_cables(self):
        with tempfile.TemporaryDirectory() as folder:
            root = Path(folder)
            source = root / "plan.dxf"
            doc = ezdxf.new()
            doc.modelspace().add_lwpolyline([(0, 0), (100, 0), (100, 30)], dxfattribs={"layer": "道路"})
            doc.saveas(source)
            self.assertEqual(extract(source, root)["segments"], [])
