# 20261202-03 模型故障回退独立复审

- 日期为 2026-12-02，Asia/Shanghai。独立审核由 [railflow-31](ao://sessions/railflow/railflow-31) 承担，关联 [今日 03](../tasks/20261202-tasks.md#20261202-03)、[昨日 12](../tasks/20261201-tasks.md#20261201-12)、[05 独立退回记录](20261201-05-rail-turn-http-review.md)和[回退修复交接](ao://sessions/railflow/railflow-36/artifacts/20261201-12-model-advice-fallback-handoff.md)。
- **结论为通过。** 获审树 78772f3286909b14243015f52e11088aacce4479，退回树 54313dc0558dfa06774bd4650f298e9263faabd1，铁路工具基线 56e19081afb71dc3dc24f65ca333e84239e37c9e。
- 相对退回树仅四文件，分别为 docs/design/ai-intent.md、AiRailTurnService.java、AiRailTurnServiceTest.java 与 ai-rail-result-check.html。git diff --check 通过。补丁 SHA-256 为 83F9E4D3C01C9FEF377D53DD41F013127268079B3144930107559C23A5098932。用临时 GIT_INDEX_FILE 和 GIT_OBJECT_DIRECTORY，从退回树执行 git read-tree、git apply --cached <补丁>、git write-tree，精确重建获审树。
- AiRailTurnService 将可选建议的 AI_TIMEOUT、AI_UNAVAILABLE 纳入确定性回退，保留已核验的铁路决策。模型派发仍通过原预算钩子记账，回退后的活动状态及版本检查仍执行。真正铁路 TIMEOUT 继续由铁路回执分类器产生 END/service_timeout。生产文案模块在两树间内容一致。

## 实际复验

- 用 git archive 和 tar 各自导出旧、新固定树至系统临时目录 railflow-31-1202-78772f3。复制本地 Maven 缓存后，以 JDK 17.0.10、Maven 3.9.9 运行 mvn.cmd -o -Dmaven.repo.local=<临时目录>/m2 -f <new>/src/backend/pom.xml package。干净修复树 148 项全过，失败、错误、跳过均 0。覆盖 G531 首查成功、实际 NO_MATCH 后用授权备选、真正铁路 TIMEOUT，另覆 6 次/75 秒预算上限、真实回环提前取消、在途模型取消与几何改版。19 项原意图测试通过。
- 跨日后原审核的系统临时副本已被清理，按原审核记录在两份新隔离副本重建同一独立探针 IndependentModelFallbackReviewTest.java，SHA-256 为 2DD029CBAB5D8D231D99217ED015B2287B4265C771435283D1094055DADE0157。在上述 Maven 命令切换 old/new 的 pom，使用 -Dtest=IndependentModelFallbackReviewTest#independentFallbackComparison test。探针从真实回环 Tomcat 执行 POST，以回环 HttpServer 模型桩分别返回 504 和 500。每种响应先原样写入 target/review-504.json 或 target/review-500.json，再统一断言。旧树两种场景均复现原缺陷，修复树两种均通过。
- 请求为 QUERY/QUERY_ONLY，行程版本 7，剩余次数 5，固定数据版本 gtfs-20261116-085531，VNP 至 NKH，出发 2026-12-01、参考 2026-11-14。铁路工具实发一次 RAIL_PLAN/DATE_OUTSIDE_COVERAGE，模型实发一次，总计 2。旧树 504 为 END/service_timeout、500 为 END/service_error。修复树两次均 HTTP 200，EXPLAIN/date_outside_coverage，保留失败区间 110000→320100、两日期、版本和实际授权 request，request 与对应 RAIL_PLAN.planRequest 相同。
- 同一独立探针将铁路 Mapper 切为 QueryTimeoutException，真实 HTTP 返回 END/service_timeout，调用记录仅 RAIL_PLAN/TIMEOUT，实发 1 次且模型接收次数未增长。旧 POST /api/ai/intent 对受控成功响应仍为 HTTP 200、Cache-Control: no-store，识别北京南与南京南；受控模型 504 仍返回 HTTP 504 和 AI_TIMEOUT 错误体。
- 将捕获的两树回环响应输入候选 JAR 服务的同源文案探针。JAR 监听 127.0.0.1:59365，PID 51484，禁用外部配置并指向不可达回环库。Orchestrator Browser 原生夹具为 PASS 8 checks，独立对照为旧 0/2、新 2/2、真正铁路超时 1/1，浏览器未捕获错误。两种旧结果分别误报铁路超时与故障，两种修复结果均显示“查询超出历史数据日期范围。”以及 2026-12-01、2026-11-14、固定数据版本和北京→南京。真正铁路超时仍显示“铁路服务查询超时，可重试。”。临时 JAR 已关闭。

## 边界

- 本次是 03 对昨日 12 固定树的独立复审。11、正式页面合成、02 写入、真实 LLM 和生产库未纳入。共享台账由协调回填，源码和远端未修改。

