# 20261118-25 后端补漏修复独立复审

- 日期/时区：2026-11-18 / Asia/Shanghai。
- 关联：[25](../tasks/20261118-tasks.md#20261118-25)、[17–21](../tasks/20261118-tasks.md#20261118-17)；接续[16 初审](20261118-16-backend-review.md)和[作者修复交接](20261118-17-21-fix-01.md)。角色：未参与修复的独立 review → 决策/开发。
- **受审实现只限提交 `fa09d424243fc1e86ed3b2affe264c6ee40ba6df`**。以下源码行号均指该提交的快照。当前 C1.2 中相关结构、失败、参数、分页要求作为验收依据；本轮不实现或批准 C1.2，不处理 24 或 11/19 前端/地图。

## 1. 逐项结论

本次修复增加了迁移列名检查、SQL 失败记录，并调整参数校验、分页及导入文档。**17、19 打回；18、20、21 通过。** 不批准 07/08 整项，已通过的三项也不代表 C1.2 导入门禁/审计/公开 warnings 已通过。

| 任务 | 结论 | 实际依据 |
| --- | --- | --- |
| 17 | 打回，P2 残留 | 缺列反例现已拒绝且不登记；但列名齐全、类型/引擎/主键不兼容仍被 SCHEMA_READY/登记 version1。正常结构幂等与指针保持通过。 |
| 18 | 通过 | 同一有效连接的 checked SQLException 落 FAILED/结束时间/错误码；真实 KILL CONNECTION 后退出、不获取第二个写连接、无失联后写请求。 |
| 19 | 打回，P2 顺序回归 | 五端点格式优先已通过，但 search 把 SAME_STATION 业务判断也移到版本/覆盖/站点核验前，仍违反既定顺序。 |
| 20 | 通过 | 真实只读 dev HTTP：默认50，1/100正常；0/101及负 offset 为422。 |
| 21 | 通过 | 快照 README 已改为4,778,140，逐项求和正确；明确旧实现的 warnings 仅在stdout/report_json，/imports不公开，保留原误算更正。 |

## 2. 仍须修复

### 17：同名列不能证明结构兼容

- 位置：`src/backend/src/main/java/com/railflow/cli/SchemaGuard.java:71` 仅检查 contains；`SchemaCommand.java:67–68/122–125` 仅读取列名后登记迁移。
- 确定复现：真实 test MySQL，在本轮独立 `review25_` 表集中预建 `review25_gtfs_trip(dataset_id BIGINT,trip_id INT,route_id INT,service_id INT,trip_short_name INT,trip_headsign INT,shape_id INT) ENGINE=MyISAM`，无主键/索引。实际 SchemaCommand 返回 exit0/SCHEMA_READY，`review25_schema_version` 为1；SHOW COLUMNS 确认字符串 ID 实为 INT、所有 KEY 为空。该结构无法按契约保存原始 trip_id，也不具备要求的事务/唯一性保护。
- 期望/最小修复：通过 information_schema 核对写入及约束依赖的必要结构，包括所需类型/长度/空值、标识排序规则、InnoDB、主键/唯一性和必要索引/状态约束；不兼容时报 SCHEMA_NOT_READY、不得新增成功登记。保留未知表，不通过覆盖/重建使其通过。允许兼容扩展，不要求无关的列顺序等完全一致。补一个“同名列但不兼容”的回归。
- 已修好的部分保留：只有 unknown_column 的原反例 exit4/SCHEMA_NOT_READY、migration行数0；正常结构重复执行保留本轮探针指针777。这不能覆盖上述剩余反例。
- 证据：`output/review25/schema-missing*.txt`、`schema-wrong-types*.txt`、`schema-good-first.txt`、`schema-good-repeat.txt`。

### 19：业务判断也被前移

- 位置：`src/backend/src/main/java/com/railflow/web/TripService.java:46–49`，同站判断在 resolve 之前。C1.2 §5 明确先格式、再版本/active、覆盖日期、站点/车次身份及业务条件；§8 将 SAME_STATION 与格式错误 VALIDATION_FAILED 分列。决策协调在本轮确认保持此验收，不改契约。
- 实际 HTTP：`GET /api/mvp/trips?datasetVersion=unknown&fromStopId=NKH&toStopId=NKH&referenceServiceDate=2026-11-16` 返回422/SAME_STATION，应404/DATASET_NOT_FOUND。dev active上的超覆盖+同站也返回SAME_STATION，应DATE_OUTSIDE_COVERAGE；有效日期下未知站点两端同名也被SAME_STATION抢先，应STATION_NOT_FOUND。
- 最小修复：保留 requireText/requireIsoDate 的前置，将同站判断放在版本、覆盖和站点身份核验后。有效版本/日期/NKH同站仍应SAME_STATION；补这三组组合错误的回归。否则相同输入的契约错误优先级继续不稳定。
- 已修好的部分保留：未知版本叠加缺参、坏日期、超长ID/查询、坏页参数等10组请求均422/VALIDATION_FAILED；数据库不可用时五个端点的坏格式也均422。参数齐全且非同站的未知版本仍404。
- 证据：`output/review25/http-summary.txt`、`same-station-summary.txt`、`dev-unknownSame.json`、`dev-outsideSame.json`、`dev-unknownStopSame.json`。

## 3. 独立命令与边界

首次在共享工作区启动 `mvn -o test` 时，外部 C1.2 编写正修改 ImportSummary/ImportService，签名不一致导致编译失败（`output/review25/mvn-test.txt`）。**这不是 fa09 的失败证据，也未据此修改或恢复他人代码。** 随后按授权用 `git cat-file blob fa09:<path>` 将52个受审文件复制到 `output/review25/baseline/`；逐字节与给定基线52文件清单全部相同，之后全部源码、classes、jar、HTTP和PoC均用该独立快照。共享 ImportService、ImportHistoryService 等后续 C1.2 修改没有混入本结论。

| 独立执行 | 实际结果 |
| --- | --- |
| 在快照 src/backend 下，JAVA_HOME=jdk-17；`mvn.cmd -o -Dmaven.repo.local=D:/test/RailFlow/output/.m2/repository package` | BUILD SUCCESS；25/25，失败/错误/跳过均0（SchemaGuard4、几何9、CSV8、时刻4）。这次由review实际运行，仍不等于HTTP/结构验收通过。 |
| `Review25Probe schemaBad/schemaWrong/schema` | 使用实际 SchemaCommand/迁移和真实 MySQL。JDBC代理仅把本轮14表/约束加review25_前缀，并将information_schema结果限定/映回这14表，避免误拿真实业务表替探针通过。未改变SchemaGuard判定。结果见17。 |
| `Review25Probe fault` | 真实固定ZIP，只在首个dataset_file prepareStatement注入SQLState42000的SQLException；run1/version1=FAILED，finished_at=2026-11-18 12:49:30.325、error_code=IMPORT_FAILED、elapsed=2259ms；DataSource获取连接1次。没有重新全包导入。 |
| `Review25Probe disconnect` | 在相同写入点，由控制连接核对IS_USED_LOCK等于本轮连接ID后，仅KILL自己的物理连接；CommunicationsException终止，DataSource获取写连接1次、断连后写请求0、命名锁NULL。run2保留IMPORTING是无法用断开的原连接落失败的真实中断状态；没有重连掩盖。 |
| 快照jar自有HTTP，`http-matrix.ps1` | test最初10组坏格式+未知版本均422；无DB的独立Web也在五端点返回422，合法/context确实503/DATABASE_UNAVAILABLE。两个Web来自同一快照jar。 |
| 快照jar连接只读dev，分页及同站组合 | 默认50、limit1/100为200，0/101/负offset为422；total8/hasMore吻合。三个同站组合反例仍失败，合法同站正常；摘要见pagination-summary.txt、same-station-summary.txt。 |

源码检查还确认 SQL 失败处理只向原 Connection 写标记，未异步写入或绕锁重连。未安装依赖、未新增基础设施、未改源码/契约/台账；凭据仅私有加载器注入进程。动态 *.err 对jdbc:/password=/DB_PASSWORD/apiKey/Bearer模式计命中0；未输出私有配置。

## 4. 数据保护、指纹与收尾

- 本轮所有非SELECT业务SQL只涉及自建review25_表；故障注入不改/重命名真实表，不改真实版本状态/指针，不DROP DATABASE。14个本轮探针表已清理。dev active=1、九表数量及九文件哈希在本轮只读前后差异0。
- **共享test存在外部并行变动**：开场active=4，收尾active=5；中途固定版本查询曾409/DATASET_NOT_ACTIVE，后观察到外部C1.2成功流水run7。两次active对应的九表行数/九文件字节哈希相同；本轮没有执行此变更、没有据此认定fa09缺陷，也没有恢复他人状态。证据为test-before.txt/test-after.txt/test-final.txt。dev中已有C1.2 NOOP流水同样只作为外部数据事实，不算本轮C1.2验收。
- 自有Web PID47452已在切换只读dev前停，PID62160/51156在收尾停止；探针JVM均退出，未停止其他服务。没有本轮后台任务遗留。

| 对象 | SHA-256 |
| --- | --- |
| 快照52文件聚合（相对路径+文件SHA，LF join） | A00F30095D9D48D96E871A6BB66EFD113FF2EE5F65439F1CA877F504C370C281 |
| 独立构建jar | 0EF0A9D677D8F50BF0C3C368C06DF03F3CD5AE95D0FEA3DD3B2F588BCE2D4878 |
| Review25Probe.java | A1DDB3F21863E02665E42EEF89D7C1E062A9E13BACB4B1FAD352B375F331998E |
| http-matrix.ps1 | E7CF5C23365AAFB8DECAECBAC69A62D03BB6831DF2EF8198D4667214B7C8AEA2 |

未覆盖：新C1.2实现/全量审计与warnings、全包重导、并发压力、真实底图/前端、自然磁盘满/死锁、结构兼容性的全部组合。这里给出的两个反例足以保留17/19打回；18/20/21通过仅限其已交付修复，不代表当前移动工作区或07/08整项已批准。状态与提交由主上下文汇总，本review未stage/commit。
