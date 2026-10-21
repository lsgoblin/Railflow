"""Build the SRS and editable draw.io models with bundled Python dependencies."""
from pathlib import Path
import importlib.util
import math
import re
import shutil
import xml.etree.ElementTree as ET

from PIL import Image, ImageDraw, ImageFont
from docx import Document
from docx.shared import Inches, Pt, RGBColor
from docx.oxml import OxmlElement
from docx.oxml.ns import qn
from docx.enum.text import WD_ALIGN_PARAGRAPH

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
OUT = ROOT / 'submission' / 'srs'
ASSETS = HERE / 'assets'
for folder in (OUT, ASSETS):
    folder.mkdir(parents=True, exist_ok=True)

# Reuse the established project's inline Markdown and hyperlink formatting.
spec = importlib.util.spec_from_file_location('idea_builder', HERE.parent / 'idea-submission' / 'build_idea_document.py')
idea = importlib.util.module_from_spec(spec)
spec.loader.exec_module(idea)

INK = '#162435'
BLUE = '#234F75'
PALE = '#EDF3F7'
GREY = '#526170'
FONT = Path('C:/Windows/Fonts/arial.ttf')
BOLD = Path('C:/Windows/Fonts/arialbd.ttf')
MODELS = ET.Element('mxfile', host='app.diagrams.net', version='24.7.17')


class Canvas:
    """One geometry source for editable models and their document previews."""
    def __init__(self, name, width, height):
        self.name, self.width, self.height = name, width, height
        self.im = Image.new('RGB', (width, height), 'white')
        self.d = ImageDraw.Draw(self.im)
        diagram = ET.SubElement(MODELS, 'diagram', name=name, id=f'page-{len(MODELS)}')
        model = ET.SubElement(diagram, 'mxGraphModel', page='1', pageWidth=str(width), pageHeight=str(height))
        self.root = ET.SubElement(model, 'root')
        ET.SubElement(self.root, 'mxCell', id='0')
        ET.SubElement(self.root, 'mxCell', id='1', parent='0')

    def text(self, x, y, text, size=25, bold=False, colour=INK, width=None, align='left'):
        font = ImageFont.truetype(str(BOLD if bold else FONT), size)
        lines = []
        for paragraph in text.split('\n'):
            line = ''
            for word in paragraph.split(' '):
                test = f'{line} {word}'.strip()
                if width and self.d.textlength(test, font=font) > width and line:
                    lines.append(line)
                    line = word
                else:
                    line = test
            lines.append(line)
        value = '\n'.join(lines)
        spacing = max(4, size // 5)
        self.d.multiline_text((x, y), value, font=font, fill=colour, spacing=spacing, align=align)
        return value, len(lines) * (size + spacing)

    def box(self, x, y, w, h, text='', shape='rect', fill='white', colour=INK, size=25, bold=False, center=True):
        bounds = (x, y, x+w, y+h)
        if shape == 'ellipse':
            self.d.ellipse(bounds, fill=fill, outline=colour, width=2)
        elif shape == 'rhombus':
            self.d.polygon([(x+w/2,y),(x+w,y+h/2),(x+w/2,y+h),(x,y+h/2)], fill=fill, outline=colour, width=2)
        elif shape != 'text':
            self.d.rounded_rectangle(bounds, radius=8, fill=fill, outline=colour, width=2)
        font = ImageFont.truetype(str(BOLD if bold else FONT), size)
        lines=[]
        for para in text.split('\n'):
            line=''
            for word in para.split(' '):
                trial=f'{line} {word}'.strip()
                if self.d.textlength(trial,font=font)>w-32 and line:
                    lines.append(line); line=word
                else:
                    line=trial
            lines.append(line)
        line_h=size+7
        start_y=y+(h-len(lines)*line_h)/2 if center else y+12
        if len(lines)*line_h > h-10:
            raise ValueError(f'Text does not fit {self.name}: {text}')
        for i,line in enumerate(lines):
            tx=x+(w-self.d.textlength(line,font=font))/2 if center else x+14
            self.d.text((tx,start_y+i*line_h),line,font=font,fill=colour)
        cell_id=f'n{len(self.root)}'
        style=f'shape={shape};whiteSpace=wrap;html=0;fillColor={fill};strokeColor={colour};fontColor={colour};fontSize={size};fontFamily=Arial;align={"center" if center else "left"};spacing=12;'
        if shape=='text': style+='strokeColor=none;fillColor=none;'
        if bold: style+='fontStyle=1;'
        cell=ET.SubElement(self.root,'mxCell',id=cell_id,value=text,style=style,vertex='1',parent='1')
        ET.SubElement(cell,'mxGeometry',x=str(x),y=str(y),width=str(w),height=str(h),attrib={'as':'geometry'})
        return cell_id

    def label(self, x, y, w, h, text, size=25, bold=False, colour=INK):
        return self.box(x,y,w,h,text,shape='text',size=size,bold=bold,colour=colour,center=False)

    def edge(self, points, label='', arrow=True, label_at=None):
        self.d.line(points,fill=GREY,width=3)
        if arrow:
            (x0,y0),(x,y)=points[-2:]
            a=math.atan2(y-y0,x-x0)
            self.d.polygon([(x,y),(x-14*math.cos(a-.45),y-14*math.sin(a-.45)),(x-14*math.cos(a+.45),y-14*math.sin(a+.45))],fill=GREY)
        cell=ET.SubElement(self.root,'mxCell',id=f'e{len(self.root)}',value='',style=f'edgeStyle=none;endArrow={"block" if arrow else "none"};strokeColor={GREY};strokeWidth=2;',edge='1',parent='1')
        geom=ET.SubElement(cell,'mxGeometry',relative='1',attrib={'as':'geometry'})
        for point,tag in [(points[0],'sourcePoint'),(points[-1],'targetPoint')]:
            ET.SubElement(geom,'mxPoint',x=str(point[0]),y=str(point[1]),attrib={'as':tag})
        if len(points)>2:
            arr=ET.SubElement(geom,'Array',attrib={'as':'points'})
            for px,py in points[1:-1]: ET.SubElement(arr,'mxPoint',x=str(px),y=str(py))
        if label:
            lx,ly=label_at or ((points[0][0]+points[-1][0])/2+8,(points[0][1]+points[-1][1])/2-25)
            self.label(lx,ly,240,43,label,size=22)

    def save(self, filename):
        self.im.save(ASSETS / filename)


def diagrams():
    c=Canvas('Use cases',1300,990)
    c.box(245,30,820,900,fill='#FAFBFC')
    c.label(300,40,710,55,'Railway booking prototype',size=30,bold=True)
    c.box(15,260,190,100,'Traveller\nVisitor or owner',fill=PALE,size=21)
    c.box(1100,260,185,100,'Traveller\nSame actor',fill=PALE,size=23)
    c.box(1100,650,185,100,'Administrator',fill=PALE,size=25)
    cases=[('UC01 Account access',310,120),('UC02 Manage passengers',310,260),('UC03 Search services',310,400),('UC04 Reserve a seat',310,540),('UC05 Simulate payment',310,680),('UC06 View orders',710,120),('UC07 Cancel unpaid order',710,260),('UC08 Refund order',710,400),('UC09 Maintain services',710,540),('UC10 Inspect audit',710,680)]
    # Associations are not sequence arrows.
    for i,(text,x,y) in enumerate(cases):
        if i<5: c.edge([(205,310),(x,y+47)],arrow=False)
        elif i<8: c.edge([(1100,310),(x+300,y+47)],arrow=False)
        else: c.edge([(1100,700),(x+300,y+47)],arrow=False)
    c.edge([(1285,700),(1290,700),(1290,105),(460,105),(460,120)],arrow=False)
    for text,x,y in cases: c.box(x,y,300,95,text,shape='ellipse',size=24)
    c.box(315,820,680,70,'UC11 Expire reservations\nInternal timer and request reconciliation',fill=PALE,size=23)
    c.label(255,936,900,43,'Payment simulator and timer are inside the software boundary.',size=23)
    c.save('use-cases.png')

    c=Canvas('Order lifecycle',1300,600)
    c.box(45,230,230,90,'PENDING',fill=PALE,bold=True)
    c.box(505,230,270,90,'CONFIRMED',fill=PALE,bold=True)
    c.box(1000,230,255,90,'REFUNDED',bold=True)
    c.box(505,50,270,90,'CANCELLED',bold=True)
    c.box(505,430,270,90,'EXPIRED',bold=True)
    c.edge([(275,270),(505,270)],'Payment success',label_at=(275,180))
    c.label(280,290,230,65,'[before expiry]',size=22)
    c.edge([(160,230),(160,95),(505,95)],'Owner cancels',label_at=(220,35))
    c.label(220,102,260,60,'[before expiry]',size=22)
    c.edge([(160,320),(160,475),(505,475)],'Deadline reached',label_at=(205,400))
    c.edge([(775,270),(1000,270)],'Refund success',label_at=(780,175))
    c.label(780,300,240,75,'[before refund cutoff]',size=22)
    c.label(30,530,1240,60,'Payment failure stays pending. Refund failure stays confirmed. All releases occur once.',size=24)
    c.save('order-lifecycle.png')

    c=Canvas('Booking activity',1300,1200)
    c.label(30,12,1240,50,'Search and booking activity',size=32,bold=True)
    actions=[(460,75,380,65,'Enter route and date'),(460,185,380,75,'Validate and show services'),(460,305,380,75,'Review owned passenger and fare'),(460,425,380,90,'Reserve atomically\nRecheck time and capacity')]
    for args in actions: c.box(*args,fill=PALE,size=25)
    for y1,y2 in [(140,185),(260,305),(380,425)]: c.edge([(650,y1),(650,y2)])
    c.box(520,565,260,100,'Reserved?',shape='rhombus',size=23)
    c.edge([(650,515),(650,565)])
    c.box(50,560,315,115,'Show sold out or input error\nReturn to review or search',size=23)
    c.edge([(520,615),(365,615)],'[no]',label_at=(375,550))
    c.box(460,715,380,80,'Submit simulated payment',fill=PALE)
    c.edge([(650,665),(650,715)],'[yes]',label_at=(665,660))
    c.box(500,845,300,105,'Valid hold?',shape='rhombus',size=23)
    c.edge([(650,795),(650,845)])
    c.box(935,842,325,115,'Show current state\nExpire and release if due\nOffer allowed next action',size=22)
    c.edge([(800,898),(935,898)],'[no]',label_at=(815,835))
    c.box(475,1000,350,100,'Payment succeeds?',shape='rhombus',size=23)
    c.edge([(650,950),(650,1000)],'[yes]',label_at=(665,948))
    c.box(35,1000,300,100,'Keep pending\nRetry before original expiry',size=23)
    c.edge([(475,1050),(335,1050)],'[no]',label_at=(350,985))
    c.edge([(185,1000),(185,755),(460,755)])
    c.box(955,1000,300,115,'Commit confirmation\nConvert held unit to sold\nShow order and history',fill=PALE,size=22)
    c.edge([(825,1050),(955,1050)],'[yes]',label_at=(835,987))
    c.label(35,1130,1230,55,'Reserve and successful payment each commit order inventory and event changes together.',size=24)
    c.save('booking-process.png')

    c=Canvas('Refund activity',1300,1030)
    c.label(30,10,1240,55,'Refund confirmation activity',size=32,bold=True)
    for y,text in [(90,'Owner opens refund preview'),(220,'Show fare fee net amount and cutoff'),(350,'Owner confirms with request key')]:
        c.box(430,y,440,80,text,fill=PALE,size=25)
    for y1,y2 in [(170,220),(300,350)]: c.edge([(650,y1),(650,y2)])
    c.box(500,480,300,100,'Completed key?',shape='rhombus',size=23)
    c.edge([(650,430),(650,480)])
    c.box(30,485,310,90,'Return original result\nNo repeated effects',size=23)
    c.edge([(500,530),(340,530)],'[yes]',label_at=(350,465))
    c.box(490,645,320,110,'Refund eligible?',shape='rhombus',size=23)
    c.edge([(650,580),(650,645)],'[no]',label_at=(665,585))
    c.box(940,650,320,100,'Show current state\nExplain ineligibility',size=23)
    c.edge([(810,700),(940,700)],'[no]',label_at=(820,635))
    c.box(490,815,320,105,'Refund succeeds?',shape='rhombus',size=23)
    c.edge([(650,755),(650,815)],'[yes]',label_at=(665,757))
    c.box(30,810,320,120,'Record failed attempt\nKeep confirmed and sold\nNew attempt if eligible',size=23)
    c.edge([(490,867),(350,867)],'[no]',label_at=(362,802))
    c.box(940,810,320,125,'Commit refund result\nSet REFUNDED\nRelease once and log event',fill=PALE,size=23)
    c.edge([(810,867),(940,867)],'[yes]',label_at=(818,802))
    c.label(25,955,1250,55,'Expiry is a separate timed process specified in UC11 and BR02 to BR04.',size=24)
    c.save('refund-process.png')


def screen(name, title, subtitle):
    c=Canvas(name,1400,590)
    c.box(0,0,1400,64,fill=BLUE)
    c.label(22,4,650,55,'RAIL BOOKING   /   COURSE PROTOTYPE',size=25,bold=True,colour='white')
    c.label(980,4,390,55,'Search    My orders    Account',size=24,colour='white')
    c.label(35,78,1320,62,title,size=34,bold=True)
    c.label(35,143,1320,48,subtitle,size=23,colour=GREY)
    c.label(30,540,1320,42,'Synthetic services and passengers   |   Simulated transactions   |   Times Asia Shanghai',size=21,colour=GREY)
    return c


def mockups():
    c=screen('UI01 Search','Find a direct service','Availability is checked again when you reserve. Prices in CNY.')
    for x,w,text in [(35,340,'From  Shanghai Hongqiao'),(395,300,'To  Nanjing South'),(715,320,'Date  22 October 2026')]: c.box(x,205,w,65,text,size=23,center=False)
    c.box(1060,205,300,65,'Search services',fill=BLUE,colour='white',size=25,bold=True)
    for x,w,text in [(35,185,'Service'),(220,235,'Departure'),(455,235,'Arrival'),(690,175,'Fare'),(865,210,'Available')]:
        c.label(x,286,w,45,text,size=24,bold=True)
    c.box(35,340,1325,75)
    for x,w,text in [(35,185,'G DEMO 01'),(220,235,'22 Oct 09:00'),(455,235,'22 Oct 10:30'),(690,175,'100.00'),(865,210,'3 units')]:
        c.label(x,350,w,50,text,size=24)
    c.box(1130,352,205,50,'Review',fill=PALE,size=24)
    c.box(35,435,1325,75)
    for x,w,text in [(35,185,'G DEMO 02'),(220,235,'22 Oct 11:00'),(455,235,'22 Oct 12:30'),(690,175,'100.00'),(865,210,'Sold out')]:
        c.label(x,445,w,50,text,size=24)
    c.box(1130,447,205,50,'Unavailable',fill='#EEEEEE',colour=GREY,size=22)
    c.save('ui01-search.png')

    c=screen('UI02 Review','Review journey and passenger','G DEMO 01   |   22 Oct 2026   |   Shanghai Hongqiao to Nanjing South')
    c.box(35,205,805,90,'Departure 09:00     Arrival 10:30\nDirect journey   /   One adult   /   One seat class',size=25,center=False)
    c.box(35,315,805,65,'Passenger   Demo Traveller A   /   TEST **** 0001',fill=PALE,size=25,center=False)
    c.label(45,391,790,95,'Manage passengers\nSelect a synthetic profile owned by this account.',size=24)
    c.box(885,205,475,205,'Total CNY 100.00\nHold lasts up to ten minutes\nRefund fee 10 percent\nRefund before departure minus 30 minutes',size=25,center=False)
    c.box(885,432,475,70,'Reserve one seat',fill=BLUE,colour='white',size=27,bold=True)
    c.save('ui02-review.png')

    c=screen('UI03 Payment','Order DEMO 0001   /   PENDING','Seat held until 22 Oct 2026  08:10:00   |   Countdown 09:42 is advisory')
    c.box(35,205,815,105,'G DEMO 01   /   22 Oct 09:00 to 10:30\nDemo Traveller A   /   TEST **** 0001\nShanghai Hongqiao to Nanjing South',size=24,center=False)
    c.box(35,335,815,75,'Amount due CNY 100.00   |   No banking details required',size=24,center=False)
    c.box(35,440,390,65,'Cancel unpaid order',size=25)
    c.box(885,205,475,85,'Payment simulator',fill=PALE,size=28,bold=True)
    c.box(885,310,475,80,'Simulate successful payment',fill=BLUE,colour='white',size=25)
    c.box(885,410,475,70,'Simulate failed payment',size=25)
    c.save('ui03-payment.png')

    c=screen('UI04 Orders','My orders and order history','Only your orders appear. Refresh to recover an uncertain result.')
    c.box(35,205,440,135,'DEMO 0001\n22 Oct   G DEMO 01\nCONFIRMED   CNY 100.00',fill=PALE,size=26,center=False)
    c.box(35,360,440,135,'DEMO 0000\n21 Oct   G DEMO 00\nEXPIRED   Start a new search',size=25,center=False)
    c.label(510,195,820,50,'DEMO 0001   CONFIRMED',size=28,bold=True)
    c.label(510,250,820,75,'Shanghai Hongqiao to Nanjing South\n22 Oct 09:00 to 10:30   /   Demo Traveller A',size=25)
    c.label(510,333,820,105,'08:00   Reservation created\n08:01   Simulated payment succeeded\nRefund available before 22 Oct 08:30:00',size=24)
    c.box(520,445,425,65,'Preview refund',fill=BLUE,colour='white',size=26)
    c.save('ui04-orders.png')

    c=screen('UI05 Refund','Preview refund   /   DEMO 0001','Project policy   |   Confirm strictly before 22 Oct 2026  08:30:00')
    c.box(35,205,750,205)
    for y,label,value in [(220,'Captured fare','CNY 100.00'),(275,'Refund fee 10 percent','CNY 10.00'),(330,'Net simulated refund','CNY 90.00')]:
        c.label(45,y,450,55,label,size=27)
        c.label(525,y,240,55,value,size=27,bold=True)
    c.label(35,430,755,85,'Confirmation ends the booking and releases one unit.\nEligibility is checked again when you confirm.',size=23)
    c.box(835,205,525,110,'Current status CONFIRMED\nFailure keeps your booking confirmed.',fill=PALE,size=25,center=False)
    c.box(835,340,525,70,'Confirm simulated refund',fill=BLUE,colour='white',size=26,bold=True)
    c.box(835,435,525,65,'Keep my booking',size=25)
    c.save('ui05-refund.png')

    c=screen('UI06 Admin','Service administration and audit','Staff only   |   Core administration may use the framework interface')
    c.box(35,205,720,125,'G DEMO 01   /   22 Oct 2026\nCapacity 30   Held 2   Confirmed 25   Available 3\nSales ACTIVE    [Deactivate new sales]',fill=PALE,size=24,center=False)
    c.box(35,350,720,155,'Route times fare and capacity are read only.\nOrders already exist for this service.\nExisting orders retain payment and refund actions.',size=25,center=False)
    c.box(795,205,565,65,'Audit filter   /   DEMO 0001',fill=PALE,size=25,center=False)
    c.box(795,295,565,210,'08:00 Traveller A\nReservation created\n08:01 Traveller A\nPENDING to CONFIRMED\nEvents are read only',size=25,center=False)
    c.save('ui06-admin.png')


def table(doc, lines):
    rows=[[x.strip() for x in line.strip('|').split('|')] for line in lines]
    rows.pop(1)
    n=len(rows[0]); widths=[1.45,5.05] if n==2 else [1.25,2.7,2.55]
    if rows[0][0]=='Time in Asia Shanghai': widths=[2.1,4.4]
    if rows[0][0]=='Milestone': widths=[1.65,.75,4.1]
    if rows[0][0]=='Term': widths=[1.45,5.05]
    if rows[0][0]=='Evidence': widths=[1.65,2.35,2.5]
    if rows[0][0]=='Strategy': widths=[1.55,2.4,2.55]
    t=doc.add_table(rows=0,cols=n)
    t.autofit=False
    for col,w in zip(t.columns,widths): col.width=Inches(w)
    for i,values in enumerate(rows):
        row=t.add_row()
        ET_row=row._tr.get_or_add_trPr()
        ET_row.append(OxmlElement('w:cantSplit'))
        if i==0: ET_row.append(OxmlElement('w:tblHeader'))
        for j,value in enumerate(values):
            cell=row.cells[j]; cell.width=Inches(widths[j])
            pr=cell._tc.get_or_add_tcPr()
            mar=OxmlElement('w:tcMar')
            for edge,sz in [('top',60),('bottom',60),('left',100),('right',100)]:
                el=OxmlElement('w:'+edge); el.set(qn('w:w'),str(sz)); el.set(qn('w:type'),'dxa'); mar.append(el)
            pr.append(mar)
            if i==0:
                shade=OxmlElement('w:shd'); shade.set(qn('w:fill'),'EAEAEA'); pr.append(shade)
            p=cell.paragraphs[0]; p.paragraph_format.space_after=Pt(0); p.paragraph_format.line_spacing=1.05
            idea.inline(p,value)
            for run in p.runs: run.font.size=Pt(10.5); run.bold=(i==0)
    borders=OxmlElement('w:tblBorders')
    for edge in ['top','bottom','insideH']:
        el=OxmlElement('w:'+edge); el.set(qn('w:val'),'single'); el.set(qn('w:sz'),'4'); el.set(qn('w:color'),'B8B8B8'); borders.append(el)
    t._tbl.tblPr.append(borders)
    spacer=doc.add_paragraph()
    spacer.paragraph_format.space_after=Pt(0)
    spacer.paragraph_format.line_spacing=Pt(3)
    spacer.add_run().font.size=Pt(1)


def document():
    doc=Document()
    sec=doc.sections[0]
    sec.page_width=Inches(8.5); sec.page_height=Inches(11)
    sec.top_margin=sec.bottom_margin=Inches(.7)
    sec.left_margin=sec.right_margin=Inches(1)
    for name,size in [('Normal',11),('Title',22),('Subtitle',12),('Heading 1',16),('Heading 2',13),('Heading 3',12)]:
        style=doc.styles[name]
        style.font.name='Times New Roman'; style.font.size=Pt(size); style.font.color.rgb=RGBColor(0,0,0)
        fonts=style.element.get_or_add_rPr().get_or_add_rFonts()
        for attr in ('asciiTheme','hAnsiTheme','eastAsiaTheme','cstheme'):
            fonts.attrib.pop(qn('w:'+attr),None)
        for attr in ('ascii','hAnsi','cs'): fonts.set(qn('w:'+attr),'Times New Roman')
        fonts.set(qn('w:eastAsia'),'SimSun')
        style.paragraph_format.line_spacing=1.05
        style.paragraph_format.space_after=Pt(4)
        if name.startswith('Heading'):
            style.font.bold=True
            style.paragraph_format.space_before=Pt(8)
            style.paragraph_format.keep_with_next=True
    doc.styles['Title'].paragraph_format.space_after=Pt(14)
    # Remove inherited template rules and themed heading fonts.
    for style in doc.styles:
        for border in style.element.xpath('.//w:pBdr'): border.getparent().remove(border)
    footer=sec.footer.paragraphs[0]; footer.alignment=WD_ALIGN_PARAGRAPH.CENTER
    run=footer.add_run(); field=OxmlElement('w:fldSimple'); field.set(qn('w:instr'),'PAGE'); run._r.addnext(field)
    doc.core_properties.title='Railway Ticket Booking and Order Management Software Requirements Specification'
    doc.core_properties.author='李司翰 2453202'
    lines=(HERE/'rail-ticket-srs-en.md').read_text(encoding='utf-8').splitlines()
    i=0
    page_break=False
    while i<len(lines):
        line=lines[i].strip()
        if not line: i+=1; continue
        if line=='<!-- pagebreak -->': page_break=True; i+=1; continue
        elif line=='<!-- toc -->':
            p=doc.add_paragraph()
            field=OxmlElement('w:fldSimple'); field.set(qn('w:instr'),'TOC \\o "1-1" \\h \\z \\u')
            r=OxmlElement('w:r'); txt=OxmlElement('w:t'); txt.text='Update table of contents in Word.'; r.append(txt); field.append(r); p._p.append(field)
        elif line.startswith('|'):
            block=[]
            while i<len(lines) and lines[i].strip().startswith('|'):
                block.append(lines[i].strip()); i+=1
            table(doc,block); continue
        elif line.startswith('!['):
            m=re.fullmatch(r'!\[([^]]+)\]\(([^)]+)\)',line)
            p=doc.add_paragraph(); p.paragraph_format.space_after=Pt(4)
            p.add_run().add_picture(str(HERE/m.group(2)),width=Inches(6.5))
            # Provide useful Word alternate text on each drawing.
            for node in p._p.xpath('.//wp:docPr'): node.set('descr',m.group(1))
        elif line.startswith('# '): doc.add_paragraph(line[2:],style='Title')
        elif line.startswith('## '):
            p=doc.add_paragraph(line[3:],style='Heading 1' if line[3:]!='Table of contents' else 'TOC Heading')
            p.paragraph_format.page_break_before=page_break; page_break=False
        elif line.startswith('### '):
            p=doc.add_paragraph(line[4:],style='Heading 2')
            p.paragraph_format.page_break_before=page_break; page_break=False
        elif line.startswith('#### '):
            p=doc.add_paragraph(line[5:],style='Heading 3')
            p.paragraph_format.page_break_before=page_break; page_break=False
        else:
            p=doc.add_paragraph(); idea.inline(p,line)
            if line.endswith('  '): p.paragraph_format.space_after=Pt(3)
        i+=1
    for p in doc.paragraphs:
        for r in p.runs:
            r.font.color.rgb=RGBColor(0,0,0)
            r._element.get_or_add_rPr().get_or_add_rFonts().set(qn('w:eastAsia'),'SimSun')
    for name in ['TOC Heading','TOC 1']:
        if name in doc.styles:
            doc.styles[name].font.name='Times New Roman'; doc.styles[name].font.color.rgb=RGBColor(0,0,0)
    doc.save(OUT/'rail-ticket-srs-en.docx')
    shutil.copy2(HERE/'rail-ticket-srs-en.md',OUT/'rail-ticket-srs-en.md')
    shutil.copytree(ASSETS,OUT/'assets',dirs_exist_ok=True)
    ET.indent(MODELS)
    ET.ElementTree(MODELS).write(OUT/'rail-ticket-models.drawio',encoding='utf-8',xml_declaration=True)
    print(f'Built document and {len(MODELS)} editable model pages in {OUT}')


if __name__=='__main__':
    diagrams()
    mockups()
    document()
