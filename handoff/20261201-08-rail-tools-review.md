# 20261201-08 铁路工具两项 P2 独立复审

- 2026-12-01，Asia/Shanghai。[railflow-31](ao://sessions/railflow/railflow-31) 代表独立审核，接续 [04 退回记录](20261201-04-rail-tools-review.md)。依据 [08 台账](../tasks/20261201-tasks.md#20261201-08) 和开发交接 C:/Users/李/.ao/data/worktrees/railflow/railflow-35/handoff/20261201-08-rail-tools-fixes.md。
- **结论为通过。** 两项 P2 在固定树 ffecf5ea6355f8e9b37cfed1075c7f04c2beb6db 上已修复。对照退回树 7b745b03c1a97a32c2703f3cdeedfa67aef96f75，Git 基线为 1de386adc2e505434dd3c437c3a78bde2f8bdca9。
- git cat-file -t 确认为树对象。相对退回树，git diff --name-status 和 git diff --check 核对范围和空白检查。仅 AiRailTools.java、AiRailToolsTest.java 和 docs/design/ai-intent.md 三个文件有差异。既有 CityPlanner、Controller、SQL 和前端在两树间无变化。05 的 authorizedRailQueryCount 与 railRequestForDispatch 不在此树。

## 两项 P2

1. AiRailTools.java 第 132、154、178 和 204 行。目录、首查与备选、派生几何都在预算钩子返回后再读取取消与当前行程版本。如失效，直接沿生命周期异常退出，发生在规划索引推进、服务调用及追加 calls 之前。服务返回后的检查继续拦截迟到回执。原独立探针复跑显示，取消目录的 calls 为 []，轨迹派发前改版的 calls 只有 [RAIL_PLAN]。新增测试断言了首查及获授权备选改版时 Mapper 零调用且记录不变。
2. AiRailTools.java 第 182–190 行。已知铁路结果为 PARTIAL 或 DATE_OUTSIDE_COVERAGE 时，保留顶层类别、失败区间和已匹配前缀。对应 GeometryFact 与实际 RAIL_GEOMETRY 调用记录仍保留 TIMEOUT 或 SERVICE_FAILURE，并在存在错误码时保留该码。完整铁路方案依几何结果分别产生 TIMEOUT 或 GEOMETRY_MISSING，故障不解锁备选。原独立探针复跑表明，前缀几何超时时顶层分别仍为 PARTIAL 和 DATE_OUTSIDE_COVERAGE。新增四个组合覆盖两种铁路类别叠加超时与服务故障。

## 实际复验

- 在系统临时目录 railflow-31-review08-319cd35f 下，分别以 git archive --format=tar --output=<临时副本>/source.tar <固定树> src/backend 和 tar -xf 解包至 old 与 new。使用 JDK 17、Maven 3.9.9 和复制到本次临时目录的本地 Maven 缓存。
- 用 mvn.cmd -o -Dmaven.repo.local=<临时目录>/m2 -f <new>/src/backend/pom.xml test，先执行纯修复树全量后端。共 120 项全部通过，0 失败、错误、跳过，其中 AiRailToolsTest 21 项，含本次新增 8 项。
- 从 04 审核副本复制同一份 IndependentRailToolsReviewTest.java 至两棵临时树，SHA-256 为 DEE9B86EC205E8B6A2802F522867A7031776D83D75CE134E6C95AC9A563669EF。相同 Maven 命令切换 old/new 的 pom 并加入 -Dtest=IndependentRailToolsReviewTest。退回树 2/6 通过，四个原断言按预期失败。修复树 6/6 通过。具体报告位于两个临时副本的 src/backend/target/surefire-reports。
- 源包两车夹具复验了 G531 的 700 个 WGS84 点、G3059 的 GEOMETRY_MISSING/NO_SHAPE，工具方案与原入口 DTO 相等。调用记录和预算钩子确认只有实际铁路首查 NO_MATCH 后才派发已授权的备选，日期偏移保持。这是固定 GTFS ZIP 中两趟车的受控验证。

## 复审范围

- 本次复审限于 08 的两项缺陷。05 的只读接口候选、HTTP 回合、浏览器取消传播、应用写入、真实 LLM、高德和全量数据库未纳入复验。预算钩子的计数器与取消传播仍由各自回合入口测试。已实际派发的同步调用可能继续到返回。
- 本机写入本交接与专用临时复验材料。共享台账由协调回填，审核会话未改开发工作区或索引。

