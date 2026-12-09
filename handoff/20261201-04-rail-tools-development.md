# 20261201-04 铁路工具执行与回执开发交接

- 日期与时区为 2026-12-01，Asia/Shanghai。开发 → 02/03/05 接续和独立审核。
- 关联 [20261201-04](D:/test/RailFlow/tasks/20261201-tasks.md#20261201-04) 和 [05](D:/test/RailFlow/tasks/20261201-tasks.md#20261201-05)。共享主台账由协调会话回填。
- 授权以当日用户指令、主检出阶段清单以及 [会话契约](../docs/design/ai-intent.md#铁路工具执行与回执)、[需求 §7.6](../docs/design/design-spec.md#76-业务工具调用与结果决策) 和 [历史规划契约](../docs/design/city-replay.md#城市目录与历史规划接口) 为准。
- 工作树为 `C:/Users/李/.ao/data/worktrees/railflow/railflow-35`，分支 `ao/20261201-04-railflow/rail-tools`，由较旧的 `3ac123d` 切至授权基线 `1de386adc2e505434dd3c437c3a78bde2f8bdca9`。HEAD 仍为基线，真实索引为空。候选树为 `7b745b03c1a97a32c2703f3cdeedfa67aef96f75`，临时索引构建，`git diff 1de386a 7b745b03c1a97a32c2703f3cdeedfa67aef96f75` 可复核五个文件。
- 本阶段交付是服务端工具、自测和工具契约。独立审核通过后按规则本地提交。主检出、既有 AI 意图接口和前端分流继续由各自任务维护。

## 02、03、05 接线

- `AiRailTools.open` 由受信任的服务端回合入口建立一个 `Turn`，传入 `requestId`（03 的 id）、起始 `itineraryVersion`（03 的 routeVersion）、已确认的 `operation` 和 `boundary`、服务端选定的固定数据版本、已批准的目录查询词，以及当前版本、取消与截止、派发前预算三个钩子。公共历史工具只读。HTTP 接入沿用实际回环访问约束；若读取用户行程，入口校验 Session 与属主。客户端和模型只提供待核对的输入。
- `lookup` 使用同版城市/站点目录字面检索，返回带 ID 的匹配项。地点消歧后，服务端调用 `authorizeRail(primary, continueWhen, alternatives)` 一次。根据 01 的 null 继承、空数组撤销、非空数组替换语义得到本轮有效备选，再把起终点解析为城市 ID 和可选站码。真实调用只有 `plan(0)` 首查和后续已授权索引。后续顺序要求上一笔实际 `RAIL_PLAN` 为 `NO_MATCH`。每个备选按组应用，保留中间节点、停留与换乘参数。绝对出发日变化按同一日偏移更新参考日。对相同的查询去重。
- `Receipt` 提供 `requestId`、`itineraryVersion`、`operation`、`boundary`、`datasetVersion`、`planVersion`、`outcome`、`errorCode`、`departureDate`、`referenceDate`、`failedLeg`、`plan`、`matches`、`geometries`、`calls`。有匹配区间的方案才获得服务端 UUID，包括部分区间和缺几何的诊断结果。应用只消费完整 `COMPLETE`，核对请求、起始版本与当前版本、明确修改授权和幂等。查询预览保留原行程。
- `calls` 是同一回合累计的实际调用快照，从 1 开始。每条携带 `sequence/tool/outcome` 和目录词、带实际日期与节点的 `planRequest` 或实际轨迹区间 `segment`。DIRECTORY_LOOKUP、RAIL_PLAN、RAIL_GEOMETRY 均经过派发前预算钩子；应用后浏览器加载地图图层属于页面操作。未通过授权或预算检查的动作无调用行。
- `TIMEOUT` 是服务本身超时，保持派发记录，回合取消、时限和次数用尽各由 03/05 标识。服务返回后再次校验回合和版本，迟到结果不会交给下一步。同步服务已派发的工作可能运行到返回。浏览器取消还需联动服务端回合取消，并在 02 写入时再次核对当前版本和请求。04 夹具验证的是注入取消及版本读取后的防回写边界。
- `NO_MATCH` 表示当前固定参考窗和已确认条件下未取得匹配。首段可证实日期内候选接不上时为 `UNCONNECTABLE`，诊断候选不参与规划。后段无法衔接以 `PARTIAL` 保留前缀，失败段给 `UNCONNECTABLE`。日期越界保留可用的前缀和受影响区间。全程车次有解但轨迹缺失为 `GEOMETRY_MISSING`，保留已验证车次和缺少轨迹的具体区间。服务故障和参数错误各自分类，均不放行备选。

## 自测与证据

- 使用 JDK 17 及已有 Maven 缓存运行 `mvn.cmd -o -Dmaven.repo.local=D:/test/RailFlow/output/.m2/repository -f src/backend/pom.xml test`。2026-12-01 00:49:30（Asia/Shanghai）完成，112 项通过，失败、错误、跳过均为 0。新增 `AiRailToolsTest` 13 项，既有意图提取 19 项和规划器 15 项通过。候选树对基线的暂存差异检查通过。
- 本地固定 GTFS ZIP 使用 `Get-FileHash -Algorithm SHA256` 核对为 `4D60E72512C4595B516A5E13BE41235C87620A1C39D38FD2310E1094A5D9666D`。用 .NET ZipFile 只读打开 `trips.txt`、`stop_times.txt`、`stops.txt`、`calendar_dates.txt` 核对 G531 `240000G53106 / S98 / shape-745` 在 11-16 开行，VNP 1 序 06:08 至 NKH 10 序 10:42；G3059 `5l000G305901 / S75` 在 11-16 开行，NKH 1 序 06:14 至 AOH 3 序 07:29，该车无 shape_id。
- 夹具调用实际 DatasetResolver、目录快照检索、RailTimetable 和 CityPlanner。目录成员、服务日历窗口和轨迹子服务为固定夹具。正向时刻和区间来自上述固定包摘录；备选无匹配由受控裁剪日期构造，固定包同日是否有其他车次另需完整数据验证。
- 首查有解为 RAIL_PLAN COMPLETE → RAIL_GEOMETRY COMPLETE。首查无匹配时，受控查询从回放 12-01／参考 11-15 到回放 12-02／参考 11-16，记录 RAIL_PLAN NO_MATCH → RAIL_PLAN COMPLETE → RAIL_GEOMETRY COMPLETE，D0/R0 偏移保持。首查超时只记录 RAIL_PLAN TIMEOUT，备选拒绝。G3059 为 RAIL_PLAN COMPLETE → RAIL_GEOMETRY GEOMETRY_MISSING。
- 其他断言含目录唯一/歧义/无匹配、同日期去重、成组站点与日期授权、部分结果、首段或下游日期越界、接续车提前发出和换乘间隔不足、非法站码、故障、轨迹超时、取消、改版与派发前预算。取消/改版时保留已完成的 RAIL_PLAN 调用记录并停止后续轨迹派发。

## 景点依赖与未覆盖项

- 现有入口为 `GET /api/places?q=...` 和服务端 `AmapPlaceSearch`。代码使用高德 Web 服务 v3 普通关键词搜索、服务端 Key、频率控制、超时及权限/配额错误分类，回传地点 ID、城市、区县、地址和 GCJ-02 坐标。该代码路径目前只传关键词、分页及基础返回参数，可复用作后续接入点。景点专用城市限制、类别、到达站周边、账号权限和配额需按模块清单与 OPEN-15 核对，长期引用方式等待 OPEN-10/15。
- 接续所需上下文是同一次停留的稳定身份与当前已验证铁路方案中该停留的实际到达站。该站可取前一铁路段最后一趟车的 `toStation` 及对应城市；未取得实际到达站时，景点模块按确认的城市查询。现行工具交付仅核对依赖，景点回执、去重、加入和地图联动继续按景点模块授权。
- 本次为开发自测。联调 HTTP、浏览器取消到服务端的传递、02 实际应用、05 真实模型回合及停止控制、全量 MySQL 与地图目检待后续验证。固定夹具不触及外部数据库、模型或高德。独立审核和本地功能提交仍待接续。
