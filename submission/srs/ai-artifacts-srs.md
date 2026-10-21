# SRS AI use and artifact record

**Project:** Railway Ticket Booking and Order Management  
**Student:** 李司翰 2453202  
**Stage:** SRS preparation  
**AI assistant:** The current Codex conversation

## Actual user input

> 目前任务1.git初始化，2.这个是助教评语：优点：
> 形式创新，动机明确。
> 建议：
> 单人需要考虑排期进度压力，建议考虑项目重点功能点优先级问题。，3.完成SRS，Produce a Software Requirements Specification (SRS) that incorporates instructor/class feedback and your team's own reflection since the idea submission.

The user subsequently instructed: 「请你继续」. Identity and the idea baseline came from the existing final English idea document. No other instructor or class comments were invented.

## Tools and skills

Codex read the assignment and final idea, drafted requirements, refined priorities, and generated editable models and six mockups. Web lookup checked official 12306 refund guidance and the electronic invoice announcement. Some mobile pages returned no readable body; indexed refund guidance supplied the relevant domain context. No railway internal design or full current tariff compliance is claimed.

Bundled Python with pypdf extracted the brief, python-docx authored Word and Pillow generated previews from the same geometry as editable draw.io elements. Microsoft Word updated the contents and exported the layout preview. The required packaged render_docx.py was attempted but stopped because soffice.exe was unavailable. Word and Poppler provided fallback visual verification; no desktop LibreOffice was used.

Skills applied: Documents for Word authoring and visual review; PDF for the brief and preview; Ponytail for reusing existing inline formatting without adding dependencies. Supporting scripts are `work/srs/build_srs.py`, `export_preview.ps1` and `check_srs.py`. The builder reuses `work/idea-submission/build_idea_document.py`.

Git initialised local main and recorded existing materials and the new deliverables. No remote repository or Canvas upload was performed.

## Human effort and cost

SRS specific human hours, subscription allocation and token totals were not supplied, so no new actual values are claimed. The earlier idea record reports a complete five hour Plus window and 2.5 human hours; these are not relabelled as SRS usage. No separate API expenditure by the student was reported for this SRS.

## Reflection and corrections

AI assistance helped expose deadline boundaries, duplicate requests and competing transitions. Review narrowed the release to direct journeys, one adult and local simulated transactions. Waitlisting was deferred; a proposed 40 hour plan reserves verification and contingency. Rules, status names, amounts, permitted actions and requirement links were cross checked across text and figures.

Layout review removed sparse spill pages, the inherited decorative title rule and inconsistent heading fonts. Mockup columns and amounts were aligned explicitly. The use case model repeats the same traveller actor for readable associations and keeps the simulator and expiry timer inside the software boundary.

## Verification and limits

The package was checked against all eleven required sections, the 400 to 800 word introduction, six detailed use cases, eighteen glossary terms, six mockups, and two domain article annotations of 30 to 60 words. Ten draw.io pages and figure references were checked structurally. All 23 rendered pages were visually reviewed; revised pages were checked again after corrections. Exact counts appear in `requirements-check.md`.

These are document checks. Interviews, participant evaluation, implementation, functional acceptance and load testing remain planned. No live booking, payment, invented research finding or completed Canvas submission is claimed.
