# AI use and artifact record

**Project:** Railway Ticket Booking and Order Management  
**Student:** 李司翰 (2453202)  
**AI assistant used:** This Codex conversation only

## What the AI assisted with

Codex helped interpret the supplied course brief; compare possible real systems; select a railway ticket booking and order-management concept based on China Railway 12306; review public product information; draft the English idea proposal and a Chinese version; format the English Word document; and check the result against the brief. The student supplied the single-member identity, corrected the AI-use account, and reviewed the submission. No other AI assistant or separate AI service was used by the student.

Within this conversation, Codex used web lookup to inspect linked public sources, bundled Python with `pypdf` to read the assignment PDF, `python-docx` to author and edit the report, and Microsoft Word with Poppler to preview page layout. These were supporting tools operated through the same conversation, not additional AI assistants used by the student.

## Usage and human effort

| Item | Actual information supplied or observed |
| --- | --- |
| AI access | One complete five-hour ChatGPT Plus usage window was consumed for this conversation, as reported by the student. |
| API usage | No separate API was used by the student. |
| Subscription cost allocated to this task | Not calculated; the task-specific share of an existing Plus subscription is unavailable. No monetary amount is invented. |
| Conversation-level token count | Not available from a reliable per-conversation meter in this preparation; no count is claimed. |
| Human working time | 2.5 hours, as reported by the student. |

## Selected actual user prompts

The following are exact prompts or exact excerpts from this conversation, in the user's original language:

1. 「现实存在的系统，我需要，而不是这些没有依据的系统」
2. 「12306是否可行，难度评估」
3. 「可以，就按照你的思路处理这个：参考 12306 的铁路车票预订与订单管理系统  ，给出对应的思路，完成阶段1，项目创意提交」
4. 「可以给出，最终交付文档的中文版吗」
5. 「你现在在英文版的word的文档加入我的名字，李司翰 学号2453202，完成时间去除，字体采用Times New Roman」
6. 「请你最终再审查一遍：当前/D:/test/SAD-assignment1/output/idea-submission/rail-ticket-idea-en.docx是否可以作为最终版本进行提交」
7. 「按照真实的进行，其中团队成员只有一名 就是“李司翰”和学号“2453202，我只使用了当前对话作为AI辅助，你可以将ai使用材料进行提交」
8. 「可以选择不填写费用，如果真要计算的话，则消耗了一次完整的5小时额度plus，投入了2.5小时」

The longer formatting prompt is quoted only up to its font instruction; the full Word style specifications were also applied in this conversation.

## Skills, scripts and evidence

- Local PDF skill: read and cross-check the supplied assignment PDF.
- Documents skill: edit the Word report and visually inspect page previews.
- `build_idea_document.py`: built the initial editable English and Chinese Word drafts from Markdown sources.
- `finalize_submission.py`: applied the factual one-person and AI-use corrections to the latest English Word file.
- `export_preview.ps1`: opened the Word document read-only and exported a PDF for layout checking after the packaged LibreOffice renderer was unavailable.
- Public source links are in the report's References section. The idea proposal uses China Railway 12306 as a public domain reference, with local synthetic data and simulated payments; it does not claim access to the railway's internal systems.

## Verification and boundaries

The proposal was compared with the supplied assignment's idea-submission and AI reflection requirements. Linked public product documentation was consulted for the 12306, Trip.com and Trainline comparisons. Planned interviews, task testing and prototype performance are stated as future work, not completed results. No implemented ticketing system, real ticket reservation, real payment, user survey, or Canvas submission is claimed in this record.

The student should keep this record with the Word report and the named scripts when submitting the AI-use materials.
