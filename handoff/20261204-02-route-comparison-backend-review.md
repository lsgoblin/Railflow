# 20261204-02 多方案比较后端独立审核

- 日期为 2026-12-04（Asia/Shanghai）。独立 review [railflow-31](ao://sessions/railflow/railflow-31) 交 [协调 railflow-2](ao://sessions/railflow/railflow-2)。审核者未参与实现。
- 审核依据为 [任务 20261204-02](../tasks/20261204-tasks.md#20261204-02)、[方案展示与比较](../docs/step/results-and-comparison.md)、[前端规范 §7.4](../docs/design/frontend-spec.md#74-多方案列表与比较)及 [开发交接](ao://sessions/railflow/railflow-40/artifacts/20261204-02-route-comparison.md)。
- 固定候选树 `076cdc4a2f4d35c6f8f3f2ba89aa2b72924c5138`。核对 `refs/railflow/review/20261204-02-route-comparison^{tree}` 得到相同哈希。基线提交 `2ddd4f26f7095cec3cb03ef202978f55b368409b`，基线树 `6add0913fe725b236293f58249b16c841971d2fa`。八个文件差异，`git diff --check` 通过。
- **结论为退回。** 铁路候选枚举有 P2 缺陷。实测 HTTP 契约、默认规划首项和 AI 旧行为通过。联合结论及页面分项由协调汇总。

## P2 候选去重使有效搜索分支丢失

位于固定树 `src/backend/src/main/java/com/railflow/rail/CityPlanner.java:264–292`，具体为 `pending.putIfAbsent(key, new Variation(option, blocked))`（第 281 行）和选取后仅沿 `current.excluded()` 扩展（第 274 行和第 289 行）。相同乘车区间组成的候选可以来自两个不同的排除集合。当前按候选乘车区间在待扩展列表去重，丢掉了后一组排除条件。之后已输出的同一路径在第 281 行也不进入待扩展列表。两组排除条件允许的后继解不同，展示去重导致搜索提前丢失分支。

独立夹具设定 `A → B（停留 1 天）→ C`，首班窗口 `10:00–10:00`，最短换乘 40 分钟。`early` 与 `late` 都在首日 10:00 从 A 发车，分别在首日 12:00、次日 01:00 抵达 B，因而续程自然日不同。首项 `early → early-direct` 全程零换乘。分别排除 `early` 与 `early-direct`，都先找到零换乘的 `late → late-direct`。后一个排除集合允许保留 `early`，因此其分支仍含 `early → early-transfer-in → early-transfer-out`，该续程于同日 13:30 到 X、14:10 开，恰好 40 分钟。保留的排除集合会禁止 `early`。

| 证据 | 实际 | 预期 |
| --- | --- | --- |
| 稀疏夹具 | 返回两项，换乘数 `[0, 0]` 后停止。 | 三项 `[0, 0, 1]`，含复用 `early` 的不同合法续程。 |
| 加强夹具 | 返回三项，换乘数 `[0, 0, 2]`。`late` 的两次换乘备选入列。 | 四项 `[0, 0, 1, 2]`。一次换乘的可行解先于两次换乘方案。 |
| 控制组 | 从夹具移除竞争的 `late` 与 `late-direct`，同一候选实现返回一次换乘解。 | 证明缺失方案在同一时间窗、停留、站点及门槛下可达。 |

缺陷发生时尚有输出名额。加强夹具独立测试为 2 项中 1 项失败，失败断言在 `IndependentComparisonReviewTest.java:42`。正向用例获得两段各自变动的四种组合，每一组合唯一，第一段时间窗、停留续程和后段 39/40 分钟约束均成立。复审可沿用此夹具，核对相同路线只输出一次且仍扩展有机会产生不同后继解的搜索分支。

## 通过项与成本实测

- 独立 JDK 17.0.10、Maven 3.9.9 离线 `package`，候选 173/173、基线 171/171，零失败、错误、跳过。开发的 173/173、真实同源 HTTP 和页面证据属于开发自测。
- 固定 GTFS `gtfs-20261116-085531`、dataset id 1，在自建 MySQL 8.4.13 使用同库对候选和基线真实 Tomcat 回环比对。HTTP 34/34。默认 `/api/replay/plans` 及显式 `candidates=false` 保持原单体结构；比较请求移除 `candidates` 后与原响应完全相同，成功时首项嵌套 `plan` 同样完全一致。部分结果保留匹配前缀及 `DATE_OUTSIDE_COVERAGE`，无解保留 `NO_ROUTE`，两者 HTTP 200 且候选为空。非法换乘、错城市站码、参考日期越界保留 HTTP 422 原错误体。
- 北京南 VNP→南京南 NKH 直达返回 G531、G547、G1、G3。10:00 窗口返回 G9 直达及 G9→G821、G9→G798、G9→G3562，换乘数 `[0,1,1,1]`，展示了首班车次相同的不同续程。经天津停留的实际候选同时包含 `C2563/G3562`、`C2575/G3562` 与 `C2563/G1226`，两段均可变化。三组均检查每项实际站码、首班时间换算、服务日、停留自然日、乘降序号、逐次换乘门槛和候选级区间去重。重复请求整份 JSON 和 ID 一致。
- 两条 `/api/ai/rail-turn` 比较正常 G9（含实际几何）及无匹配，排除本来随机的 `planVersion` 后旧回执、派发和业务字段一致。AI 无比较字段，固定差异无 AI 包代码变更。
- 当前枚举最多输出四项，最多对前三个已选方案扩展。每次扩展对每条乘车区间最多启动一次完整重搜，相同排除集合跳过。因此重搜次数上界为最多三次扩展所涉及区间数之和，会随节点/乘车段数增长。四项输出上限本身没有固定耗时界限。本机暖缓存、每组交替顺序三次的 HTTP 中位数（默认 / 比较）为直达 `11 / 11 ms`、10:00 窄窗 `23 / 417 ms`、天津停留 `26 / 11 ms`。首个候选进程普通请求启动后加载的样本为 `4477 ms`。90 天停留的部分结果单样本为 `7385 / 8369 ms`，按代码未进入比较重搜分支。这些时间包含回环和序列化。

## 复跑与证据

以下 `$r` 为 `%TEMP%/railflow-31-prefix-1202-fbe2052`，审核材料在该系统临时目录。主检出和开发目录只读检查。自建 MySQL 核实 PID、命令行、随机回环端口、`@@datadir` 与启动日志后执行只读查询，退出时收尾两套 Java 及该 MySQL。固定包 SHA-256 `4D60E72512C4595B516A5E13BE41235C87620A1C39D38FD2310E1094A5D9666D`，复用此前独立导入证据 `$r/evidence/fixed-import.json`。

1. `git -C D:/test/RailFlow rev-parse '2ddd4f26f7095cec3cb03ef202978f55b368409b^{tree}' 'refs/railflow/review/20261204-02-route-comparison^{tree}'`，以及 `git diff --check <基线> <候选树>`、`git diff <基线> <候选树> -- src/backend docs/design/city-replay.md`。用 `git archive --output=<临时包> <树或提交> src/backend src/frontend` 和 `tar.exe -xf` 分别导出。候选还导出 `docs/design/city-replay.md`。
2. 以 `JAVA_HOME=C:/Program Files/Java/jdk-17` 执行 `D:/test/RailFlow/output/tools/apache-maven-3.9.9/bin/mvn.cmd -o -Dmaven.repo.local=$r/m2 -f $r/<导出目录>/src/backend/pom.xml package`。日志 `$r/compare1204/package.log` 与 `$r/compare1204-base/package.log`。
3. `powershell.exe -NoProfile -ExecutionPolicy Bypass -File $r/run-comparison-1204.ps1 -Variant compare1204 -Prefix rail`，启动两侧后运行 `python -I $r/probe-comparison-1204.py <候选 URL> <基线 URL>`。每个请求、响应、HTTP 状态、内容类型和耗时在 `$r/evidence/compare1204-http/*.json`，汇总见 `checks.json` 和 `timings.json`。
4. 在单独临时测试副本 `compare1204-fixture` 加入独立夹具，原生产 Java 源文件未动。使用同一 Maven，参数 `-f $r/compare1204-fixture/pom.xml -Dtest=IndependentComparisonReviewTest test`。证据 `fixtures-sparse.log`、`fixtures-ranked.log`、`target/surefire-reports/TEST-com.railflow.rail.IndependentComparisonReviewTest.xml`，源夹具为 `src/test/java/com/railflow/rail/IndependentComparisonReviewTest.java`。

## 未覆盖

正式页面、比较交互与地图联动由 [railflow-37](ao://sessions/railflow/railflow-37) 独立审查。真实外部模型、高德、生产数据、其他 GTFS 版本和高并发未覆盖。算法缺陷用确定性规划器夹具复现，现有固定 GTFS 的三组实际 HTTP 请求均通过其断言，未在固定 GTFS 上另找同一缺陷的数据组合。
