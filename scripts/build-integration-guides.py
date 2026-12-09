#!/usr/bin/env python3
"""从本仓库 Markdown 生成可复现的中英文 Word 接入指南。

需要 Python 3 和 python-docx。运行示例：
    python scripts/build-integration-guides.py
    python scripts/build-integration-guides.py --check

本脚本只生成和校验 Word；发布前仍须用文档渲染工具逐页检查。
"""

from __future__ import annotations

import argparse
from datetime import datetime, timezone
import hashlib
import io
import json
from pathlib import Path
import posixpath
import re
from urllib.parse import urlsplit
import xml.etree.ElementTree as ET
from zipfile import ZIP_DEFLATED, ZipFile, ZipInfo

from docx import Document
from docx.enum.style import WD_STYLE_TYPE
from docx.enum.table import WD_CELL_VERTICAL_ALIGNMENT, WD_TABLE_ALIGNMENT
from docx.enum.text import WD_ALIGN_PARAGRAPH
from docx.oxml import OxmlElement
from docx.oxml.ns import qn
from docx.shared import Inches, Pt, RGBColor


CLIENT_VERSION = "2.0.2"
APP_VERSION = "2.0.0"
VERSION_CODE = 1
REPOSITORY = "https://github.com/huoyan-ai-opensource/huoyan-opensource-sample-android"
LANGUAGES = {"zh-CN": "INTEGRATION_GUIDE.md", "en": "INTEGRATION_GUIDE.en.md"}
FIXED_DATE = datetime(2000, 1, 1, tzinfo=timezone.utc)
FIXED_ZIP_DATE = (2000, 1, 1, 0, 0, 0)
INLINE = re.compile(r"(`[^`]+`|\[[^\]]+\]\([^\)]+\)|\*\*[^*]+\*\*)")


def sha256(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def markdown_bytes(source: Path) -> bytes:
    # Git / Windows 检出的换行不同不代表指南内容变化。
    return source.read_bytes().replace(b"\r\n", b"\n").replace(b"\r", b"\n")


def parse_markdown(text: str) -> list[tuple[str, object]]:
    """只接受指南实际使用的 Markdown 子集，未知结构不静默丢弃。"""
    lines = text.splitlines()
    blocks: list[tuple[str, object]] = []
    index = 0
    while index < len(lines):
        line = lines[index]
        if not line.strip():
            index += 1
            continue
        if line.startswith("```"):
            code: list[str] = []
            index += 1
            while index < len(lines) and not lines[index].startswith("```"):
                code.append(lines[index])
                index += 1
            if index >= len(lines):
                raise ValueError("Markdown 代码块未闭合")
            blocks.append(("code", "\n".join(code)))
            index += 1
            continue
        heading = re.match(r"^(#{1,3})\s+(.+)$", line)
        if heading:
            blocks.append(("heading" + str(len(heading[1])), heading[2]))
            index += 1
            continue
        if line.startswith("|"):
            rows: list[list[str]] = []
            while index < len(lines) and lines[index].startswith("|"):
                cells = [cell.strip() for cell in lines[index].strip().strip("|").split("|")]
                if not all(re.fullmatch(r":?-{3,}:?", cell) for cell in cells):
                    rows.append(cells)
                index += 1
            if len(rows) < 2 or any(len(row) != len(rows[0]) for row in rows):
                raise ValueError("Markdown 表格列数或内容无效")
            blocks.append(("table", rows))
            continue
        if line.startswith("- "):
            blocks.append(("bullet", line[2:]))
            index += 1
            continue
        paragraph = [line]
        index += 1
        while index < len(lines) and lines[index].strip() and not re.match(r"^(?:#{1,3}\s|```|\||- )", lines[index]):
            paragraph.append(lines[index])
            index += 1
        blocks.append(("paragraph", " ".join(paragraph)))
    if not blocks or blocks[0][0] != "heading1":
        raise ValueError("指南必须以标题开头")
    return blocks


def font_format(target, name: str, size: float) -> None:
    target.font.name = name
    target.font.size = Pt(size)
    target.font.color.rgb = RGBColor(0, 0, 0)
    properties = target.element.get_or_add_rPr() if hasattr(target, "element") else target._element.get_or_add_rPr()
    fonts = properties.find(qn("w:rFonts"))
    if fonts is None:
        fonts = OxmlElement("w:rFonts")
        properties.insert(0, fonts)
    for attribute in ("ascii", "hAnsi", "cs"):
        fonts.set(qn("w:" + attribute), name)
    fonts.set(qn("w:eastAsia"), "Microsoft YaHei")
    for attribute in ("asciiTheme", "hAnsiTheme", "eastAsiaTheme", "cstheme"):
        fonts.attrib.pop(qn("w:" + attribute), None)


def link_url(target: str) -> str:
    if urlsplit(target).scheme:
        return target
    path = posixpath.normpath(posixpath.join("huoyanSampleClient", target))
    return REPOSITORY + "/blob/main/" + path


def add_hyperlink(paragraph, label: str, target: str) -> None:
    from docx.opc.constants import RELATIONSHIP_TYPE

    relation = paragraph.part.relate_to(link_url(target), RELATIONSHIP_TYPE.HYPERLINK, is_external=True)
    hyperlink = OxmlElement("w:hyperlink")
    hyperlink.set(qn("r:id"), relation)
    run = OxmlElement("w:r")
    properties = OxmlElement("w:rPr")
    color = OxmlElement("w:color")
    color.set(qn("w:val"), "174D73")
    properties.append(color)
    fonts = OxmlElement("w:rFonts")
    fonts.set(qn("w:ascii"), "Arial")
    fonts.set(qn("w:hAnsi"), "Arial")
    fonts.set(qn("w:eastAsia"), "Microsoft YaHei")
    properties.append(fonts)
    run.append(properties)
    text = OxmlElement("w:t")
    text.text = label
    run.append(text)
    hyperlink.append(run)
    paragraph._p.append(hyperlink)


def add_inline(paragraph, value: str, size: float | None = None) -> None:
    for part in INLINE.split(value):
        if not part:
            continue
        if part.startswith("`") and part.endswith("`"):
            run = paragraph.add_run(part[1:-1])
            font_format(run, "Consolas", size or 10)
        elif part.startswith("["):
            link = re.fullmatch(r"\[([^\]]+)\]\(([^\)]+)\)", part)
            assert link
            add_hyperlink(paragraph, link[1], link[2])
        elif part.startswith("**") and part.endswith("**"):
            run = paragraph.add_run(part[2:-2])
            run.bold = True
            if size is not None:
                run.font.size = Pt(size)
        else:
            run = paragraph.add_run(part)
            if size is not None:
                run.font.size = Pt(size)


def set_cell_margins(cell, twips: int = 95) -> None:
    properties = cell._tc.get_or_add_tcPr()
    margins = OxmlElement("w:tcMar")
    for side in ("top", "left", "bottom", "right"):
        margin = OxmlElement("w:" + side)
        margin.set(qn("w:w"), str(twips))
        margin.set(qn("w:type"), "dxa")
        margins.append(margin)
    properties.append(margins)


def add_table(doc, rows: list[list[str]]) -> None:
    table = doc.add_table(rows=0, cols=len(rows[0]))
    table.autofit = False
    table.alignment = WD_TABLE_ALIGNMENT.CENTER
    # 方法或配置列较长；其余表格把较多空间留给说明。
    first = rows[0][0].lower()
    widths = [2.55, 4.45] if first in ("方法", "method", "配置", "configuration") else [1.65, 5.35]
    if len(widths) != len(rows[0]):
        widths = [7 / len(rows[0])] * len(rows[0])
    for column, width in zip(table.columns, widths):
        column.width = Inches(width)
    borders = OxmlElement("w:tblBorders")
    for side in ("top", "left", "bottom", "right", "insideH", "insideV"):
        border = OxmlElement("w:" + side)
        border.set(qn("w:val"), "single")
        border.set(qn("w:sz"), "4")
        border.set(qn("w:color"), "D9D9D9")
        borders.append(border)
    table._tbl.tblPr.append(borders)
    for row_index, values in enumerate(rows):
        row = table.add_row()
        properties = row._tr.get_or_add_trPr()
        no_split = OxmlElement("w:cantSplit")
        properties.append(no_split)
        if row_index == 0:
            repeated = OxmlElement("w:tblHeader")
            properties.append(repeated)
        for column_index, value in enumerate(values):
            cell = row.cells[column_index]
            cell.width = Inches(widths[column_index])
            cell.vertical_alignment = WD_CELL_VERTICAL_ALIGNMENT.CENTER
            set_cell_margins(cell)
            if row_index == 0:
                shading = OxmlElement("w:shd")
                shading.set(qn("w:fill"), "E8EEF4")
                cell._tc.get_or_add_tcPr().append(shading)
            paragraph = cell.paragraphs[0]
            paragraph.paragraph_format.space_before = Pt(1.5)
            paragraph.paragraph_format.space_after = Pt(1.5)
            paragraph.paragraph_format.line_spacing = Pt(13)
            paragraph.paragraph_format.keep_with_next = row_index == 0
            add_inline(paragraph, value, 9.5)
            for run in paragraph.runs:
                run.bold = row_index == 0
    after = doc.add_paragraph()
    after.paragraph_format.space_before = Pt(0)
    after.paragraph_format.space_after = Pt(0)
    after.paragraph_format.line_spacing = Pt(4)
    after.add_run().font.size = Pt(4)


def heading_text(value: str) -> str:
    # 不改变章节含义，移除标题中的装饰标点及编号小数点。
    value = re.sub(r"^(\d+)\.\s*", r"\1  ", value)
    return re.sub(r"[，、,：:；;\/|·]", " ", value)


def create_document(blocks, language: str):
    doc = Document()
    section = doc.sections[0]
    section.page_width = Inches(8.5)
    section.page_height = Inches(11)
    section.left_margin = section.right_margin = Inches(.75)
    section.top_margin = Inches(.66)
    section.bottom_margin = Inches(.62)
    section.footer_distance = Inches(.26)
    styles = doc.styles
    for name, size in (("Normal", 11), ("Title", 23), ("Subtitle", 10.5), ("Heading 1", 16), ("Heading 2", 12)):
        font_format(styles[name], "Arial", size)
        paragraph = styles[name].paragraph_format
        paragraph.space_after = Pt(7)
        paragraph.line_spacing = Pt(15.5) if name == "Normal" else 1.13
        paragraph.widow_control = True
        paragraph.keep_together = True
        if name != "Normal":
            paragraph.keep_with_next = True
    styles["Subtitle"].font.italic = False
    styles["Heading 1"].paragraph_format.space_before = Pt(12)
    styles["Heading 2"].paragraph_format.space_before = Pt(8)
    code = styles.add_style("Guide Code", WD_STYLE_TYPE.PARAGRAPH)
    font_format(code, "Consolas", 9)
    code.paragraph_format.space_before = Pt(4)
    code.paragraph_format.space_after = Pt(9)
    code.paragraph_format.line_spacing = 1.05
    code.paragraph_format.left_indent = Inches(.10)
    code.paragraph_format.keep_together = True
    bullet = styles["List Bullet"]
    font_format(bullet, "Arial", 11)
    bullet.paragraph_format.space_after = Pt(4)
    bullet.paragraph_format.line_spacing = Pt(15.5)
    bullet.paragraph_format.keep_together = True
    # 避免默认 Word 标题边框或主题色改变正式技术文档的标题。
    for border in styles.element.xpath(".//w:pBdr"):
        border.getparent().remove(border)
    footer = section.footer.paragraphs[0]
    footer.alignment = WD_ALIGN_PARAGRAPH.RIGHT
    run = footer.add_run(f"Client JAR {CLIENT_VERSION}   App {APP_VERSION}   |   ")
    font_format(run, "Arial", 8)
    page_number = OxmlElement("w:fldSimple")
    page_number.set(qn("w:instr"), "PAGE")
    footer._p.append(page_number)
    for index, (kind, content) in enumerate(blocks):
        if kind == "heading1":
            doc.add_paragraph(heading_text(str(content)), "Title")
        elif kind.startswith("heading"):
            paragraph = doc.add_paragraph(heading_text(str(content)), "Heading 1" if kind == "heading2" else "Heading 2")
            # 第一章紧接标题，其余章节自然流动，避免短章节独占整页。
            paragraph.paragraph_format.keep_with_next = True
        elif kind == "table":
            if doc.paragraphs:
                doc.paragraphs[-1].paragraph_format.keep_with_next = True
            add_table(doc, content)
        elif kind == "code":
            doc.add_paragraph(str(content), "Guide Code")
        elif kind == "bullet":
            paragraph = doc.add_paragraph(style="List Bullet")
            if index > 0 and blocks[index - 1][0] != "bullet" and len(doc.paragraphs) > 1:
                doc.paragraphs[-2].paragraph_format.keep_with_next = True
            paragraph.paragraph_format.keep_with_next = index + 1 < len(blocks) and blocks[index + 1][0] == "bullet"
            add_inline(paragraph, str(content))
        else:
            paragraph = doc.add_paragraph(style="Subtitle" if index == 1 else "Normal")
            add_inline(paragraph, str(content))
    properties = doc.core_properties
    properties.title = str(blocks[0][1])
    properties.subject = f"Client JAR {CLIENT_VERSION} integration for HuoYan Food Sampling Client {APP_VERSION}"
    properties.author = "HuoYan"
    properties.last_modified_by = "HuoYan"
    properties.keywords = f"HuoYan Android sampling client AIDL WebSocket {CLIENT_VERSION}"
    properties.comments = ""
    properties.created = FIXED_DATE
    properties.modified = FIXED_DATE
    properties.revision = 1
    return doc


def write_reproducible(doc, path: Path, source: Path, source_path: str, language: str) -> dict:
    payload = markdown_bytes(source)
    provenance = {
        "schema": 1,
        "sourcePath": source_path,
        "sourceSha256": sha256(payload),
        "sourceNormalization": "LF",
        "clientVersion": CLIENT_VERSION,
        "appVersion": APP_VERSION,
        "versionCode": VERSION_CODE,
        "language": language,
    }
    output = io.BytesIO()
    doc.save(output)
    output.seek(0)
    with ZipFile(output) as original:
        members = {member: original.read(member) for member in original.namelist()}
    # 每个额外 OPC part 均声明内容类型，Word 不应通过修复打开本文件。
    content_types_namespace = "http://schemas.openxmlformats.org/package/2006/content-types"
    ET.register_namespace("", content_types_namespace)
    content_types = ET.fromstring(members["[Content_Types].xml"])
    for name, mime in (("/META-INF/source.json", "application/json"), ("/META-INF/source.md", "text/markdown")):
        ET.SubElement(content_types, "{" + content_types_namespace + "}Override", {"PartName": name, "ContentType": mime})
    members["[Content_Types].xml"] = ET.tostring(content_types, encoding="UTF-8", xml_declaration=True)
    members["META-INF/source.json"] = (json.dumps(provenance, ensure_ascii=False, sort_keys=True, indent=2) + "\n").encode("utf-8")
    members["META-INF/source.md"] = payload
    path.parent.mkdir(parents=True, exist_ok=True)
    with ZipFile(path, "w", compression=ZIP_DEFLATED, compresslevel=9) as archive:
        for name in sorted(members):
            entry = ZipInfo(name, FIXED_ZIP_DATE)
            entry.compress_type = ZIP_DEFLATED
            entry.create_system = 0
            entry.external_attr = 0
            archive.writestr(entry, members[name])
    return {"file": str(path), "sha256": sha256(path.read_bytes()), "bytes": path.stat().st_size, **provenance}


def verify(path: Path, source: Path, source_path: str, language: str) -> dict:
    with ZipFile(path) as archive:
        provenance = json.loads(archive.read("META-INF/source.json"))
        assert provenance["sourcePath"] == source_path, "Word 源路径不一致"
        assert provenance["sourceNormalization"] == "LF"
        assert provenance["sourceSha256"] == sha256(markdown_bytes(source)), "Markdown 已更新，请重新生成 Word"
        assert provenance["clientVersion"] == CLIENT_VERSION and provenance["appVersion"] == APP_VERSION
        assert provenance["versionCode"] == VERSION_CODE and provenance["language"] == language
        assert archive.read("META-INF/source.md") == markdown_bytes(source), "内嵌 Markdown 与源文件不一致"
        types = ET.fromstring(archive.read("[Content_Types].xml"))
        registered = {entry.get("PartName"): entry.get("ContentType") for entry in types if entry.tag.endswith("Override")}
        assert registered.get("/META-INF/source.json") == "application/json"
        assert registered.get("/META-INF/source.md") == "text/markdown"
        document_xml = archive.read("word/document.xml").decode("utf-8")
        blocks = parse_markdown(source.read_text(encoding="utf-8-sig"))
        expected_text: list[str] = []
        for kind, content in blocks:
            if kind == "code":
                from xml.sax.saxutils import escape
                for line in str(content).splitlines():
                    assert not line or escape(line) in document_xml, "Word 代码行缺失：" + line
                expected_text.append(str(content))
            elif kind == "table":
                for row in content:
                    expected_text.extend(plain_inline(cell) for cell in row)
            elif kind.startswith("heading"):
                expected_text.append(heading_text(str(content)))
            else:
                expected_text.append(plain_inline(str(content)))
        xml = ET.fromstring(document_xml)
        actual_text = "".join(node.text or "" for node in xml.iter(qn("w:t")))
        normalize = lambda text: re.sub(r"\s+", "", text)
        assert normalize(actual_text) == normalize("".join(expected_text)), "Word 正文与完整 Markdown 内容不一致"
        assert "<w:pBdr" not in document_xml, "正文不应残留装饰边框"
    return {"file": str(path), "sha256": sha256(path.read_bytes()), "bytes": path.stat().st_size, **provenance}


def plain_inline(text: str) -> str:
    text = re.sub(r"\[([^\]]+)\]\([^\)]+\)", r"\1", text)
    return text.replace("`", "").replace("**", "")


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--root", type=Path, default=Path(__file__).resolve().parents[1])
    parser.add_argument("--output-dir", type=Path)
    parser.add_argument("--language", choices=list(LANGUAGES))
    parser.add_argument("--check", action="store_true", help="只校验 Word 来源和代码完整性，不修改文件")
    options = parser.parse_args()
    root = options.root.resolve()
    directory = options.output_dir or root / "app/src/main/libs"
    result = []
    for language, name in LANGUAGES.items():
        if options.language and language != options.language:
            continue
        source_path = "huoyanSampleClient/" + name
        source = root / source_path
        path = directory / f"huoyan-sample-client-{CLIENT_VERSION}-integration-guide.{language}.docx"
        if not options.check:
            blocks = parse_markdown(source.read_text(encoding="utf-8-sig"))
            write_reproducible(create_document(blocks, language), path, source, source_path, language)
        result.append(verify(path, source, source_path, language))
    print(json.dumps(result, ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
