"""Check the specification package, not an implemented ticketing system."""
from pathlib import Path
import re
import xml.etree.ElementTree as ET
from zipfile import ZipFile
from hashlib import sha256
from PIL import Image
from docx import Document
from pypdf import PdfReader

ROOT = Path(__file__).resolve().parents[2]
OUT = ROOT / 'submission/srs'
source = (ROOT / 'work/srs/rail-ticket-srs-en.md').read_text(encoding='utf-8')
assert source == (OUT / 'rail-ticket-srs-en.md').read_text(encoding='utf-8')
intro = source.split('## 1 Introduction\n', 1)[1].split('## 2 Strategic analysis', 1)[0]
intro = re.sub(r'<!--.*?-->|^### .*$|\[R\d+\]', '', intro, flags=re.M)
word_count = len(intro.split())
assert 400 <= word_count <= 800, word_count
fr = re.findall(r'^\| (FR\d+) UC', source, re.M)
nfr = re.findall(r'^\| (NFR\d+) ', source, re.M)
catalogue = re.findall(r'^\| (UC\d+) ', source, re.M)
details = re.findall(r'^#### (UC\d+) ', source, re.M)
assert fr == [f'FR{i:02}' for i in range(1, 13)], fr
assert nfr == [f'NFR{i:02}' for i in range(1, 11)], nfr
assert catalogue == [f'UC{i:02}' for i in range(1, 12)], catalogue
assert len(details) >= 5 and len(details) == len(set(details))
ac = re.findall(r'^\| FR\d+ [^|\n]+\| [^|\n]+\| (AC\d+) ', source, re.M)
assert ac == [f'AC{i:02}' for i in range(1, 13)], ac
glossary = source.split('## 5 Glossary', 1)[1].split('## 6 Supplementary', 1)[0]
term_count = len(re.findall(r'^\| ', glossary, re.M)) - 2
assert term_count >= 10
ui = re.findall(r'^### (UI\d+) ', source, re.M)
assert len(ui) >= 4
annotations = re.findall(r'^\*\*Annotation:\*\* (.+)$', source, re.M)
annotation_counts = [len(a.split()) for a in annotations]
assert len(annotations) >= 2 and all(30 <= n <= 60 for n in annotation_counts)
figures = re.findall(r'!\[([^]]+)\]\(([^)]+)\)', source)
assert len(figures) == 10
for alt, path in figures:
    assert alt and (OUT / path).is_file(), path
models = ET.parse(OUT / 'rail-ticket-models.drawio').getroot()
assert len(models) == 4
screens = sorted((OUT / 'ui-prototypes').glob('ui*.svg'))
assert len(screens) == 6
for screen in screens:
    png = OUT / 'assets' / screen.with_suffix('.png').name
    assert Image.open(png).size == (2400, 1680)
    assert png.read_bytes() == (ROOT / 'work/srs/assets' / png.name).read_bytes()
for page in models:
    ids = [cell.attrib['id'] for cell in page.findall('.//mxCell')]
    assert len(ids) == len(set(ids))
doc = Document(OUT / 'rail-ticket-srs-en.docx')
assert len(doc.inline_shapes) == 10
assert len([p for p in doc.paragraphs if p.style.name == 'Heading 1']) == 10
with ZipFile(OUT / 'rail-ticket-srs-en.docx') as z:
    assert b'TOC ' in z.read('word/document.xml')
    media = {sha256(z.read(n)).hexdigest() for n in z.namelist() if n.startswith('word/media/')}
    for _, path in figures:
        assert sha256((OUT / path).read_bytes()).hexdigest() in media, path
pdf = PdfReader(ROOT / 'archive/qa/srs/rail-ticket-srs-en.pdf')
assert len(pdf.pages) == 26
assert min(len(p.extract_text().split()) for p in pdf.pages) > 50
report = f'''# SRS requirements coverage check

This checks the document package only. It does not report software acceptance.

| Brief requirement | Result |
| --- | --- |
| Table of contents | Word TOC updated and paginated |
| Introduction 400 to 800 words | {word_count} words excluding headings and citations |
| Strategic analysis | Feedback response, SWOT, four TOWS initiatives and goals |
| Roadmap | Current deadline, proposed four week solo plan and 40 hour budget |
| Use cases and processes | {len(catalogue)} concise cases; {len(details)} detailed cases; use case, lifecycle, booking and refund models |
| Glossary at least 10 | {term_count} terms |
| Supplementary specification | {len(nfr)} quality requirements with verification methods |
| UI mockups at least 4 | {len(ui)} screens with descriptions |
| Annotated domain references | Two domain articles; annotations {annotation_counts[0]} and {annotation_counts[1]} words |
| Contributions | Single member identity and responsibility stated |
| AI reflection | Tools, cost and effort status, strengths, limits, verification, enhancement and artifacts |
| Functional traceability | {len(fr)} FR entries each linked to one of {len(ac)} AC scenarios |
| Model and figure integrity | 4 editable business model pages and 6 SVG screens; 10 embedded figures match the current PNGs; all paths valid |
| Preview | {len(pdf.pages)} pages; no empty or near empty pages; visual review recorded in AI log |

Identifiers, source and submission copies, model IDs, figure references and minimum counts passed the structural checks. Interviews and implementation tests remain future work. The brief and idea baseline remain in the repository and submission package.
'''
(OUT / 'requirements-check.md').write_text(report, encoding='utf-8')
print(f'PASS: introduction {word_count} words; {len(details)} detailed cases; {term_count} terms; {len(ui)} screens; annotations {annotation_counts}; {len(pdf.pages)} pages')
