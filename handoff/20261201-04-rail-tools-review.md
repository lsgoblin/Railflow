# 20261201-04 铁路工具执行与回执独立审核

- 日期与时区为 2026-12-01 / Asia/Shanghai。由未参与实现的 [railflow-31](ao://sessions/railflow/railflow-31) 复核，交 [协调会话](ao://sessions/railflow/railflow-2)。
- 关联 [当日 04](../tasks/20261201-tasks.md#20261201-04)、[AI 会话阶段清单](../docs/step/ai-conversation.md)、[规划师回合契约](../docs/design/ai-intent.md#规划师回合契约)、[需求 §7.6](../docs/design/design-spec.md#76-业务工具调用与结果决策)及 [历史规划契约](../docs/design/city-replay.md#城市目录与历史规划接口)。开发交接位于 C:/Users/李/.ao/data/worktrees/railflow/railflow-35/handoff/20261201-04-rail-tools-development.md。
- **固定树审核退回，有两项 P2。** 固定树为 7b745b03c1a97a32c2703f3cdeedfa67aef96f75，相对基线 1de386adc2e505434dd3c437c3a78bde2f8bdca9。开发分支 HEAD 经只读查询仍为基线，审核从 Git 对象导出固定树。当前开发暂停，结论仅交协调。

## P2　预算钩子内取消或改版后，仍会派发服务

- 位置为固定树 AiRailTools.java 第 125、146、177 行起的三处派发。requireCurrent() 在 beforeDispatch.accept(...) 之前执行，钩子返回后直接调用服务。服务返回后才再次检查活动状态与版本。
- 复现一（cancelledDuringBudgetHookMustNotDispatchDirectory）。打开授权目录词 VNP 的 QUERY_ONLY 回合。预算钩子设置取消标志并返回，checkActive 在看到标志时抛 CancellationException。调用 lookup("VNP")。实际调用列表为 [DIRECTORY_LOOKUP]，之后才抛取消。期望调用列表为空且目录服务没有被派发。
- 复现二（changedVersionDuringBudgetHookMustNotDispatchDerivedGeometry）。G531 正常规划。仅在 RAIL_GEOMETRY 预算钩子中将当前版本从 7 升到 8，钩子正常返回。实际调用列表为 [RAIL_PLAN, RAIL_GEOMETRY]，之后才抛 AI_ITINERARY_VERSION_MISMATCH。期望只有 [RAIL_PLAN]，并阻断轨迹调用。
- 影响为已知取消或改版后的派发及审计记录。两例的事后校验均阻止返回回执，未发生行程写入。复审应核对目录、首查或备选及派生轨迹三处，在钩子返回时已经失效的回合不能再派发。

## P2　前缀轨迹超时覆盖已知的铁路部分解或日期越界类别

- 位置为固定树 AiRailTools.java 第 158–164、182–188 行。铁路结果已写入 RAIL_PLAN，轨迹服务异常时分支无条件以几何异常类别作为整份 Receipt.outcome。
- 复现一（downstreamCoverageMustRemainVisibleAsTopLevelCategory）。源包两车夹具的参考覆盖截止 2026-11-17。北京南 → 南京南（停两天）→ 上海虹桥，参考日 11-16，首段 G531 有解，第二段参考日 11-18 越界。基准回执为 DATE_OUTSIDE_COVERAGE。让前缀形状查询抛 QueryTimeoutException 后，顶层变为 TIMEOUT，而 failedLeg.index=1、failedLeg.outcome=DATE_OUTSIDE_COVERAGE、首段仍在。调用序列实际为 RAIL_PLAN/DATE_OUTSIDE_COVERAGE → RAIL_GEOMETRY/TIMEOUT。
- 复现二（partialMustRemainVisibleWhenPrefixGeometryTimesOut）。北京南 → 上海虹桥（停一天）→ 南京南，夹具中第二段无匹配，首段 G531 保留。基准回执为 PARTIAL。对同一首段注入形状查询超时后，顶层变为 TIMEOUT，失败区间仍为 UNCONNECTABLE。调用序列实际为 RAIL_PLAN/PARTIAL → RAIL_GEOMETRY/TIMEOUT。
- 契约要求后段未接上用 PARTIAL，后段越界用 DATE_OUTSIDE_COVERAGE，并保留前缀。应保留可供 05 决策的铁路类别和失败区间，同时在几何条目或对应调用记录表达超时。完整铁路方案的几何服务超时和业务无形状继续按各自类别表达。越界复现中的备选仍被正确拒绝。

## 已通过的独立验证

- 用 git cat-file -t 7b745b03c1a97a32c2703f3cdeedfa67aef96f75 核实为 tree，以 git diff --name-status、git diff --check 及逐文件 diff 对照基线。五个文件为 ai-intent.md、ErrorCode.java、AiRailTools.java、CityPlanner.java、AiRailToolsTest.java，空白检查通过。现有 AI controller、前端及 Mapper SQL 无差异。
- git archive --format=tar --output=<审核临时目录>/source.tar <审核树> src/backend，再 tar -xf 到系统临时目录 railflow-31-dec01-83417c81。复制已有 Maven 缓存至临时目录，使用 JDK 17、Maven 3.9.9 执行 mvn.cmd -o -Dmaven.repo.local=<审核临时目录>/m2 -f <审核临时目录>/src/backend/pom.xml test。固定树 112 项通过，0 失败、错误或跳过，含新工具 13 项、原意图 19 项和原 CityPlanner 15 项。
- 受信任 Java 入口绑定请求 ID、起始行程版本、操作与边界、数据版本、目录词和生命周期钩子。Query/Compare 要求 QUERY_ONLY，问候等非铁路操作拒绝。目录、规划和几何均取所绑定版本，经现有 DatasetResolver 校验活动数据集。授权绑定一次，备选组由服务端按索引派发，保持未放宽的节点、换乘和停留，日期同步偏移。回执带方案 ID、日期、区间和累计调用记录。
- 通过 Get-FileHash -Algorithm SHA256 核对本机 GTFS ZIP 为 4D60E72512C4595B516A5E13BE41235C87620A1C39D38FD2310E1094A5D9666D，并读取其 trips、stop_times、stops、calendar_dates、shapes。源包 G531 为 240000G53106/S98/shape-745，从 VNP/1 06:08 到 NKH/10 10:42，源形状 935 点。G3059 为 5l000G305901/S75，从 NKH/1 06:14 到 AOH/3 07:29，无 shape_id。两车均在 11-16 开行。
- 独立 JUnit 探针从源包读取两趟完整停站、站点坐标、11-15 至 11-17 的相关服务日、shape-745 的全部点。Mapper 和城市目录为受控输入，调用实际 DatasetResolver、RailTimetable、CityPlanner、TripService 和 GeometryService。G531 为 COMPLETE，VNP/1 至 NKH/10 裁剪出 700 个 WGS84 点，G3059 为 GEOMETRY_MISSING/NO_SHAPE。两例的工具方案与原有 CityPlanner.plan DTO 相等。差异也显示常规入口保持原搜索，诊断另用同一时刻快照，诊断候选未参与输出。
- 两车范围内，VNP → NKH 在 11-17 不匹配，授权备选从出发 12-01／参考 11-17 切到出发 11-30／参考 11-16，D0/R0 偏移保持。成功轨迹前的实际预算及回执顺序为 DIRECTORY_LOOKUP/UNIQUE_MATCH → RAIL_PLAN/NO_MATCH → RAIL_PLAN/COMPLETE → RAIL_GEOMETRY/COMPLETE。目录命中和首查之前的备选均被拒绝。这个无匹配结论仅适用两车夹具。
- 独立探针源位于系统临时目录 railflow-31-dec01-83417c81/src/backend/src/test/java/com/railflow/rail/IndependentRailToolsReviewTest.java。在相同离线命令加入 -Dtest=IndependentRailToolsReviewTest。最终结果为 6 项，2 项通过、4 项断言失败，失败对应上面两类缺陷。日志在该临时副本的 src/backend/target/surefire-reports 下。

## 范围与未覆盖项

- 04 的实际范围是 Java 服务内工具和回执。05 的 HTTP 回合、真实模型和应用决定尚未接入，本次未实测 HTTP 会话、Session 属主、跨浏览器到服务端的真实取消传播、应用幂等、全量 MySQL 或地图渲染。固定树无既有 /api/ai/intent 处理类变更，原有意图测试通过。
- 景点只核对依赖。现有 AmapPlaceSearch 走服务端普通关键词入口，停留身份、所选方案的实际到达站、按城市或站点周边查询能力及账户配额仍由景点阶段处理。未访问真实高德、LLM 或生产库。
- 审核仅新增本交接及专用临时目录内的复验材料。共享台账、开发工作树、生产源码和远端保持原状。暂停期间仅协调接收结论。

