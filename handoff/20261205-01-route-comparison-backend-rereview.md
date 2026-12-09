# 20261205-01 多方案比较后端独立复审

- 2026-12-05（Asia/Shanghai）。未参与实现的独立 review，[railflow-31](ao://sessions/railflow/railflow-31) 交 [railflow-2](ao://sessions/railflow/railflow-2)。
- 依据 [20261205-01](../tasks/20261205-tasks.md#20261205-01)、[20261204-04](../tasks/20261204-tasks.md#20261204-04)、[20261204-06](../tasks/20261204-tasks.md#20261204-06)、[原后端退回](20261204-02-route-comparison-backend-review.md)及[开发交接](ao://sessions/railflow/railflow-40/artifacts/20261204-06-route-comparison-repair.md)。
- **后端独立复审通过。** 原 P2 已关闭，本次范围未发现新的阻断缺陷。结论限固定修复树 `a19ba078849cfb2cc4aceb887b07d3975396ca1c`，引用 `refs/railflow/review/20261204-06-route-comparison-repair`。旧退回树 `076cdc4a2f4d35c6f8f3f2ba89aa2b72924c5138`，基线提交 `2ddd4f26f7095cec3cb03ef202978f55b368409b`、树 `6add0913fe725b236293f58249b16c841971d2fa`。新旧引用吻合，旧树及基线至新树的 `git diff --check` 均通过。

## 原 P2 缺陷复审

旧树 `src/backend/src/main/java/com/railflow/rail/CityPlanner.java:264–292` 将搜索状态按已找到的候选路线合并，复用同一候选的两个排除集合仅扩展其一。修复树 `CityPlanner.java:268–302` 逐个取出排除集合，已见相同排除集合才跳过重搜。重复路线仍可扩展，路线区间键只用于输出去重。优先队列按全程换乘次数和发现次序取分支，沿用原首项与四项上限。扩展每个分支时保留原数据、站码、时间窗、门槛和停留校验。默认与 AI 不进入该比较枚举分支。

以原独立夹具的相同字节分别编译运行两树。稀疏版仅改类名以便同轮执行。两侧 `IndependentComparisonReviewTest.java` 的 SHA-256 为 `395BD2A0A3E5EAE0817E64D942CE008E8FC310AEB03AB0BC89DBFE7F710B8E17`，`SparseComparisonReviewTest.java` 为 `9FC7B74FAA7AE8057AABDE558F95DB59527D829E04EC91457314DF9BD0ECCE97`。

| 独立场景 | 退回树 | 修复树 |
| --- | --- | --- |
| 稀疏夹具按全程换乘数 | `[0,0]` | `[0,0,1]` |
| 加强夹具按全程换乘数 | `[0,0,2]` | `[0,0,1,2]` |
| 两段各自变动的四种组合 | 四项、唯一 | 同四项、顺序一致 |

复现条件是 `A → B（停留 1 天）→ C`、首班 `10:00–10:00`、最短换乘 40 分钟。分别排除 `early` 与 `early-direct` 时都先得到 `late → late-direct`。修复树仅输出它一次，同时保留允许 `early` 的分支，找回 `early → early-transfer-in → early-transfer-out`，其 X 站 13:30 到、14:10 开，恰好 40 分钟。加强版增加真实可行的两次换乘方案，修复后排在一次换乘方案之后。正向夹具覆盖首段两种车次、次段两种合法续乘和四个唯一区间组合，排除 09:59、错误续程日与 39 分钟车次。旧树 2/4，两个预期反例失败；修复树 4/4。

## HTTP、兼容与耗时

- 固定 GTFS `gtfs-20261116-085531`、dataset id `1`，自建隔离 MySQL 8.4.13，上轮已核固定包 SHA-256 `4D60E72512C4595B516A5E13BE41235C87620A1C39D38FD2310E1094A5D9666D`。候选原样独立 JDK 17.0.10 / Maven 3.9.9 离线打包 174/174，零失败、错误或跳过。开发 174/174 与 HTTP 34/34 为开发自测。
- 同库双树真实 Tomcat 对照的独立 HTTP 34/34。默认单体与旧树一致，比较首项及其外层旧字段完全一致，`candidates=false` 返回原结构。三组正向候选验证四项上限、区间键及 ID 唯一、重发整份响应稳定、服务端换乘排序、指定站码、时间窗、日期偏移、停留、逐次换乘。实际 10:00 窄窗仍有 G9 同车次的不同后续，天津停留样本两段分别有变体。部分结果保留前缀和 `DATE_OUTSIDE_COVERAGE`，无解 `NO_ROUTE`，二者仍为 HTTP 200、候选为空。
- 原 `POST /api/ai/rail-turn` 的正常摘要及几何、无匹配派发回执与退回树相同，比较排除原有随机 `planVersion`。非法最短换乘、参考日越界、错城市站码维持原 422 状态和错误体，三个样本分别有「minimumTransferMinutes 必须为正整数」「参考服务日超出数据覆盖范围」「指定车站不属于节点城市 北京市」。后端比较仍使用同一请求体及 `?candidates=true`，页面 30 秒参数由并行页面审核验证。

| 请求 | 退回树比较耗时 | 修复树比较耗时 | 修复树实际扩展分支 / 重搜 |
| --- | ---: | ---: | ---: |
| 北京南→南京南，暖缓存三次中位数 | 26 ms | 39 ms | 3 / 3 |
| 同路线 10:00 窄窗，暖缓存三次中位数 | 386 ms | 514 ms | 3 / 5 |
| 经天津停留，暖缓存三次中位数 | 19 ms | 24 ms | 3 / 5 |
| 北京西 BXP→珠海机场 ZJA，单次 | 14,068 ms | 15,812 ms | 3 / 6 |

四组旧、新比较均各有四项，候选 ID 和顺序一致。长查询复现开发交接请求，出发日 `2026-12-03` 映射参考日 `2026-11-16`，首班不早于 10:00，最短换乘 40 分钟。长查询默认单方案在同轮测得旧树 2,042 ms、修复树 1,637 ms，响应一致。上表的重搜为固定树 `CityPlanner` DEBUG 计数，退回树没有该计数。先前 HTTP 回归的 90 天停留部分结果仍维持旧语义，且不会进入额外候选重搜。

四项限制作用于结果。扩展次数可能超过前三个唯一候选，因为同路线下不同的排除集合可能还有新的后继；同一排除集合避免重搜，分支深度受逐次排除祖先方案和四项输出条件约束。单次重搜成本仍受区间数、请求节点及当日时刻影响。以上为本机串行观测值，包含 HTTP 和序列化。

## 复跑和证据位置

以下 `$r` 为 `%TEMP%/railflow-31-prefix-1202-fbe2052`。仅在独立临时目录操作，测试前核实自建库的回环进程、目录和端口，用相同固定库。主检出现有改动原样保留。

1. `git -C D:/test/RailFlow rev-parse '<引用>^{tree}'` 核对新旧引用，`git diff --check <旧树或基线> <新树>` 和 `git diff <旧树> <新树> -- src/backend docs/design/city-replay.md src/frontend/api.js`。通过 `git archive --output=<临时包> <固定树> src/backend src/frontend docs/design/city-replay.md`、`tar.exe -xf` 导出新树，复用前轮隔离导出的旧树。两侧 `CityPlanner.java` 经 Git 文本换行归一后的 blob 与固定树相符。
2. `$env:JAVA_HOME='C:/Program Files/Java/jdk-17'`，运行 `D:/test/RailFlow/output/tools/apache-maven-3.9.9/bin/mvn.cmd -o -Dmaven.repo.local=$r/m2 -f $r/repair1205/src/backend/pom.xml package`。日志 `$r/repair1205/package.log`。两份独立夹具目录 `$r/repair1205-oldfixture` 和 `$r/repair1205-newfixture`，用同一 Maven 的 `-f <副本>/pom.xml -Dtest=IndependentComparisonReviewTest,SparseComparisonReviewTest test`，读取各自 `fixtures.log` 和 `target/surefire-reports`。
3. `powershell.exe -NoProfile -ExecutionPolicy Bypass -File $r/run-comparison-1205.ps1 -Variant repair1205 -Prefix rail` 启动两侧并调用 `python -I $r/probe-comparison-1205.py <修复 URL> <退回 URL>`，保留原探针 34 项，只改证据目录为 `$r/evidence/repair1205-http`。各请求 JSON、`checks.json` 与 `timings.json` 可复核。附加计数脚本初次读错日志流，HTTP 34 项已经结束并保存。修正读取 `stderr` 后独立执行 `powershell.exe -NoProfile -ExecutionPolicy Bypass -File $r/run-comparison-cost-1205.ps1 -Variant repair1205 -Prefix rail`，其中运行 `python -I $r/measure-comparison-1205.py <修复 URL> <退回 URL>`，证据在 `$r/evidence/repair1205-cost-final/summary.json`、同目录请求响应和 `$r/evidence/repair1205-measure.stderr`。

## 未覆盖

正式页面比较、预览、采用与比较 opt-in 超时行为由 [railflow-37](ao://sessions/railflow/railflow-37) 独立审核。真实外部模型、高德、生产、其他 GTFS 快照和高并发未测。长查询为单次双侧样本。

