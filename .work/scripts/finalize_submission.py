"""Update the reviewed Word draft for the actual one-person submission.

This edits the existing DOCX so later manual changes to that file are preserved.
Run with the bundled Codex Python runtime.
"""

from pathlib import Path
import re

from docx import Document
from docx.enum.text import WD_ALIGN_PARAGRAPH
from docx.oxml.ns import qn
from docx.shared import Pt, RGBColor


BASE = Path(__file__).resolve().parent
DOCUMENT = BASE / "rail-ticket-idea-en.docx"


def find_paragraph(doc, opening):
    matches = [p for p in doc.paragraphs if p.text.startswith(opening)]
    if len(matches) != 1:
        raise ValueError(f"Expected one paragraph beginning {opening!r}; found {len(matches)}")
    return matches[0]


def set_font(run, size=None, bold=None, code=False):
    family = "Consolas" if code else "Times New Roman"
    run.font.name = family
    run._element.get_or_add_rPr().get_or_add_rFonts().set(qn("w:eastAsia"), family)
    run.font.color.rgb = RGBColor(0, 0, 0)
    if size is not None:
        run.font.size = Pt(size)
    if bold is not None:
        run.bold = bold
    return run


def replace_text(paragraph, text):
    paragraph.clear()
    set_font(paragraph.add_run(text))
    return paragraph


def replace_parts(paragraph, parts):
    paragraph.clear()
    for text, bold in parts:
        set_font(paragraph.add_run(text), bold=bold)
    return paragraph


def change_cell(cell, text, bold=None):
    paragraph = cell.paragraphs[0]
    paragraph.clear()
    set_font(paragraph.add_run(text), bold=bold)
    paragraph.paragraph_format.space_after = Pt(0)
    paragraph.paragraph_format.line_spacing = 1.5


def add_body(doc, text):
    paragraph = doc.add_paragraph(style="Normal")
    set_font(paragraph.add_run(text), size=12)
    paragraph.paragraph_format.line_spacing = 1.5
    return paragraph


def add_heading(doc, text, level):
    paragraph = doc.add_paragraph(style=f"Heading {level}")
    set_font(paragraph.add_run(text))
    return paragraph


def main():
    doc = Document(DOCUMENT)
    doc.core_properties.author = "李司翰"

    # Enforce the requested typography at the style level.
    style_specs = {
        "Title": (22, True),
        "Subtitle": (12, False),
        "Heading 1": (16, True),
        "Heading 2": (14, True),
        "Heading 3": (12, True),
        "Normal": (12, False),
    }
    for style_name, (size, bold) in style_specs.items():
        style = doc.styles[style_name]
        style.font.name = "Times New Roman"
        fonts = style.element.get_or_add_rPr().get_or_add_rFonts()
        for face in ("ascii", "hAnsi", "eastAsia"):
            fonts.set(qn(f"w:{face}"), "Times New Roman")
        style.font.size = Pt(size)
        style.font.bold = bold
        style.font.color.rgb = RGBColor(0, 0, 0)
        style.paragraph_format.line_spacing = 1.5
    doc.styles["Title"].paragraph_format.alignment = WD_ALIGN_PARAGRAPH.CENTER

    # The student's name is used as the team label, with the actual team size explicit.
    team = find_paragraph(doc, "Member: ").insert_paragraph_before(style="Normal")
    replace_parts(team, [("Team name: ", True), ("李司翰 (single-member team)", False)])
    team.paragraph_format.space_after = Pt(0)
    team.paragraph_format.line_spacing = 1.5

    # Keep the first-person voice consistent with the actual one-person team.
    for paragraph in doc.paragraphs:
        if paragraph.text == "AI tools reflection":
            break
        for run in paragraph.runs:
            value = run.text
            value = re.sub(r"\bWe\b", "I", value)
            value = re.sub(r"\bwe\b", "I", value)
            value = re.sub(r"\bOur\b", "My", value)
            value = re.sub(r"\bour\b", "my", value)
            run.text = value

    replace_text(
        find_paragraph(doc, "This is a design direction"),
        "This is a design direction to evaluate, not a claim of a globally new ticketing feature. "
        "Interviews and task testing will determine whether the proposed presentation improves understanding. "
        "The system also provides repeatable administrator scenarios for the last available seat, "
        "payment failure, expiry and refund, allowing me to demonstrate the business rules reliably.",
    )

    market = doc.tables[1]
    change_cell(market.cell(0, 2), "Boundary relevant to the project", bold=True)
    change_cell(
        market.cell(1, 2),
        "Its full public rule set is broader than the first release. Public pages describe behaviour "
        "but do not reveal the complete internal inventory or transaction design.",
    )
    change_cell(
        market.cell(2, 2),
        "Its travel-platform scope is broader than the focused order-management application. "
        "Seat preference is described as a request, rather than a guaranteed allocation.",
    )
    replace_text(
        find_paragraph(doc, "The user-facing system will not require"),
        "The user-facing system will not require an LLM to allocate seats or move money. "
        "I will use AI assistance for requirements drafting, later agentic development, code review "
        "and test design, while reviewing accepted changes myself. Technology choices remain subject "
        "to my technical familiarity and instructor feedback.",
    )

    replace_text(
        find_paragraph(doc, "Team organisation and delivery plan"),
        "Individual organisation and delivery plan",
    )
    replace_text(
        find_paragraph(doc, "The following allocation is proposed"),
        "This is a single-member project. I will cover domain research, user interviews, requirements, "
        "data and process modelling, interface sketches, verification and integration. I will review "
        "instructor feedback and check each deliverable against the course brief.",
    )
    members = doc.tables[3]
    change_cell(members.cell(1, 0), "李司翰 (2453202)")
    change_cell(
        members.cell(1, 1),
        "Domain research, interviews, requirements, data and process models, interface design and verification.",
    )
    change_cell(
        members.cell(1, 2),
        "Translate public railway rules into testable requirements; improve transaction modelling and usability evaluation.",
    )
    while len(members.rows) > 2:
        members._tbl.remove(members.rows[-1]._tr)
    replace_text(
        find_paragraph(doc, "I will use a lightweight agile process"),
        "I will use a small personal backlog and short weekly planning and review checkpoints. "
        "Git and GitHub will record changes; diagrams.net will hold process and use-case models. "
        "Research findings and instructor feedback will update the backlog, and feature additions "
        "will require an explicit scope decision. Later implementation will use agentic development "
        "as required by the course, with reviewed changes and recorded validation.",
    )

    schedule = doc.tables[4]
    change_cell(schedule.cell(0, 0), "Period or milestone", bold=True)
    change_cell(schedule.cell(0, 1), "Work and output", bold=True)
    change_cell(schedule.cell(1, 0), "By 11 October 2026")
    change_cell(
        schedule.cell(1, 1),
        "Reviewed the course brief and public product documentation; selected the system and scope; "
        "drafted and revised the idea proposal and AI-use record.",
    )
    schedule._tbl.remove(schedule.rows[2]._tr)
    change_cell(schedule.cell(3, 0), "13 to 22 October 2026")
    change_cell(
        schedule.cell(3, 1),
        "Conduct five short user interviews; incorporate instructor feedback; prepare the SRS, "
        "use cases, process models, non-functional requirements and UI mockups.",
    )
    risk = doc.tables[5]
    change_cell(risk.cell(5, 0), "Solo workload or late integration")
    change_cell(
        risk.cell(5, 1),
        "Prioritise the backlog, schedule review checkpoints, agree data definitions early and integrate continuously.",
    )

    replace_text(
        find_paragraph(doc, "This preparation used Codex"),
        "The only AI assistant I used was this Codex conversation. It supported interpretation of "
        "the assignment, selection of the 12306-inspired topic, comparison of public sources, "
        "drafting and translation, Word formatting and final review. Within the conversation, "
        "Codex used web lookup and local PDF/Word tools. Python with pypdf and python-docx processed "
        "the files; Microsoft Word and Poppler supported layout checking. These were tools used "
        "through the conversation, not separate AI assistants used by me.",
    )
    replace_parts(
        find_paragraph(doc, "Actual subscription or API cost:"),
        [
            ("AI access and cost: ", True),
            ("I used one complete five-hour ChatGPT Plus usage window for this conversation. "
             "No task-specific subscription charge can be calculated from the information available; "
             "I did not use a separate API. ", False),
            ("Token usage: ", True),
            ("A reliable conversation-level token total was not available, so no number is claimed. ", False),
            ("Human working time: ", True),
            ("2.5 hours.", False),
        ],
    )
    replace_text(
        find_paragraph(doc, "The proposal was checked against"),
        "I checked the proposal against the supplied assignment's idea-submission topics. Product "
        "functions were cross-checked with public 12306, Trip.com and Trainline pages. I narrowed "
        "the first release to direct journeys and simulated transactions, made waitlisting conditional "
        "on core correctness, and treated user confusion as a hypothesis rather than a finding. "
        "Interviews and prototype tests remain planned for the requirements phase; no completed user "
        "research or implemented booking system is claimed here.",
    )
    replace_text(
        find_paragraph(doc, "Supporting files are"),
        "Appendix A records selected exact prompts from this conversation and the tools, skills and "
        "scripts used. A separate ai-artifacts.md file provides the same trace for submission. "
        "The current Codex conversation was my only AI assistance.",
    )
    replace_text(
        find_paragraph(doc, "Public sources were checked on"),
        "Public sources were checked on 11 October 2026. Each product statement is cited in the "
        "relevant section; proposed behaviour and targets belong to this project.",
    )

    add_heading(doc, "Appendix A AI use and artifacts", 1)
    add_body(
        doc,
        "This appendix documents the Codex conversation used to prepare this idea submission. "
        "The quoted Chinese text below is selected from my actual prompts; no other AI assistant was used.",
    )
    add_heading(doc, "Selected user prompts", 2)
    prompts = [
        "现实存在的系统，我需要，而不是这些没有依据的系统",
        "12306是否可行，难度评估",
        "可以，就按照你的思路处理这个：参考 12306 的铁路车票预订与订单管理系统  ，给出对应的思路，完成阶段1，项目创意提交",
        "可以给出，最终交付文档的中文版吗",
        "你现在在英文版的word的文档加入我的名字，李司翰 学号2453202，完成时间去除，字体采用Times New Roman",
        "请你最终再审查一遍：当前/D:/test/SAD-assignment1/output/idea-submission/rail-ticket-idea-en.docx是否可以作为最终版本进行提交",
        "按照真实的进行，其中团队成员只有一名 就是“李司翰”和学号“2453202，我只使用了当前对话作为AI辅助，你可以将ai使用材料进行提交",
    ]
    for number, prompt in enumerate(prompts, 1):
        add_body(doc, f"{number}. {prompt}")
    add_heading(doc, "Tools, skills and scripts", 2)
    add_body(
        doc,
        "AI assistant: Codex in this conversation. Supporting tools operated through Codex: web lookup "
        "for public product pages, pypdf for the course PDF, python-docx for the Word report, "
        "and Microsoft Word plus Poppler for layout previews.",
    )
    add_body(
        doc,
        "Skills followed: the local PDF skill for reading the assignment and the Documents skill "
        "for editing and visually reviewing the Word file.",
    )
    add_body(
        doc,
        "Scripts and records: build_idea_document.py generated the initial editable Word draft; "
        "finalize_submission.py made the one-person factual corrections; export_preview.ps1 "
        "generated read-only Word layout previews; ai-artifacts.md preserves the AI-use record. "
        "These files accompany the report in the submission package.",
    )
    add_body(
        doc,
        "Verification boundary: the course brief and linked public product information were reviewed. "
        "User interviews, prototype testing and an implemented booking system have not yet occurred.",
    )

    doc.save(DOCUMENT)
    print(f"Updated {DOCUMENT}")


if __name__ == "__main__":
    main()
