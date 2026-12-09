# 2026-11-19 真实数据 MVP 前端/地图联调与回归交接

- 日期/时区：2026-11-19 / Asia/Shanghai
- 关联任务：[20261119-01](../tasks/20261119-tasks.md#20261119-01)、[20261119-02](../tasks/20261119-tasks.md#20261119-02)、[20261119-03](../tasks/20261119-tasks.md#20261119-03)；跨日承接 [20261119-05](../tasks/20261119-tasks.md#20261119-05)（原 [20261118-27](../tasks/20261118-tasks.md#20261118-27)）
- 交出角色 → 接收：开发 agent（本会话）→ 11/19-04 独立 review 上下文 / 用户验收
- 授权与范围依据：用户 11/19 交接提示词；[MVP-C1.2](../docs/design/mvp-contract.md)、[功能清单 §2](../docs/design/feature-list.md)、[前端规范](../docs/design/frontend-spec.md)
- 工作区：`main / 90d498d` + 未提交改动（见 §9）。本轮**未 commit、未 push**；按用户持续授权，待 04 独立审核通过后再按功能点本地提交。
- 角色边界：本文为作者自检与交付说明，不是独立审核结论；`20261119-04` 不归本会话。

> 修复接续（2026-11-19 16:25）：04 复审打回 01/03 后，06/07/08 修复与 01/03 重跑见 [06 缺陷修复交接](20261119-06-defect-fixes.md)；本快照 §2 的 jar 哈希与 §4 的 `?dev=1` 声明以该快照为准，原正文保留为 04 审核时的历史记录。

## 1. 结论与状态

| 任务 | 自检结论 | 状态 |
| --- | --- | --- |
| 20261119-01 选站/日期/直达/停站/区间详情 | 真实数据联调通过，6 个前端功能点有证据 | 待审核 |
| 20261119-02 真实底图/轨迹/异常恢复 | 高德底图真实加载，三样例轨迹与端点核对，失败/恢复通过 | 待审核 |
| 20261119-03 回归与交接 | 16 项矩阵、运行说明、异常回归与本文 | 待审核 |
| 20261119-05（1118-27）schema 残留 | 两项反例 exit 4、正常结构通过、README 同步 | 待审核 |

不宣称 MVP 已完成；不把测试数量当完成率；未通过独立审核前不改“已完成”。

## 2. 环境与指纹

| 项 | 值 |
| --- | --- |
| JDK | 17.0.10（`C:\Program Files\Java\jdk-17`，显式 `JAVA_HOME`） |
| Maven | 3.9.9（`output/tools/apache-maven-3.9.9`，本地仓库 `output/.m2/repository`，离线 `-o`） |
| MySQL | 8.4.13，127.0.0.1:3307；dev `railflow_mvp_dev` active 指针 **1**，test `railflow_mvp_test` active 指针 **5** |
| 固定 ZIP | `output/gtfs-20261116-085531.zip`，73,465,159 B，SHA-256 `4D60E72512C4595B516A5E13BE41235C87620A1C39D38FD2310E1094A5D9666D` |
| 已知源异常清单 | SHA-256 `2D0EF97E3D0AD3F627097728F61AC18E27EA405BB84362052FC8E817E00BC2B4`（193 条/192 车次） |
| 重构建 jar | 25,596,974 B，SHA-256 `C5C0BBE843886760F3793591257819583CE4E2C0503BB1A2AA4E9FDF5826D5A5` |
| 导入规模 | 沿用 11/18 实测：九文件 4,778,140 行、InnoDB 约 344 MB、整包导入约 75 s |

> 重构建 jar 时停止并按原端口重启了上一会话的 dev 8080 / test 18080 web 进程（原 PID 44832/48612），两者现均为新 jar、仍指向各自库；`/api/mvp/context` 与 `/` 均 200。

## 3. 已交付

### 3.1 后端（20261119-05 / 1118-27 + 同源挂载）

- `SchemaGuard`：CHECK 约束规格改为“名称 + 允许值集合/归一化表达式”；`SchemaCommand` 联表读取 `information_schema.check_constraints.check_clause`；比较前归一化大小写、空白、反引号、`_utf8mb4` 前缀与 MySQL 实际存储的反斜杠转义引号，`IN` 列表按集合相等（顺序无关）比较；`ck_dataset_active_singleton` 按归一化表达式比较。
- 列字符集：`ColumnSpec` 增加字符集期望，读取 `character_set_name`；所有字符列要求 `utf8mb4`，标识列仍要求 `utf8mb4_bin`，`sha256` 为 `ascii`。额外列仍允许。
- `WebStaticConfig`（`@Profile("web")`）：同源挂载 `src/frontend`，`/` 转发 `index.html`，默认目录可用 `--railflow.frontend.dir` 覆盖；`schema`/`import` 不挂载静态文件。
- `src/backend/README.md`：单测数 33/4 → **43/14**，§4 补 CHECK 表达式/字符集校验与静态挂载，§9 更新接入状态，§10 增加 27 与 11/19-01/02 行。

### 3.2 前端（20261119-01/02）

- `api.js`：数据模式改为显式开关（默认 live；`?dev=1` 或 `config.dataMode="fixture"` 才用夹具）；新增 `/api/mvp` 的 context/stations/trips/stops/geometry 客户端；失败如实返回，**不静默回退夹具**；统一消费 `{"error":{"code","message"}}`；旧多城市/规划/AI 入口在 live 下返回 `NOT_IN_MVP`（页面不挂载）。
- `app.js`：启动先 `GET /api/mvp/context`，用 `dataset.version` 与 `defaultReferenceServiceDate` 初始化；不再用 `fixtures.js` 建实体映射；页面只保留 MVP 查询/结果/详情/地图；AI、我的行程、多城市编辑、多方案比较、票价展示退出默认交互；`railflow.drafts.v1` 未迁移/清空；旧模块保留。
- `store.js`：新增 `mvp` 状态与 reducer；选站/日期/车次/停站/几何均带 `requestId` + `pairRevision`/`tripRevision`；换站对、换日期、换车次立即清空旧结果。
- 新增 `mvp-search.js`（站名 + `stop_id` 候选、IME 组合期不发请求、键盘可选、候选含 `stop_id`）与 `mvp-panel.js`（车次卡片、停站表、几何状态、`dataset.warnings`）。
- `map.js`：底图失败时不再渲染 `lastView`，隐藏轨迹与标记，显示“底图未加载”和重试；恢复后按当前选择重绘；`?mapfail=1` 只让下一次加载失败，用于验证恢复。
- `index.html` / `app.css`：MVP 外壳与样式；统一短标“历史回放 · 参考日期/版本”。
- `config.example.js`：补 `dataMode`/`apiBase` 说明；`config.local.js` 仍未提交、未打印。

## 4. 可重复步骤

```powershell
# 1) 构建（含 43 项单测）
$env:JAVA_HOME='C:\Program Files\Java\jdk-17'
$env:MAVEN_ARGS='-o -Dmaven.repo.local=D:/test/RailFlow/output/.m2/repository'
& 'D:\test\RailFlow\output\tools\apache-maven-3.9.9\bin\mvn.cmd' -f src\backend\pom.xml package

# 2) 启动同源 web（dev 库）
. 'D:\test\RailFlow\output\mysql-mvp\load-env.ps1' -Database dev
& 'C:\Program Files\Java\jdk-17\bin\java.exe' -jar `
  D:\test\RailFlow\src\backend\target\railflow-backend.jar `
  --spring.profiles.active=web --railflow.frontend.dir=D:/test/RailFlow/src/frontend

# 3) 浏览器打开 http://127.0.0.1:8080/
#    选站 → 查直达 → 选车次 → 停站详情 → 区间上图
```

- 参考服务日默认 2026-11-16；可用 `<input type="date">` 选择包内日期，超覆盖/无开行由服务端返回并提示。
- 验证深链（只读、同一套接口与校验）：`?from=NKH&to=AOH&date=2026-11-16&trip=5l000G717920`。
- 夹具检查：`?dev=1`（页面显示“开发夹具”与警告，不作为真实证据）；底图失败/恢复：`?map=offline`、`?mapfail=1`。

## 5. 三样例（参考服务日 2026-11-16，真实 MySQL + 真实高德底图）

| 样例 | trip_id | 区间（stop_id/seq/时刻） | 几何 | 独立端点复算 |
| --- | --- | --- | --- | --- |
| G7179 | `5l000G717920` | NKH 南京南 seq1 发 06:20:00 → AOH 上海虹桥 seq5 到 07:49:00 | READY，224 点 | 首点距 NKH 61.1 m、末点距 AOH 112.7 m |
| G531 | `240000G53106` | VNP 北京南 seq1 发 06:08:00 → NKH 南京南 seq10 到 10:42:00（不延伸到 AOH seq13） | READY，700 点 | 首点距 VNP 140.5 m、末点距 NKH 42.7 m、末点距 AOH 254,082 m |
| T297 | `240000T2971H` | BJP 北京 seq1 发 12:24:00 → HBB 哈尔滨 seq8 到 26:06:00（`2026-11-17T02:06:00+08:00`，`dayOffset=1`） | READY，1248 点 | 首点距 BJP 17.5 m、末点距 HBB 1.0 m、末点距 MDB 267,384 m |

- 端点距离用独立 Haversine 复算，与 DTO `fromDistanceMeters`/`toDistanceMeters` 一致；首点近起站、末点近终站，方向正确且未越界。
- 截图（Git 忽略）：`output/mvp-shots/g7179-8080.png`、`g531-8080.png`、`t297-8080.png`、`mapfail-recover-8080.png`、`race.png`、`flow-8080.png`。
- 机器可读证据：`output/fix27/final-{g7179,g531,t297,mapfail,race,flow}.json`。

## 6. 16 项 MVP 证据矩阵

| 功能 | 本轮要求 | 证据 | 自检 |
| --- | --- | --- | --- |
| FR-DATA-01 固定 GTFS 载入 | 固定包整包入库、校验后激活、重复导入不增行 | 沿用 11/18：九文件 4,778,140 行、`SUCCEEDED`/NOOP 实测；本轮 `/context` 版本与哈希一致 | 通过（本轮未重跑导入） |
| FR-DATA-02 城市与车站基础库 | 提供 GTFS 站点 ID/名称/坐标 | `/stations` 返回 `stopId`/`stopName`/WGS84；哈尔滨 5 条、沈阳北 2 条 | 通过 |
| FR-DATA-04 来源与版本追溯 | 版本/来源/哈希/导入时间/短标/warnings | `/context` 全字段；页面短标与 `dataset.warnings` 就近显示 | 通过 |
| FR-PLAN-07 同车次直达 | 同 trip 起站在前、终站在后 | `NKH→AOH` 168、`VNP→NKH` 67、`BJP→HBB` 12；G531 止于 seq10 | 通过 |
| FR-GEO-01 关联实际铁路路径 | 同版本 `trip_id→shape_id` | 三样例 READY 224/700/1248 点，来源 `GTFS shapes.txt` | 通过 |
| FR-GEO-02 乘坐区间裁剪 | 只画所乘区间、方向正确、不越界 | 独立端点复算；G531/T297 末点距后续终点 254/267 km | 通过 |
| FR-GEO-03 坐标与缺失段 | 服务端 WGS84、前端单次转换、缺失留空 | DTO `coordinateSystem=WGS84`；`map.js` 唯一转换；NO_SHAPE 不画线 | 通过 |
| FR-LOC-01 地图工作区 | 真实底图、缩放/全程、来源、失败恢复 | 高德真实加载、`© 高德地图`；`?mapfail=1` 隐藏轨迹→重试恢复 | 通过（走向目视见 §8） |
| FR-LOC-03 本地车站检索 | 候选站名 + `stop_id`、同名可区分 | `mvp-search.js` 候选与 `stop_id`；哈尔滨 BAI/HBB | 通过 |
| FR-EDIT-03 调整具体车站 | 选择/更换起终站 | 清空/重选站后结果清空、按新站重查 40 条 | 通过 |
| FR-EDIT-04 首次日期 | 可选包内原始服务日、默认 2026-11-16、不换日 | 日期输入、覆盖范围、超覆盖 422、无开行提示 | 通过 |
| FR-PLAN-06 无解与部分结果 | 区分无直达/无开行并保留输入 | `NO_DIRECT_TRIP`/`NO_SERVICE_ON_DATE` 文案与保留站点 | 通过 |
| FR-RESULT-01 列表与选择 | 全部同车次直达、服务端顺序、不截断 | 168 条卡片，顺序与后端一致；选择联动详情 | 通过 |
| FR-RESULT-02 分段详情 | 停站顺序、原始服务日、完整到发/跨日、两端 ID | G7179/T297 停站表；26:06→次日 02:06、+1 天；NKH/AOH 等 ID | 通过 |
| FR-GEO-04 覆盖物与联动 | 换站/车次清除旧覆盖物并重绘 | 快速切换后仅最后选择；CDP 扣住旧响应再释放仍为最后选择 | 通过 |
| FR-UX-01 状态与恢复 | 无直达/无 shape/边界不唯一/底图失败的提示与恢复 | 无直达、`NO_SHAPE`、`BOUNDARY_AMBIGUOUS`、底图失败/重试、warnings | 通过 |

几何可用性分布（参考日 2026-11-16，真实数据）：`NKH→AOH` 168 条中 READY 82、NO_SHAPE 58、BOUNDARY_AMBIGUOUS 20、BOUNDARY_UNRESOLVED 8；`VNP→NKH` 67 条中 READY 63、NO_SHAPE 4；`BJP→HBB` 12 条中 READY 4、NO_SHAPE 7、BOUNDARY_UNRESOLVED 1。

## 7. 异常与边界实测

| 场景 | 实际结果 |
| --- | --- |
| 同站 | 客户端提示“出发站与到达站不能相同”；绕过前端时服务端 422 `SAME_STATION` |
| 超覆盖 2026-10-31 | 422 `DATE_OUTSIDE_COVERAGE`，界面显示服务端消息，不换日 |
| 无开行 2026-11-03（AFH→ZIF） | 200 `items=[]`、`emptyReason=NO_SERVICE_ON_DATE`，提示更换参考日 |
| 无直达（NKH→HBB） | 200 `items=[]`、`NO_DIRECT_TRIP`，保留所选站点 |
| 无 shape（K339 `240000K33900`） | 200 `UNAVAILABLE/NO_SHAPE`，面板显示原因，地图无折线 |
| 边界不唯一（G7178 `5i000G717801`） | 200 `UNAVAILABLE/BOUNDARY_AMBIGUOUS`，面板显示原因，地图无折线 |
| 未知版本/站点/车次 | 404 `DATASET_NOT_FOUND`/`STATION_NOT_FOUND`/`TRIP_NOT_FOUND` |
| 缺参/坏日期 | 422 `VALIDATION_FAILED` |
| 未开行（G531 于 2026-11-03 stops） | 409 `SERVICE_NOT_RUNNING` |
| 底图失败/恢复 | 首屏 `底图未加载 · 已隐藏轨迹`、overlay 0、168 条与详情保留；重试后 `© 高德地图`、28 路径/2 标记 |
| 快速切换/迟到响应 | 仅 1 个选中项；旧 geometry 响应释放后仍显示最后选择 |
| 换站/清空 | 旧结果立即清空，重新查询得到新站对结果 |

## 8. 未覆盖与限制（如实登记）

- **真实铁路走向的目视核对未由本上下文完成**：本会话无图像输入能力，无法查看截图。已用独立端点距离、方向与“未越界”程序化核对并保存真实底图截图，视觉走向/站点贴合交 04 独立审核或人工核对。不得把本节写成“走向已目视核验”。
- 409 `DATASET_NOT_ACTIVE`、503 `DATASET_NOT_READY`/`DATABASE_UNAVAILABLE`、500 `INTERNAL_ERROR` 本轮未重新注入；前两者在 11/18 的受控库/无 active 场景有历史证据，本轮未改对应后端代码。
- 重复导入 NOOP、导入失败/中断保留沿用 11/18 实测（run 8/9、test 库受控中断），本轮未重跑全量导入（需退役 active，超出“不清理 active”边界）。
- 站名候选只取前 20 条，无翻页 UI；未做跨浏览器/真机移动端/键盘全流程人工验收；未做并发压力测试；PS7 实机仍未复跑（沿用 24 的限制）。
- 验证使用本机已安装的 Node 24 运行 `output/` 下的 CDP 取证脚本（仅本地证据，不在仓库、不进入构建链；前端仍无 Node/npm 依赖、无构建步骤）。
- 27 的真实库反例由 `output/fix27/SchemaProbe27.java` 复用真实 `SchemaGuard` 与 `CliError.SCHEMA_NOT_READY.exitCode()`（同 26 复审方法），未直接运行 CLI 二进制；dev/test 真实库的 `schema` 命令则用重构建 jar 直接执行。
- 未改契约、ADR、功能清单；OPEN-14 在功能清单仍为“待确认”，按用户要求只登记给决策，不自行修改。

## 9. 工作区与提交

未提交文件（`git status`，按功能分组，提交时逐项 `git add --`，禁止 `git add -A`）：

- 27 / 05：`src/backend/src/main/java/com/railflow/cli/SchemaGuard.java`、`SchemaCommand.java`、`src/backend/src/test/java/com/railflow/cli/SchemaGuardTest.java`、`src/backend/README.md`
- 01/02：`src/backend/src/main/java/com/railflow/web/WebStaticConfig.java`、`src/frontend/{index.html,app.js,api.js,store.js,map.js,app.css,config.example.js,README.md}`、新增 `src/frontend/{mvp-search.js,mvp-panel.js}`
- 03：`tasks/20261118-tasks.md`、`tasks/20261119-tasks.md`、`handoff/20261119-03-mvp-integration.md`、`handoff/README.md`

不提交：`output/`（证据/截图/探针/密钥配置）、`src/frontend/config.local.js`、`target/`、日志。

## 10. 待处理与下一步

1. 04 独立 review 按 16 项与本文证据复核；重点核对真实底图走向、坐标只转换一次、旧覆盖物清理、错误优先级与 warnings 展示。
2. 缺陷先登记任务，按归属回 01/02/03/05 修复；修复后由 04 复审。
3. 审核通过后才改“已完成”并按功能点本地 commit；push/改远端仍需用户明确授权。
4. OPEN-14 等仍属决策事项，不因本轮实现自动关闭。
