from __future__ import annotations

from ezdxf.addons.drawing import Frontend, RenderContext, config, layout, svg
from ezdxf.math import BoundingBox2d


class LayerRenderer(svg.SVGRenderBackend):
    def add_strokes(self, d, properties):
        count = len(self.entities)
        super().add_strokes(d, properties)
        if len(self.entities) > count:
            self.entities[-1].set("data-layer", properties.layer)

    def add_filling(self, d, properties):
        count = len(self.entities)
        super().add_filling(d, properties)
        if len(self.entities) > count:
            self.entities[-1].set("data-layer", properties.layer)


class SheetBackend(svg.SVGBackend):
    @staticmethod
    def make_backend(page, settings):
        return LayerRenderer(page, settings)


def render(doc, name, entities, bounds, output):
    backend = SheetBackend()
    context = RenderContext(doc)
    context.set_current_layout(doc.layouts.get(name))
    settings = config.Configuration(
        background_policy=config.BackgroundPolicy.OFF, image_policy=config.ImagePolicy.IGNORE,
        proxy_graphic_policy=config.ProxyGraphicPolicy.IGNORE, hatch_policy=config.HatchPolicy.SHOW_OUTLINE,
    )
    frontend = Frontend(context, backend, config=settings)
    frontend.set_background("#ffffff00")
    # Draw already expanded objects. Native frontend handles curves, glyphs, line weights and hatches.
    # INSERT was expanded with bounds and cycle protection before entering this renderer.
    for e in entities:
        if e.kind == "INSERT" or e.kind in {"IMAGE", "PDFUNDERLAY", "DGNUNDERLAY", "DWFUNDERLAY"}:
            continue
        entity = e.raw
        try:
            if entity.dxf.layer != e.layer and not entity.dxf.handle:
                entity.dxf.layer = e.layer
            frontend.draw_entities([entity])
        except (ValueError, TypeError, AttributeError, ZeroDivisionError):
            continue
    frontend.pipeline.finalize()
    x, y, xx, yy = bounds
    scale = 360 / max(xx - x, yy - y)
    page = layout.Page((xx - x) * scale, (yy - y) * scale)
    text = backend.get_string(page, settings=layout.Settings(crop_at_margins=True, output_coordinate_space=1_000_000),
                              render_box=BoundingBox2d(((x, y), (xx, yy))))
    output.write_text(text, encoding="utf-8")
    # The SVG backend emits a transparent page rectangle even for a blank sheet.
    return text.count("<path ")
