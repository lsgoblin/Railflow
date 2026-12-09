# 20261202-04 / 01 正式联合候选独立审核

- 日期与时区：2026-12-02 / Asia/Shanghai。角色：独立 review，未参与正式联合树编写。依据 [01 及 04 台账](../tasks/20261202-tasks.md#20261202-01)、[正式联合交接](20261202-02-formal-joint.md)、[04 基础修复复审](20261202-04-query-needs-input-review.md)和[联合矩阵](ao://sessions/railflow/railflow-36/artifacts/20261201-05-rail-turn-integration-matrix.md)。
- **结论：通过固定候选的独立代码审核与受控真实回环验收。** 正式浏览器关键路径通过，未发现可复现的候选缺陷。真实历史库的正式联合端到端和真实外部模型仍属未覆盖。
- 唯一 commit `0ea392817380144bed38b8799fa24726eb7f3daa`，tree `fbe2052849c9044250e113b85caa7edd74fe0b0a`，父 `0faa572dc5a0d7e7a8434ce917d7fa1c69fdfcb8`。

## 固定性与合成核对

- 补丁 SHA-256 `4A75C361693DCDA472C6740446DA01448946C58A44390EF1F83FC26DE7AA062A`。用临时索引从父提交 `read-tree`、`apply --cached`、`write-tree`，重建得到上述 tree。`git diff --check 0faa572 0ea3928` 通过，19 文件差异在交接范围内。以 `git archive 0ea3928 src docs/design` 分别恢复原样构建和两套独立回环目录。
- 候选前端相对 `b40c010` 仅新增 `ai-rail-result.js` 及其夹具，`app.js` 与正式页面输入相同。核对 `f99a366` 的回合控制器、预算、决策、建议、服务及其相关测试，文件一致。`AiIntentService.java` 与已合成的 `e5fb854` 文件相同，其 opt-in 缺 operation 校验仍在。试接树只用于合成文件比对。
- `app.js:759–804,950–954` 统一处理本地缺条件的待补；`app.js:866–896` 把 Java `ASK` 保留为待补及其原原因。版本门禁在 `app.js:859–877,919–925` 和 `ai-plan-receipt.js:86–126`，检查当前对象、回合 UUID、行程与数据版本及操作边界，交叉核对实际调用和最终申请的日期、换乘、站点与同版几何。预览只记候选，明确修改在有效回合内单次应用。服务端 `AiController.java:39–47`、`AiRailTurnController.java:49–101` 使用原回环限制，检查 UUID、输入和重复请求。铁路范围由 `AiRailTools` 验证，备选仅在前笔明确 `NO_MATCH` 时才派发。客户端取消会中止 POST 并独立发送 DELETE，Java 在后续检查时停止返回可应用回执。同步已派发工作可能自然返回。
- 生产站名链路：`TimetableMapper.java:16–25` 按同数据集与站码内联 `gtfs_stop`，`V1__mvp_schema.sql:87` 站名非 NULL，MyBatis 将 `stop_name` 映射到 `stopName`。导入器允许空字符串，所以另对规范中的固定包 `output/gtfs-20261116-085531.zip`（SHA-256 `4D60E72512C4595B516A5E13BE41235C87620A1C39D38FD2310E1094A5D9666D`）读 `stops.txt`。3,180 条记录中 0 条空白站名，`VNP` 与 `NKH` 均有名。此检查覆盖固定输入包，未统计任意外部数据集或其他库。

## 独立实测

- **JDK 17 隔离离线打包 168/168**，0 失败、错误和跳过。执行 `mvn -o -Dmaven.repo.local=D:/test/RailFlow/output/.m2/repository -f <隔离目录>/src/backend/pom.xml package`。原样构建目录未添加测试源。
- **正式同源浏览器 15/15，另有缺站名拒绝对照 1/1。** 两套独立 127.0.0.1 随机端口使用固定树自身页面、Tomcat/WebStaticConfig、AiController、AiRailTurnController、回合服务、铁路规划和回放控制器。以受控模型 HTTP 响应、目录、时刻表及轨迹为数据依赖。沿用 36 的测试支架，在审核临时目录补前次候选的无字段采纳意图，另为正向实例补齐合成 ScheduledStop 的站名。生产源、控制器实现和主页均为原样候选。浏览器断言由 review 独立编写。
- **真实 Java HTTP 重放 20/20**。单独执行并记录 36 发布的可重放探针，目标是本审核会话启动的正式树端点。核对响应请求体、实际工具调用、取消及版本错误。此项是独立执行，探针作者为 36。
- **六个候选前端夹具全过**。`ai-turn-check`、`ai-turn-budget-check`、`ai-plan-receipt-check`、`ai-plan-http-check`、`ai-rail-result-check`（8 checks）分别运行，`ai-rail-turn-http-check` 使用 34 的本机传输夹具并由本会话重新启动。前端夹具证据与上面的真实 Java 页应用分别计。

| 矩阵项 | 证据与结果 |
| --- | --- |
| Q1 / Q2 | 正式浏览器使用已有 G531 行程（原出发 12-04）作对照。首查命中实际 2 次铁路相关派发。续查命中为 12-01 / 11-15 无匹配 → 12-02 / 11-16 完整 → 完整轨迹，实发 3 次。页面显示首查、最终日期及数据版本，原路线、图和日期保持。 |
| Q3 / Q4 | 实际首查超时只发一笔，页面 `service_timeout`。本地缺备选 `needs_input/needs_input` 且铁路 POST 为零。未授权次日时 Java 只发一次，`ASK/no_match` 到页面为 `needs_input/no_match`。授权耗尽为两次，无越权续查。 |
| Q5 | 正常页手补 37 分钟后继续查询，真实主要及备选请求均为 37，实际备选日 12-02，保留 `QUERY_ONLY`，应用态行程保持。前端夹具复验旧回执隔离和多轮授权保留。 |
| W1 / W2 | 首次以缺站名的合成时刻返回真实 Java `COMPLETE/APPLY`，页面正确拒绝 `invalid_receipt`，行程与版本不推进。完整时，同一 QUERY 候选的备选请求日期由明确的 MODIFY 采用，再经正式回执写入。地图、路线和回复同一 `planVersion`，路线和地图版本各仅观察到一次写入，后继请求版本 2 → 3。重复 UUID 返回 429。仅将回执应用快照换乘由 30 改 31 的负例被页面拒绝。既有回执夹具复验版本和重复交付。 |
| C1 | Java 几何在途时，浏览器立即取消，独立 DELETE 204 携 `user_cancelled`。轨迹仍阻塞时新问候回合先完成；放行后旧 POST 真实返回 `user_cancelled`、2 次实发且无候选，新状态、回复和路线不变。独立 Java HTTP 另覆盖 `route_changed`，前端夹具覆盖派发前取消及手工改线对旧回执的隔离。 |
| B1 / B2 | 真实 Java HTTP 一次额度在发出铁路计划后拦截几何，`call_budget` 实发 1；发送前截止 `time_budget` 实发 0。候选前端夹具覆盖 HTTP 正文中止分类、生命周期预算；单独传输夹具覆盖汇总 POST 共用整轮截止及晚归并一次。未对真实 Java 流式正文进行 75 秒实等。 |
| R1 | 正式浏览器实际 Java 缺轨迹而不可应用；模型建议 HTTP 500 和 504 均保留实际 `EXPLAIN/date_outside_coverage`、日期 12-01 / 11-14、北京→南京、同一数据版本及总实发 2（铁路一笔、建议模型一笔）。页面保留原图和路线。部分前缀、衔接失败、前缀几何异常保持铁路类别由 `AiRailToolsTest` 与前端文案夹具独立复跑。 |
| R2 | 正式同源真实 Java 的旧意图 200、opt-in 分类 200、启用分流但没有 operation 422 均实测，旧 API 回放和旧模型超时在 HTTP 重放中实测。问候在正式页新回合，未派发铁路。八类混合与北京南–天津–济南–南京南多轮停留/站码/日期完整回归来自候选前端夹具。 |

用例首轮探针的五条组合断言失败。为定位原因，在断言输出中拆出原因、实发和页面快照，并固定输出区高度避免改变页面容器。后续三轮完整正式页复跑均 15/15，未改候选源或临时 Java 数据后重跑。首轮失配原因未确认，原始失败输出保留。

## 开发证据与验收边界

- 29 的[正式联合交接](20261202-02-formal-joint.md)和 34 的[页面交接](20261202-01-ai-rail-page.md)包含各自构建及固定夹具结果。协调补充的 36 正式 Java HTTP 20/20、Maven 168/168 与本审核的独立执行一致。截止写交接时，36 的同树完整正式页面矩阵交接尚未出现在已查看目录。36 的[试接回放](ao://sessions/railflow/railflow-36/artifacts/20261202-01-loopback-replay.md)真实历史库 G531 结果保留为试接证据。
- 本结论以正式固定树的独立证据为准。完整历史 MySQL 库上的正式同源浏览器改线、真实模型、实际高德底图、真实前缀几何故障的浏览器联动和全部四城的 Java 同源页面测试保留为未覆盖或不同层证据。其余结果按上表区分。
- 可重放材料保存在系统临时目录 `railflow-37-review-joint-fbe2052`。原样构建 `package.log`、独立 HTTP `http-matrix.json` 和 `http-matrix.log`，缺站名对照 `loop/browser-result.txt`，正式浏览器 `named/browser-final.txt`，较早结果 `named/browser-result.txt`、`browser-diagnose.txt`、`browser-confirmation.txt`，六夹具 `*-result.txt`。36 支架、生成的两套测试类及原样浏览器探针随目录保留。临时端点仅绑定本机。审核交接以外，主检出、共享台账、候选生产源码和远端保持原状。
