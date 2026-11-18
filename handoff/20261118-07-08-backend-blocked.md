# 20261118-07/08 后端实施前置缺口交接

- 日期/时区：2026-11-18 / Asia/Shanghai
- 关联任务：[20261118-07](../tasks/20261118-tasks.md#20261118-07)（新版后端与固定 GTFS 整包导入）、[20261118-08](../tasks/20261118-tasks.md#20261118-08)（同车次直达查询与区间几何）
- 交出角色 → 接收角色/上下文：开发 agent → 决策与讨论 agent（并供 11/19 前端联调上下文参考）
- 授权与范围依据：用户 2026-11-18 的 coding-agent 交接提示词（完成 07/08，为 11/19 前端与真实底图联调提供可运行后端）；[design-spec §6.1–6.3、§8.2](../docs/design/design-spec.md)、[功能清单 §2–§3](../docs/design/feature-list.md#mvp)、[design-models §5–§7](../docs/design/course-delivery/design-models.md)、[AGENTS.md](../AGENTS.md)、[tasks/README.md](../tasks/README.md)
- 工作区：`main / d7f70d5`，工作区已有大量未提交与未跟踪改动（前端 V1 源码、设计文档、`archive/`、`handoff/`、当日台账）。本轮只追加台账段落与本交接文件，未改源码、未暂存、未提交、未 push。

## 1. 结论

**07/08 未进入实施。** 前置条件三项缺失，已按提示词要求停止在“只读核查 + 缺口报告”，未编写实现代码、未建库建表、未导入数据、未启动服务。

- [20261118-05](../tasks/20261118-tasks.md#20261118-05)（最小数据/API 契约）状态“待开始”，`docs/design/` 下没有本轮契约文件，无表结构、路径、DTO、错误码、状态语义产出。
- [20261118-06](../tasks/20261118-tasks.md#20261118-06)（独立审核）状态“待开始”，无审核证据；且 05 无产出，06 无对象可审。
- OPEN-08/12/13/16 在[功能清单 §3](../docs/design/feature-list.md)（待确认事项表）均未确认；另缺本地开发/测试数据库的连接信息（环境变量）。

已完成的是**只读核查**：本地工具链、固定包下载与哈希、整包文件清单与行数、三个固定样例的 `trip_id`/`stop_id`/`service_id`/`shape_id`/时刻/服务日、shape 与站点坐标的贴合与歧义风险、现有前端接入点。这些是实施输入与风险评估，**不是 07/08 的交付或验收证据**。

## 2. 缺失的决定、契约与审核证据（一次列清）

| # | 缺什么 | 现状 | 需要的产出（由谁） | 阻塞范围 |
| --- | --- | --- | --- | --- |
| 1 | OPEN-12 MVP 查询入口 | [功能清单 §3](../docs/design/feature-list.md) 待确认 | 决策：确认“搜起站/终站 → 列出直达车次 → 选车次 → 停站详情 → 区间几何”的入口形态、先后关系与前后端职责 | 08 的接口集合与调用顺序 |
| 2 | OPEN-13 同站对多车次展示与排序 | 待确认 | 决策：是否全部列出、按什么排序（建议发车时刻）、是否需要上限/分页 | 08 列表返回顺序；11/19 列表展示 |
| 3 | OPEN-16 MVP 日期口径 | 待确认 | 决策：固定参考服务日还是允许选择包内参考服务日；日期来源与不可用日期语义（参考日无开行 / 超出覆盖） | 08 查询入参、错误语义；FR-EDIT-04 / FR-RESULT-02 |
| 4 | OPEN-08 底图 SDK 与接入 | 待确认 | 决策：SDK 版本、Key、白名单、署名要求；**连带确定 WGS84 → GCJ-02 的转换责任方** | 11/19-02 地图联调；08 坐标输出契约（后端转不转） |
| 5 | 最小数据/API 契约 | 无 | 决策：表名/唯一键/索引、版本状态机、导入入口与运行方式、HTTP 路径、DTO、错误码、状态语义（未激活/无直达/日期不覆盖/无 shape/边界不唯一）、参考服务日与累计时刻表示、裁剪容差与歧义判定 | 07/08 全部实现 |
| 6 | 06 独立审核结论 | 无 | review（独立上下文）：对 05 定稿逐项通过/打回 | 07/08 开工授权 |
| 7 | 数据库连接信息 | 无 | 用户/决策：以环境变量提供本地开发/测试库 `DB_URL`/`DB_USERNAME`/`DB_PASSWORD`；确认允许在该库建库建表 | 07 实际导入、08 实际查询的 MySQL 验证 |
| 8 | 导入入口形式 | 无 | 决策：明确“经评审的本地入口”（CLI / ApplicationRunner / 独立 profile）与是否允许自动 DDL | 07 实现方式（不得扩建管理后台） |

OPEN-14（导入性能与存储）按任务约定由 07 实测后回填，本节不预设结论；已测得的包规模输入见 §3.2。

## 3. 实测证据（只读，可复现）

### 3.1 本地工具链

| 项 | 实测 | 结论 |
| --- | --- | --- |
| JDK 17 | `C:\Program Files\Java\jdk-17` 为 17.0.10；PATH 上 `java`/`javac` 指向 21.0.10，`JAVA_HOME` 未设置 | 可用，但构建/运行须显式设置 `JAVA_HOME` |
| Maven | 3.9.9 已解压于 `output/tools/apache-maven-3.9.9`（PATH 无 `mvn`）；显式 `JAVA_HOME=jdk-17` 下 `mvn -v` 报 Java 17.0.10 | 可用；`output/` 为忽略目录，运行说明需给出显式路径 |
| 本地 Maven 仓库 | `output/.m2/repository` 已有 Spring Boot 3.3.5、MyBatis 等依赖；Maven Central HEAD 返回 200 | 依赖可解析 |
| MySQL | 8.4.13 二进制在 `D:\tools\mysql-8.4.13-winx64`；3306 在监听，但实例由 `D:/data/mysql-trade/my.ini` 启动（另一项目数据目录）；`root` 无密码与旧默认账号 `railflow/railflow` 均返回 1045 | **本项目无可用库与凭据**，需按 #7 提供；不得复用他人数据目录 |
| 网络 | GitHub Release API 200；Maven Central 200 | 固定包与依赖可下载 |

### 3.2 固定包（gtfs-20261116-085531）

来源：`https://github.com/wensimehrp/chinese-railway-gtfs/releases/download/gtfs-20261116-085531/output_gtfs.zip`
下载：2026-11-18，73,465,159 字节，11.8 s，落盘 `output/gtfs-20261116-085531.zip`（忽略目录）。
SHA-256：`4D60E72512C4595B516A5E13BE41235C87620A1C39D38FD2310E1094A5D9666D`
`feed_info.txt`：`feed_version=20261116`，`feed_start_date=20261101`，`feed_end_date=20270202`，发布者 `wensimehrp (Jeremy Gao)`，`feed_lang=zh`。`agency.txt`：CR / 中国国家铁路集团有限公司 / Asia/Shanghai。

| 文件 | 压缩后字节 | 解压后字节 | 数据行数（不含表头） |
| --- | --- | --- | --- |
| agency.txt | 112 | 126 | 1 |
| calendar_dates.txt | 46,138 | 389,075 | 23,041 |
| feed_info.txt | 140 | 199 | 1 |
| routes.txt | 54,547 | 207,208 | 11,806 |
| shapes.txt | 72,154,153 | 240,532,065 | 4,612,247 |
| stop_times.txt | 963,455 | 4,203,165 | 109,793 |
| stops.txt | 58,013 | 116,439 | 3,180 |
| translations.txt | 34,501 | 245,918 | 6,266 |
| trips.txt | 153,176 | 561,006 | 11,806 |

整包 9 个文件；包内无 `calendar.txt`（服务日全靠 `calendar_dates.txt`），无票价文件。解压后总量约 245 MB，`shapes.txt` 占 98%。

### 3.3 三个固定样例（包内静态核对，非接口结果）

| 样例 | trip_id | route_id | service_id | shape_id | 乘坐区间（stop_sequence / 时刻） |
| --- | --- | --- | --- | --- | --- |
| G7179 南京南→上海虹桥 | `5l000G717920` | G7179 | S75 | shape-2406 | NKH 南京南 seq1 发 06:20:00 → AOH 上海虹桥 seq5 到 07:49:00（全程 5 站，整段即乘坐区间） |
| G531 北京南→南京南 | `240000G53106` | G531 | S98 | shape-745 | VNP 北京南 seq1 发 06:08:00 → NKH 南京南 seq10 到 10:42:00；**其后仍停 KNH 昆山南 seq12、AOH 上海虹桥 seq13**，裁剪不得延伸 |
| T297 北京→哈尔滨 | `240000T2971H` | T297 | S1 | shape-287 | BJP 北京 seq1 发 12:24:00 → HBB 哈尔滨 seq8 **到 26:06:00 / 发 26:15:00**；其后 SZB 尚志 28:11、HRB 海林 30:47、MDB 牡丹江 31:18 |

站点 ID 实测：`NKH`=南京南、`AOH`=上海虹桥、`VNP`=北京南、`BJP`=北京、`HBB`=哈尔滨（另有 `BAI` 同名同坐标的重复条目）。

### 3.4 服务日历（`calendar_dates.txt`，全部 `exception_type=1`）

- S75（G7179）：91 天连续，2026-11-01～2027-01-30。
- S98（G531）：52 天稀疏（以周末为主），2026-11-01～2027-01-30。
- S1（T297）：24 天，2026-11-01～2026-11-24。
- 三样例在 11 月的**共同有效服务日**：01、02、06、07、08、09、13、14、15、16、20、21、22、23 日。
  此处只列事实，不指定固定参考日——日期口径属 OPEN-16，由决策确认。

### 3.5 几何贴合与歧义风险（只读测算）

| shape | 点数 | 起点距首站 | 终点 | 末站最近点 | 备注 |
| --- | --- | --- | --- | --- | --- |
| shape-2406（G7179） | 227 | NKH 61 m（索引 0） | AOH | 索引 226，137 m | 首末点即上下车边界，整段可直接使用 |
| shape-745（G531） | 935 | VNP 141 m（索引 0） | AOH（上海虹桥） | NKH 索引 709，61 m | 200 m 内有 2 个候选点，需容差与歧义规则；必须截断于索引 709，不能画到末端 |
| shape-287（T297） | 2130 | BJP 17.5 m（索引 0） | MDB（牡丹江） | HBB 索引 1258，114 m | 必须截断于索引 1258；后续为尚志/海林/牡丹江 |

三个 shape 均只被各自样例 trip 使用（无共享）；相邻 shape 点最大间距约 10.5–21.3 km，几何稀疏，裁剪端点为**近似位置**，需在契约中约定容差并如实标注精度。

### 3.6 其他数据事实

- 无 shape 的 trip：11,806 个中 2,611 个（22.1%）——真实数据即可覆盖“无 shape”异常场景，不必合成注入。
- 超过 24 小时的累计时刻：`stop_times.txt` 中 10,054 行时刻 ≥24:00，最大 70:57——跨日/多日累计时刻有真实样本。
- 站点重名：3,180 个站仅 3,157 个不同站名，23 组重名（如 `哈尔滨`=BAI/HBB 坐标完全相同、`沈阳北`=SBT/TAI）——站点检索必须返回 `stop_id` 并允许同名区分，不能按名称唯一定位。
- `stop_times.txt` 字段仅 `trip_id,arrival_time,departure_time,stop_id,stop_sequence`，`shapes.txt` 仅 `shape_id,shape_pt_lat,shape_pt_lon,shape_pt_sequence`——均**无 `shape_dist_traveled`**，与需求 §8.2 的判断一致，不能按距离字段或停站下标直接切点数组。

## 4. 技术方案建议（**非契约**，待 05 评审后执行）

以下只是开发侧实施建议，用于缩短 05/06 定稿后的落地时间，不代表已确认的接口、表结构或业务规则。

1. **版本化存储**：`dataset_version`（source_url、sha256、feed_version、覆盖起止、imported_at、status、各文件记录数、署名）+ `gtfs_stop` / `gtfs_route` / `gtfs_trip` / `gtfs_stop_time` / `gtfs_service_date` / `gtfs_shape_point`，全部带 `dataset_version_id`；唯一键建议 `(dataset_version_id, trip_id, stop_sequence)`、`(dataset_version_id, service_id, service_date)`、`(dataset_version_id, shape_id, shape_pt_sequence)`、`dataset_version.source_url+sha256`。
2. **导入流水线**：下载/定位固定包 → 校验哈希与必需文件 → 建 `importing` 版本行 → 按文件分批 JDBC batch 写入（建议 1,000–5,000 行/批，`rewriteBatchedStatements=true`）→ 校验（外键引用、行数、日期覆盖、样例可查）→ 事务内切 `active` → 写导入报告。同版本已 `active` 时直接返回幂等结果，不重复写数据。
3. **失败与中断语义**：新版本数据写在同一事务或按 `dataset_version_id` 隔离，失败只把该版本标 `failed` 并清理其数据；已 `active` 版本不受影响；无 active 版本时接口统一返回“数据未就绪”。
4. **时刻处理**：`arrival_time`/`departure_time` 解析为累计秒（`HH*3600+MM*60+SS`，不做取模），入库存整数秒并保留原始字符串；接口输出原始串 + 参考服务日 + 完整日期时间（如 T297 哈尔滨 26:06:00 → 参考服务日次日的 02:06）。
5. **直达匹配**：同一 `trip_id` 内 `board.stop_sequence < alight.stop_sequence`，再按 `service_id` 在 `calendar_dates` 命中参考日；运行身份用 `(dataset_version, trip_id, 参考服务日)`，不按车次名关联。
6. **区间裁剪**：按 `trip_id → shape_id` 取有序点，把上下车站坐标投影到折线，取沿线累计距离最小的点作为边界；若出现多个距离接近的局部极小（回折/重复经过）或最近距离超过容差，返回“几何不可用”，不按下标切数组、不补直线。建议容差 200 m（实测站点到最近 shape 点 17.5–141 m），具体数值待契约确认。
7. **坐标责任**：两种方案需 05 择一——(A) 后端只返回 WGS84 原始坐标，由前端 `map.js` 现有 `wgs84ToGcj02` 转换（前端已有实现，改动最小）；(B) 后端返回 GCJ-02，则前端必须移除该处转换。任一方案都需在响应中标注坐标系，避免二次转换。
8. **规模预估（待实测）**：解压 245 MB，入库后按 InnoDB 估算 350–500 MB；建议 `gtfs_shape_point` 用聚簇主键 `(dataset_version_id, shape_id, shape_pt_sequence)` 并按 shape 分批插入，避免单事务 4.6 M 行。
9. **自动化测试建议**：累计时刻解析（26:06:00/70:57）、日历命中与未命中、站序反向/同站拒绝、裁剪端点与方向（G7179 整段、G531 截断、T297 截断）、无 shape 与边界歧义返回码——均为可纯函数测试的算法，值得独立单测；导入/查询用真实 MySQL 验证。

## 5. 11/19 前端接入注意事项（现有源码本轮未改）

- `src/frontend/api.js:62-63`：`apiBase` 为空即进入 fixture 模式；`live` 模式调用的 `/context`、`/places/search`、`/planning/query`、`/ai/chat`（`api.js:142-209`）是**占位路径，无 `/api` 前缀、无 GTFS 语义**，不能当作后端契约；接入时需按 05 契约改写并处理同源空前缀情形。
- `src/frontend/app.js:6-12` 直接 `import { CITIES, STATIONS, buildPlanForScenario, stationsOfCity } from "./fixtures.js"`，并在 `app.js:35-38` 建立 `stationById`/`cityById` 映射——**仅改 API 地址不足以接入真实站点**，需把实体来源换成 GTFS 站点检索结果。
- `src/frontend/map.js:51/658`：`project()` 内先 `wgs84ToGcj02` 再 `lngLatToContainer`，若服务端返回已转换坐标会**二次转换**；转换责任须由契约明确（见 §4.7）。
- `src/frontend/map.js:874`：离线降级仍渲染 `lastView`，与 MVP“底图失败隐藏轨迹、保留文字结果”的验收不一致，需按新验收调整。
- `src/frontend/config.example.js` 无 `apiBase` 键，`config.js` 仅校验高德 Key；接入前需补配置项，且不要把 Key 写进代码或台账。
- 可复用：`tokens.css`/`app.css` 基础样式、`ui.js` 组件、搜索输入法/键盘交互、store 订阅与请求版本校验、地图适配器与覆盖物绘制。
- 保留边界：不删改现有源码、不动 `railflow.drafts.v1` 草稿、不执行 20261118-09 尚未采纳的归档/隐藏入口建议。

## 6. 待处理与下一步

1. **决策**：完成 05——确认 OPEN-12/13/16（+ 与前端相关的 OPEN-08 与坐标责任）、落定最小数据/API 契约与导入入口，写入 `docs/design/`。
2. **review**：06 在独立上下文审核 05，给出通过/打回。
3. **用户**：提供本地开发/测试库连接环境变量，确认可建库建表。
4. **开发**（前置齐备后）：07 建工程 + 整包导入（首次、同版本重复、校验失败、中断注入、耗时/存储实测）；08 查询与几何（三个样例 + 反向/同站/无直达/日期不命中/无 shape/边界歧义）；交付时按规则另出 `handoff/20261118-08-backend.md` 并回填 OPEN-14。
5. **时间影响**：11/19 的前端联调与真实底图验收依赖 07/08；若 05/06 未能在 11/18 完成，应由决策重排并对次日范围作取舍，开发不自行缩减样例、改用合成数据或宣称通过。

## 7. 审核边界

- 本交接是**开发 agent 的实施前只读核查与缺口报告**，不是 07/08 交付物、不是契约、不是审核结论；任务状态以[当日台账](../tasks/20261118-tasks.md)为准（07/08 均为“阻塞”）。
- 未编写实现代码、未建库建表、未导入数据、未启动服务、未运行任何接口或测试；§3 的包内数据核对不能替代导入后查询结果，也不能替代 11/19 的真实底图走向验收。
- 本文件发布后保留原记录；07/08 实际交付时新增 `handoff/20261118-08-backend.md` 快照并注明接续关系，不覆盖本文件。
