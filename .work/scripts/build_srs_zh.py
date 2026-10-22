"""Build a Chinese companion SRS without changing the English deliverables."""
from pathlib import Path
import importlib.util
import re

from docx import Document
from docx.shared import Inches, Pt, RGBColor
from docx.enum.table import WD_CELL_VERTICAL_ALIGNMENT
from docx.enum.text import WD_ALIGN_PARAGRAPH
from docx.oxml import OxmlElement
from docx.oxml.ns import qn

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
spec = importlib.util.spec_from_file_location('idea_inline', HERE.parent / 'idea-submission/build_idea_document.py')
inline_module = importlib.util.module_from_spec(spec)
spec.loader.exec_module(inline_module)
def fonts(run, size=None):
    run.font.name = 'Times New Roman'
    run.font.color.rgb = RGBColor(0, 0, 0)
    run._element.get_or_add_rPr().get_or_add_rFonts().set(qn('w:eastAsia'), 'SimSun')
    if size: run.font.size = Pt(size)


def inline(p, text):
    inline_module.inline(p, text)
    for run in p.runs: fonts(run)
    for rf in p._p.xpath('.//w:rFonts'): rf.set(qn('w:eastAsia'), 'SimSun')


def table(doc, lines):
    rows = [[v.strip() for v in line.strip('|').split('|')] for line in lines]
    rows.pop(1)
    widths = [1.5, 5.0] if len(rows[0])==2 else [1.3, 2.6, 2.6]
    if rows[0][0]=='里程碑': widths=[1.7,.7,4.1]
    if rows[0][0]=='成员': widths=[1.1,2.6,2.8]
    if rows[0][0]=='时间 亚洲上海时区': widths=[1.8,4.7]
    t = doc.add_table(rows=0, cols=len(widths))
    t.autofit = False
    for col, width in zip(t.columns, widths): col.width = Inches(width)
    for i, values in enumerate(rows):
        row = t.add_row()
        row._tr.get_or_add_trPr().append(OxmlElement('w:cantSplit'))
        if i==0: row._tr.get_or_add_trPr().append(OxmlElement('w:tblHeader'))
        for j, value in enumerate(values):
            cell = row.cells[j]
            cell.width = Inches(widths[j])
            cell.vertical_alignment = WD_CELL_VERTICAL_ALIGNMENT.CENTER
            props = cell._tc.get_or_add_tcPr()
            margins = OxmlElement('w:tcMar')
            for edge, value_sz in [('top',65),('bottom',65),('left',95),('right',95)]:
                el=OxmlElement('w:'+edge); el.set(qn('w:w'),str(value_sz)); el.set(qn('w:type'),'dxa'); margins.append(el)
            props.append(margins)
            if i==0:
                shade=OxmlElement('w:shd'); shade.set(qn('w:fill'),'EAEAEA'); props.append(shade)
            p=cell.paragraphs[0]
            p.paragraph_format.space_after=Pt(0)
            p.paragraph_format.line_spacing=Pt(15)
            inline(p,value)
            for run in p.runs: fonts(run,10.5); run.bold=(i==0)
    borders=OxmlElement('w:tblBorders')
    for edge in ['top','bottom','left','right','insideH','insideV']:
        el=OxmlElement('w:'+edge); el.set(qn('w:val'),'single'); el.set(qn('w:sz'),'4'); el.set(qn('w:color'),'D9D9D9'); borders.append(el)
    t._tbl.tblPr.append(borders)


def document():
    doc=Document()
    section=doc.sections[0]
    section.page_width=Inches(8.5); section.page_height=Inches(11)
    section.top_margin=section.bottom_margin=Inches(.7)
    section.left_margin=section.right_margin=Inches(1)
    for name,size in [('Normal',11),('Title',22),('Heading 1',16),('Heading 2',13),('Heading 3',12),('TOC Heading',16)]:
        style=doc.styles[name]
        style.font.name='Times New Roman'; style.font.size=Pt(size); style.font.color.rgb=RGBColor(0,0,0)
        rf=style.element.get_or_add_rPr().get_or_add_rFonts()
        for attr in ('asciiTheme','hAnsiTheme','eastAsiaTheme','cstheme'): rf.attrib.pop(qn('w:'+attr),None)
        rf.set(qn('w:ascii'),'Times New Roman'); rf.set(qn('w:hAnsi'),'Times New Roman'); rf.set(qn('w:eastAsia'),'SimSun')
        style.paragraph_format.line_spacing=Pt(17 if name=='Normal' else size*1.5)
        style.paragraph_format.space_after=Pt(5)
        if name.startswith('Heading'):
            style.font.bold=True; style.paragraph_format.space_before=Pt(8); style.paragraph_format.keep_with_next=True
    for style in doc.styles:
        for border in style.element.xpath('.//w:pBdr'): border.getparent().remove(border)
    footer=section.footer.paragraphs[0]; footer.alignment=WD_ALIGN_PARAGRAPH.CENTER
    field=OxmlElement('w:fldSimple'); field.set(qn('w:instr'),'PAGE'); footer._p.append(field)
    doc.core_properties.title='铁路车票预订与订单管理系统 软件需求规格说明书 中文版'
    doc.core_properties.author='李司翰 2453202'
    lines=(HERE/'rail-ticket-srs-zh.md').read_text(encoding='utf-8').splitlines()
    i=0; next_page=False
    while i<len(lines):
        line=lines[i].strip()
        if not line: i+=1; continue
        if line=='<!-- pagebreak -->': next_page=True
        elif line=='<!-- toc -->':
            p=doc.add_paragraph(); f=OxmlElement('w:fldSimple'); f.set(qn('w:instr'),'TOC \\o "1-1" \\h \\z \\u'); p._p.append(f)
        elif line.startswith('|'):
            block=[]
            while i<len(lines) and lines[i].strip().startswith('|'):
                block.append(lines[i].strip()); i+=1
            table(doc,block); continue
        elif line.startswith('!['):
            m=re.fullmatch(r'!\[([^]]+)\]\(([^)]+)\)',line)
            p=doc.add_paragraph()
            p.paragraph_format.line_spacing=1.0
            p.paragraph_format.space_after=Pt(4)
            p.add_run().add_picture(str(HERE/m.group(2)),width=Inches(6.5))
            for node in p._p.xpath('.//wp:docPr'): node.set('descr',m.group(1))
        elif line.startswith('#'):
            level=len(line)-len(line.lstrip('#')); title=line[level:].strip()
            style='Title' if level==1 else ('TOC Heading' if title=='目录' else f'Heading {level-1}')
            p=doc.add_paragraph(title,style=style)
            p.paragraph_format.page_break_before=next_page; next_page=False
        else:
            p=doc.add_paragraph(); inline(p,line)
        i+=1
    doc.save(HERE/'rail-ticket-srs-zh.docx')
    print('Built Chinese DOCX using Scheme C UI figures and unchanged business diagrams.')


if __name__=='__main__':
    document()
