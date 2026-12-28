from __future__ import annotations

import hashlib
import itertools
import os
import re
import shutil
import subprocess
from pathlib import Path

import ezdxf
from ezdxf import recover

BINARY_SIGNATURE = b"AutoCAD Binary DXF\r\n\x1a\x00"
ASCII_SECTION = re.compile(rb"(?:\xef\xbb\xbf)?(?:[ \t]*999[ \t]*\r?\n[^\r\n]*\r?\n)*"
                           rb"[ \t]*0[ \t]*\r?\n[ \t]*SECTION[ \t]*\r?\n[ \t]*2[ \t]*\r?\n", re.I)


def validate(path: Path, max_bytes: int) -> str:
    if not path.is_file() or not 0 < path.stat().st_size <= max_bytes:
        raise ValueError("CAD 文件为空、不存在或超出上传大小限制")
    with path.open("rb") as stream:
        header = stream.read(64 * 1024).replace(b"\r\n", b"\n")
        stream.seek(0)
        binary = stream.read(len(BINARY_SIGNATURE)) == BINARY_SIGNATURE
    if path.suffix.lower() == ".dwg" and re.match(rb"AC10[0-9]{2}", header):
        return "DWG"
    if path.suffix.lower() == ".dxf":
        if binary:
            return "BINARY_DXF"
        if ASCII_SECTION.match(header):
            return "ASCII_DXF"
    raise ValueError("文件内容与 DWG/DXF 扩展名不匹配")


def restore_dwg_layers(doc, flags: bytes, issues):
    # LibreDWG 0.13.4 can negate every DXF layer colour. Read the original
    # DWG flags rather than inferring visibility from colour or drawing content.
    states = {}
    for line in flags.splitlines():
        if not re.fullmatch(rb"[ f][+-][ l]\t.+", line):
            continue
        try:
            name = line[4:].decode("utf-8" if doc.dxfversion >= "AC1021" else doc.encoding).casefold()
        except UnicodeError:
            continue
        value = (line[1:2] == b"+", line[:1] == b"f")
        states[name] = value if states.get(name, value) == value else None
    fixed = missing = 0
    for layer in doc.layers:
        state = states.get(layer.dxf.name.casefold())
        if state is None:
            missing += 1
            continue
        enabled, frozen = state
        if (layer.is_on(), layer.is_frozen()) != state:
            layer.on() if enabled else layer.off()
            layer.freeze() if frozen else layer.thaw()
            fixed += 1
    if fixed:
        issues.append({"code": "DWG_LAYER_RESTORED", "message": f"已按原图恢复 {fixed} 个图层的显示状态"})
    if missing:
        issues.append({"code": "DWG_LAYER_UNVERIFIED", "message": f"{missing} 个图层无法与原图对应，保留转换状态，请核对底图"})


def load(source: Path, output: Path, max_bytes: int, stage):
    source_format = validate(source, max_bytes)
    with source.open("rb") as stream:
        checksum = hashlib.file_digest(stream, "sha256").hexdigest()
    path = source
    issues = []
    if source_format == "DWG":
        stage("NORMALIZING", 12, "LibreDWG 正在转换源文件")
        binary = shutil.which(os.environ.get("CAD_DWG_COMMAND", "dwg2dxf"))
        if not binary:
            raise ValueError("当前转换器缺少 LibreDWG dwg2dxf")
        path = output / "normalized.dxf"
        path.unlink(missing_ok=True)
        lease = os.environ.get("CAD_RUN_LEASE_FD")
        with (output / "libredwg.log").open("wb") as log:
            result = subprocess.run([binary, "-o", str(path), str(source)], cwd=output,
                                    stdin=subprocess.DEVNULL, stdout=log, stderr=log, check=False,
                                    pass_fds=(int(lease),) if lease is not None else ())
        if result.returncode != 0 or not path.is_file() or not path.stat().st_size:
            raise ValueError("LibreDWG 未能转换该 DWG，请核对文件版本或导出 DXF")
        with (output / "libredwg.log").open("rb") as log:
            if re.search(rb"warn|error|unhandled|unsupported", log.read(65536), flags=re.I):
                issues.append({"code": "DWG_CONVERSION_WARNING", "message": "LibreDWG 报告转换警告，请核对源图覆盖率"})
    stage("READING_ENTITIES", 20, "ezdxf 正在读取和审计图纸")
    try:
        if source_format == "ASCII_DXF":
            with path.open("rb") as raw:
                bom = raw.read(3) == b"\xef\xbb\xbf"
            if bom:
                with path.open("rb") as src, (output / "normalized.dxf").open("wb") as dst:
                    src.seek(3)
                    shutil.copyfileobj(src, dst)
                path = output / "normalized.dxf"
        try:
            doc = ezdxf.readfile(path)
        except StopIteration as error:
            # The DXF header reader may exhaust its tag stream mid-variable.
            raise ValueError("DXF 文件头读取提前结束，请核对文件完整性或重新导出 DXF") from error
        auditor = doc.audit()
    except (ezdxf.DXFError, UnicodeError, EOFError) as error:
        if source_format == "BINARY_DXF":
            raise ValueError("无法读取二进制 DXF，请核对版本或导出 ASCII DXF") from error
        try:
            doc, auditor = recover.readfile(path)
        except (ezdxf.DXFError, UnicodeError, EOFError, StopIteration) as recovery_error:
            raise ValueError("DXF 结构受损，ezdxf 无法恢复图纸") from recovery_error
        issues.append({"code": "DXF_RECOVERED", "message": "原始 DXF 结构异常，已尝试恢复，请核对完整性"})
        doc.saveas(output / "recovered.dxf")
    if source_format == "DWG":
        reader = Path(binary).with_name("dwglayers")
        if not reader.is_file():
            raise ValueError("DWG 转换器缺少配套的 dwglayers，请更新转换器")
        with (output / "libredwg.log").open("ab") as log:
            flags = subprocess.run([str(reader), "-f", str(source)], cwd=output,
                                   stdin=subprocess.DEVNULL, stdout=subprocess.PIPE, stderr=log,
                                   pass_fds=(int(lease),) if lease is not None else ())
        if flags.returncode or not flags.stdout:
            raise ValueError("无法读取 DWG 原始图层状态，请检查图纸或导出 DXF")
        restore_dwg_layers(doc, flags.stdout, issues)
    audit_entries = itertools.islice(itertools.chain(auditor.errors, auditor.fixes), 50)
    for entry in audit_entries:
        issues.append({"code": "DXF_AUDIT", "message": str(entry.message)[:400]})
    for block in doc.blocks:
        record = block.block
        if record and (record.is_xref or record.is_xref_overlay):
            issues.append({"code": "XREF_NOT_LOADED", "message": f"未加载外部参照 {block.name}",
                           "reference": str(record.dxf.get("xref_path", ""))[:255]})
    for style in doc.styles:
        font = style.dxf.get("font", "")
        if font.lower().endswith(".shx"):
            issues.append({"code": "SHX_FONT", "message": f"专用字体 {Path(font).name} 可能使用替代字形"})
    return doc, source_format, checksum, issues
