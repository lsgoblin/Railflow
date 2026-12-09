# 20261118-16 后端实现独立审核

- 日期/时区：2026-11-18 / Asia/Shanghai；本轮核验约 14:51–15:08。
- 关联任务：[16](../tasks/20261118-tasks.md#20261118-16)，被审 [07](../tasks/20261118-tasks.md#20261118-07)/[08](../tasks/20261118-tasks.md#20261118-08)；新增缺陷 [17–21](../tasks/20261118-tasks.md#20261118-17)，原冲突 [15](../tasks/20261118-tasks.md#20261118-15) 保持待决策。
- 交出 → 接收：未参与实现及契约编写的独立 review 上下文 → 决策协调/开发。未修改生产代码或被审契约；未暂存、提交、push。
- 授权/基线：用户明确 coding 完毕后审核；[MVP-C1.1](../docs/design/mvp-contract.md)、[06 复审](20261118-06-mvp-review-01.md)、[功能清单 MVP](../docs/design/feature-list.md#mvp)、[开发交付](20261118-08-backend.md)。既有 main / d7f70d5 的未提交改动全部保留。

## 1. 结论与影响

本次实现建立了固定 GTFS 的整包导入、数据版本和六个公共只读接口，按原服务日输出累计时刻，并从同版本 shape 裁剪所乘区间。三个真实样例和主要几何规则经独立运行吻合。

**07 打回，08 打回。** 07 的激活违反尚未修改的硬校验条款（15），另有未知 schema 误报就绪（17）、正常 SQL 异常未落 FAILED（18）及导入汇总文字错误（21）。08 的格式校验优先级（19）和 imports 默认分页（20）不符合明确 HTTP 契约。上述结论不以测试数量替代验收，不因固定包可导入而批准例外；07/08/16 的状态由协调上下文回写。

按本机单用户历史回放、单个导入进程、固定约 478 万源记录的规模判断；未扩展成压力/全产品审核。未发现需要增加框架、依赖或基础设施的理由。

## 2. 必须处理的发现

1. **P1：193 条发车早于到达仍激活（原任务 15）。** `ImportService.java:757–762` 将 `arrival_seconds>departure_seconds` 仅加入 warnings；C1.1 §3/§4 仍要求拒绝激活。独立查询 dev/test active 均为 193，隔离全包重试也输出 SUCCEEDED 和同一警告；例如 `02000K706610` seq9，47:53:00/24:15:00。最小处理是由决策取得用户对校验策略的明确裁决，再按有效契约修改并复审；当前不能将现有激活算验收通过。另核对到 `/imports` 实现只提取 files，**不返回 warnings**，因此台账 15 所述 warnings 在该 API 的 fileCounts 中可见并不成立；不替决策设计新 DTO。

2. **P2：未知结构也被盖上迁移成功标记（17）。** `SchemaCommand.java:57–61/89` 仅执行 IF NOT EXISTS 并数表，迁移 SQL `:161` 无条件登记 version 1。预建只有 unknown_column 的 trip 表，实际 SchemaCommand 仍输出 SCHEMA_READY/14 表，trip 表没有必需列。后续导入只能在运行时失败，而运行说明已误报准备完成。应检查既有结构兼容性，拒绝不兼容结构并避免登记迁移成功；保留未知表，补一个此反例的回归即可。

3. **P2：非断连 SQL 错误留下假“导入中”（18）。** `ImportService.java:176–185` 只捕获 ImportFailure/RuntimeException；`:428` 等方法的 checked SQLException 直接到外层 `:81` 包装，绕过 markFailed。在真实 MySQL、有效连接上仅对首个 dataset_file 写入注入 SQLState=42000 的 SQLException：命令返回 DATABASE_UNAVAILABLE，run/version 留 IMPORTING，finished_at/error_code 为空，下一次命令将它记成 INTERRUPTED。应在同连接仍可用时将这类正常失败写为 FAILED；真实失联仍须退出，不能换连接绕过命名锁续写。否则失败原因与结束时间无法追溯。

4. **P2：坏参数被版本查询抢先处理（19）。** `TripService.java:41/79`、`StationService.java:23`、`GeometryService.java:40`、`ImportHistoryService.java:34` 先 resolve 再校验其余格式。实际 GET `/api/mvp/stations?datasetVersion=unknown`（缺 q）和 `/api/mvp/trips?datasetVersion=unknown&fromStopId=NKH&toStopId=AOH&referenceServiceDate=bad` 都返 404 DATASET_NOT_FOUND；§5 要求先校验格式，应返 422 VALIDATION_FAILED。将参数解析移到版本/数据库访问前，并对组合错误补 HTTP 回归，无需改变错误约定。

5. **P2：imports 默认 20 与约定 50 不符（20）。** `ImportHistoryService.java:36` 写死 20；实际 GET `/api/mvp/datasets/gtfs-20261116-085531/imports` 响应 limit=20。§5 明确 offset/limit 同 StationPage（默认 50）。将默认值对齐并增加缺省参数断言即可，否则调用方按契约获取的默认页大小错误。

6. **P2：汇总行数多写了 96,195（21）。** `src/backend/README.md:136` 和当日台账 07/共用环境/收尾写 4,874,335；九文件逐项、数据库表和 dataset_file 实际合计 **4,778,140**。这是文字加总错误，未发现漏/多导入。更正当前运行说明，并在历史记录后追加更正；不要覆盖原作者记录使失败事实消失。开发交接中的逐表数字是正确的，该交接未写这个错误总数。

## 3. 独立运行证据

所有探针源码、stdout/stderr、HTTP 原始 JSON 和指纹均在忽略目录 `output/review16/`。未安装依赖；JDK 17.0.10、Maven 3.9.9、本地已有依赖及 MySQL 8.4.13。凭据仅经私有加载器注入当前 shell/子进程，没有输出值或读取管理员 JSON；未使用 mysql 命令行密码参数。

| 独立操作/实际命令 | 结果及边界 |
| --- | --- |
| `JAVA_HOME=...jdk-17`；`mvn.cmd -o -Dmaven.repo.local=D:/test/RailFlow/output/.m2/repository test`（src/backend） | BUILD SUCCESS，21/21，失败/错误/跳过均 0。几何 9、CSV/字段 8、累计时刻 4。该命令由 review 实际运行；这些仍是纯算法/解析测试，不含 MySQL/HTTP 自动化。 |
| `ReviewProbe audit`；`ReviewProbe scan` | dev 只读 active=1、test active=2；九文件表头、解压字节 SHA、源/导入数量及业务表行数逐项吻合。agency 1、calendar 23,041、feed 1、routes 11,806、shapes 4,612,246、stop_times 109,793、stops 3,180、translations 6,266、trips 11,806；dataset_file 9。字节 SHA 详见 scan.txt/db-audit.txt，不把读取 ZIP 叫作首次实际导入。 |
| `ReviewProbe schemaBad/inspect` | 用真实 SchemaCommand、真实 SQL、真实 test MySQL；仅 JDBC 层将 14 个表名和 CHECK 名统一加 review16_ 前缀。预建坏 trip 表后实际命令输出 SCHEMA_READY，SHOW COLUMNS 仍仅 unknown_column，确认 17。原表和 active 未改。 |
| `ReviewProbe fault/inspect` | 同一隔离表集、真实固定 ZIP，代理仅为首个 dataset_file prepareStatement 注入一次 SQLException，未模拟数据库内容或断连。留 IMPORTING，确认 18；不是自然数据库故障的声称。 |
| `ReviewProbe full` + `ReviewProbe kill` | 首次全量隔离重试在 IMPORTING 后进入 VALIDATING；对记录在 connection.id、且与 IS_USED_LOCK 相等的**本轮自有物理连接 84**执行 KILL CONNECTION。锁变 NULL，worker 返回 DATABASE_UNAVAILABLE/CommunicationsException；随后未换连接续写。形状此时已导入 4,612,246 行；不是中途批次断连测试。 |
| 自有 JVM 强杀与重试 | PID 51484 在清理前次非 active 隔离数据时强杀；即时快照仍见服务端在途 DELETE/锁 90，未宣称锁立即消失。后续 PID 60724 独占获得锁后清理/重试，最终 SUCCEEDED/run3/95,870 ms，全部九文件和表数量吻合；run1/2 为 INTERRUPTED。强杀发生在 cleanup，不能替代作者此前所述插入批次强杀。 |
| 实际 jar schema，probe 持锁时 | exit 3 IMPORT_IN_PROGRESS，589 ms，证明 schema/import 互斥；源码全部导入/验证/清理/激活使用同一个传递的 Connection，无异步 worker。 |
| 实际 jar import 损坏 ZIP | exit 2 PACKAGE_HASH_MISMATCH，298 ms；test 原 active 指针、业务表数量未改。损坏文件为 output/review16/damaged.zip。 |
| 实际 jar import 同固定包 | exit 0 NOOP/run3/datasetId2/523 ms；原业务数量未变，仅追加正常 NOOP 流水。 |
| 实际 jar schema 再执行 | exit 0 SCHEMA_READY，14 表，activeDatasetId=2，387 ms；保留原指针。 |
| `ReviewProbe time` | 用实际 ImportService.toTimestamp(Instant.now()) 和实际 JDBC setTimestamp 写本轮 TEMPORARY DATETIME 表，对照 UTC_TIMESTAMP(3)：07:00:13.019 vs 07:00:13.101，TIMESTAMPDIFF=0 秒。当前加载器/JVM/驱动组合未发现 UTC 存储错位，不将其列为缺陷。 |
| 自有 web PID 59148 / 18086；`http-probe.ps1` | 25 请求主矩阵，另 2 请求验证真实无 shape；均访问真实 test MySQL。完整响应和摘要见 http-*.json/http-summary.txt，未依赖原有 8080 服务的缓存或夹具。 |
| `GeometryProbe`（直接调用实际 calculator） | 全链约束强制第一经过 READY/0m、强制第二经过 READY/50m；两经过不能消歧返回 BOUNDARY_AMBIGUOUS；199.999m READY，200.001m BOUNDARY_UNRESOLVED。全部断言通过，补充而不替代原 9 项几何单测。 |

隔离全量数据由本轮新建 review16_ 表承载；其临时激活只是探针表内的状态，不是替换现有 dev/test 数据集。收尾只删除这些明确列举的本轮探针表；从未 DROP DATABASE、清空/改写原 dataset_active 或删除原 active 的业务数据。最终 dev active=1、test active=2、九张原业务表数量/九文件哈希与开场一致；原 test 只多一条已披露 NOOP 流水。

## 4. HTTP、时刻与几何覆盖

- context 返回同固定版本/日期/来源许可/WGS84；站名/ID 搜索、默认 stations limit=50、字面 `%` 转义、ID 大小写敏感验证通过。NKH→AOH 168 条，反向 AOH→NKH 169 条，非全局拒绝反向；逐条核对 departureSeconds、二进制 trip_id 顺序。源码 JOIN 均带 dataset_id，保留 board/alightSequence，未截断结果或将重复停站按名称去重。
- 同站 422 SAME_STATION；坏日期/缺 q/limit101 为 422；超覆盖 422 DATE_OUTSIDE_COVERAGE；未知站点/车次 404；G531 在 11/03 为 409 SERVICE_NOT_RUNNING；AFH→ZIF 在 11/03 为 200 NO_SERVICE_ON_DATE。两个格式优先级反例及 imports 默认值明确失败，见发现 4/5。
- T297/HBB：26:06:00、93960、2026-11-17T02:06:00+08:00、dayOffset=1；K548/seq43：70:57:00、255420、2026-11-18T22:57:00+08:00、dayOffset=2。没有按服务器当天查询或取模 24。
- G7179：READY/224 点，61.143/112.702m；G531：READY/700 点，140.489/42.728m，止于 NKH；T297：READY/1248 点，17.470/1.002m，止于 HBB。与 06 原始测量吻合。JSON 坐标系为 WGS84、边界投影加中间原 shape 点；源码未做 GCJ 转换、补站点直线、倒置 shape 或按停站下标切点。
- 真实无 shape trip `01000040820H`，BAB seq1→QHX seq11：HTTP 200/UNAVAILABLE/NO_SHAPE/points=[]/两距离 null，文字停站照常存在。错误站序匹配返回 422 SEGMENT_ORDER_INVALID。
- HTTP 成功/错误 DTO 及错误 envelope 已检查；公共只读范围没有账号/用户写入/admin 端点，未扩大到 Session/属主功能。源码无通配 CORS。

## 5. 日志、指纹与未覆盖

读取了实际 importer/schema/web 调用链、迁移、配置、三个测试文件及 README。动态日志中的标准错误信息没有外部堆栈、SQL、本地包路径或连接值；在本轮全部 *.err 对 jdbc:/password=/DB_PASSWORD/apiKey/Bearer 等模式计命中 0。API history 只生成标准中文 message 和数字 fileCounts；这也解释了 warnings 未被返回的事实。未将无异常日志等同于所有未来故障都已验证。

| 文件/集合 | SHA-256 |
| --- | --- |
| C1.1 契约 | C5265489973836773717833ACA3EBE6F1FFD664B7EB34175DA15C86000A5124C |
| 固定 ZIP | 4D60E72512C4595B516A5E13BE41235C87620A1C39D38FD2310E1094A5D9666D |
| 实际 jar（未重打包） | EC22AD57C0B41D143A4064BE8D70CB9BC18867C77D65DECE8343B6797511B72A |
| 后端 50 文件逐项指纹清单 output/review16/backend.sha256 | 6064A6C446DC6210062C87087FBD318B1E2E1DF6F3250919FCE252BC3174BE90 |
| ImportService.java | 25EFA237C5CA05BEBC3D7284EC63DD7F15230E8E82E5551CBF04E5424A0D684D |
| SchemaCommand.java | 3071C518B424EA89CDDB35BA06ADC5985961DAC0582CEEA87DE629233966DBE5 |
| SegmentGeometryCalculator.java | 613A4868EB22C3753F6FB091C634417B0C48DBCCCFA8745800E36C63B5B29A14 |
| ReviewProbe.java | B13999576FD6432504098F5A751CB0D727156CE0F61B08DF4640C195BCD56DDA |
| http-probe.ps1 / GeometryProbe.java | 962E92122C2E55E0B3788828262C133BF9AB59CC81085F9AF4B8A10F53472C48 / 8CA388B0E4542DF10BCCCFBB66BA8387B2EA951D1087F52253A1C86EE8CEBA09 |

未覆盖：真实高德底图/铁路逐段贴合、前端联动、并发查询压力、本轮首次空白原库导入、原库无 active 时的真实 HTTP 503、数据库不可用时的 HTTP 503、全系统网络故障、mid-insert JVM 强杀、自然发生的死锁/磁盘满、独立重跑同名异哈希 fixture。相关源码/现有 run1 INTERRUPTED 已查看；作者自述的 75s、344MB、首次/批次强杀、同名异哈希等证据保持作者自测属性。此次另有真实隔离全包/断连/cleanup 强杀/恢复证据，不据此声称已逐项重演作者全部场景。

原 8080 Java PID 22956 未动；本轮自有 web 59148 已停止，探针 JVM 均已退出。没有剩余本轮后台进程。下一步按 15 作明确裁决、修复 17–21 并补有针对性的自动化验收，再交未参与修复的独立上下文复审；不批准当前版本交付，也不替用户做最终验收。
