# RailFlow 文档

| 分类 | 位置 | 内容 |
| --- | --- | --- |
| 初始材料 | [initial/](initial/README.md) | 教师任务书、项目构想和功能范围。 |
| 功能清单 | [feature-list.md](design/feature-list.md) | 按模块列出功能、需求依据和验收条件。 |
| 当前需求 | [design-spec.md](design/design-spec.md) / [design/](design/README.md) | 个性化铁路规划、[停留景点](design/stay-attractions.md)、地图组线及实际铁路点亮、自然日停留、历史时刻和票价、行程保存。 |
| 课程设计交付 | [course-delivery/](design/course-delivery/README.md) | 作业 2 的九类提交稿、六张设计图、七张原型与[交付物清单](design/course-delivery/delivery-checklist.md)；按 2026-11-19 实现状态修订并已通过独立复核。 |
| 课程设计交付（英文版） | [course-delivery-en/](design/course-delivery-en/README.md) | 同上九类产物的英文定稿，供英文提交使用；六图已用英文重制，截图保留界面原语言。 |
| 历史设计与前后端 | [archive/20261116/](../archive/20261116/README.md) | 原铁路购票设计、图集、截图、前端与后端初始化工程，原样归档。 |
| 协作规则 | [AGENTS.md](../AGENTS.md) | 决策、search、开发、review 四类职责与工作边界。 |
| 汇报材料 | [../PPT-final/](../PPT-final/) | 汇报 PPT、讲稿 PDF 与讲稿 Markdown（成品）。 |

地点数据按本地城市/铁路车站与高德其他地点查询分工，详见当前需求 §8.1；底图和真实铁路轨迹不由地点查询替代。

两站直达回放按 [MVP 契约](design/mvp-contract.md)使用原始参考服务日、九文件整包导入与同车次区间轨迹。[城市行程历史回放](design/city-replay.md)说明全量目录、有序城市规划和回放锚点。历史票价规则见 [需求 §6](design/design-spec.md#6-历史数据与票价规则)。

`docs/step/` 为本机中间工程开发清单，与 `tasks/`、`handoff/` 一同由 `.gitignore` 排除，不进入最终交付包和成果展示。日志与中间证据分别放在根目录 `log/`、`output/`。
