# 20261201-10 手动补值保留查询草稿开发交接

- 日期为 2026-12-01（Asia/Shanghai）。开发角色交 [railflow-26](ao://sessions/railflow/railflow-26) 独立复审。任务为 [20261201-10](<D:/test/RailFlow/tasks/20261201-tasks.md#20261201-10>)，承接 [01 独立审核退回](<D:/test/RailFlow/handoff/20261201-01-ai-intent-review.md>)。
- 分支 `ao/20261201-01-railflow/intent-routing`，[开发会话 railflow-33](ao://sessions/railflow/railflow-33)。本地基线 `1de386adc2e505434dd3c437c3a78bde2f8bdca9`。退回树 `d846e39eeb8577287759a33686d42aa9c25b9a40` 保留作为对照。
- 修复候选树 `bc194d1556b2c0a307f222bb7e4fd920d7356c0f`。与退回树相差 `app.js` 和 `docs/design/ai-intent.md` 两文件。相对基线是 01 原四文件加本修复。新 `app.js` blob 为 `bd77320cefde199eadbc5d641bf2ce3bf60fff16`，停留模块仍为已审核的 `b6d68da668907fc4a77dc5662830fc02bc4863d4`。候选由临时索引生成，正式索引为空，待复审通过后提交。

## 修复

路线表单三个全局输入的事件把本次单字段补值合并进有效查询草稿。查询操作范围、目的地、首查与已授权备选随草稿保留。共用 `invalidateAi` 仍递增 `routeVersion` 并中止在途请求。节点改线、授权撤销和任务切换走原路径。改动定位在 `app.js` 的 `invalidateAi` 及日期、参考日和换乘间隔的 `input` 事件。

## 验证

- 同一浏览器探针在两个候选上运行。先发只查询上海，首查 2026-11-19，明确无匹配才查已授权 2026-11-20，再启动一个回包故意延迟的旧查询。通过页面路线表单触发 `input` 与 `change`，填写 37 分钟，返回 AI 补答 VNP。退回版补答 HTTP 上下文只含 37 分钟，其他六项为空。修复版真实 `POST /api/ai/intent` 的上下文为 `["QUERY","QUERY_ONLY","上海市","2026-11-19","NO_MATCH","2026-11-20",37]`。固定响应确认 VNP，迟到的杭州响应未替换待补草稿，过程中铁路和地点工具调用均为零。
- 固定意图页面 7/7，覆盖八类分流、问候和无关零工具且保留条件、原停留三轮补答、备选纠正及撤销、只查询和候选应用拦截、新建条件隔离。北京南 VNP → 天津停 1 天 → 济南停 1 天 → 南京南 NKH 实际规划请求保留顺序、站码、两个 2026-11-16 日期及 30 分钟间隔。页面规划和轨迹走本地历史 Web 服务，意图固定为桩。
- Java 17，离线 Maven `mvn -o -Dmaven.repo.local=D:/test/RailFlow/output/.m2/repository -f src/backend/pom.xml test`，119/119，其中意图 39 项。旧接口用既有控制器测试与回环固定上游复跑，校验旧字段以及 opt-in 拒绝旧响应。退回树和基线两组 `git diff --check` 通过。
- 复跑入口为本机 `http://127.0.0.1:18132/checks?manual` 和 `http://127.0.0.1:18132/checks`。夹具和记录位于 `%TEMP%/railflow-33-intent` 的 `RoutingFixture.java`、`checks.js`、`manual-before.txt`、`manual-after.txt`、`fixed-task10.txt`、`traces-task10.tsv`。

## 未覆盖

本轮意图使用固定响应，未重跑真实模型自由表述。主动取消、同轮实际铁路查询与备选派发、版本化应用及真实高德地图由相关任务验证。
