# SAD Assignment 1 目录说明

本目录按“原始材料、最终提交、可编辑工作文件、历史归档”分类整理。

## 目录结构

```text
SAD-assignment1/
├─ input/                   # 教师提供的作业说明
├─ submission/              # 可直接检查或提交的最终文件
├─ work/idea-submission/    # Markdown、中文参考稿与文档生成脚本
└─ archive/                 # 旧稿、重复副本、渲染检查图和打包暂存文件
```

## 最终提交文件

- `submission/rail-ticket-idea-en.docx`：英文项目创意提交稿，当前最终版本。
- `submission/rail-ticket-idea-submission-package.zip`：包含最终 Word、AI 使用记录及生成脚本的完整提交包。
- `submission/ai-artifacts.md`：AI 辅助使用记录。
- `submission/rail-ticket-idea-presentation.html`：英文 Idea 演示稿，浏览器直接打开，使用左右方向键翻页。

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
