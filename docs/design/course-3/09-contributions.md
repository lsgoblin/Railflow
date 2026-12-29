# 09　成员贡献与材料依据

**李司翰　｜　学号 2453202　｜　单人项目　｜　仓库署名 lsgoblin**

本人承担项目的需求取舍、系统设计、开发组织、实验评价与课程交付责任。编码、资料梳理和反例构造有 AI 协助。不同开发与审核上下文是工具分工，不计作额外组员。

表 12　项目成员的工作与对应成果

| 工作 | 本人承担的贡献 | 可核对的成果 |
| --- | --- | --- |
| 问题定义与设计 | 根据前期范围过大的反馈，将重点从完整交易流程收敛到铁路行程规划，明确地图、对话与铁路数据的责任。 | 逻辑、部署、技术视图与设计变更记录。 |
| 开发与集成 | 确定实际乘车日查询、停留和轨迹展示的边界，组织前后端、数据导入和地图联调，决定哪些修复纳入主线。 | 动态规划、Pi 工具调用、账号会话与三维浏览原型。 |
| 实验与评价 | 选择真实车次和异常情形，要求保留失败与拒绝结果，比较准确性、性能和恢复成本。 | G5204 区间回放、跨日接续、京张预取对照及对话误拒复现。 |
| 整体交付 | 负责解释方案和限制、规划演示与核对最终材料。 | 答辩演示、修订报告及第 5.2 节轻量预览建议。 |

### 资料与复验入口

**设计起点。** [作业 2 定稿](https://github.com/lsgoblin/Railflow/blob/d0e2ad4/docs/design/course-delivery/README.md)及[原有验证问题](https://github.com/lsgoblin/Railflow/blob/d0e2ad4/docs/design/course-delivery/open-issues-risks.md)用于区分当时已经实现的原型与目标设计。[动态参考轨迹规则](https://github.com/lsgoblin/Railflow/blob/d0e2ad4/docs/design/track-reference.md)说明何时允许绘线、何时必须拒绝。

**源码基准。** [RailFlow 仓库](https://github.com/lsgoblin/Railflow)的本地 main，2026 年 12 月 29 日。复验时请同时使用该版本的 src/backend、src/frontend 与 agent/v2。独立驾驶室演示不属于行程工作区。远端版本可能落后，请核对完整提交号。

```text
2a3b29631a401c00df5d007b689c6823ce62333b
```

**数据与实验。** 固定铁路数据来自 [Chinese Railway GTFS](https://github.com/wensimehrp/chinese-railway-gtfs/releases/tag/gtfs-20261116-085531)，摘要见 [数据清单](https://github.com/lsgoblin/Railflow/blob/d0e2ad4/data/manifest.json)。补充铁路网含 [OpenStreetMap 贡献者](https://www.openstreetmap.org/copyright)数据。三维地形采用 [Copernicus DEM](https://registry.opendata.aws/copernicus-dem/) 与 [ESA WorldCover](https://esa-worldcover.org/en/data-access)。图 9 记录固定样本的可用性，表 6 比较京张预取开销，均来自历史实验。表 7 区分答辩实录与本次离线测试。

> 课堂修订依据为本次中文答辩与现场反馈。第 4.3 节保留三维预取的收益和代价，第 5.2 节提出轻量跟随和样式切换方案，第 7 节补充相应验证风险。
