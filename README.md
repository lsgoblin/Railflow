# SAD Assignment 1 目录说明

本目录按“原始材料、最终提交、可编辑工作文件、历史归档”分类整理。

## 当前 SRS 交付

成员：李司翰，2453202，单人团队。

- `submission/srs/rail-ticket-srs-en.docx`：英文 SRS，包含助教反馈回应、优先级、单人排期、需求和验收场景、用例、流程、术语、非功能要求及六个界面。
- `submission/srs/rail-ticket-models.drawio`：四页可编辑业务模型，用 diagrams.net 打开。
- `submission/srs/ui-prototypes/`：方案 C 的六张可编辑 SVG 界面源稿；PNG 位于 `assets/`。
- `work/srs/rail-ticket-srs-zh.docx`：中文版 SRS，已同步方案 C 界面。
- `submission/srs/rail-ticket-srs-en.md` 及 `assets/`：英文源稿和配图。
- `submission/srs/ai-artifacts-srs.md`：本次 AI 使用记录。
- `submission/srs/requirements-check.md`：作业覆盖与结构检查结果。
- `submission/rail-ticket-srs-package.zip`：文档、建模文件、源稿、脚本及参考材料的提交包。

根据助教建议，优先完成搜索、锁座、模拟支付、订单、取消和退款闭环。候补购票延后；实施计划包含功能冻结点、验证阶段和缓冲时间。

Git 使用 `main` 分支；`archive/`、环境文件和临时文件已忽略，仍保留在本机。未配置远程仓库。本次未进行软件实现、访谈或 Canvas 上传。

SRS 的构建、Word 预览和校验脚本位于 `work/srs/`。用 Codex 捆绑 Python 运行 `build_srs.py`，运行 `export_preview.ps1` 更新目录并导出 QA PDF，再用捆绑 Python 运行 `check_srs.py`。中文版对应 `build_srs_zh.py` 和 `export_preview_zh.ps1`。`build_ui_c.py` 使用 SVG 与捆绑 sharp 渲染六张界面，不依赖浏览器。构建脚本复用 `work/idea-submission/build_idea_document.py` 的行内排版；预览使用本机 Word，检查图保存在 `archive/qa/srs/` 和 `archive/qa/srs-zh/`。重新生成后必须重新检查排版并更新 ZIP。

## 目录结构

```text
SAD-assignment1/
├─ docs/                    # 教师提供的作业说明
├─ submission/              # 可直接检查或提交的最终文件
├─ work/idea-submission/    # Markdown、中文参考稿与文档生成脚本
└─ archive/                 # 旧稿、重复副本、渲染检查图和打包暂存文件
```

## 最终提交文件

- `submission/rail-ticket-idea/rail-ticket-idea-en.docx`：英文项目创意提交稿，当前最终版本。
- `submission/rail-ticket-idea.zip`：原有 Idea 提交包。
- `submission/ai-artifacts.md`：AI 辅助使用记录。
- `submission/rail-ticket-idea/rail-ticket-idea-presentation.html`：英文 Idea 演示稿，浏览器直接打开，使用左右方向键翻页。

提交前优先使用 `submission` 中的文件。`archive` 仅用于追溯和恢复，不需要提交。

## 工作文件

`work/idea-submission` 保留英文 Markdown 源稿、中文参考稿和生成脚本。运行 `export_preview.ps1` 时，预览 PDF 会写入 `archive/qa/current`。

`work/idea-presentation` 保留 HTML 演示稿的页面内容、构建脚本和页序大纲。演示稿是补充材料；课程 Idea 的主提交文件仍为英文 Word。

## 归档说明

- `archive/drafts`：旧版 Word 稿件。
- `archive/duplicates`：已核对哈希的重复副本。
- `archive/qa`：Word/PDF 页面渲染和视觉检查记录。
- `archive/package-staging`：历史提交包暂存目录。
- `archive/misc`：其他临时目录。
- `archive/ui/2026-10-22-before-scheme-c`：方案 C 修改前的 UI PNG、校验清单及文档副本。
