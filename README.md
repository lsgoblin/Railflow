# RailFlow

RailFlow: A Railway Ticket Booking and Order Management System

RailFlow 铁路车票预订与订单管理系统，覆盖车次查询、下单锁座、模拟支付、订单管理、取消与退票。

## 当前状态

Part I 已完成可运行的前端原型：车次查询、地图选站、登录、乘车人管理、下单锁座、模拟支付、订单管理、取消、超时、退票，以及管理员车次与操作记录页面。原型用浏览器本地存储模拟数据与业务状态，无需后端即可独立运行。

Part II 已完成系统设计：三视图架构与 ADR-001~008、领域模型与核心时序、REST 接口契约、UI/UX 与 9 张界面截图、11 张设计图、未决问题与风险、AI 功能设计，以及参考文献与成员贡献（[设计文档索引](docs/design/README.md)）。汇报 PPT 已上传 Canvas 并完成彩排，成品在 `PPT-final/`。

Part III 已启动：Java 后端骨架与数据库基线已落地（`src/backend/`），后续按 [tasks/](tasks/README.md) 工单实现业务接口，并把前端从本地 Mock 切到真实接口；重点验证并发扣减、锁座超时、幂等与 AI 降级，验证项见[未决问题与风险](docs/design/open-issues-risks.md) §3。

## 开发方式

项目采用敏捷开发，通过短迭代尽快形成可演示的最小功能闭环，再根据验证和反馈逐步优化。项目构想、需求设计和实现随迭代同步更新。

Part III 按课程要求采用智能体化开发，编码代理在仓库内完成实现与验证；代理必须遵守根目录 [AGENTS.md](AGENTS.md) 的协作准则（角色分工、任务台账、技术栈、代码与 Git 规范）。实现按决策与讨论、开发、review 三类角色分工，任务在 [tasks/](tasks/README.md) 中登记与流转。

## 目录

```text
.
├─ docs/
│  ├─ initial/              # 原始任务书、项目构想
│  ├─ design/               # 需求、架构、模型、接口、UI/UX 与设计图
│  ├─ management/           # 开发方式与迭代记录
│  └─ environment.md        # 环境检查和初始化说明
├─ src/
│  ├─ frontend/             # 前端原型源码（原生 ES Modules）
│  └─ backend/              # Spring Boot 后端（Part III）
├─ tasks/                   # 任务规划与每日台账（过程记录）
├─ PPT-final/               # 汇报 PPT 成品与讲稿
├─ PPT/                     # PPT 构建工作区（不纳入版本控制）
├─ log/                     # 初始化、运行和调试日志
├─ output/                  # 中间产物与临时文件（不纳入版本控制）
├─ .agents/skills/          # 智能体技能（Part III 开发用）
├─ AGENTS.md                # 智能体协作约束
└─ README.md
```

## 文档入口

- [文档分类](docs/README.md)
- [项目构想](docs/initial/idea.md)
- [基本功能需求](docs/design/requirements.md)
- [设计文档索引](docs/design/README.md) — Part II 全部设计产物
- [源码索引](src/README.md) — 前端与后端源码入口
- [敏捷开发与项目管理](docs/management/README.md)
- [任务规划与每日台账](tasks/README.md)
- [环境检查](docs/environment.md)
- [智能体协作约束](AGENTS.md)
- [后端说明](src/backend/README.md)
- [汇报 PPT 与讲稿](PPT-final/)
- [日志说明](log/README.md)

## 开发环境

设计已定后端为 Java 17 + Spring Boot 3 + MyBatis + MySQL 8。本机 JDK 17.0.10 与 MySQL 8.4.13 已具备，Maven 与 MySQL 实例尚待配置，详见[环境说明](docs/environment.md)。后端代码在 `src/backend/`，默认使用 H2 内存库，可直接启动骨架；MySQL 配置见 [src/backend/README.md](src/backend/README.md)。

前端原型不依赖后端，用一个静态服务器即可运行（见下节）；仓库不包含 Python/uv 工程文件，预览用 JDK 18+ 自带的 `jdk.httpserver`。

## 运行原型

在项目根目录执行：

```powershell
java -m jdk.httpserver -p 8123 -d "$PWD\src\frontend"
```

打开 `http://127.0.0.1:8123/`。页面使用原生 ES Modules，必须通过 HTTP 访问，不能直接双击 `index.html`。该静态服务器由 JDK 18+ 自带（本机默认 `java` 为 21.0.10），仅用于本地预览。

体验账户：

- 购票用户：`chen.yu@railflow.cn` / `railflow123`
- 管理员：`admin@railflow.cn` / `admin123`

登录弹窗也提供“快速进入”入口。演示数据保存在浏览器 `localStorage`；访问 `http://127.0.0.1:8123/?reset=1` 可恢复初始数据。按住 Alt 点击“确认支付”或“确认退票”可查看失败状态。

## 运行后端骨架

后端在 `src/backend/`，默认使用 H2 内存库，无需 MySQL：

```powershell
cd src/backend
mvn spring-boot:run
```

打开 `http://127.0.0.1:8080/api/health`。需要 Maven 3.9+；MySQL profile、数据库脚本与目录说明见 [src/backend/README.md](src/backend/README.md)。

## 中间产物

项目根目录的 `output/` 用于存放导出、构建等中间产物和临时文件，不纳入版本控制；`PPT/` 是 PPT 构建工作区，同样不纳入版本控制。

## 功能范围

第一版支持账户与乘车人管理、直达车次查询、锁座和模拟支付、订单管理、取消、超时与模拟退票，以及车次管理和操作记录。

每单一名成人、一个席位、一种席别，只销售直达全程票，使用测试数据。候补、换乘、改签、多人订单及真实铁路和银行接入不在第一版范围内。
