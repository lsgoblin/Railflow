# RailFlow

RailFlow: A Railway Ticket Booking and Order Management System

RailFlow 铁路车票预订与订单管理系统，覆盖车次查询、下单锁座、模拟支付、订单管理、取消与退票。

## 当前状态

已完成可运行的前端原型，覆盖车次查询、地图选站、登录、乘车人管理、下单锁座、模拟支付、订单管理、取消、超时、退票及管理员车次与操作记录页面。原型使用浏览器本地存储模拟数据与业务状态，无需后端即可独立运行。

## 开发方式

项目采用敏捷开发，通过短迭代尽快形成可演示的最小功能闭环，再根据验证和反馈逐步优化。项目构想、需求设计和实现随迭代同步更新。

当前原型代码统一放在 `src/`，无需构建步骤。

## 目录

```text
.
├─ docs/
│  ├─ initial/              # 原始任务书、项目构想
│  ├─ design/               # 基本需求及后续设计
│  ├─ management/           # 开发方式、后续任务分配和迭代记录
│  └─ environment.md        # 环境检查和初始化说明
├─ src/                     # 后续应用源码
├─ log/                     # 初始化、运行和调试日志
├─ .python-version          # 原型静态服务器用的 Python 版本
├─ pyproject.toml           # 原型静态服务器环境元数据
├─ uv.lock                  # 原型静态服务器环境锁文件
└─ README.md
```

## 文档入口

- [文档分类](docs/README.md)
- [项目构想](docs/initial/idea.md)
- [基本功能需求](docs/design/requirements.md)
- [敏捷开发与项目管理](docs/management/README.md)
- [环境检查](docs/environment.md)
- [日志说明](log/README.md)

## 开发环境

设计已定后端为 Java 17 + Spring Boot 3 + MyBatis + MySQL 8。本机 JDK 17.0.10 与 MySQL 8.4.13 已具备，Maven 与 MySQL 实例尚待配置，详见[环境说明](docs/environment.md)。

前端原型不依赖后端，用一个静态服务器即可运行（见下节）；`.venv/` 仅为此保留，未安装业务依赖。

## 运行原型

在项目根目录执行：

```powershell
.\.venv\Scripts\python.exe -m http.server 8123 --directory src
```

打开 `http://127.0.0.1:8123/`。页面使用原生 ES Modules，必须通过 HTTP 访问，不能直接双击 `index.html`。

体验账户：

- 购票用户：`chen.yu@railflow.cn` / `railflow123`
- 管理员：`admin@railflow.cn` / `admin123`

登录弹窗也提供“快速进入”入口。演示数据保存在浏览器 `localStorage`；访问 `http://127.0.0.1:8123/?reset=1` 可恢复初始数据。按住 Alt 点击“确认支付”或“确认退票”可查看失败状态。

## 中间产物

`D:\test\RailFlow\output`（项目根目录的 `output/`）用于存放地图数据转换、导出、构建等中间产物和临时文件，不纳入版本控制。

## 功能范围

第一版支持账户与乘车人管理、直达车次查询、锁座和模拟支付、订单管理、取消、超时与模拟退票，以及车次管理和操作记录。

每单一名成人、一个席位、一种席别，只销售直达全程票，使用测试数据。候补、换乘、改签、多人订单及真实铁路和银行接入不在第一版范围内。
