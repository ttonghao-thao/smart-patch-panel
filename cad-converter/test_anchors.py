import unittest

from cad_engine.evaluate import paired_quality
from cad_engine.spaces import suggest_anchors
from cad_engine.symbols import classification
from test_app import RecognitionTest as _Fixture


class AnchorTest(unittest.TestCase):
    setUp = _Fixture.setUp
    frame = _Fixture.frame
    rect = _Fixture.rect
    text = _Fixture.text
    analyze = _Fixture.analyze

    def test_remote_background_and_double_socket(self):
        self.frame()
        self.doc.units = 5  # centimetres, ten-metre plan
        background = self.doc.blocks.new("background")
        background.add_text("功能室6", dxfattribs={"insert": (10350, 400), "height": 8})
        self.msp.add_blockref("background", (-10000, 0))
        socket = self.doc.blocks.new("双网口")
        socket.add_circle((10400, 400), 4)
        socket.add_text("2D", dxfattribs={"insert": (10400, 400), "height": 2})
        self.msp.add_blockref("双网口", (-10000, 0))
        self.text("D1", (406, 401))
        self.text("D2", (406, 399))
        sheet = self.analyze()["sheets"][0]
        room = next(r for r in sheet["rooms"] if r["text"] == "功能室6")
        self.assertFalse(room.get("geometry"))
        self.assertEqual({"D1", "D2"}, {p["localId"] for p in sheet["points"]})
        for p in sheet["points"]:
            self.assertEqual(2, p["portCount"])
            self.assertEqual(room["key"], p["roomKey"])
            self.assertEqual("GLYPH_GEOMETRY", p["evidence"]["position"])
            self.assertTrue(p["evidence"]["identifierConflict"])

    def test_wall_ambiguity_and_units(self):
        def locate(coords, walls, units=4):
            rooms = [dict(text="房间"+str(i), sourceX=x, sourceY=0, key=i+1,
                          warnings=[], xPercent=x/100, yPercent=0, evidence={"boundary":"LABEL_ONLY"})
                     for i, x in enumerate(coords)]
            p = dict(symbolKey="g", sourceX=0, sourceY=0, xPercent=0, yPercent=0,
                     warnings=[], evidence={"room":"NO_CONTAINING_ROOM"})
            suggest_anchors(rooms, [p], walls, 50000, units)
            return p.get("roomKey")
        self.assertIsNone(locate([-1000, 1000], []))
        self.assertIsNone(locate([1000], [], 0))
        self.assertEqual(2, locate([1000, -1800], [((500,-8000),(500,8000))]))

    def test_anchor_evaluation_requires_both_position_and_name(self):
        profile = {"roomMode":"anchor", "pointToleranceCad":50}
        room = {"position":[30,50], "label":"A"}
        self.assertEqual(1., paired_quality("rooms", room, room, profile))
        for changed in (dict(room, label="B"), dict(room, position=[100,50])):
            self.assertIsNone(paired_quality("rooms", room, changed, profile))

    def test_socket_semantics(self):
        self.assertEqual(("INFORMATION_POINT", "DATA", 2), classification("双网口"))
        self.assertEqual("AP", classification("AP")[1])
        self.assertEqual("SURVEILLANCE", classification("室内枪式摄像机")[1])


del _Fixture
