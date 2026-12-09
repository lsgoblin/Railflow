# 20261201-01 回合意图分流开发交接

- 日期与角色：2026-12-01，Asia/Shanghai，开发交独立 review。关联 [20261201-01](<D:/test/RailFlow/tasks/20261201-tasks.md#20261201-01>)。
- 会话：[railflow-33](ao://sessions/railflow/railflow-33)。初始会话分支从 `3ac123d` 开始，状态干净。独立开发分支 `ao/20261201-01-railflow/intent-routing` 从本地 main `1de386adc2e505434dd3c437c3a78bde2f8bdca9` 开始。
- 固定候选 Git tree `d846e39eeb8577287759a33686d42aa9c25b9a40`。使用临时索引写树，正式索引为空。可用 `git diff 1de386a d846e39eeb8577287759a33686d42aa9c25b9a40` 核对。候选只含 `AiIntentService.java`、`AiIntentServiceTest.java`、`app.js` 和 `docs/design/ai-intent.md`。`app.js` blob 为 `25342e02f74696ea7292f0afd429d82b470ac745`；`ai-itinerary.js` 为已审核 blob `b6d68da668907fc4a77dc5662830fc02bc4863d4`。
- 状态：开发自测通过，待独立审核。主台账和交接索引由协调回填。审核通过后仅做本地功能提交。

## 契约与接点

- `POST /api/ai/intent` 原请求和原字段可继续使用。页面增加 `context.intentRouting: true`，这类请求缺少合法分类即拒绝。八种类型为 `CREATE`、`MODIFY`、`QUERY`、`COMPARE`、`EXPLAIN`、`ATTRACTIONS`、`GREETING`、`OUT_OF_SCOPE`。
- 首查使用原铁路字段的增量与当前确认条件。创建与修改为 `ITINERARY_CHANGE`，查询与比较为 `QUERY_ONLY`。`continueWhen=NO_MATCH` 只表示业务明确无匹配。备选 `alternatives` 为用户授权的日期、起站或终站组合，每项字段为 `departureDate`、`origin`、`destination`。空字段沿用，空数组撤销，非空数组替换。同类型补答继承旧授权。“次日”按首查推算，日期在响应中为绝对日期。执行方仍须独立校验有效上下文、授权、目录及版本。
- `app.js` 中 `runAi`（约 800 行）组织上下文及模型调用（约 815 行），`routeAiIntent`（约 672 行）分流。问候和无关直接回复，解释使用现有方案与轨迹状态，景点提示专用能力的接入状态。独立查询草稿保存其条件，保留修改草稿。新建从空的起终点、停留、出发日和偏好开始。现有行程仍按普通创建/修改完整规划成功后更新。
- 03 的两个调用包装点是 `runAi → api.aiIntent` 和 `previewAiDraft → api.replayPlan`（约 759 行）。`syncAiInput`（约 542 行）与表单 submit（约 1006 行）沿用原控制流；`invalidateAi`（约 562 行）仍递增版本并取消在途请求，新增清除查询草稿。调用后的地图查轨迹和手动改线的 `recalculate` 无需作为 AI 的工具次数。
- 02 的接点在 `previewAiDraft` 的完整结果验证与 `nodes.splice` 应用之间。当前查询/比较、条件式及无可用候选时的应用请求均无法进入旧规划写入路径。04/05 从 `routeAiIntent` 的查询及条件分支接入经校验的工具执行。05 依回执和允许范围决定同轮继续。01 只持有分类与授权表达。

## 验证

- Java 17，离线 Maven：`mvn -o -Dmaven.repo.local=D:/test/RailFlow/output/.m2/repository -f src/backend/pom.xml package`，119 项通过，意图服务 39 项，通过打包。`git diff --check` 通过。夹具上游验证旧请求可读取原结构，并验证 opt-in 调用拒绝无分类的旧响应。
- 固定意图浏览器夹具 7/7。通过实际 `app.js` 表单和真实的本地历史规划服务回放。北京南 VNP → 天津 1 天 → 济南 1 天 → 南京南 NKH 的最终规划请求为 `110000,120000,370100,320100`，出发/参考日均为 `2026-11-16`，最短换乘 30 分钟，数据版本 `gtfs-20261116-085531`。前两轮澄清未查车。另验证了解释/景点分流，问候和无关零铁路地点调用且保留当前与待补，待补条件撤销后续跑，备选日期授权/纠正/撤销、比较的只查询边界，以及误分类候选应用的拦截。
- 已配置真实模型走同一前端和 `/api/ai/intent`，最终 4/4。南宁 → 你好 → 无关 → 广州 → 补日期及换乘间隔，验证待补延续并实际规划 `440100,450100`；区域建议乌鲁木齐保留当前行程；复跑相同天津及济南顺序、VNP/NKH、双日期及 30 分钟；11 月 16 日首查、无匹配才查 11 月 17 日，`QUERY_ONLY` 且当前行程保留。另用无 `intentRouting` 的旧 HTTP 请求核对原起终站码和日期。早期模型曾拼接站码、漏备选或产生不合规结构，被待补或 422 安全拦截，明确提示示例后最终复跑通过。
- 本机复跑：只读测试 Web `127.0.0.1:18131`，夹具 `127.0.0.1:18132/checks`，真实模型 `/checks?mode=live`。临时目录 `%TEMP%/railflow-33-intent` 保存 `RoutingFixture.java`、`checks.html`、`checks.js`、`fixed-final.txt`、`live-final.txt` 及 `traces.ndjson`（按模式、请求路径、请求、意图响应分列）。网络请求由夹具记录。模型与数据库值只由本机配置加载。

## 未覆盖

- 查询/比较返回车次、条件首查与继续、同轮工具预算、服务端方案版本、显式应用由 02/03/04/05 接续。备选结构覆盖日期和起终站，尚无中间停留站备选执行。
- 测试用离线地图，未测真实高德、停留景点工具、取消/迟到回执及线上模型结果的重复运行一致性。
