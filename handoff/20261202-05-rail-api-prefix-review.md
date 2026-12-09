# 20261202-05 基础铁路 API 前缀迁移独立审核

- 2026-12-02，Asia/Shanghai。独立审核由 [railflow-31](ao://sessions/railflow/railflow-31) 承担，交 [协调](ao://sessions/railflow/railflow-2) 和 [开发](ao://sessions/railflow/railflow-39)。依据 [任务 05](../tasks/20261202-tasks.md#20261202-05)、[基础铁路契约](../docs/design/mvp-contract.md#5-只读-http) 和 railflow-39 本机开发交接 20261202-05-rail-api-prefix.md。
- **结论为通过。** 获审固定树 8d6fc0464b315dc1e7a3b0dde70f4c72517a2210，稳定引用 refs/railflow/review/20261202-05-rail-api-prefix。联合基线提交 0ea392817380144bed38b8799fa24726eb7f3daa，树 fbe2052849c9044250e113b85caa7edd74fe0b0a。开发后续本地提交以前须复核候选树与此 SHA 一致。

## 候选和范围

- git rev-parse 核对稳定引用及基线提交树。补丁经 Get-FileHash -Algorithm SHA256 核对为 63C59BCBE7A62F5B201631C5257217CC80A8803659263F0B8EEF2D0E6DCFA51C。使用独立 GIT_INDEX_FILE 和 GIT_OBJECT_DIRECTORY，将主仓库对象设为只读 alternates，执行 git read-tree <基线树>、git apply --cached <补丁>、git write-tree，精确得到获审树。git diff --name-status 和 git diff --check 核对八文件，空白检查通过。
- 对照全文差异。生产逻辑仅 MvpController 的类级前缀和 api.js 的五个 live 请求更新，六个 GET 的后缀、参数、响应和业务服务代码一致。现行契约、前后端运行说明和 AI 夹具的 context mock 已迁移。旧 11/19 验收行及 city-replay.md 已退回原型的 cities、city-trips 条目保留。其他已跟踪的旧前缀命中仅为直接切换的 404 说明。
- 两个迁移的本机脚本仅在开发验证目录有副本，未纳入固定树。只读核对这两份脚本的回环目标、固定包和目录证据。可复跑的脚本使用 /api/rail，新旧历史取证原件保留用途与内容。

## 独立构建与 HTTP

- 用 git archive 和 tar 将固定树导出至系统临时目录 railflow-31-prefix-1202-fbe2052 下的 baseline 和 candidate。JDK 17.0.10、Maven 3.9.9，复制本机缓存，执行 mvn.cmd -o -Dmaven.repo.local=<临时目录>/m2 -f <副本>/src/backend/pom.xml package。两侧均为 168/168，0 失败、错误、跳过。基线 JAR SHA-256 为 200A2B12408215D20942335AA815B7660A50B9FF8318E9846732E52062532991，候选为 24BCB587D0E001A2EAC1FB492F0B714787620CC096FC7B470377438B5388F808。
- 使用自建 MySQL 8.4.13，数据目录 review-mysql 和仅回环监听。用 PID、监听和查询 @@port、@@datadir 三方校验身份。分别创建 review_rail_data 与 review_rail_empty，JAR schema 两库各 14 表。用 import profile 和 Connector/J rewriteBatchedStatements=true 导入本机固定 GTFS ZIP。SHA-256 为 4D60E72512C4595B516A5E13BE41235C87620A1C39D38FD2310E1094A5D9666D，导入激活 datasetId=1，3,180 站、4,612,246 形状点。候选重启复用同一数据库目录和同一已导入数据，无需重导。基线回环端口 61598/53338，候选 65402/56219，分别对应数据/空库。
- 用系统临时目录内的 run-prefix-evidence.ps1 -Initialize 启动基线，再用 run-candidate-review.ps1 -Variant candidate -Prefix rail 启动候选，复用 http-compare.ps1。各录 28 组实际请求、状态及原始响应。用 compare-responses.ps1 核验路径映射、查询参数、请求方法、HTTP 状态、媒体类型及响应体 SHA-256，28/28 全等。完整请求索引及响应位于 evidence/baseline 与 evidence/candidate，包含 replay POST 正文。
- 六种成功的 GET 为 context、stations、trips、trips/{tripId}/stops、trips/{tripId}/geometry、datasets/{datasetVersion}/imports。代表性错误包括空库 503 DATASET_NOT_READY、分页 422 VALIDATION_FAILED、同站 422 SAME_STATION、日期越界 422 DATE_OUTSIDE_COVERAGE、未知车次 404 TRIP_NOT_FOUND、未开行 409 SERVICE_NOT_RUNNING、站序 422 SEGMENT_ORDER_INVALID、未知版本 404 DATASET_NOT_FOUND。候选重发六条旧路径的成功请求，全部 HTTP 404、错误码 NOT_FOUND。因此没有兼容别名。
- 同数据复核北京南至南京南 67 个直达结果、G531 全程 13 站、T297 跨日到达、字面百分号站点搜索和导入记录。回放北京南→南京南→上海虹桥返回两段，使用回执实际服务日和站序加载几何。G531 的 VNP/1→NKH/10 有 700 个 WGS84 点，G3059 的 NKH/1→AOH/3 为 UNAVAILABLE/NO_SHAPE。
- 相邻接口的回放目录、地点、旧意图缺配置和非法参数、主页均与基线相同。候选还经真实 POST /api/ai/rail-turn 得到 G531 PREVIEW 两次实发，经 DELETE 得到 204，随后 POST 得到 user_cancelled 和零实发。模型和普通地点供应商均在隔离配置中禁用。

## 浏览器、脚本与未覆盖项

- Orchestrator Browser 在候选同源临时验收页导入真实 api.js。成功验证 context、站点、直达、停站、几何、回放地点、高德缺配置和 AI 缺配置，8/8。通过浏览器资源记录核对实际请求的五条 /api/rail 路径及三条相邻路径。
- 正式根页面以离线地图打开。通过搜索选择北京南 VNP 和南京南 NKH，以键盘填 30 分钟并触发更改，得到北京市→南京市、G531 和 2026-11-16 06:08→10:42。等待到 .overlay-hit[data-leg-id] 和“铁路轨迹（近似截取）”。原生 tests/ai-turn-check.html 显示预算、状态、重试、手动编辑和迟到隔离通过。浏览器的两条 503 记录来自同源验收页明确验证的地点和 AI 缺配置请求。
- 将开发的两个迁移脚本复制到审核副本的 candidate/output/20261202-05，以 powershell.exe -NoProfile -ExecutionPolicy Bypass -File <脚本> -Port 65402 独立复跑。两份通过，包含 350 城、3,180 站、四组共坐标 12 站、K7066 原异常时刻保留与 K7106 合法方案，以及 G7179 的 224 点几何。
- 给两份独立导出复制同一 11 月 16 日本机历史交接和台账后，运行 docs/design/fixtures/verify-frontend-fixtures.ps1。两侧同样失败于 Expected 29 unique FE rows.，脚本和前端规范在此候选无差异，属于既有静态夹具偏差。
- 外部高德地图与地点服务、真实 LLM、生产库和部署环境未覆盖。审核时只用回环的自建数据与既有夹具。临时服务已关闭，原始证据及命令脚本在本机临时目录。共享台账、开发代码、主检出索引、稳定引用和远端保持原状。

