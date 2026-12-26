from __future__ import annotations

from typing import Annotated, Any, Literal

from pydantic import BaseModel, ConfigDict, Field, FiniteFloat, StrictBool, StrictInt, field_validator, model_validator

MAX_RESULT_BYTES = 32 * 1024**2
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
    sheetRegion: Region | None = None
    primary: StrictBool = False
    pointsOnly: StrictBool = False

    @model_validator(mode="after")
    def check_bounds(self):
        if self.bounds and not (
            0 <= self.bounds[0] < self.bounds[2] <= 100 and 0 <= self.bounds[1] < self.bounds[3] <= 100
        ):
            raise ValueError("局部范围须为有效百分比")
        return self


class Options(Contract):
    detectRooms: StrictBool = True
    detectInformationPoints: StrictBool = True
    detectCabinets: StrictBool = True
    detectRoutes: StrictBool = True
    detectLegends: StrictBool = True
    enableImageMatching: StrictBool = True


ShortName = Annotated[str, Field(min_length=1, max_length=255)]
CadAxis = Annotated[FiniteFloat, Field(strict=True, ge=-100_000_000, le=100_000_000)]
CadPath = Annotated[list[tuple[CadAxis, CadAxis]], Field(min_length=2, max_length=256)]


class RecognitionRule(Contract):
    sourcePattern: str = Field(min_length=1, max_length=128, pattern=r"^[^#]*#[^#]*$")
    serviceType: str

    @field_validator("serviceType")
    @classmethod
    def service_known(cls, value):
        if value not in SERVICE_TYPES:
            raise ValueError("编号规则业务类型未知")
        return value


class SymbolTemplate(Contract):
    templateId: StrictInt | None = Field(default=None, gt=0)
    version: StrictInt | None = Field(default=None, gt=0)
    templateName: ShortName | None = None
    sourceKind: Literal["LEGEND", "SELECTION", "MANUAL", "HISTORICAL"] | None = None
    buildingId: StrictInt | None = Field(default=None, gt=0)
    scope: Literal["GLOBAL", "BUILDING", "SYSTEM"] | None = None
    category: str
    serviceType: str = "OTHER"
    portCount: StrictInt = Field(default=1, ge=1, le=16)
    blockAliases: list[ShortName] = Field(default_factory=list, max_length=32)
    layerAliases: list[ShortName] = Field(default_factory=list, max_length=32)
    geometry: list[CadPath] = Field(default_factory=list, max_length=32)
    allowRotation: StrictBool = True
    allowScale: StrictBool = True
    allowMirror: StrictBool = False
    orientationEvidence: StrictBool = False

    @model_validator(mode="after")
    def check_template(self):
        if self.category not in CATEGORIES or self.serviceType not in SERVICE_TYPES:
            raise ValueError("符号类别或业务类型未知")
        if not self.geometry and not self.blockAliases:
            raise ValueError("符号模板需要实际图元几何或图块别名")
        return self


class LayerProfile(Contract):
    layerName: ShortName
    category: str
    visible: StrictBool = True
    selected: StrictBool = True

    @field_validator("category")
    @classmethod
    def category_known(cls, value):
        if value not in LAYER_TYPES:
            raise ValueError("图层类别未知")
        return value


class ConvertRequest(Contract):
    schemaVersion: Literal["2.0"]
    jobId: str = Field(pattern=r"^[1-9][0-9]{0,18}$")
    parseToken: str = Field(pattern=r"^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$")
    sourcePath: str = Field(min_length=1, max_length=2048)
    outputDir: str = Field(min_length=1, max_length=2048)
    resumeToken: str | None = Field(default=None, pattern=r"^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$")
    floorNumbers: list[StrictInt] = Field(default_factory=list, max_length=80)
    regions: list[Region] = Field(default_factory=list, max_length=80)
    recognitionRules: list[RecognitionRule] = Field(default_factory=list, max_length=200)
    symbolTemplates: list[SymbolTemplate] = Field(default_factory=list, max_length=200)
    layerProfiles: list[LayerProfile] = Field(default_factory=list, max_length=1000)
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
    selectionGeometry: dict[str, Any] | None = None
    legends: list[dict[str, Any]]
    unknownSymbolGroups: list[dict[str, Any]]
    issues: list[dict[str, Any]]
    summary: dict[str, Any]
    qualityReport: dict[str, Any]
    performance: dict[str, Any]
