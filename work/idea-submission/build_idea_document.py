"""Build the editable English idea submission from its Markdown source.

Run with the bundled Codex Python runtime. Layout QA is a separate step.
"""
from pathlib import Path
import re

from docx import Document
from docx.shared import Inches, Pt, RGBColor
from docx.enum.table import WD_TABLE_ALIGNMENT, WD_CELL_VERTICAL_ALIGNMENT
from docx.enum.text import WD_ALIGN_PARAGRAPH
from docx.oxml import OxmlElement
from docx.oxml.ns import qn
from docx.opc.constants import RELATIONSHIP_TYPE as RT

BASE = Path(__file__).resolve().parent
SOURCE = BASE / "rail-ticket-idea-en.md"
OUTPUT = BASE / "rail-ticket-idea-en.docx"


def font(run, size=None, bold=None, language="en"):
    family = "Times New Roman" if language == "en" else "Calibri"
    run.font.name = family
    run._element.get_or_add_rPr().get_or_add_rFonts().set(
        qn("w:eastAsia"), family if language == "en" else "Microsoft YaHei"
    )
    run.font.color.rgb = RGBColor(0, 0, 0)
    if size is not None:
        run.font.size = Pt(size)
    if bold is not None:
        run.bold = bold


def hyperlink(paragraph, label, url, language="en"):
    rel = paragraph.part.relate_to(url, RT.HYPERLINK, is_external=True)
    link = OxmlElement("w:hyperlink")
    link.set(qn("r:id"), rel)
    run = OxmlElement("w:r")
    props = OxmlElement("w:rPr")
    color = OxmlElement("w:color")
    color.set(qn("w:val"), "000000" if language == "en" else "245277")
    props.append(color)
    if language == "en":
        fonts = OxmlElement("w:rFonts")
        for face in ("ascii", "hAnsi", "eastAsia"):
            fonts.set(qn(f"w:{face}"), "Times New Roman")
        props.append(fonts)
        underline = OxmlElement("w:u")
        underline.set(qn("w:val"), "single")
        props.append(underline)
    run.append(props)
    text = OxmlElement("w:t")
    text.text = label
    run.append(text)
    link.append(run)
    paragraph._p.append(link)


def inline(paragraph, value, language="en"):
    pattern = re.compile(r"(\[([^\]]+)\]\((https?://[^)]+)\)|\*\*([^*]+)\*\*|`([^`]+)`|\*([^*]+)\*)")
    cursor = 0
    for match in pattern.finditer(value):
        if match.start() > cursor:
            font(paragraph.add_run(value[cursor:match.start()]), language=language)
        if match.group(2):
            hyperlink(paragraph, match.group(2), match.group(3), language)
        else:
            run = paragraph.add_run(match.group(4) or match.group(5) or match.group(6))
            font(run, bold=bool(match.group(4)), language=language)
            if match.group(6):
                run.italic = True
            if match.group(5):
                run.font.name = "Consolas" if language == "en" else "Calibri"
                run.font.size = Pt(10.5 if language == "en" else 9)
        cursor = match.end()
    if cursor < len(value):
        font(paragraph.add_run(value[cursor:]), language=language)


def table(doc, lines, language="en"):
    values = [[cell.strip() for cell in line.strip().strip("|").split("|")] for line in lines]
    values.pop(1)
    tbl = doc.add_table(rows=0, cols=len(values[0]))
    tbl.alignment = WD_TABLE_ALIGNMENT.CENTER
    tbl.autofit = False
    heading = values[0][0]
    widths = {
        "Capability": [1.50, 5.32],
        "Product": [1.30, 2.78, 2.74],
        "Layer": [1.55, 5.27],
        "Member": [1.05, 3.13, 2.64],
        "Period or milestone": [2.08, 4.74],
        "Risk": [2.15, 4.67],
        "功能": [1.50, 5.32],
        "产品": [1.30, 2.78, 2.74],
        "层次": [1.55, 5.27],
        "成员": [1.05, 3.13, 2.64],
        "时间或里程碑": [2.08, 4.74],
        "风险": [2.15, 4.67],
    }.get(heading, [6.82 / len(values[0])] * len(values[0]))
    for col, width in zip(tbl.columns, widths):
        col.width = Inches(width)
    for row_idx, row_values in enumerate(values):
        row = tbl.add_row()
        row_pr = row._tr.get_or_add_trPr()
        no_split = OxmlElement("w:cantSplit")
        row_pr.append(no_split)
        if row_idx == 0:
            repeat = OxmlElement("w:tblHeader")
            row_pr.append(repeat)
        for col_idx, value in enumerate(row_values):
            cell = row.cells[col_idx]
            cell.width = Inches(widths[col_idx])
            cell.vertical_alignment = WD_CELL_VERTICAL_ALIGNMENT.CENTER
            props = cell._tc.get_or_add_tcPr()
            margins = OxmlElement("w:tcMar")
            for edge, size in (("top", 75), ("bottom", 75), ("left", 95), ("right", 95)):
                node = OxmlElement(f"w:{edge}")
                node.set(qn("w:w"), str(size))
                node.set(qn("w:type"), "dxa")
                margins.append(node)
            props.append(margins)
            if row_idx == 0 or row_idx % 2 == 0:
                shade = OxmlElement("w:shd")
                shade.set(qn("w:fill"), "E8EEF3" if row_idx == 0 else "F6F8FA")
                props.append(shade)
            paragraph = cell.paragraphs[0]
            paragraph.paragraph_format.space_after = Pt(0)
            paragraph.paragraph_format.line_spacing = Pt(15.5) if language == "zh" else 1.5
            if language == "zh":
                snap = OxmlElement("w:snapToGrid")
                snap.set(qn("w:val"), "0")
                paragraph._p.get_or_add_pPr().append(snap)
            inline(paragraph, value, language)
            for run in paragraph.runs:
                font(run, size=10.5 if language == "zh" else 12, bold=(row_idx == 0), language=language)
                run.font.color.rgb = RGBColor(0, 0, 0)
    props = tbl._tbl.tblPr
    borders = OxmlElement("w:tblBorders")
    for edge in ("top", "left", "bottom", "right", "insideH", "insideV"):
        node = OxmlElement(f"w:{edge}")
        for attr, value in (("val", "single"), ("sz", "4"), ("color", "D9D9D9")):
            node.set(qn(f"w:{attr}"), value)
        borders.append(node)
    props.append(borders)
    after = doc.add_paragraph()
    after.paragraph_format.space_after = Pt(1)
    after.paragraph_format.space_before = Pt(0)
    after.paragraph_format.line_spacing = 0.5
    after.add_run().font.size = Pt(3)


def build(source=SOURCE, output=OUTPUT, language="en"):
    doc = Document()
    section = doc.sections[0]
    section.page_width = Inches(8.27)
    section.page_height = Inches(11.69)
    section.top_margin = Inches(0.62 if language == "zh" else 0.5)
    section.bottom_margin = Inches(0.62 if language == "zh" else 0.5)
    section.left_margin = Inches(0.72)
    section.right_margin = Inches(0.73)
    section.footer_distance = Inches(0.28)
    normal = doc.styles["Normal"]
    normal.font.name = "Calibri" if language == "zh" else "Times New Roman"
    normal.font.size = Pt(11 if language == "zh" else 12)
    normal.element.get_or_add_rPr().get_or_add_rFonts().set(qn("w:eastAsia"), "Microsoft YaHei" if language == "zh" else "Times New Roman")
    normal.font.color.rgb = RGBColor(0, 0, 0)
    normal.paragraph_format.space_after = Pt(5 if language == "zh" else 0)
    normal.paragraph_format.line_spacing = Pt(17) if language == "zh" else 1.5
    if language == "zh":
        snap = OxmlElement("w:snapToGrid")
        snap.set(qn("w:val"), "0")
        normal.element.get_or_add_pPr().append(snap)
    style_sizes = (("Title", 22, 0, 8), ("Subtitle", 11, 0, 8), ("Heading 1", 14, 10, 5), ("Heading 2", 11.5, 7, 4)) if language == "zh" else (("Title", 22, 0, 10), ("Subtitle", 12, 0, 10), ("Heading 1", 16, 12, 6), ("Heading 2", 14, 9, 5), ("Heading 3", 12, 7, 4))
    for name, size, before, after in style_sizes:
        style = doc.styles[name]
        style.font.name = "Calibri" if language == "zh" else "Times New Roman"
        style.element.get_or_add_rPr().get_or_add_rFonts().set(qn("w:eastAsia"), "Microsoft YaHei" if language == "zh" else "Times New Roman")
        style.font.size = Pt(size)
        style.font.color.rgb = RGBColor(0, 0, 0)
        style.font.bold = name.startswith("Heading") or (language == "en" and name == "Title")
        style.paragraph_format.space_before = Pt(before)
        style.paragraph_format.space_after = Pt(after)
        style.paragraph_format.keep_with_next = True
        if language == "en":
            style.paragraph_format.line_spacing = 1.5
            if name in ("Title", "Subtitle"):
                style.paragraph_format.alignment = WD_ALIGN_PARAGRAPH.CENTER
        if language == "zh":
            style.paragraph_format.line_spacing = Pt(size + 6)
            snap = OxmlElement("w:snapToGrid")
            snap.set(qn("w:val"), "0")
            style.element.get_or_add_pPr().append(snap)
        borders = style.element.find(".//" + qn("w:pBdr"))
        if borders is not None:
            borders.getparent().remove(borders)
    footer = section.footer.paragraphs[0]
    footer.alignment = WD_ALIGN_PARAGRAPH.RIGHT
    font(footer.add_run("铁路票务项目创意  |  " if language == "zh" else "Railway ticket project idea  |  "), size=8, language=language)
    field = OxmlElement("w:fldSimple")
    field.set(qn("w:instr"), "PAGE")
    footer._p.append(field)
    doc.core_properties.title = "铁路车票预订与订单管理系统" if language == "zh" else "Railway Ticket Booking and Order Management"
    doc.core_properties.subject = "系统分析与设计课程作业一项目创意提交稿" if language == "zh" else "System Analysis and Design Assignment 1 Project Idea Submission"
    doc.core_properties.author = ""
    doc.core_properties.keywords = "12306, railway ticket booking, order management, idea submission"

    lines = source.read_text(encoding="utf-8").splitlines()
    idx = 0
    first_body = True
    while idx < len(lines):
        line = lines[idx].strip()
        if not line:
            idx += 1
            continue
        if line == "<!-- pagebreak -->":
            if language == "zh":
                doc.add_page_break()
        elif line.startswith("|"):
            group = []
            while idx < len(lines) and lines[idx].strip().startswith("|"):
                group.append(lines[idx])
                idx += 1
            table(doc, group, language)
            continue
        elif line.startswith("# "):
            paragraph = doc.add_paragraph(style="Title")
            inline(paragraph, line[2:], language)
        elif line.startswith("## "):
            paragraph = doc.add_paragraph(style="Heading 1")
            inline(paragraph, line[3:], language)
        elif line.startswith("### "):
            paragraph = doc.add_paragraph(style="Heading 2")
            inline(paragraph, line[4:], language)
        elif line.startswith("#### "):
            paragraph = doc.add_paragraph(style="Heading 3")
            inline(paragraph, line[5:], language)
        else:
            paragraph = doc.add_paragraph(style="Subtitle" if first_body else "Normal")
            inline(paragraph, line, language)
            first_body = False
            if language == "zh" and (line.startswith("[1]") or re.match(r"\[[2-9]\] ", line)):
                paragraph.paragraph_format.space_after = Pt(3)
                paragraph.paragraph_format.line_spacing = Pt(14) if language == "zh" else 1.0
                for run in paragraph.runs:
                    font(run, size=9.5 if language == "zh" else 9)
        idx += 1
    doc.save(output)
    print(f"Created {output.name}")


if __name__ == "__main__":
    import argparse
    parser = argparse.ArgumentParser()
    parser.add_argument("--language", choices=["en", "zh"], default="en")
    args = parser.parse_args()
    if args.language == "zh":
        build(BASE / "rail-ticket-idea-zh-final.md", BASE / "rail-ticket-idea-zh-final.docx", "zh")
    else:
        build()
