from __future__ import annotations

from typing import Any, Literal

from pydantic import BaseModel, ConfigDict, Field, FiniteFloat, model_validator

MAX_RESULT_BYTES = 32 * 1024**2
MAX_RESULT_BUNDLE_BYTES = 64 * 1024**2
SERVICE_TYPES = frozenset(("DATA", "VOICE", "AP", "SURVEILLANCE", "ACCESS_CONTROL", "PRINTER", "OTHER"))
CATEGORIES = frozenset((
    "INFORMATION_POINT", "CAMERA", "ACCESS_DEVICE", "ACCESS_POINT", "CABINET", "WALL_CABINET",
    "WEAK_CURRENT_BOX", "SWITCH", "PATCH_PANEL", "DTU", "UPS", "JUNCTION", "RISER",
))
LAYER_TYPES = frozenset((
    "WALL", "DOOR", "WINDOW", "COLUMN", "ROOM_LABEL", "DATA_POINT", "VOICE_POINT", "AP", "CAMERA",
    "ACCESS_CONTROL", "CABINET", "CABLE_TRAY", "CONDUIT", "ANNOTATION", "LEGEND", "DIMENSION",
    "IGNORE", "UNKNOWN", "AXIS",
))


class Contract(BaseModel):
    model_config = ConfigDict(extra="forbid", allow_inf_nan=False)


class Region(Contract):
    title: str = Field(min_length=1, max_length=255)
    floorNo: int | None = None
    layout: str = Field(default="Model", max_length=255)
    minX: FiniteFloat
    minY: FiniteFloat
    maxX: FiniteFloat
    maxY: FiniteFloat

    @model_validator(mode="after")
    def check_bounds(self):
        if self.maxX <= self.minX or self.maxY <= self.minY:
            raise ValueError("图框边界无效")
        return self


class Selection(Contract):
    sheetKey: str = Field(min_length=1, max_length=128)
    layers: list[str] = Field(default_factory=list, max_length=200)
    bounds: tuple[FiniteFloat, FiniteFloat, FiniteFloat, FiniteFloat] | None = None

    @model_validator(mode="after")
    def check_bounds(self):
        if self.bounds and not (
            0 <= self.bounds[0] < self.bounds[2] <= 100 and 0 <= self.bounds[1] < self.bounds[3] <= 100
        ):
            raise ValueError("局部范围须为有效百分比")
        return self


class Options(Contract):
    detectRooms: bool = True
    detectInformationPoints: bool = True
    detectCabinets: bool = True
    detectRoutes: bool = True
    detectLegends: bool = True
    enableImageMatching: bool = True


class ConvertRequest(Contract):
    schemaVersion: Literal["2.0"]
    jobId: str = Field(pattern=r"^[1-9][0-9]{0,18}$")
    parseToken: str = Field(pattern=r"^[\da-f]{8}-[\da-f]{4}-[\da-f]{4}-[\da-f]{4}-[\da-f]{12}$")
    sourcePath: str = Field(min_length=1, max_length=2048)
    outputDir: str = Field(min_length=1, max_length=2048)
    regions: list[Region] = Field(default_factory=list, max_length=80)
    recognitionRules: list[dict[str, Any]] = Field(default_factory=list, max_length=200)
    symbolTemplates: list[dict[str, Any]] = Field(default_factory=list, max_length=200)
    layerProfiles: list[dict[str, Any]] = Field(default_factory=list, max_length=1000)
    recognitionOptions: Options = Field(default_factory=Options)
    selection: Selection | None = None


class Result(BaseModel):
    schemaVersion: Literal["2.0"] = "2.0"
    engineVersion: Literal["2.0.0"] = "2.0.0"
    sourceFormat: Literal["ASCII_DXF", "BINARY_DXF", "DWG"]
    dxfVersion: str
    units: str
    layers: list[dict[str, Any]]
    sheets: list[dict[str, Any]]
    symbolMappings: list[dict[str, Any]]
    geometryFiles: list[dict[str, str]]
    legends: list[dict[str, Any]]
    unknownSymbolGroups: list[dict[str, Any]]
    issues: list[dict[str, Any]]
    summary: dict[str, Any]
    qualityReport: dict[str, Any]
    performance: dict[str, Any]
