# RailFlow

RailFlow 当前聚焦 **AI 铁路行程助手与实际铁路路线规划**：用户可在地图点选城市，也可通过 AI 对话表达“慢摇到哈尔滨”等偏好。系统使用有来源的历史铁路车次、时刻与区间票价组织参考方案，在主页沿实际铁路走向点亮路线，并支持多轮补充与保存个性化输出。

当前需求入口是 [design-spec.md](docs/design/design-spec.md)。不设产品层面的换乘次数上限；每个选定停留节点默认一天，按到达后的下一自然日可出发计算，用户可调整。例如点选“北京 → 南京 → 上海 → 南宁”后匹配历史铁路方案；站点、车次与衔接以所选数据版本为依据。因预算限制，当前不接入真实票务 API，暂不查询、模拟或按余票筛选；历史票价注明来源/版本，缺失显示未知，不自动填模拟价格，也不承诺当前可售。模拟预订保持最简。

AI 可对“想去新疆”先明确建议具体目的城市并点亮可修改预览；继续说“途经郑州”时保留已有条件，更新当前行程、地图和保存结果。必要信息缺失时针对性回复或追问。真实铁路几何是核心验收，直线、道路路线或站点折线不能替代。

默认优先**换乘列车次数最少**的参考可行方案，同站换车也计一次；有可行零换乘方案时沿用默认实际铁路路线。该排序须满足用户明确途经、停留与历史时刻衔接条件，不限制用户可安排的总换乘次数。

地点数据采用“本地城市/铁路车站 + 高德其他地点查询”：城市与所属火车站/高铁站保存在本地，普通地点按需通过高德 API 查询，不建立全量本地地点库。高德结果用于搜索和定位，不直接充当铁路站码、车次或实际铁路轨迹。

当前设计新增[个性化规划师](docs/design/design-spec.md#7-ai-个性化多轮修改与保存)和[停留景点](docs/design/stay-attractions.md)。铁路偏好应参与方案匹配。用户可在目的地和明确停留的城市查询、预览和添加景点，按对应停留管理。

铁路数据采用 `wensimehrp/chinese-railway-gtfs` 预生成包及经车次关联的 `shapes.txt`，固定使用 `gtfs-20261116-085531` 多日版本。行程日期与参考日期按固定锚点统一偏移，每趟车核对自身参考开行日历。历史票价另补，轨迹准确性须实际核验，详见需求 §6.1–6.3、§8.2。城市归属依据见[城市目录](docs/design/city-replay.md#目录数据和来源)。

## 当前状态

- 两站直达 MVP 包含固定 GTFS 整包导入、站点对直达车次查询与实际铁路区间轨迹。功能定义见 [功能清单](docs/design/feature-list.md)，设计口径见 [MVP 契约](docs/design/mvp-contract.md)。
- 旧 `docs/design/`、`src/frontend/` 与后端初始化工程 `src/backend/` 已原样归档到 [archive/20261116/](archive/20261116/README.md)，不再作为新版默认实现依据。
- 前端原型使用合成夹具和本机草稿；新版后端提供 schema/import/web 入口及导入、查询和几何服务。各项自测、审核缺陷与剩余范围以 [11/18 台账](tasks/20261118-tasks.md)和 [11/19 联调计划](tasks/20261119-tasks.md)为准，现有代码不代表 MVP 已通过审核。
- 历史 Part II 汇报材料保留在 `PPT-final/`，尚未按新定位更新。

## 目录与入口

| 位置 | 内容 |
| --- | --- |
| [design-spec.md](docs/design/design-spec.md) | AI 多轮个性化/保存、实际铁路点亮、地图组线、历史时刻/票价规划与余票后置 |
| [frontend-spec.md](docs/design/frontend-spec.md) | 地图参考图对应的前端设计规则、布局、视觉令牌、交互状态与验收 |
| [mvp-contract.md](docs/design/mvp-contract.md) | 当前 MVP 的数据包、导入规则、HTTP/DTO、错误码与几何验收约定 |
| [前端历史交接](handoff/20261116-22-frontend.md) | 模块/store、错误/SDK 契约、设备矩阵与合成夹具引用；后续实现范围以台账为准 |
| [archive/20261116/](archive/20261116/README.md) | 旧设计、图集、截图、前端与后端初始化工程；含历史运行说明 |
| [docs/](docs/README.md) | 初始材料、当前设计与历史材料入口 |
| [src/](src/README.md) | 当前源码入口；前端运行见其目录 README |
| [tasks/](tasks/README.md) | 唯一任务规划入口与每日台账 |
| [handoff/](handoff/README.md) | 决策、检索、开发、审核的历史交接与原管理记录快照 |
| [AGENTS.md](AGENTS.md) | 智能体协作准则 |
| [PPT-final/](PPT-final/) | 旧版汇报成品 |

## 开发约束

技术栈为 Java 17、Spring Boot 3、MyBatis、MySQL 8 和原生 ES Modules，前端直接运行。底图使用高德 JS API 2.0，普通地点查询使用独立的高德 Web 服务 v3。部署时按账号核对服务权限和配额。

按决策、search（检索）、开发、review 四类职责协作；后续开发须按确认后的需求和契约推进，旧购票任务不直接沿用。任务与状态见 [tasks/](tasks/README.md)，接续材料见 [handoff/](handoff/README.md)。

## 历史工程运行

旧前端预览与旧后端启动均见 [归档说明](archive/20261116/README.md)。旧后端的 Maven 工作目录已迁至 `archive/20261116/src/backend/`；当前 `src/backend/` 是新版 MVP 后端，启动与导入步骤见 [后端说明](src/backend/README.md)。

当前主页使用统一城市行程入口，地图点选和地点搜索产生同一份行程。启动、选站自动重算和地图操作见 [前端说明](src/frontend/README.md)。
