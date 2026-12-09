# 20261201-01 回合意图分流独立复审

- 日期为 2026-12-01（Asia/Shanghai）。关联 [20261201-01](../tasks/20261201-tasks.md#20261201-01)、[开发交接](20261201-01-ai-intent-development.md)和[阶段清单](../docs/step/ai-conversation.md)。独立审核角色未参与该候选编写。
- 结论为**退回**。唯一审核对象为 Git tree `d846e39eeb8577287759a33686d42aa9c25b9a40`，基线 `1de386adc2e505434dd3c437c3a78bde2f8bdca9`。候选仅改 `docs/design/ai-intent.md`、`AiIntentService.java`、`AiIntentServiceTest.java` 和 `app.js`。未修改生产、台账、交接索引、分支、主检出或其服务进程。
- 审核使用 `git -c core.autocrlf=false -c core.eol=lf archive` 导出固定树的 `src` 和 `docs/design` 到 `%TEMP%/railflow-26-review-20261201-01-d846e39`，逐个核对候选文件、POM 和停留顺序模块的原始 blob。页面交付的 `app.js` 也与导出源码逐字节一致。关键 blob 为 `app.js:25342e02f74696ea7292f0afd429d82b470ac745`、`AiIntentService.java:8858f31ef1ae2f08e7cbb0234668f510d69ce646`、`ai-itinerary.js:b6d68da668907fc4a77dc5662830fc02bc4863d4`。

## P2 手动补填换乘间隔清空会话的查询条件和备选授权

- 固定树定位为 `src/frontend/app.js:562–564` 的 `invalidateAi`、`app.js:814` 的续轮上下文选择和 `app.js:1010–1015` 的路线表单事件。候选 `docs/design/ai-intent.md:61` 要求手动补填单项条件后，继续使用未修改的会话条件，并作废在途旧响应。
- 独立复现从空行程开始。发起只查询上海的行程，首查 2026-11-19，只有明确无匹配才查询用户允许的 2026-11-20。意图接口返回 `QUERY / QUERY_ONLY`，页面显示上海且补问出发地与换乘间隔。到路线页手动输入换乘间隔 37 分钟，然后回 AI 补答出发地 VNP。真实浏览器表单触发 `input` 和 `change`。
- 实际续轮 `POST /api/ai/intent` 返回 HTTP 200。模型固定桩收到 `minimumTransferMinutes:37`，但 `operation`、`boundary`、`continueWhen`、`alternatives` 均缺失，目的地和出发日均为 null。浏览器断言记录的实际值为 `[null,null,null,null,null,37]`。整个查询草稿被 `invalidateAi` 无条件清除。
- 期望续轮仍为 `QUERY / QUERY_ONLY`、上海、2026-11-19、`NO_MATCH`、已授权备选 2026-11-20，并携带新间隔 37 分钟。单项补值后应继续有效的查询草稿，仍递增版本及作废在途旧请求；按明确结束、撤销或改变任务语义处理授权。该反例在 01 自身的草稿与意图请求已成立，不依赖 05 的实际继续或 02 的显式应用。

## 独立验证

- JDK 17、已有 Maven 3.9.9 及离线仓库。`mvn -o -Dmaven.repo.local=D:/test/RailFlow/output/.m2/repository -f <隔离目录>/src/backend/pom.xml package` 成功，119/119 测试通过，含意图服务 39 项。`git diff --check 1de386a d846e39` 通过。构建日志为临时目录 `build.log`。
- 运行隔离 JAR 的真实 `/api/ai/intent`（18327），上游使用自制 HTTPS JSON 固定桩（18325），Orchestrator 浏览器页面及访问记录使用独立回环入口 18326。旧请求 HTTP 200 保留 VNP、NKH、双日期、30 分钟及济南一天。opt-in 无分类、错误边界、问候带铁路字段、空备选项和同项日期冲突均返回 422 `AI_INVALID_RESPONSE`，合法相对备选日期按北京时间转绝对日。无真实模型调用。
- 八类分流覆盖 `CREATE / MODIFY / QUERY / COMPARE / EXPLAIN / ATTRACTIONS / GREETING / OUT_OF_SCOPE`。从已有行程建立南宁待补草稿后，问候、无关、解释及景点分流的铁路和地点调用均为零，当前路线和草稿相同，随后由广州的补答继续原草稿。解释使用已加载的合成方案，景点提示未接入。
- `QUERY/COMPARE` 保留既有路线。条件查询留下 `NO_MATCH` 和用户明确授权的日期及起站；纠正替换为 11-18、北京西 BXP，空数组撤销并结束继承旧继续条件。无明确备选时补问，无现成候选的空修改请求也未触发规划或写入。四组正常断言通过。
- 多轮停留顺序原例在浏览器表单重放。`UNCLEAR → PASS → STOP` 的前两轮未规划，第三轮请求记录为 `110000,120000,370100,320100`，保留 VNP、NKH、天津和济南各 1 天、出发日和参考日 2026-11-16、最短换乘 30 分钟，页面应用同一合成路线。此处独立实测的是页面实际规划请求和合成响应边界。
- 证据位于临时目录 `calls.ndjson`、`full-ui.js` 和末轮专用探针 `ui.js`。前四组用完整页在稳定运行时执行；末轮探针补齐手动输入事件后独立重跑，得到上文反例。固定桩重启后曾有连接 502，重启审核 JAR 后恢复。合成城市详情响应未完整模拟生产包装，正常路线组末端浏览器出现城市站点下拉读取异常，入参、路线节点和指定站码断言已经通过；该异常不作候选缺陷。

## 证据边界

- 工具审批拦截使用数据库加载器的启动命令，未使用开发进程替代。隔离页面的目录、车次和几何为合成响应，未独立重跑真实历史数据库与车次。开发交接的真实模型 4/4 和真实历史回放是已有证据，未由本审核重新调用或复核其原始日志。
- 实际的条件继续、候选应用、真实地图和景点工具、取消/预算、部署、移动设备及模型自由输出的稳定性不在本轮独立实测结论内。台账、修复和开发提交请协调会话按规则路由。
