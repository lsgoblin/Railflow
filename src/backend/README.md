# RailFlow MVP 后端

Java 17 / Spring Boot 3.3.5 / MyBatis 3.0.4 / MySQL 8.4.13。实现 [MVP 数据与接口契约（MVP-C1.2）](../../docs/design/mvp-contract.md) 的固定 GTFS 整包导入与只读查询/几何服务，对应任务 [20261118-07](../../tasks/20261118-tasks.md#20261118-07) 与 [20261118-08](../../tasks/20261118-tasks.md#20261118-08)。

后端提供固定包整包导入、站点与直达查询、停站详情、区间几何和导入记录。`/api/replay` 另提供全量城市目录、有序城市历史规划和同站换乘。

## 1. 目录

```text
src/backend/
├── pom.xml                        # artifact 固定为 target/railflow-backend.jar
└── src/main/
    ├── java/com/railflow/
    │   ├── RailFlowApplication.java
    │   ├── common/                # 参数校验、统一错误体与错误码（契约 §8）
    │   ├── importer/              # CSV 解析、固定包校验、导入、命名锁、CLI 错误码
    │   ├── cli/                   # schema / import 两个一次性命令
    │   ├── geometry/              # 顺序投影与区间裁剪算法（契约 §7）
    │   ├── rail/                  # 铁路基础查询、日期回放、区间几何服务及 DTO、Mapper、查询行
    │   ├── places/                # 高德普通地点查询
    │   ├── ai/                    # AI 意图解析、对话补问和铁路回合
    │   └── web/                   # 静态资源配置与 JSON 字符集过滤器
    └── resources/
        ├── application.yml / application-{schema,import,supplement,web}.yml
        ├── db/migration/V1__mvp_schema.sql   # 迁移 1，14 张表
        ├── db/migration/V2__accounts.sql     # 账号表
        ├── db/migration/V3__saved_itineraries.sql  # 行程与请求回执
        ├── db/migration/V4__rail_geometry_supplement.sql  # 版本化补充轨迹
        ├── db/migration/V5__attraction_favorite.sql  # 账号收藏关系
        ├── db/migration/V6__rail_budget.sql         # 共享铁路额度
        ├── db/migration/V7__agent_history.sql       # 账号会话与逐轮消息
        └── logback-spring.xml                 # 日志走 stderr，stdout 只留 JSON 摘要
```

## 2. 前置环境

| 项 | 要求 | 本机实测 |
| --- | --- | --- |
| JDK | 17 | `C:\Program Files\Java\jdk-17`（17.0.10）；PATH 默认是 21，**必须显式设置 `JAVA_HOME`** |
| Maven | 3.9+ | `.local/tools/apache-maven-3.9.9`（不在 PATH；本地仓库 `.local/.m2/repository`） |
| MySQL | 8.x，仅本地专用实例 | 127.0.0.1:3307，库 `railflow_mvp_dev` / `railflow_mvp_test`，账号仅两库权限 |
| 固定包 | `gtfs-20261116-085531` | `.local/data/gtfs-20261116-085531.zip`，73,465,159 B，SHA-256 `4D60E725…9666D` |

连接值只经私有加载器注入**当前 PowerShell 进程**，不写入代码、台账、交接或日志：

```powershell
Set-ExecutionPolicy -Scope Process -ExecutionPolicy Bypass -Force
. 'D:\test\RailFlow\.local\mysql\load-env.ps1' -Database dev    # 测试库用 -Database test
```

`DB_URL`/`DB_USERNAME`/`DB_PASSWORD`（以及 `DB_TEST_URL`）由加载器导出；每个新 shell 都要重新加载。需要 mysql CLI 时把密码放进临时进程环境 `MYSQL_PWD` 并在 `finally` 移除，不放命令行参数。

### 本机多实例启动

在本机仓库根目录，确认 3307、8080、8081、5005 和 18087 均空闲后运行 `./.local/start.ps1`。若本机 3307 已启动且三个 Web 实例均已停止，用 `./.local/start.ps1 -WebOnly`。该私有脚本仅适用于已配置的本机，依赖 `.local/mysql/my.ini` 和 `.local/apps/<端口>.jar`，仅监听回环地址。8081 使用 5005 调试，18087 保留本机收藏联调参数。检查 `.local/logs/` 和各端口的 `/api/rail/context` 确认就绪。

构建不会更新正在运行的实例。需升级时先停止目标实例，备份该端口的 JAR，核对版本后用可执行包替换。新环境按下文构建及启动，不复制本机凭据。

## 3. 构建

```powershell
$env:JAVA_HOME='C:\Program Files\Java\jdk-17'
$mvn='D:\test\RailFlow\.local\tools\apache-maven-3.9.9\bin\mvn.cmd'
& $mvn -o -Dmaven.repo.local=D:/test/RailFlow/.local/.m2/repository `
       -f D:/test/RailFlow/src/backend/pom.xml package
# 产物：src/backend/target/railflow-backend.jar（约 25.5 MB）
& $mvn ... test      # 含城市行程排序、同站换乘及源异常回归
```

离线构建依赖 `.local/.m2/repository` 中已有依赖；`mvn clean` 需要的插件未缓存，删产物请直接删 `target/` 下文件。

## 4. 运行

完整恢复固定包及 2,611 趟补充轨迹见[数据恢复说明](../../data/README.md)。V4 按 dataset_id、trip_id 存储补充轨迹，保留原始 GTFS。启动新版 Web 前须应用 V4。地图接口优先读取 GTFS，缺失时按同版车次读取补充轨迹，返回裁剪区间和 sourceType。

普通 Web 启动不会自动建表、下载或导入。`schema` 与 `import` 必须先取得命名锁，且所有写入、校验、清理和激活都在**同一物理 JDBC 连接**上完成。

```powershell
$java='C:\Program Files\Java\jdk-17\bin\java.exe'; $jar='D:\test\RailFlow\src\backend\target\railflow-backend.jar'

# 1) 迁移 1–4（幂等，不覆盖未知结构，保留既有 active 指针）
& $java -jar $jar --spring.profiles.active=schema --spring.main.web-application-type=none

# 2) 固定包整包导入（一次性；参数不可绕过固定 release 与哈希）
& $java -jar $jar --spring.profiles.active=import --spring.main.web-application-type=none `
  --railflow.import.file=D:\test\RailFlow\.local\data\gtfs-20261116-085531.zip `
  --railflow.import.version=gtfs-20261116-085531 `
  --railflow.import.expected-sha256=4D60E72512C4595B516A5E13BE41235C87620A1C39D38FD2310E1094A5D9666D

# 3) 只读 API + 同源前端（默认 8080，可用 SERVER_PORT 覆盖）
& $java -jar $jar --spring.profiles.active=web
# 前端目录缺省为工作目录下的 src/frontend；从其他目录启动时显式指定：
#   --railflow.frontend.dir=D:/test/RailFlow/src/frontend
```

`web` profile 把 `src/frontend` 挂到同源静态路径（`/` 转发到 `index.html`），页面与 `/api/rail/**` 同源，保持 ES Modules 无构建。`schema`、`import`、`supplement` 和 `account-create` 均为非 Web 进程，不挂载静态文件。

<a id="预建账户与身份接口"></a>

### 自主注册、预建账户与身份接口

访客可在登录框选择“注册账号”。按[注册契约](../../docs/design/mvp-contract.md#普通用户自主注册)，账号去首尾空白后 3～32 码点，仅汉字、英文字母、数字、`_`、`-`，区分大小写；密码原样至少 8 码点、至多 72 个 UTF-8 字节、非纯空白。界面确认密码，成功后只预填账号，需输入密码登录。注册复用 V2 的 BCrypt 哈希及账号名唯一索引，不新增迁移。以下 CLI 仍可预建账号，原登录规则不变。

仅在已获授权的库按上面的 `schema` 初始化或升级，当前为 `migration=7`。Web 启动不执行迁移。[账号行程接口](../../docs/design/saved-itineraries.md)使用同源 Session。实库测试须在独立进程加载已激活固定 GTFS 的 `railflow_mvp_test` 环境。`RAILFLOW_TEST_REGISTER=1` 启用 `RegistrationDatabaseTest`（同名并发）和 `RegisteredFavoritesTest`（真实收藏表，模拟地点核验）；`RAILFLOW_TEST_ITINERARIES=1` 与 `RAILFLOW_TEST_CHATS=1` 分别启用行程与会话回归。测试仅清理自建数据。浏览器待办检查见 `tests/registration-check.html`，该页使用模拟认证，不代替实库联调。

```powershell
$accountName = Read-Host '账号'
& $java -jar $jar --spring.profiles.active=account-create "--railflow.account.name=$accountName"
```

在密码提示处输入密码。非交互运行可由调用方通过进程环境变量 `RAILFLOW_ACCOUNT_PASSWORD` 供给并在退出后清除。账号最多 64 字符，去首尾空白后区分大小写。密码原样校验，允许 1–72 个 UTF-8 字节。重复账号返回 `ACCOUNT_EXISTS`，退出码 2。运行摘要仅输出结果或错误码。应用保留 BCrypt 哈希。

| HTTP 接口 | 成功 | 主要错误 |
| --- | --- | --- |
| `POST /api/auth/register`，同源 Origin，JSON `{ "account": "…", "password": "…" }` | 201，`{ "account": "…" }`，不改变 Session，禁止缓存 | 422 `VALIDATION_FAILED`、409 `ACCOUNT_EXISTS`、403 `FORBIDDEN`（非同源或已登录）、503 `DATABASE_UNAVAILABLE` |
| `GET /api/auth/session` | 200，`{ "id": "…", "account": "…" }` | 401 `AUTH_REQUIRED`。为浏览器的访客回合建立独立 Session。 |
| `POST /api/auth/login`，JSON `{ "account": "…", "password": "…" }` | 200，本人身份与新 Session Cookie | 401 `INVALID_CREDENTIALS`，422 `VALIDATION_FAILED`，403 `FORBIDDEN` |
| `POST /api/auth/logout` | 204，服务端 Session 失效 | 403 `FORBIDDEN` |

登录和退出要求与服务请求一致的 `Origin`（协议、主机和端口）。Session Cookie 使用 HttpOnly、SameSite=Lax 及 Cookie-only 跟踪，空闲超时默认为 30 分钟。对外通过 HTTPS，确保应用识别为 HTTPS 请求并发送 Secure Cookie。为私有资源用 Session 取得用户 ID，读写条件同时带资源 ID 和属主 ID。不存在或不属于当前账号的对象统一返回 404。规划师运行中的请求状态按账号或独立访客 Session 与请求 ID 组合隔离，取消未知 ID 只记录当前身份自己的提前取消。

`/api/replay/cities`、`/api/replay/cities/{cityId}`、`/api/replay/locations` 查询全量目录，`POST /api/replay/plans` 生成行程。新规划仅需出发日期，referenceDate 省略时等于出发日。目录种子随 JAR 发布，首次查询与已激活 GTFS 的全部站码对账，初始化完成后按数据集缓存。规划首次调用加载同一数据集的停站和开行日历，复用现有 schema 和导入产物。参数、示例和归属来源见 [城市行程历史回放](../../docs/design/city-replay.md)。

### 开行规律与日期范围

按[日历契约](../../docs/design/service-calendar.md)查询。Web 按激活数据集构建只读内存日历，无需导出或迁移。当前包的 2027-01-31 到 02-13 可使用模拟开行。查询停站和轨迹时沿用车次始发服务日。新包未经核验只提供原始日历。

在仓库根目录配置与 Web 相同的数据库环境后，可导出全量规则和逐趟关联，再用 PowerShell 对比两次独立导出。

```powershell
java -jar src/backend/target/railflow-backend.jar --spring.profiles.active=calendar
./scripts/compare-calendars.ps1 -Previous $oldSnapshot -Current $newSnapshot | Group-Object Status
```

快照默认写入 `.local/data/calendars/<包摘要>-cycle-1.json`，可通过 `--railflow.calendar.dir` 指定目录。同版原子替换，文件不参与线上查车。pattern 从 anchor 开始重复，1 表示有记录。对比只在唯一匹配的同名、同站序与累计时刻车次上核验新包可靠期内的旧推算，Days 为核验日数，Extra、Missed 为多报和漏报。Days 为零时无可比较日期。Geometry 标记需要复核的关联，不复制轨迹。

### 前端与 AI 联调

前后端需使用同一版本。`/tests/service-calendar-check.html` 检查日期与回放；`/tests/agent-check.html` 用真实页面和模拟请求检查只读对话。旧 `/tests/ai-turn-check.html` 和 `/api/ai/*` 只供迁移核对或未迁出的业务使用，不是对话回退入口。

#### Pi 只读对话（可选）

有具体推荐且预算允许时，同一隔离 Pi 在选择核实后增加一次无工具的建议生成，计入原有六次总派发和 128 KiB 请求上限。表达失败不重试、不改条件。离线验证使用 `RAILFLOW_TEST_PI=1` 和 `AgentLoopTest`，只连接回环模拟模型，检查无工具表达、预算耗尽的同次正文及超时。实际云端调用另需授权与限量。

正文由 Pi 生成，服务端核对候选和行内事实，再将同一正文发给页面并保存。同步部署 `agent/v2`、后端和原生页面，回退也应成套恢复。不要把新旧资源混用。`delivered.model.claim.*` 表示有未核准句子被删除，需人工检查语意是否仍完整；只留有方案不代表回答合格。验收时新访客分场，串行走真实入口，先核对共享额度及模型预留槽，再看用户可见原话、卡片站对和来源、真实派发及历史重开，别仅以终态统计判定质量。提醒：当前对话没有实时景点查询能力。

使用「旅行智能体」前在目标测试库用新版 `schema` 确认 `SCHEMA_READY`、`migration=7`。V7 只新增 `agent_chat` 和 `agent_message`，账号历史保存至删除，访客仅存于当前 Session，登录前不自动迁移。页面打开最近会话，点击「历史会话」检索、改名、删除和切换；冲突时重新打开最新会话，不自动重放。超期余票可按区间、方案、批次刷新，不调用 Pi。旧服务仍在使用已有 jar 时，不要在该目录 `package` 或 `clean`；测试可用 `test`，另行构建需使用独立产物路径和回环端口、不同 Cookie 名。两个实例共用同一 Key 时不得再为第三实例配置该 Key。

`RAILFLOW_AGENT_DIR` 仍指向 `agent`，当前协议只读 `v2/` 下的系统提示、铁路 Skill 和扩展；根目录旧资源仅供已启动的首版进程读取。新协议不回退到旧决策。`RAILFLOW_TEST_CHATS=1` 仅在确认数据库为 `railflow_mvp_test` 并完成 V7 后使用，`-Dtest=ChatDatabaseTest,TripMemoryTest,AgentBoundaryTest,AgentInventoryTest,AgentRailServiceTest` 测试账号隔离、修订、结构化上下文及票态。浏览器离线复验入口为 `src/frontend/tests/agent-check.html?map=offline&terrainPilot=off`，使用模拟数据，不请求真实铁路或云模型。

每轮会重新读取资源，部署和回退必须将对应版本的后端与 `agent/v2` 成套隔离。串行复验[核心对话](../../docs/design/railflow-agent.md#6-核心复验对话)时，检查 `AgentController` 的 INFO 摘要：`outcome` 是终态，`checkpoint` 定位 `model.*` 输出、`receipt.*` 引用、`business.*` 业务条件或 `state.*` 提交；`tool_arguments` 是传入工具的条件无效。`models`、`tools` 为本轮计入预算的派发次数，`bytes` 为累计模型请求字节（不是 token 数），`batches` 是查车回执数。铁路上游调用另按 `rail ... call` 及共享计数核对，缓存命中不等于上游调用。不要开启请求体、模型原文、RPC、认证头或数据库参数日志。失败轮原话只在有界上下文中供续聊，不自动重试；实测要核对历史中实际提交的条件与区间，不能仅统计 result。

`DATE_REQUIRED` / `DESTINATION_REQUIRED` 表示缺出发日依据 / 缺停留后的终点，`ALREADY_REQUESTED` 表示未重复查询。这些通知消耗工具预算，但没有此次铁路调用或新回执。更新后同时部署原生前端并刷新页面，核对工具进度和历史焦点；过期后分别检查单段、方案和全批刷新，订单写入不在此入口范围内。

准备已核验的 Node v24.10.0 和 `@earendil-works/pi-coding-agent` 1.6.1；不使用包装脚本、不读取个人配置。不安装依赖。以功能树根目录为工作目录，按上文设置 JDK17、数据库与铁路环境、打包，然后在 PowerShell 中指定已安装的绝对路径：

```powershell
$jar = (Resolve-Path .\src\backend\target\railflow-backend.jar).Path
$env:RAILFLOW_PI_NODE = (Get-Command node.exe).Source
$env:RAILFLOW_PI_CLI = "$env:APPDATA\npm\node_modules\@earendil-works\pi-coding-agent\dist\bundle\cli.js"
$env:RAILFLOW_AGENT_DIR = (Resolve-Path .\agent).Path
$env:RAILFLOW_PI_WORK = "$pwd\output\pi-work"
& $java -jar $jar --spring.profiles.active=web --server.address=127.0.0.1 --server.port=0
```

只在本人可写的私有目录运行；隔离目录不得置于静态资源目录。按启动日志端口访问 `http://127.0.0.1:<端口>/`，不要用代理公开。Spring 从进程环境或工作目录 `.env` 读取 `DEEPSEEK_API_KEY`，环境优先；若另有本机受信配置可用 Spring `--spring.config.additional-location=file:<本机绝对路径>/.env[.properties]` 指向原文件，不复制凭据。Pi 对话只走官方 `https://api.deepseek.com/chat/completions` 与 `deepseek-flash`；`DEEPSEEK_BASE_URL` / `DEEPSEEK_MODEL` 仅影响[迁移旧入口](../../docs/design/ai-intent.md)。一个服务实例内全部模型调用共享 2 个并发名额，勿用同 Key 并行启动第二个实例或其他客户端。Pi 进程只持有本轮回环令牌。云端接收本次输入、有限历史问答、铁路规则和必要工具结果，不发送手动行程、登录信息或密钥正文。请勿在对话输入隐私或凭据。

缺少上述配置或版本不符只会停用对话，普通业务仍可用。先试不带日期的跨城请求，再补出发日。结果只展示，不采用或保存，手动查车独立。`RAILFLOW_TEST_PI=1` 配合上述四个路径运行 Maven `-Dtest=AgentLoopTest test` 可验证真实 Pi、模拟模型/铁路与卡流超时，无需真实 API 或 DB；未设置时跳过。详见[接口与安全契约](../../docs/design/pi-agent.md)。

普通地点查询为 `GET /api/places?q=地点名`。启动 Web 进程前在环境中设置 `AMAP_WEB_SERVICE_KEY`，使用有 v3 关键字搜索权限的高德 Web 服务 Key。已有底图用的 JS API Key 配置与此独立。根据账户配置核对服务端出口 IP 白名单和调用额度。缺少 Web 服务 Key 时返回 `PLACE_SEARCH_NOT_CONFIGURED`，本地城市、站点和历史行程仍可用。字段与错误见[普通地点查询接口](../../docs/design/design-spec.md#普通地点查询接口)。

规划按可衔接候选的全程换乘数推荐，分段直达可续程时仍比较可能减少全程换乘数的方案。参考和回放时刻统一使用固定北京时间 `UTC+08:00` 和 24 小时制。站内到发或相邻站时序矛盾的区间不用于乘车和换乘，既有 MVP 停站详情保留固定包原值。更新城市归属种子或规划代码后，重新构建并启动 Web 进程即可加载。

```powershell
$plan = @{
  datasetVersion = 'gtfs-20261116-085531'
  departureDate = '2026-11-23'
  minimumTransferMinutes = 30
  nodes = @(@{cityId='110000'}, @{cityId='320100'}, @{cityId='310000'})
} | ConvertTo-Json -Depth 4
Invoke-RestMethod http://127.0.0.1:8080/api/replay/plans -Method Post -ContentType 'application/json' -Body $plan
```

stdout 只有一行 JSON 摘要，日志在 stderr。退出码：`0` 成功/NOOP，`2` 输入或包校验失败，`3` 锁冲突，`4` 数据库/结构失败，`5` 其他运行失败。错误码另有 `PACKAGE_HASH_MISMATCH`、`PACKAGE_CONTENT_INVALID`、`DATASET_HASH_CONFLICT`、`SCHEMA_NOT_READY`、`IMPORT_IN_PROGRESS`、`IMPORT_INTERRUPTED`、`DATABASE_UNAVAILABLE`。

导入行为：

- 先核对固定 release 名与 ZIP SHA-256，再核对九个文件的表头、固定数据行数与解压字节哈希；任一不符即失败，不写库。
- 已存在同版本同哈希且 ACTIVE → `NOOP`，不重复写数据。
- 同名版本不同哈希 → `DATASET_HASH_CONFLICT`，不覆盖。
- 新版本按 `dataset_version_id` 分批写入（每批 1,000 行，每 20 批提交），全部校验通过后在短事务内锁定 `dataset_active` 单例行并原子切换指针、置 ACTIVE。
- 失败或中断只影响未激活版本；下次导入会先把遗留 `IMPORTING`/`VALIDATING` 流水登记 `INTERRUPTED`、清理其非 active 数据再重试。无 active 版本时接口返回 503 `DATASET_NOT_READY`。
- 连接仍可用时的普通 SQL 失败会写为 `FAILED` 并记录 `finished_at`/`error_code`（不再留假“导入中”）；真正断连只终止本次 attempt，不换连接续写。
- **已知源时刻异常门禁（MVP-C1.2 §3.1，任务 15 选 A）**：固定包有 193 条 `arrival_seconds > departure_seconds` 的源记录（192 个车次），原值不改，但只在**完整集合与版本化清单精确匹配**时允许激活——身份 `(tripId, stopSequence, stopId)` 加两项原始时刻字符串逐条比对；少一条、多一条、重复、改键或改原值、清单 SHA-256 不符，一律 `PACKAGE_CONTENT_INVALID` 且不激活、保留旧 active。清单为 classpath 资源 `gtfs/gtfs-20261116-085531-time-anomalies.json`（SHA-256 `2D0EF97E…2BC2B4`，与 `docs/design/fixtures/` 同字节）。三个固定样例均不在该清单内。
- **完成流水的可追溯报告**：SUCCEEDED 与 NOOP 的 stdout JSON 与 `dataset_import_run.report_json` 都带 `validationPolicy:"MVP-C1.2"`、`sourceAnomalyManifestSha256`、非空 `warnings`（至少含“193 条/192 个车次、原值未修正”摘要）；`report_json` 另存 `knownSourceAnomalies` 完整 193 条（按 tripId 二进制序/stopSequence）。
- **NOOP 审计**：同包重复导入不再直接返回空警告 NOOP，而是先分别核对固定 ZIP 与当前 active 库的异常集合，再追加一条携带新政策、清单与警告的 NOOP 流水；active 指针与业务行数不变，旧流水不覆写。

`schema` 的结构校验：`CREATE TABLE IF NOT EXISTS` 会静默保留结构不同的既有表，因此迁移 1 只有在 **14 张表及必需列全部匹配** 时才登记 `schema_version`：InnoDB 引擎、列类型/长度/可空性、标识列 `utf8mb4_bin` 排序规则、所有字符列的 `utf8mb4` 字符集、主键、必需索引/唯一键，以及状态 CHECK 约束的**表达式**（同名但允许值集合不同也拒绝，比较前归一化字符集前缀、转义引号、反引号、大小写与空白）。否则输出 `SCHEMA_NOT_READY` 并列出缺失/不兼容项，不登记迁移成功、不覆盖未知表（见 §10）。

## 5. 只读 API

前缀 `/api/rail`，无登录；响应 `application/json;charset=UTF-8`；失败统一 `{"error":{"code":"…","message":"…"}}`。所有 ID 区分大小写，参数需 URL 编码。

| 方法/路径 | 参数 | 说明 |
| --- | --- | --- |
| `GET /context` | — | 数据集、北京时间 `today`、`serverTime`、`calendar` 可靠与可规划末日、分级数量。旧版默认参考日仅用于兼容 |
| `GET /stations` | `datasetVersion`、`q`(1–64)、`offset`(≥0)、`limit`(1–100，默认 50) | 站名或 `stop_id` 字面包含；按 `stop_id` 升序；未命中为 200 空列表 |
| `GET /trips` | `datasetVersion`、`fromStopId`、`toStopId`、`referenceServiceDate` | 同车次直达；按发车秒、`trip_id`、上下车站序稳定排序，全量不截断 |
| `GET /trips/{tripId}/stops` | `datasetVersion`、`referenceServiceDate` | 全趟停站、原始时刻与完整日期时间；当日未开行 409 |
| `GET /trips/{tripId}/geometry` | `datasetVersion`、`referenceServiceDate`、`fromStopId`、`toStopId`、`boardSequence`、`alightSequence` | 所乘区间折线；不可用时 200 + `status=UNAVAILABLE` |
| `GET /datasets/{datasetVersion}/imports` | `offset`、`limit`(1–100，默认 50) | 当前 active 版本的脱敏导入流水 |

错误：422 `VALIDATION_FAILED`/`SAME_STATION`/`DATE_OUTSIDE_COVERAGE`/`SEGMENT_ORDER_INVALID`；404 `DATASET_NOT_FOUND`/`STATION_NOT_FOUND`/`TRIP_NOT_FOUND`；409 `DATASET_NOT_ACTIVE`/`SERVICE_NOT_RUNNING`；503 `DATASET_NOT_READY`/`DATABASE_UNAVAILABLE`；500 `INTERNAL_ERROR`。`/trips` 无结果时 200 且 `emptyReason` 为 `NO_DIRECT_TRIP`（无顺序正确的站对）或 `NO_SERVICE_ON_DATE`（有站对但参考日不开行）。

MVP-C1.2 起 `Dataset` 与 `ImportRun` 各带必有 `warnings:string[]`：`/context.dataset.warnings` 对该固定版本始终给出已知源异常摘要；`/datasets/{v}/imports` 的 `items[].warnings` 取各自 `report_json` 中的警告，历史/无警告流水返回 `[]`——空数组**不能**推断时刻正确。逐车次/停站/几何 DTO 字段与排序不变。

### 示例

```powershell
$v='gtfs-20261116-085531'; $d='2026-11-16'; $b='http://127.0.0.1:8080/api/rail'
Invoke-RestMethod "$b/context"
Invoke-RestMethod "$b/stations?datasetVersion=$v&q=%E5%8D%97%E4%BA%AC%E5%8D%97"   # 南京南
Invoke-RestMethod "$b/trips?datasetVersion=$v&fromStopId=NKH&toStopId=AOH&referenceServiceDate=$d"
Invoke-RestMethod "$b/trips/240000T2971H/stops?datasetVersion=$v&referenceServiceDate=$d"
Invoke-RestMethod "$b/trips/240000G53106/geometry?datasetVersion=$v&referenceServiceDate=$d&fromStopId=VNP&toStopId=NKH&boardSequence=1&alightSequence=10"
```

关键响应片段（实测）：

```json
{"stopId":"NKH","stopName":"南京南","longitude":118.7930520,"latitude":31.9707970,"coordinateSystem":"WGS84","locationType":0}
{"tripId":"240000T2971H","trainName":"T297","shapeId":"shape-287","boardSequence":1,"alightSequence":8,
 "to":{"stopId":"HBB","stopName":"哈尔滨","arrivalTime":"26:06:00","arrivalSeconds":93960,
       "arrivalDateTime":"2026-11-17T02:06:00+08:00","arrivalDayOffset":1}}
{"status":"READY","coordinateSystem":"WGS84","accuracy":"APPROXIMATE","method":"ORDERED_PROJECTION_200M_V1",
 "fromDistanceMeters":140.489,"toDistanceMeters":42.728,"points":[[116.3733862,39.862472], "..."]}
```

### 收藏服务注册

Web profile 自动注册 FavoriteController、Favorites 和 MyBatis FavoriteMapper。Web 启动不会建表。schema profile 执行 V5 建立空的 attraction_favorite 表并核对账号外键、主键和分页索引，重复运行保留已有记录。服务读取激活数据集的城市目录。非 Web profile 不加载这组三个组件。

先运行 schema 安装 V5。Web 服务从进程环境或工作目录中未纳入 Git 的 .env 读取 AMAP_WEB_SERVICE_KEY，有效配置将装配高德 ID 详情核验器。核对[授权与使用条件](../../docs/design/attraction-favorites.md#启用约束)后，在对应环境设置 railflow.favorites.retention-approved=true 并重启。默认值 false。缺少批准或 Key 时合法请求返回 503，不访问收藏表。启用后列表及状态只读本地数据，新增和按需详情调用 /v3/place/detail。上游失败不写入，保留已有收藏。

## 6. 坐标系与几何

- 数据库、服务端匹配和 HTTP 全部使用 **WGS84**（`coordinateSystem:"WGS84"`，`shapes`/`stops` 原始坐标，精度 1e-7）。
- WGS84 → GCJ-02 的转换**只在前端高德适配器做一次**（契约 §1）。后端不做坐标转换，前端若收到 WGS84 不能再按“已转换”处理，也不能重复转换。
- 几何按契约 §7：读同版本 `shape_id` 有序点 → 去相邻重复点 → 球面累计 `s` → 站点投影到每条线段取局部极小候选（200 m 阈值，同一 `s` 去重）→ 全趟站序前向/后向可达性筛可行链 → 两端候选唯一且 `sFrom < sTo` 才 `READY`，否则 `UNAVAILABLE` 并给出 `reason`（`NO_SHAPE`/`INVALID_SHAPE`/`INVALID_STATION_COORDINATE`/`BOUNDARY_UNRESOLVED`/`BOUNDARY_AMBIGUOUS`）。不按停站下标切点、不补直线、不画到后续终点。
- 端点为投影近似位置（`accuracy:"APPROXIMATE"`，站点到折线 1–141 m）；真实铁路走向仍需在真实底图逐段核对。

## 7. 实测结果（2026-11-18，作者自测）

| 项目 | 结果 |
| --- | --- |
| 迁移 1 | 14 张表；重复执行幂等，active 指针保留 |
| 首次整包导入 | `SUCCEEDED`，75.0 s（wall 78.7 s），九文件合计 **4,778,140** 行（1+23,041+1+11,806+4,612,246+109,793+3,180+6,266+11,806）全部吻合，版本激活 |
| 存储规模 | InnoDB 344.4 MB（`shapes` data 318.8 MB、`stop_times` 22.6 MB + 索引 7.9 MB；information_schema 估算，统计时间 2026-11-18T06:06:53Z） |
| 同包重复导入 | `NOOP` ×3，行数不变，0.37–0.44 s |
| 损坏包 | exit 2 `PACKAGE_HASH_MISMATCH`；test 库 active 基线下指针/行数不变 |
| 命名锁冲突 | exit 3 `IMPORT_IN_PROGRESS` |
| 强杀中断（test 库） | 版本/流水 IMPORTING、active 为空、shapes 部分 1,040,000 行；接口 503/409；重试登记 `INTERRUPTED` 后成功激活 |
| 同名异哈希 | exit 5 `DATASET_HASH_CONFLICT` |
| 三样例 | G7179 224 点 61.143/112.702 m；G531 700 点 140.489/42.728 m（止于南京南）；T297 1248 点 17.470/1.002 m（止于哈尔滨，26:06:00→次日 02:06） |
| 已知源异常门禁（C1.2） | 首次导入：DB 异常集合 193 条/192 车次与清单一致后激活；SUCCEEDED 报告含 `validationPolicy=MVP-C1.2`、清单哈希、193 条清单与 2 条警告 |
| NOOP 审计（C1.2） | dev 同包重导：run 8 为 NOOP、policy/清单/193 条/1 条警告齐全，指针=1、`shapes` 4,612,246、旧流水未覆写；历史 NOOP 流水 `warnings=[]` |
| 两处 HTTP 警告 | `/context.dataset.warnings` 与 `/imports.items[].warnings` 均可见；旧流水返回 `[]` |
| 单元测试 | 44 项通过（几何 9、累计时刻 4、CSV/字段 8、schema 结构校验 15、已知源异常 8） |

## 8. 已知源数据异常（MVP-C1.2 已裁决：原值保留 + 限定激活 + 公开警告）

固定包 `stop_times.txt` 有 **193 条**记录到达时刻晚于发车时刻（192 个车次；源数据把到达多加 24 h，例如 `02000K706610` 第 9 站到达 `47:53:00`、发车 `24:15:00`；也有仅逆序 6 分钟的 `95000T957200` seq7 `31:11:00/31:05:00`）。任务 15 由用户拍板采用 **A**：不归一化、不改写源值、不删车次/停站，只在完整集合匹配版本化清单时允许激活并公开警告（契约 [MVP-C1.2 §3.1](../../docs/design/mvp-contract.md)）。

- 清单：`docs/design/fixtures/gtfs-20261116-085531-time-anomalies.json`（193 条/192 车次，SHA-256 `2D0EF97E…2BC2B4`），同字节打包为 classpath 资源；逐条核对身份与两项原始时刻，缺失/增加/重复/改动/哈希不符均拒绝激活。
- 报告：SUCCEEDED 与 NOOP 的 stdout 与 `report_json` 带 `validationPolicy`、清单哈希与非空 warnings；`report_json` 另存完整 193 条。
- 公开：`Dataset.warnings` 与 `ImportRun.warnings`；`/context` 与 `/imports` 可见。警告只表示“源时刻含已知异常”，不表示时刻可衔接或当前可售；几何 `READY` 仅表示源关联与区间边界匹配，不证明时刻正确。
- 三个固定样例（G7179/G531/T297）均不在清单内，预期不变。11/19 界面在版本/来源区域就近显示提示，逐车次展示原始参考值。

## 9. 未覆盖与接入注意

- 几何端点为 200 m 容差内的投影近似，`READY` 只表示源关联与区间边界匹配；真实铁路走向仍以真实底图逐段核对为准，不能把 `READY` 当作时刻正确或当前开行。
- 11/19 已接前端与真实高德底图：`web` profile 同源挂载 `src/frontend`；`api.js` 默认 live、失败不静默回退夹具；`app.js` 启动读 `/context`；`map.js` 仍只做一次 WGS84→GCJ-02，底图失败时隐藏轨迹并保留文字结果。
- 未做并发查询压力测试；命名锁只覆盖导入互斥。本轮无账号/属主逻辑，后续用户接口须另加 Session 与属主校验。
- 凭据仅在本机私有目录；`output/`、`.local/` 与 `target/` 均被 Git 忽略，不进交付。

## 10. 变更记录（16 号独立审核后修复，任务 17–21、C1.2、24、27、08、11/19 同源挂载）

| 任务 | 修复 | 验证 |
| --- | --- | --- |
| 17 | `schema` 迁移后校验 14 张表的结构（`SchemaGuard`）：InnoDB 引擎、必需列的类型/长度/可空性/标识排序规则、主键列序、必需索引/唯一键、状态 CHECK 约束；不匹配则 `SCHEMA_NOT_READY`、不登记 `schema_version`、不覆盖未知表（允许兼容的额外列） | 单测（现与 25/27/08 合并为 15 项）；test 库「仅 unknown_column」与「同名列但 INT/MyISAM/无主键」两个反例均实测拒绝，恢复后幂等成功 |
| 18 | 连接仍可用时的普通 SQL 失败写入 `FAILED`（含 `finished_at`/`error_code`），不再留假“导入中”；真断连只终止 attempt | test 库受控 SQL 故障注入：run/version 均为 FAILED，active 不变；恢复后重导成功 |
| 19 | 站点/车次/停站/几何/导入记录的格式参数先校验，再解析版本与访问数据库；同站判断属业务条件，置于版本、覆盖日期与站点身份之后 | 未知版本+缺参/坏日期 422；未知版本+同站 404；超覆盖+同站 422 `DATE_OUTSIDE_COVERAGE`；未知站点+同站 404；有效输入同站 422 `SAME_STATION` |
| 20 | `/imports` 默认 `limit` 由 20 改为 50，与 `/stations` 一致 | 缺省、1、100、101 边界实测 |
| 21 | 九文件合计行数更正为 **4,778,140**（原 4,874,335 为文字加总错误，非漏导入）；并更正“warnings 在 `/imports` 可见”的错误说法 | 逐文件求和复算 |
| C1.2 | 新增 `KnownSourceAnomalies`：classpath 清单（193 条/192 车次，哈希固定）+ 精确集合门禁；SUCCEEDED/NOOP 报告带 `validationPolicy`/清单哈希/完整清单/非空 warnings；NOOP 改为先审计固定 ZIP 与 active 库再追加流水；`Dataset`/`ImportRun` 新增 `warnings` | 单测 8 项；dev NOOP 审计与 test 首次导入实测；两处 HTTP 警告可见 |
| 24 | `docs/design/fixtures/verify-frontend-fixtures.ps1` 在 PowerShell 7 下 `ConvertFrom-Json` 会把 ISO 时间转成 DateTime 丢失偏移；改为在支持时使用 `-DateKind String`，`Read-Date` 防御性保留 UTC 偏移，断言未放宽 | 5.1 复跑 PASS（`Runtime: PowerShell 5.1.26100.9818; JSON dates: runtime-default.`）；本机未安装 PowerShell 7，PS7 复跑待有该运行时的环境验证 |
| 27 | 收敛两项“同名但不兼容”残留：① 状态 CHECK 不只比对约束名，改读 `information_schema.check_constraints.check_clause`，归一化字符集前缀/转义引号/反引号/大小写/空白后比较 `IN` 允许值集合（集合相等，顺序无关），非 `IN` 表达式按归一化文本比较；② 所有字符列校验 `character_set_name`（标识列另要求 `utf8mb4_bin`，`sha256` 为 `ascii`），不再只查标识列排序规则；同时同步运行说明的单测数（33→43） | 单测 14 项（新增同名窄集合、缺一个允许值、非 `IN` 表达式不符、非标识列 latin1、字符集归一化）；test 库隔离 `fix27_` 前缀表实测：正常结构 `SCHEMA_READY`/exit 0，窄集合与 `stop_name` latin1 均 `SCHEMA_NOT_READY`/exit 4 且 `schema_version` 0 行；dev/test 真实库 `SCHEMA_READY`、active 指针 1/5 不变 |
| 08 | CHECK `IN` 字面值改为大小写敏感比较：`checkClauseSatisfies` 不再把允许值/实际值 `toLowerCase`；`inListValues` 用归一化形式判断结构、从原始 `check_clause` 提取字面值并保留大小写；仅归一化关键字/空白/引号/字符集前缀/外层括号 | 新增 `lowercaseCheckValuesAreRejected`；`mvn -o test` 44/44；test 库隔离 `fix27_` 全小写允许值 exit 4 `SCHEMA_NOT_READY`、0 行，原窄集合/latin1/正常结构不回归 |
| 11/19-01/02 | `web` profile 同源挂载 `src/frontend`（`WebStaticConfig`，`/` 转发 `index.html`，默认 `src/frontend`，可用 `--railflow.frontend.dir` 覆盖）；普通 Web 启动仍不建表/不导入 | `/`、`/index.html`、`/app.js` 200 且 `text/javascript`；页面与 `/api/mvp/**` 同源；schema/import 不挂载静态文件 |

### 动态铁路

Web 从根目录 .env 或进程读取 APIZERO_API_KEY 和 APIZERO_TRAIN_URL=https://v1.apizero.cn/api/train。先运行 schema 安装 V6。共用同一 MySQL 库的实例共享北京时间自然日调用上限 APIZERO_DAILY_LIMIT（默认 20）和 APIZERO_QPS（默认 5）。各实例请配置相同预算，按实际套餐扣除其他调用预留量。失败及重试均占本地预算，实际扣费以平台为准。日志按子功能记录 call、延迟、hit、joined 与错误分类。

在路线编辑器选择城市、车站和日期，条件齐全后自动查车。选定席别或切换仅看有票后自动重查，也可点「查询 / 刷新」。两城先查直达，无匹配再查换乘。多城逐段规划，按核实的换乘候选比较，未选席别仅展示分席别价格。点击「经停与线路」加载选中区间轨迹。历史回放接口仍独立使用。

- POST /api/live/direct 与 /api/live/plans 使用 travelDate 和有序 nodes，每项含 cityId，可指定 arrivalStopId、departureStopId，中间城市可填 stayDays。可选 seatType、availableOnly、minimumTransferMinutes、earliest、latest。例子如下。

```json
{"travelDate":"2026-12-25","seatType":"二等座","nodes":[{"cityId":"110000","departureStopId":"VNP"},{"cityId":"320100","arrivalStopId":"NKH","departureStopId":"NKH","stayDays":1},{"cityId":"310000","arrivalStopId":"AOH"}]}
```

- 示例用于 plans，测试时改为可查日期。direct 仅接收两个节点。POST /api/live/track 接收返回的一条 train。PENDING_DATE 表示窗口外，UPSTREAM_ERROR 时根据 reason 区分 QUOTA、TIMEOUT 等，失败前缀仍可展示。站对和候选覆盖有限。相同编号的拆票区间在无法确认始发日时不拼接，优先使用可核实的直达记录。查询不生成订单或扣款。

新行程使用 POST /api/live/options，输入沿用 plans，可用 rank 查询参数选择 TIME、WAIT 或 GDC 排序。候选按服务端实际数据版本返回，默认展示前三项，可展开更多，勾选两到三项比较。仅在查询时核实的候选内比较。票态 30 秒过期，刷新失败保留条件，不自动改用历史时刻。历史快照仍从我的行程读取，重查后确认保存才更新原记录。

AI 通过回环 POST /api/ai/rail-turn/live 调用相同候选服务，turn 沿用回合结构，外层可传 seatType、availableOnly、rank。查询与比较只预览。取消仍按原请求 ID 处理。保存沿用 /api/itineraries 的会话、账号头、版本和幂等校验。selection.liveSelection 取已采用候选的 id，仅在该会话保存 30 分钟，重启后需重新查询。服务端只保存行程条件、目录信息和区间引用，不写入当前余票或价格。

在车次详情展开「出发站当前公告」才会按该车次出发站查询。GET /api/live/board?station=JJG 经本地目录和上游核对车站后查询 station-info，使用统一预算。显示北京时间、查询来源和上游返回的检票信息。上游可能缓存 30 分钟，以现场公告为准。筛选仅在当前结果内进行，行程日期不参与查询。

动态轨迹优先按上游 train_no 精确查找本地 trip_id，允许途中变更显示车次号。仍须核对日期、上游乘坐时刻、全程站序、方向和上下车站码。编号存在但核验失败时保留经停信息，不借用同名列车的轨迹。仅在本地查不到该编号时使用原有车次名与站序核验流程。
