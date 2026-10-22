"""Build the standalone idea presentation from the selected Swiss template."""

from base64 import b64encode
from pathlib import Path


ROOT = Path(__file__).resolve().parents[2]
SKILL = Path(r"C:\Users\李\.codex\skills\guizang-ppt-skill")
TEMPLATE = SKILL / "assets" / "template-swiss.html"
MOTION = SKILL / "assets" / "motion.min.js"
LUCIDE = Path(
    r"C:\Users\李\.cache\codex-runtimes\codex-primary-runtime"
    r"\dependencies\node\node_modules\lucide\dist\umd\lucide.min.js"
)
SLIDES = Path(__file__).with_name("slides.html")
OUTPUT = ROOT / "submission" / "rail-ticket-idea-presentation.html"

CUSTOM_CSS = r"""
  /* Registered Swiss layouts S13 and S19, plus consistent presentation sizing. */
  .sub-card{border-radius:0}
  .timeline-h .th-node .dot{border-radius:0}
  .stack-block .lucide{width:2.7vw;height:2.7vw;stroke-width:1.5;margin-bottom:1.4vh}
  .three-forces{display:grid;grid-template-columns:34% 1fr;gap:2.5vw;align-items:stretch}
  .hero-ink-col{display:flex;flex-direction:column;justify-content:space-between;padding:1.5vh 1vw 1.5vh 0;gap:2vh}
  .force-stack{display:grid;grid-template-rows:repeat(3,minmax(0,1fr));gap:1.1vh;min-height:0}
  .force-card{display:grid;grid-template-columns:min(6vw,92px) 1fr;gap:1vw;align-items:center;background:var(--grey-1);color:var(--ink);padding:1.6vh 1.4vw;min-height:0}
  .force-num{font-family:var(--sans);font-weight:200;font-size:min(4.8vw,8.2vh);line-height:.9;color:var(--accent)}
  .force-card h3{font-weight:400;font-size:max(18px,1.42vw);line-height:1.18;margin-bottom:.5vh}
  .force-card p{font-weight:400;font-size:max(16px,.94vw);line-height:1.36;color:var(--text-secondary)}
  .force-card a{display:inline-block;font-family:var(--mono);font-size:14px;font-weight:600;line-height:1.3;color:var(--accent);text-decoration:none;margin-top:.6vh}
  .force-card a:hover{text-decoration:underline}
  .four-cards{display:grid;grid-template-columns:repeat(4,minmax(0,1fr));gap:1.5vw;align-items:stretch}
  .fc-col{border-top:2px solid var(--accent-bright);padding-top:2vh;display:flex;flex-direction:column;gap:2.2vh;min-width:0}
  .fc-col .t-meta{color:rgba(255,255,255,.7)}
  .fc-col h3{font-weight:300;font-size:min(2.7vw,4.6vh);line-height:1.12;color:var(--paper)}
  .fc-col p{font-weight:400;font-size:max(16px,.98vw);line-height:1.55;color:rgba(255,255,255,.82)}
  .closing-rules{display:flex;flex-direction:column}
  .closing-rules>div{display:grid;grid-template-columns:4vw 1fr;gap:1.4vw;align-items:start;border-top:1px solid var(--grey-2);padding:2.7vh 0}
  .closing-rules>div:last-child{border-bottom:2px solid var(--accent)}
  .closing-rules span{font-size:min(3.8vw,6.5vh);font-weight:200;line-height:1;color:var(--ink)}
  .closing-rules p{font-size:max(16px,1.02vw);line-height:1.45;color:var(--text-secondary);font-weight:400}
  .closing-rules strong{display:inline-block;font-size:max(18px,1.6vw);line-height:1.2;color:var(--ink);font-weight:400;margin-bottom:.5vh}
  .closing-rules>div:last-child span,.closing-rules>div:last-child strong{color:var(--accent)}
  .slide.dark .t-body-sm{color:rgba(255,255,255,.8)}
  .slide.dark .sub-card .ttl,.slide.dark .sub-card .desc{color:var(--paper)}
  .slide.dark .sub-card .desc{opacity:.8}
  @media (max-width:900px){
    .force-card{grid-template-columns:48px 1fr}
    .force-card h3{font-size:16px}
    .force-card p{font-size:16px}
    .force-card a{font-size:14px}
    .fc-col p{font-size:16px}
  }
"""


def main() -> None:
    html = TEMPLATE.read_text(encoding="utf-8")
    slides = SLIDES.read_text(encoding="utf-8").strip()

    html = html.replace('lang="zh-CN"', 'lang="en"', 1)
    html = html.replace(
        "← → 翻页 · B ${window.__lowPowerMode ? '动态' : '静态'} · ESC 索引",
        "← → Slides · B ${window.__lowPowerMode ? 'Motion' : 'Static'} · ESC Index",
        1,
    )
    html = html.replace(
        "← → 翻页 · B 静态 · ESC 索引",
        "← → Slides · B Static · ESC Index",
        1,
    )
    html = html.replace(
        "[必填] 替换为 PPT 标题 · Deck Title",
        "Railway Ticket Booking and Order Management | Project Idea",
        1,
    )

    deck_start = html.index('<div id="deck">')
    slot_start = html.index("<!-- ============================================================", deck_start)
    slot_end = html.index('\n</div>\n\n<div id="nav">', slot_start)
    html = html[:slot_start] + slides + html[slot_end:]
    html = html.replace("</style>", CUSTOM_CSS + "\n</style>", 1)

    lucide_script = LUCIDE.read_text(encoding="utf-8")
    if "</script" in lucide_script.lower():
        raise ValueError("Lucide bundle contains a script-closing tag")
    html = html.replace(
        '<script src="https://unpkg.com/lucide@latest/dist/umd/lucide.min.js"></script>',
        f"<script>\n{lucide_script}\n</script>",
        1,
    )

    motion_b64 = b64encode(MOTION.read_bytes()).decode("ascii")
    html = html.replace(
        "motion = await import('./assets/motion.min.js');",
        f"motion = await import('data:text/javascript;base64,{motion_b64}');",
        1,
    )

    if "[必填]" in html:
        raise ValueError("Unfilled template placeholder remains")
    if html.count('<section class="slide') != 12:
        raise ValueError("Expected twelve slides")

    OUTPUT.parent.mkdir(parents=True, exist_ok=True)
    OUTPUT.write_text(html, encoding="utf-8")
    print(f"Built {OUTPUT} ({OUTPUT.stat().st_size:,} bytes)")


if __name__ == "__main__":
    main()
