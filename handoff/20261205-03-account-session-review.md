# 20261205-03 登录、Session 与属主隔离独立审核

- 日期 2026-12-05（Asia/Shanghai）。未参与实现的 [railflow-31](ao://sessions/railflow/railflow-31) 独立审核，交 [railflow-2](ao://sessions/railflow/railflow-2)。
- 依据 [20261205-03](../tasks/20261205-tasks.md#20261205-03)、[20261204-03](../tasks/20261204-tasks.md#20261204-03)、[身份与访问隔离](../docs/step/identity-and-access.md)及[开发交接](<C:/Users/李/.ao/data/worktrees/railflow/railflow-30/handoff/20261205-03-account-session-development.md>)。
- **结论为通过。** 仅适用于候选精确树 `bfb64e77610e98c0afd8b461efae4d4f8bfc1f8d`。基线提交 `2ddd4f26f7095cec3cb03ef202978f55b368409b`，基线树 `6add0913fe725b236293f58249b16c841971d2fa`。25 条路径，`git diff --check` 通过，隔离导出中 25 个变更路径的 Git 归一化 blob 均与候选匹配。

## 源码和构建

- POM 只新增获批的 `org.springframework.security:spring-security-crypto`，使用 Spring Boot 3.3.5 BOM，不指定独立版本。独立 JDK 17.0.10、Maven 3.9.9 离线 `package` 为 **176/176**，零失败、错误、跳过。最终 JAR 的 Spring Security 工件只有 `spring-security-crypto-6.3.4.jar`。
- `SchemaCommand` 在既有迁移和导入共用锁下执行 V2、核对表形状并登记版本。`AccountCreateCommand` 仅在非 Web 专用 profile 生效。`Accounts` 将密码按原字符验证后交 BCrypt，API 身份投影仅有 `id` 与 `account`。`AuthController` 的登录和退出调用 `SameOrigin` 校验来源，登录通过 `SessionAccess` 使旧 Session 失效并建立新 Session。
- `SessionAccess.requireOwner` 读取服务端 Session 账号并校验受信任的资源属主。独立构建运行的 `SessionAccessTest` 检查两账号读取本人、属主不匹配与缺失同为 `NOT_FOUND`、访客为 `AUTH_REQUIRED`。`AiRailTurnController` 的正常执行与取消使用服务端账号或独立访客 Session 与 UUID 组成键。云端行程、会话和模拟记录的资源接线属于后续任务。
- **P3 非阻断重复项。** 候选 `src/frontend/api.js:20` 与 `:22` 两次声明相同的 `INVALID_CREDENTIALS` 文案。实际错误仍正确显示「账号或密码错误」。

## 独立协议及隔离数据库实测

**30/30**。主动验证使用自建 V1 固定 GTFS 库的停机副本，独立 MySQL 8.4.13 经目录、PID、端口与启动日志核实。Web 仅监听回环，临时账号在该隔离库中创建。

- 两次运行候选 JAR 的 `schema` profile 均成功，15 张应用表，schema 版本 1 和 2 各登记一次。原 active dataset id 1、3,180 站、4,612,246 个形状点及车次总数在升级前后相同。自建库使用固定版本 `gtfs-20261116-085531`。
- 两个临时账号由 `account-create` 返回 `CREATED`。重复预建返回 exit 2 / `ACCOUNT_EXISTS`，账号总数保持两条。仅用 SQL 长度、BCrypt 前缀及唯一性谓词核对两条哈希记录。密码包含尾部空白，原样登录成功，去掉尾部空白的错密与未知账号同为 401 `INVALID_CREDENTIALS`。
- 同源正常登录返回本人身份，附加的客户端 `ownerId` 不能决定身份。两账号身份不同。登录前后 Session 值在内存中比对为不同，旧值再请求为 401。退出为 204，原 Session 为 401，另一账号仍返回 200。缺失 Origin、端口不匹配、协议不匹配的登录均 403，错误来源退出也 403 并保留真实登录。
- 两个账号及两个独立访客使用同一请求 UUID，分别提交自己的提前取消并读取自己的回合状态，四个入口均按所属账号或 Session 返回相应原因，工具调用数均为 0。访客回放真实 G531 及区间几何可用，AI 意图在模型未配置时维持 503 `AI_NOT_CONFIGURED`。
- HTTP 使用 `HttpOnly`、`SameSite=Lax`，认证响应设置 `no-store`。独立 Java 实际启用回环 HTTPS，临时自签 TLS 连接上验证登录 Cookie 为 `Secure`、`HttpOnly`、`SameSite=Lax`。凭据与 Cookie 仅在测试进程内存中比较。证据 JSON 仅保存布尔值。

## 正式同源页面实测

**12/12**。在 Orchestrator Browser 打开隔离探针，同源 iframe 载入精确树正式首页与原生模块。只执行真实页面表单、输入、站点按钮及退出操作。路线和轨迹请求照常到候选 JAR，用离线地图。测试凭据只由短时回环夹具在内存中传递，记录无账号文本、密码、BCrypt 值、连接凭据或 Cookie。

- 访客初始化、AI 未配置提示、北京南 VNP 到南京南 NKH 的 G531 与实际区间轨迹、登录失败提示和密码输入框清除均通过。
- 登录账号 A 后两次等待 65 秒，实际 HTTP 身份检查各返回 401。第一次以 A 登录，正式页保留两个节点及原铁路/几何结果。第二次改用 B，未确认放弃时保留旧路线并阻止提交，确认后切换至 B 并清空旧路线和 AI 对话。
- 在 B 的工作区添加节点，退出框返回可继续编辑。确认放弃并退出后清空节点、回到访客且身份查询 401。

## 实际命令和证据

下列 `$r` 指 `%TEMP%/railflow-31-prefix-1202-fbe2052`。`$r/account1205/evidence/protocol-checks.json` 包含协议与迁移 30 项布尔值，`browser-checks.json` 包含页面 12 项布尔值。早期探针因自身路径和 Python 名称冲突停止，经修正后在新的自建 V1 副本完成。候选未改。

1. `git -C D:/test/RailFlow diff --name-status <基线> <候选树>`、`git diff --check <基线> <候选树>`、`git archive --output=<临时 tar> <候选树> src/backend src/frontend`、`tar.exe -xf <临时 tar> -C <隔离目录>`。用 `git hash-object --path=<路径> <导出文件>` 对照固定树 blob。
2. `$env:JAVA_HOME='C:/Program Files/Java/jdk-17'`，运行 `D:/test/RailFlow/output/tools/apache-maven-3.9.9/bin/mvn.cmd -o -Dmaven.repo.local=$r/m2 -f $r/account1205/src/backend/pom.xml package`。证据 `$r/account1205/package.log` 与 `target/surefire-reports`，另用 `jar.exe tf` 核查依赖。
3. `powershell.exe -NoProfile -ExecutionPolicy Bypass -File $r/run-account-1205.ps1 -Variant account1205 -Prefix rail`。该私有脚本核实自建 MySQL 并运行 `python -I $r/account1205/probe-account.py <隔离端口>`。探针顺序运行 JAR `schema` 两次、`account-create` 三次、`web` HTTP 以及回环 HTTPS。后端验证完成后，以 `ao browser open <自有回环探针页>` 在 Orchestrator 浏览器执行真实页面步骤。两套 Web、自建 MySQL 和浏览器内存夹具已收尾。主检出、开发工作区、引用和共享台账未改。

## 未覆盖

外部真实高德与 LLM、生产代理和 TLS 终止、跨设备及未来持久化的行程/会话/模拟资源接口均未测。对象属主守卫以自动化测试核对，现有 AI 回合隔离通过真实 HTTP 验证。页面实测覆盖现有内存工作恢复。未来云端保存的 401 重试接点当前尚未接入正式页面。
