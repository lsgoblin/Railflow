# 20261201-08 铁路工具两项 P2 修复交接

- 日期和时区为 2026-12-01 / Asia/Shanghai。开发交 railflow-31 独立复审和协调回填。关联 [当日 08](D:/test/RailFlow/tasks/20261201-tasks.md#20261201-08)、[04 独立审核](D:/test/RailFlow/handoff/20261201-04-rail-tools-review.md) 和 [原开发交接](20261201-04-rail-tools-development.md)。
- 工作树为 `C:/Users/李/.ao/data/worktrees/railflow/railflow-35`，分支 `ao/20261201-04-railflow/rail-tools`。基线 HEAD 为 `1de386adc2e505434dd3c437c3a78bde2f8bdca9`。退回树为 `7b745b03c1a97a32c2703f3cdeedfa67aef96f75`，08 复审树为 `ffecf5ea6355f8e9b37cfed1075c7f04c2beb6db`。05 只读接口另列候选。08 树仅修改执行、回执分类、专用测试及对应契约，原 04 审核记录可继续复核。
- 生产代码统一在预算钩子正常返回后、目录／铁路（首查和备选）／派生轨迹实际派发前检查版本与取消。失效时发生在规划索引推进、服务调用和调用记账之前。派发后原有检查仍负责隔离迟到回执。
- 铁路已知为 PARTIAL 或 DATE_OUTSIDE_COVERAGE 时，保留顶层类别、失败区间与已有前缀。轨迹超时或故障进入几何项及对应 calls，保留可得的错误码。完整铁路方案的轨迹超时、轨迹缺失及服务故障分别分类。
- 用 `git archive --format=tar <tree> src/backend` 导出两棵树至临时目录。分别从审核者的只读副本复制同一 `IndependentRailToolsReviewTest.java` 至临时测试目录。JDK 17、Maven 3.9.9，运行 `mvn.cmd -o -Dmaven.repo.local=D:/test/RailFlow/output/.m2/repository -f <临时根>/src/backend/pom.xml -Dtest=IndependentRailToolsReviewTest test`。退回树 6 项中 4 个断言失败，重现取消后仍有 DIRECTORY_LOOKUP、改版后仍有 RAIL_GEOMETRY，以及 PARTIAL 和 DATE_OUTSIDE_COVERAGE 各被 TIMEOUT 覆盖。08 树同一探针 6/6，四项全部转绿，并验证 G531 裁剪 700 WGS84 点、G3059 无形状、旧规划 DTO 等值和授权日期偏移。日志在系统临时目录 `railflow-08-repro-74cb3e8a` 与 `railflow-08-verify-7b87b749` 下的 `src/backend/target/surefire-reports`。
- 工作树在加 05 接口前运行 `mvn.cmd -o -Dmaven.repo.local=D:/test/RailFlow/output/.m2/repository -f src/backend/pom.xml test`，全量 120/120，含 21 项工具测试。新增 8 个案例补足目录取消、首查及备选改版、派生轨迹改版，及两种铁路类别分别叠加几何超时和故障。相对退回树的 `git diff --check` 通过。
- 本次是开发自测和对审核探针的复跑。实际 HTTP、浏览器取消传递、02 写入、05 模型调用、全量数据库和地图目检属于联调。既有几何服务已派发的同步调用仍可能执行至返回。独立复审和本地功能提交待接续。
