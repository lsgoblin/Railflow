# RailFlow 课程设计交付

本目录集中保存作业 2（Part II：设计）的课程提交稿。作者：李司翰，学号 2453202，单人项目。当前版本 CD-20261117，日期/时区为 2026-11-17 / Asia/Shanghai。

九类产物已形成首版正文，附六张设计图（PNG + 可编辑 SVG）与三张现有前端样例截图。建议按摘要、需求、架构、模型、UI、风险、反思、参考文献、成员贡献的顺序阅读。本稿为设计交付，新增详细设计等待评审；不是已运行系统的验收报告，也未上传 Canvas。

| 课程产物 | 文件 | 交付内容 |
| --- | --- | --- |
| 设计摘要 | [design-summary.md](design-summary.md) | 约 500 字的定位变化、原因与当前状态 |
| 架构与关键决策 | [architecture.md](architecture.md) | 三视图、决策理由、质量属性及产品 AI 的工具/状态/编排/护栏 |
| 设计模型 | [design-models.md](design-models.md) | 领域关系、规划与多轮交互、保存状态及内部服务操作 |
| 更新后的需求 | [requirements-update.md](requirements-update.md) | 六类用例、FR 追溯、相对 Part I/汇报版的变化与理由 |
| UI 与 UX | [ui-ux.md](ui-ux.md) | 共同用户流程、三张原型图、状态与恢复、设备边界 |
| 未决问题与风险 | [open-issues-risks.md](open-issues-risks.md) | 风险、缓解及九项 Part III PoC 与通过判据 |
| AI 工具使用反思 | [ai-tools-reflection.md](ai-tools-reflection.md) | 实际贡献、局限、人工决策与核验方式 |
| 带批注参考文献 | [references.md](references.md) | 八项官方/上游来源，逐项 200–300 字批注 |
| 团队成员贡献 | [team-contributions.md](team-contributions.md) | 已确认姓名/学号/人数、本人责任与 AI 辅助边界 |

正文依赖的图件位于 [figures/](figures/README.md)，原型截图来源见 [images/](images/README.md)。阅读九份正文所需的图片与相互引用都在本目录内；以下任务书与源设计链接用于仓库追溯，不作为正文理解的前置材料。未额外生成压缩包或 PDF。

## 提交前需核对的事实

课堂汇报已完成。作者于 2026-11-17 补充教师意见：归档项目范围过大、不切实际，应聚焦系统的一个特色点，例如地图查票；作者因此开展重构。该意见及对应变更见[反馈与采纳记录](requirements-update.md#teacher-feedback)，不表示教师已批准新版全部范围。后端、真实 GTFS/几何、产品 AI 和账号持久化的运行验证仍需 Part III 完成；当前范围是否真正聚焦、实施边界是否清楚是本轮审核重点。

## 设计来源与使用边界

- 当前设计依据：[需求](../design-spec.md)、[功能清单](../feature-list.md)、[前端规范](../frontend-spec.md)。课程定稿注明采用的源文档版本，业务规则在源设计中维护。
- 当前实施范围：[功能清单 §2](../feature-list.md#mvp)（2026-11-17 定稿：整包导入与同车次区间轨迹）；本目录保留完整产品设计，两者不混同。
- 已汇报材料保留在 [PPT-final/](../../../PPT-final/)，旧设计保留在[归档目录](../../../archive/20261116/docs/design/README.md)；本目录的建立不迁移或改写历史成果。
- 任务、授权与审核进度统一记录在 [tasks/](../../../tasks/README.md)；历史角色交接统一保存在 [handoff/](../../../handoff/README.md)。两者不纳入最终课程交付材料。
- 本次目录创建见 [20261117-08](../../../tasks/20261117-tasks.md#20261117-08)；目录或文件存在不表示已完成独立审核或已上传 Canvas。
- 本轮正文与图件补充见 [20261117-09](../../../tasks/20261117-tasks.md#20261117-09)；课程要求对照[作业 2 中文任务书](<../System Analysis & Design Assignment_2 中文翻译.md>)，旧材料只作为历史依据。
