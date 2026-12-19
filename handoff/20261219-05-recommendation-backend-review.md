# 20261218-08 推荐后端独立审核（R1）

- 日期/时区：2026-12-19 / Asia/Shanghai；实际执行约 14:34–15:00。
- 关联任务：[tasks/20261218-tasks.md#20261218-08](../tasks/20261218-tasks.md#20261218-08)、[tasks/20261219-tasks.md#20261219-04](../tasks/20261219-tasks.md#20261219-04)、[tasks/20261219-tasks.md#20261219-05](../tasks/20261219-tasks.md#20261219-05)。
- 交出角色 → 接收角色/上下文：review（R1，未参与本批产出编写）→ 协调方（lead）/后续开发与复审。
- 授权与范围依据：用户 2026-12-19 审核启动与分配（R1）；[AGENTS.md](../AGENTS.md) §2.3、§5；[handoff/README.md](README.md) §3；[docs/design/attraction-recommendation.md](../docs/design/attraction-recommendation.md)、[docs/design/ai-intent.md](../docs/design/ai-intent.md)、[docs/design/stay-attractions.md](../docs/design/stay-attractions.md)、[docs/design/feature-list.md](../docs/design/feature-list.md) 的 FR-REC/FR-POI；[handoff/20261219-04-attractions.md](20261219-04-attractions.md)。
- 审核方式：只读审核工作区；未修改生产代码、测试、设计或任务台账；未 `git add/commit/push`、未切分支、未清理工作区；未调用真实高德、真实模型或默认业务数据库；工作区内只新增本报告文件（`output/` 下为忽略的测试副本、日志与独立探针）。前端验收（R2/R4）不在本报告结论内；涉及前端仅用于确认接口/兼容性前提。

## 1. 工作区与审核范围

- 分支：`codex/attraction-optimization`；HEAD：`640c6f3de726ad0ab20b090ca00a6130ffbcf184`。
- 开工 `git status --porcelain=v1 -uall`：42 行（24 个已跟踪修改、18 个未跟踪）；`git diff --stat`：24 files changed，1244 insertions(+)，197 deletions(-)。`AttractionRecommendations.java`、`NanjingRecommendationTest.java`、`NanjingPlaces.java` 等为未跟踪文件，`git diff --stat` 不包含它们；审核以工作区实际文件为准，不能按 HEAD 单独重建。
- 审核期间 R3 新增了 `handoff/20261219-05-favorites-backend-review.md`（未跟踪，非本审核写入）；本报告写入前工作区为 43 行。本审核未改动其他角色文件。审核期间协调方于 14:50 起回填 R3 结论并更新 `tasks/20261218-tasks.md`、`tasks/20261219-tasks.md`、`handoff/README.md`；这些共享文件的哈希与行号在审核期间变化，本报告在相应位置同时记录开工值与当前值，代码/设计哈希不受影响。
- 本 R1 直接范围：`src/backend/src/main/java/com/railflow/ai/AttractionRecommendations.java`、`AiAttractionTurnController.java`、`AiIntentService.java`，`src/backend/src/main/java/com/railflow/places/AmapPlaceSearch.java`；测试 `AiAttractionTurnControllerTest.java`、`AiIntentServiceTest.java`、`AmapPlaceSearchTest.java`、`NanjingRecommendationTest.java`、`NanjingPlaces.java` 及 `src/backend/src/test/resources/` 下相关夹具（本范围相关夹具为 `favorites/synthetic.sql`，属 R3；本审核只确认未跟踪状态）。
- 因调用链与契约核对需要，另读了 `PlaceSearchController.java`、`AiController.java`、`ErrorCode.java`、`GlobalExceptionHandler.java`、`AiRailTurnBudget.java`、`Params.java`、`application.yml`、`src/frontend/attractions.js`/`app.js`/`api.js` 的相关调用点，以及设计/台账/交接文件；这些文件未作为 R1 生产改动审核对象。
- 复用文件相对 HEAD 的 `git diff`：`PlaceSearchController.java`、`AiController.java`、`ErrorCode.java`、`GlobalExceptionHandler.java`、`AiRailTurnBudget.java`、`Params.java` 为空（未改）；`AmapPlaceSearch.java` 的 `search()` 与 `attractions()` 公共入口保留，内部改为委托 `page()`。
- 工作区状态记录：`output/review-r1-20261219-143621/`（隔离副本、`targeted.log`、`full.log`、`probe.log`）。

## 2. 关键文件 SHA-256（审核时工作区）

| 文件 | SHA-256 |
| --- | --- |
| `src/backend/src/main/java/com/railflow/ai/AttractionRecommendations.java` | `e85c90456a009c418f8cf9df79af286834d211a96236b2a57b929714e53de1eb` |
| `src/backend/src/main/java/com/railflow/ai/AiAttractionTurnController.java` | `1f6042c95572f5d2eef9ef9cb6e8825ed8144ef864364d3e2d3770a0ece4b82b` |
| `src/backend/src/main/java/com/railflow/ai/AiIntentService.java` | `99929e0b459d5196812d8efb659f789c9ff519ae7a1d5d3e9dd382757388a261` |
| `src/backend/src/main/java/com/railflow/places/AmapPlaceSearch.java` | `f9edfcab3e664d8bee966165f42cc92ed16da6f59a54213616283bc67d391043` |
| `src/backend/src/main/java/com/railflow/places/PlaceSearchController.java`（复用，未改） | `e0cbcc4f5c15bd3812dee6a0b252b797c01ab837a7b47e911f8472b850139ba5` |
| `src/backend/src/test/java/com/railflow/ai/AiAttractionTurnControllerTest.java` | `31b8aa7be6831f67d84e170823c868f3774e0c318856335408c70572485797a5` |
| `src/backend/src/test/java/com/railflow/ai/AiIntentServiceTest.java` | `a2c0d939ab0a3a89da69710fc26d1771b023d3b5aa0d360cb3f18c69e511ca04` |
| `src/backend/src/test/java/com/railflow/places/AmapPlaceSearchTest.java` | `0cd3f395529329c8d48ee6ba9b799b1b7949f8bad0cd77ac7547096f26c23ce1` |
| `src/backend/src/test/java/com/railflow/ai/NanjingRecommendationTest.java` | `8722259C9367FC741DDDDAEBD339BE772B4644B2FB42B4043496EB3CE60E7328` |
| `src/backend/src/test/java/com/railflow/places/NanjingPlaces.java` | `3ad6cfb5cdfb3349f528bf91136cd10ecb95bc7be584d88197e5205ec390144d` |
| `src/backend/src/test/resources/favorites/synthetic.sql`（R3 范围，未跟踪） | `eb30f8e807a111455626217432e8982289077cf00748415f3d0afb0dd38807ee` |
| `docs/design/attraction-recommendation.md` | `b57e7f9e1fe8aaeeef94754b093d720b6f77bbd49cd90bc1c20b21ec53009d48f` |
| `docs/design/ai-intent.md` | `eb967e7a4d490ec5c1d23dca6b496405d4b642496e2096a3c09877026d29c509` |
| `docs/design/stay-attractions.md` | `315c87ae171efebedaf5264a9352699c6e67ec90d58478bd4a03d31a084181f4` |
| `docs/design/feature-list.md` | `25874527672bf404b66bebc935822de2ecf128d57783b61dc538968dfedadb09` |
| `tasks/20261218-tasks.md` | `e6929008f1eb4cf2c2ed70a6b7042998e36169ea6b1060827733affc6faf42ad`（报告写入时；开工时为 `de5c5a38da7c6d995fe8f3ae686bbfeb48832ba6744fcec25b8736a7783a4e31`） |
| `tasks/20261219-tasks.md` | `5b5aa17275d63d1d69f09fc282c0fff8c096db7528129073e0f33c31b4076c39`（报告写入时；开工时为 `04897d89bf50c43a4c24bcc277ae8e83cabeec34ed620c55d57ae2dbcfee6700`） |
| `handoff/20261219-04-attractions.md` | `ee0bcc5d47ea171479136198ebd738db7df9a7d8d4df240ae7b24e335df25fad` |

## 3. 实际执行的命令与结果

环境：JDK `C:\Program Files\Java\jdk-17`（17.0.10）；Maven `D:\test\RailFlow\output\tools\apache-maven-3.9.9\bin\mvn.cmd`（3.9.9）；离线仓库 `D:/test/RailFlow/output/.m2/repository`。复制 `src/backend/pom.xml` 和 `src`（不含 `target`）到 `D:\test\RailFlow\output\review-r1-20261219-143621`；副本 `src` 下 118 个文件。运行前清除 `RF48_FAVORITE_SCHEMA/PORT/PASSWORD`，设置 `RAILFLOW_TEST_ITINERARIES=0`。

| 命令/范围 | 实际结果 |
| --- | --- |
| `git status --porcelain=v1 -uall`；`git diff --stat` | 开工 42 行（24 修改、18 未跟踪）；`24 files changed, 1244 insertions(+), 197 deletions(-)`；推荐后端新增文件均为未跟踪 |
| `git diff --check` | 退出 0，仅有 CRLF 换行警告（`handoff/README.md`、`AiAttractionTurnControllerTest.java`、`api.js`、`attractions-check.html`） |
| `mvn -o -Dmaven.repo.local=D:/test/RailFlow/output/.m2/repository -f <副本>/pom.xml -Dtest=com.railflow.ai.**.*,com.railflow.places.**.* test` | `Tests run: 143, Failures: 0, Errors: 0, Skipped: 0`；BUILD SUCCESS（23.527s）。七组：`AiAttractionTurnControllerTest` 16、`AiIntentServiceTest` 70、`AiRailDecisionTest` 21、`AiRailTurnServiceTest` 6、`NanjingRecommendationTest` 1、`AmapPlaceSearchTest` 22、`PlaceSearchControllerTest` 7 |
| 同副本 `mvn -o ... -f <副本>/pom.xml test` 全量 | `Tests run: 272, Failures: 0, Errors: 0, Skipped: 8`；25 个测试类；BUILD SUCCESS（18.327s）。8 项跳过 = `FavoriteDatabaseTest` 5（未设置 `RF48_FAVORITE_SCHEMA`）+ `ItineraryDatabaseTest` 3（`RAILFLOW_TEST_ITINERARIES=0`）。未连接数据库 |
| 独立探针：同副本新增 `ReviewR1ProbeTest`，`-Dtest=ReviewR1ProbeTest test` | `Tests run: 3, Failures: 0, Errors: 0, Skipped: 0`；BUILD SUCCESS。三个用例分别复现：主查询超时后 NEXT 请求主查询第 2 页、显式点名被旧排除条件清空、多行 message 返回 422。探针只在 `output/` 副本中，不在主区测试树，不计入 272 项 |

> 计数口径：272 项是全量回归，其中 264 通过、8 项数据库测试跳过；本报告不把 8 项跳过计入通过。作者自报的 13:31“272 项/264 通过/8 跳过”与本独立复跑一致；本结论仍以本次命令与代码核对为准，不以作者自述替代。

## 4. 逐项验收核对

| 验收项 | 结果 | 证据与说明 |
| --- | --- | --- |
| SEARCH 默认全城，不受到达站半径限制（2.1、2.3） | 通过 | `AiAttractionTurnController.java:93-94` 对 `SEARCH` 固定传 `center=null`；`AttractionRecommendations.java:199` 仅在 `center != null` 时标 `NEARBY`；`AmapPlaceSearch.java:100` 无中心走 `place/text` 且不传 `location`。`NanjingRecommendationTest:83-91` 在提供南京站的情况下断言全城请求、无 `location=`，并包含站外约 11 km 的南京博物院；`stationDoesNotRestrictCityAndProbesNeverManufacturePois` 也断言无中心。`cityFallbackAndPagingRetainFiltersAndSkipSeen` 验证“下车附近”缺站时说明按全城查，符合 FR-POI-01“缺站时说明范围”。 |
| NEARBY 使用明确中心（2.1、6.4） | 通过 | `AiAttractionTurnController.java:126` 站点周边用 `in.station`；`:133-144` 序号/名称/当前焦点解析为 `Center("POI", ...)`；`AmapPlaceSearch.java:96-99` 走 `around`、`radius=5000`、`sortrule=distance`。`NanjingRecommendationTest:133-142` 断言中心为 museum、请求 `/place/around`、半径 5000、距离 1112 米；`secondNearbyUsesPoiCenterAndNextKeepsIt` 断言 NEXT 保留 POI 中心。 |
| NEXT 保留偏好、排除、时限、返站、页码、seen，优先未见（6.2、6.3） | 部分通过 | `AttractionRecommendations.java:119-121` 以 `Preferences.previous(current)` 继承偏好并 `page+1`；`:140-144` 合并 `current.seen` 与当前项；`:188-190` 过滤已见。`conditionsAccumulateAndExplicitCorrectionsReplaceOnlyTheirFields`、`oldListAndExcludedEmptyPageDoNotLoseTheCursor`、`secondNearbyUsesPoiCenterAndNextKeepsIt`、`cityFallbackAndPagingRetainFiltersAndSkipSeen` 覆盖。**缺陷 R1-P2-02**：主查询失败、改由模型名称探测返回结果时，`page` 仍从 1 推进到 2，下一页跳过主查询第 1 页（见第 6 节）。 |
| ASK 不调用地点（8.x、通用） | 通过 | `AiAttractionTurnController.java:72`（`clarify`）、`:73`（城市不符）、`:75-78`（目标/版本/节点变化）、`:93`（多个名称）、`:95`（无 current 的 NEXT）、`:125`（多个引用）、`:142`（无法确定地点）、`:169/185`（增删不明确）均在 `search()` 前返回 ASK；`AttractionRecommendations.java:120` 的无效偏好也直接 ASK。`staleAndUnclearReferencesNeverDispatch`、`unclearConditionsAndMalformedCommandsDoNotDispatch` 断言无地点/模型调用；`endpointIsLocalAndPropagatesPlaceFailure` 断言 403 前无地点调用。 |
| 403 `AI_LOCAL_ONLY` 仅路线入口走普通地点 GET、不重试已降级请求（边界） | 后端通过；前端回退属 R2 | `AiAttractionTurnController.java:57` 在 `execute` 前调用 `AiController.requireLocal`；`AiController.java:48-55` 非回环/未知主机抛 `AI_LOCAL_ONLY`，`ErrorCode.java` 为 403；`routeJsonRoundTripAndRemoteRejectionPreserveTheEnvelope` 断言远端 403 且无地点/模型交互、本地 200 且 `no-store`、地点未配置时 503 且无 `list`。`PlaceSearchController.java:25-41` 的 GET 不受本机限制。前端“仅路线入口回退、不重复查询”未由本审核验证（R2/R4）。 |
| 单城每回合模型 ≤1、地点 ≤3（含降级）、推荐阶段 15 秒、共享限流与超时 | 通过 | `AttractionRecommendations.java:102-112` 的 `Budget` 以 `deadline=now+15s`、`placeCalls>=3` 停止派发；`:129-139` 仅一次 `attractionNames`；`:165-184` 最多两个探测；`:214-216` 返回实际计数。`AmapPlaceSearch.java:148-190` 共享 `nextRequestNanos` 限流、按剩余时间设置请求超时、`:192-209` 取消超时请求。`stationDoesNotRestrict...` 断言 15 秒截止、3 次地点、1 次模型；`modelTimeout...` 断言 1 次模型、1 次地点、NEXT 0 次模型；`partialProviderTimeout...` 断言 2 次地点；`sharedThrottleRefusesCallsBeyondTheRemainingBudget`、`providerBodyCannotOutliveTheRemainingRecommendationBudget` 断言共享限流与剩余预算超时。 |
| 模型失败服务端降级一次、未核验项不展示、部分失败不等于耗尽（8.1–8.3） | 通过（合成范围），有证据缺口 | `AttractionRecommendations.java:129-139` 捕获模型异常后仅一次普通查询；`:159-163` 主查询失败且模型有建议时继续探测；`:197` 仅在无任何已核验项且存在失败时抛错；`:202` `hasMore = more || partial`。`modelTimeoutDegradesOnlyOnceAndRetainsExclusions`、`partialProviderTimeoutDoesNotTurnIntoExhaustion`、`oldListAndExcludedEmptyPageDoNotLoseTheCursor` 覆盖；`AmapPlaceSearchTest` 的 `pageUsesUnfilteredCount...`、`providerBodyCannotOutlive...` 覆盖真实回环超时。模型/地点失败与推荐流程的“真实 HTTP 端到端”只有分别的替身测试，见第 7 节。 |
| 同名消歧、重复、附属点、排除、地址/坐标/城市、ID 64（3.1–3.4） | 通过（合成范围），有边界未测 | `AmapPlaceSearch.java:106-124` 按 `citylimit`、城市匹配、`parent`、ID 长度/控制字符过滤；`:241-273` 校验坐标与缺失字段；`AiAttractionTurnController.java:105-111` 校验客户端回传项的 ID/名称/城市/坐标/去重；`AttractionRecommendations.java:186-196` 做同名精确过滤、去重、排除、父级/设施过滤；`:79-92` 做兴趣匹配。`NanjingRecommendationTest` 覆盖异城同名、缺坐标、重复 ID、同名分 ID、虚构名称拒绝、入口/附属点过滤、排除商业街、地址展示；`explicitEntranceBeatsFuzzyResultsAndSameNameNeedsConfirmation`、`mismatchedIdentifiersAndConditionsAreRejectedBeforeDispatch` 覆盖显式入口、同名补问、客户端伪造城市/重复 ID/偏好不一致。ID 64 与坐标范围边界没有专门测试，见第 7 节。 |
| tips 与 items 同序、理由不虚构营业/交通/返站 | 通过 | `AttractionRecommendations.java:214-216` 用同一 `items` 流生成 `tips`；`:94-100` 理由只拼接兴趣匹配、`tip` 的类别/玩法建议、区县/地址、中心直线距离；`:212-213` 统一追加“营业时间、交通和游览耗时未知”及“无法保证游完或按时返站”。`NanjingRecommendationTest:98-102,130-131,138-139` 断言同序/地址/距离/未知与不保证；`stationDoesNotRestrict...` 断言 tips 数与 items 数一致。 |
| 旧动作/旧版本兼容 | 部分通过 | `AttractionCommand.decode` 保留旧字段并默认新字段；`Candidates` 新字段可为空（`AiAttractionTurnController.java:35-38,80-89`），旧 `current` 无 `mode/preferences/degraded/hasMore` 可继续；`Preferences.previous` 从旧 `keyword/exclude` 推导（`AttractionRecommendations.java:49-54`）；`cityFallbackAndPaging...`、`oldListAndExcluded...` 使用旧格式 current。**缺陷 R1-P2-01**：`message` 新增控制字符拒绝，旧客户端的多行消息会被 422 拒绝（见第 6 节）；另有 R1-P3-02 的 Amap 名称控制字符不一致。 |
| 无密钥泄露 | 通过 | `AmapPlaceSearch.java:148-167` 只在出站 URI 中携带 Key，异常按 `ErrorCode` 映射；`:211-238` 不返回上游 `info`；`mapsProviderErrorsWithoutEchoingTheProviderMessage` 断言含 Key 的 `info` 不回显；`GlobalExceptionHandler` 对 `ApiException` 返回统一错误体，对未预期异常只记录请求路径/类名。`AiIntentService.java:332-375` 的模型 Key 只进 `Authorization` 头，异常映射为统一错误码。 |
| 并发/取消/共享状态 | 通过（静态核对） | `AmapPlaceSearch.reserveRequest` 在 `synchronized(this)` 内更新 `nextRequestNanos`，等待时释放锁；`fetch` 超时/中断取消 `CompletableFuture`；`AiIntentService.requestModel` 使用单许可 `Semaphore(1)` 并在 `finally` 释放；`AttractionRecommendations` 无跨请求可变状态。`AmapPlaceSearchTest` 的共享限流/超时用例与 `AiRailTurnServiceTest` 的预算/取消用例通过。推荐回合本身没有服务端取消令牌，依赖 15 秒截止；未做并发推荐回合压力实测。 |

## 5. 19-04 矩阵第 2–6、8 组后端证据核对

依据：[tasks/20261219-tasks.md](../tasks/20261219-tasks.md) 最终矩阵（`#### 12 月 19 日最终版主区复验` 下的第 137–148 行；开工时为第 134–149 行，审核期间协调方回填 R3 后行号后移）及“N 为 J 内 NanjingRecommendationTest:84–142 与 NanjingPlaces:34–50，双回环 HTTP 替身”的说明（当前第 137 行）。最终矩阵相关行：

- 第 2 组：`S | N | N/S | N`；第 3 组：`N | N/J | N | N/J`；第 4 组：`N/S | N/S | N/S | N/S`。
- 第 5 组：`S | S | S | N/S`；第 6 组：`S | S/J | S/J | S/N`；第 8 组：`J | N/J | A/S | N/S`。

| 组 | 后端相关标记 | 是否足以支持 | 未覆盖/证据不足 |
| --- | --- | --- | --- |
| 2 | 2.2 N、2.3 N/S、2.4 N | 2.3 充分；2.2、2.4 部分 | **2.2**：N 只证明模型返回的名称被用作 `keywords` 探测（`NanjingRecommendationTest:83-93`、`NanjingPlaces` 合成记录），不能证明“代表性”选点质量；模型是硬编码回环替身。**2.3**：N 的南京博物院纬度 32.0、南京站 32.1（约 11 km）被保留，且首查无 `location=`，足以支持“超过 5 km 可入选”。**2.4**：N 断言 gate/child（`parent=park`）被过滤、museum/branch 排在 park/street 前；但“独立景点优先”的排序主要来自模型提议优先，夹具没有同等相关度的“独立 vs 附属”对照，只能算部分支持。 |
| 3 | 3.1 N、3.2 N/J、3.3 N、3.4 N/J | 充分（合成范围） | **3.1**：N 用 `keywords=` 探测并只接受完全同名，虚构名称不进入结果；J 的 `explicitEntranceBeatsFuzzyResults...` 覆盖显式点名。**3.2**：N 拒异城（南宁市）与缺坐标，tips 含地址；J 覆盖客户端 current 的城市/区县错配与重复 ID。地址只用于展示/消歧，没有独立地址源交叉核验，这是设计边界，不是实现遗漏。**3.3**：N 保留同名不同 ID，`ADD` 同名返回 ASK，重复 ID 去重，虚构名称拒绝。**3.4**：N 过滤 gate/child，J 的 `stationDoesNotRestrict...` 覆盖 `parents` 映射过滤。 |
| 4 | 4.1–4.4 均 N/S | 4.1、4.2、4.4 充分；4.3 部分 | N 第二轮断言兴趣/排除，第三轮断言 180 分钟/返站条件保留、重新查询及未知/不保证文案。**4.3** 的“距离”在该组 N 场景没有断言；距离由第 5.3/6.4 组的 NEARBY 夹具覆盖。时间/返站条件只存储、传入模型并提示限制，没有实际筛选（无营业/交通/时长数据，符合“不臆测”）。 |
| 5 | 5.4 N/S | 充分 | N 断言 `tips.size == items.size`，且按索引核对地址、类别、兴趣相符与距离；5.1–5.3 的后端 mode/city/字段实际存在，但矩阵只标 S，未把后端列为证据（属于少报，不是虚报）。 |
| 6 | 6.2 S/J、6.3 S/J、6.4 S/N | 充分（J 为 Mockito 替身；N 为回环） | 6.2/6.3 的 J 为 `AiAttractionTurnControllerTest`（places/model 为 Mockito mock），覆盖 NEXT 条件/中心/页码/seen/hasMore；N 不覆盖 NEXT/耗尽。6.4 的 N 覆盖 POI 中心、`around`、5000 米、1112 米。N 的 `NanjingPlaces` 响应不带 `count`，`hasMore` 恒为 true，因此 N 不能支持“末页/耗尽”，矩阵把 6.3 标为 S/J 是准确的。 |
| 8 | 8.1 J、8.2 N/J、8.3 A/S、8.4 N/S | 8.1、8.4 充分；8.2 的 N 标注不成立；8.3 后端 J 也可支持 | **8.1**：J 的 `modelTimeoutDegradesOnlyOnceAndRetainsExclusions` 用 mock 模型抛 `AI_TIMEOUT`，断言 modelCalls=1、NEXT modelCalls=0；真实 HTTP 模型超时与推荐流程的集成未在 N 中覆盖。**8.2**：`NanjingRecommendationTest` 没有任何地点超时/失败场景；N 不能支持“超时不展示未核验项”。J 的 `partialProviderTimeoutDoesNotTurnIntoExhaustion`（探测超时、只返回已核验项）与 `AmapPlaceSearchTest.providerBodyCannotOutlive...`（真实回环超时）覆盖该格。**8.3**：A/S 为前端；后端 J 的 `oldListAndExcludedEmptyPage...`（hasMore=false）与 `partialProviderTimeout...`（hasMore=true）也能支持。**8.4**：N 断言“营业时间、交通和游览耗时未知”及“无法保证游完或按时返站”。 |

结论：第 2–6、8 组在“合成/离线”范围内的大部分 N/J 标记有对应断言；需修正的是 **8.2 的 N**（N 无超时场景，应由 J 支持），以及 **2.2/2.4/4.3 的“部分支持”** 应在矩阵中保留限定。N 的“双回环 HTTP 替身”定义属实（`NanjingRecommendationTest:36-66` 的模型回环、`NanjingPlaces:19-57` 的地点回环），但它不覆盖 NEXT、耗尽、模型失败和地点超时；这些格的 J 是 Mockito 替身或 `AmapPlaceSearchTest` 的真实回环，不能把 N 的“回环 HTTP”字样扩展为“真实高德/真实模型”。矩阵第 137 行“各格仅限合成范围”的限定必须保留。

## 6. 缺陷清单

P1：0 项。P2：2 项。P3（代码/契约）：4 项。另有 1 项矩阵证据标注问题和 1 项低风险顺序观察。

| 编号 | 严重度 | 位置 | 复现/实际/期望 | 证据 |
| --- | --- | --- | --- | --- |
| R1-P2-01 | P2 | `src/backend/src/main/java/com/railflow/ai/AiAttractionTurnController.java:68,100-103`；对照 `AiController.java:36`、`common/Params.java:33-39` | 对 `/api/ai/attraction-turn` 发送 `message` 含换行/制表符（如“推荐南京景点\n不要商业街”）且 `attraction` 为合法 `SEARCH`。实际：`valid(in.message, 1000)` 因 `Character.isISOControl` 拒绝，返回 422 `VALIDATION_FAILED`，不调用地点/模型。期望：与旧实现一致，接受自由文本 `message`（旧 `valid` 仅检查非空与长度；`/api/ai/intent` 通过 `Params.requireText` 接受同一消息）；或由产品明确限定单行并在两处接口/前端一致。前端 `#ai-input` 是 `textarea`，`runAi` 直接把 `aiInput.value.trim()` 传给景点回合（`src/frontend/app.js:1391-1479,1755`），多行消息可到达该端点。 | 独立探针 `ReviewR1ProbeTest.multiLineMessageIsRejectedEvenThoughIntentEndpointAcceptsIt`：`VALIDATION_FAILED`，`verifyNoInteractions(places, model)`；`probe.log`。 |
| R1-P2-02 | P2 | `src/backend/src/main/java/com/railflow/ai/AttractionRecommendations.java:121,152-163,202` | 模型返回建议“乙山”，主查询第 1 页抛 `PLACE_SEARCH_TIMEOUT`（已派发），探测“乙山”返回地点 b。实际：响应 `items=[b]`、`page=1`、`hasMore=true`（partial）、`degraded=true`；用户点“换一批”后 `page=current.page+1=2`，主查询从第 2 页开始，第 1 页的已核验结果被跳过。期望：主查询第 1 页未成功时，游标不前进（重试第 1 页）或记录失败页并在 NEXT 时回到该页；同时保留已见 ID。违反“部分核验失败不视为耗尽”“NEXT 保留……页码”“同一回合仅用一种分页来源，更换来源需重置页码并保留已见 ID”。 | 独立探针 `ReviewR1ProbeTest.nextAfterPrimaryTimeoutSkipsPrimaryPageOne`：捕获 NEXT 请求的 `page=2`；`probe.log`。 |
| R1-P3-01 | P3 | `src/backend/src/main/java/com/railflow/ai/AttractionRecommendations.java:188-193`（`exact` 在 `:186`，排除在 `:191`） | 当前列表 `preferences.exclude=["公园"]`，用户显式 `SEARCH names=["甲公园"]`，Amap 返回“甲公园”（类别“公园”）。实际：`exact=true` 后仍被旧 `exclude` 过滤，`items=[]`，回复“按南宁全城查询。没有更多匹配，请调整条件。营业时间、交通和游览耗时未知。”期望：明确指定名称优先核验并展示，或返回明确的冲突/ASK；不应把“被旧排除条件过滤”表述为“没有更多匹配”。与“明确指定景点时优先核验该名称，避免泛推荐覆盖用户意图”存在冲突。 | 独立探针 `ReviewR1ProbeTest.explicitNameIsRemovedByPreviousExclusion`：`items` 为空、回复含“没有更多匹配”；`probe.log`。 |
| R1-P3-02 | P3 | `src/backend/src/main/java/com/railflow/places/AmapPlaceSearch.java:106-111`；对照 `AiAttractionTurnController.java:100-110` | Amap 返回的 POI 名称含 ISO 控制字符（如 `\n`）时，`page()` 只检查 `name` 长度（>128）与 `poiId` 控制字符，不拒绝 `name` 控制字符；该地点进入首次响应。客户端把列表作为 `current` 回传后，`validItems` 用 `valid(p.name(), 128)` 拒绝控制字符，NEXT 返回 422。期望：在 `page()` 源端按同一规则拒绝/归一化名称（标记 `incomplete` 或跳过），使“服务端可产出的列表”始终能作为下一轮 `current`。 | 代码静态核对；无专门测试。`NanjingPlaces` 合成记录不含控制字符，`validItems` 的边界测试也未覆盖。 |
| R1-P3-03 | P3 | `docs/design/attraction-recommendation.md:50`；对照 `src/backend/src/main/java/com/railflow/common/ErrorCode.java:13,48`、`AiAttractionTurnController.java:66,71,88` | 新设计写“参数不合法、解析失败及上游不可用……分别按 400、422 和服务错误处理”；实现与现有 `ai-intent.md` 错误表一致，参数不合法为 422 `VALIDATION_FAILED`，模型解析失败为 422 `AI_INVALID_RESPONSE`，没有 400 分支。期望：由决策方确认是设计笔误（改文档为 422）还是要求实现新增 400；本审核按现有项目契约判实现一致、文档待统一。 | 代码与错误码静态核对；`attraction-recommendation.md:50` 原文；未执行 400/422 对照探针。 |
| R1-P3-04 | P3 | `src/backend/src/main/java/com/railflow/ai/AttractionRecommendations.java:80-92`；`src/backend/src/main/java/com/railflow/ai/AiIntentService.java:137-143` | 兴趣同义词归一化只覆盖 `历史文化`、`自然风光`、`美食` 三个规范标签（`TOPICS`）。提示词仍以“想拍山水，不看商业街”作为 `keyword="山水"` 的示例；`Preferences.update` 会把该 keyword 作为兴趣，但 `interested("山水")` 只做名称/类别包含 `山水` 的匹配，不映射到 `自然风光` 的“公园/风景/森林/湿地”等词。实际：例如“甲公园”（类别“公园”）不会被标为“兴趣相符”。期望：统一规范兴趣标签或补充常见关键词归一化；至少让文档示例与服务器匹配规则一致。 | 代码静态核对；`cityFallbackAndPagingRetainFiltersAndSkipSeen` 使用 `keyword="山水"`，但未断言“兴趣相符”；`NanjingRecommendationTest` 只覆盖规范标签“历史文化”。 |

**矩阵证据标注问题（非产品代码缺陷）**：`tasks/20261219-tasks.md:148`（当前行号；开工时为 145）第 8 组第 2 格标为 `N/J`，但 N 对应的 `NanjingRecommendationTest` 没有超时/失败场景，N 不能支持“超时不展示未核验项”。该格实际由 J（`AiAttractionTurnControllerTest.partialProviderTimeoutDoesNotTurnIntoExhaustion`）与 `AmapPlaceSearchTest.providerBodyCannotOutlive...` 支持，建议改为 `J` 或为 N 增加超时场景。

**低风险顺序观察（不计入正式缺陷）**：`AmapPlaceSearch.java:155-158` 先 `reserveRequest(deadline)` 再 `dispatched.run()`；当推荐预算已耗尽、`Budget.dispatch()` 抛 `PLACE_SEARCH_TIMEOUT` 时，HTTP 请求不会发出，但本地 `nextRequestNanos` 已被推进，可能让其他地点请求多等一个间隔。未观察到功能错误；若调整顺序，应保证“预算/截止检查”先于“占用共享限流槽”，同时保留“实际派发才计数”的语义。

## 7. 未覆盖/未验证

- **数据库**：`FavoriteDatabaseTest` 5 项与 `ItineraryDatabaseTest` 3 项因未配置隔离实例（`RF48_FAVORITE_*` 未设置、`RAILFLOW_TEST_ITINERARIES=0`）跳过；未使用默认业务库或真实用户数据。本 R1 不涉及数据库迁移/并发/双账号，推荐接口本身无数据库写入。
- **真实外部服务**：未调用真实高德、真实模型；未验证真实高德 `count`/`parent`/`cityname` 字段在目标部署账号下的实际返回、配额、权限、出口 IP、名称/地址字段覆盖；未验证真实模型输出质量与稳定性。所有“通过”均为合成记录/替身范围。
- **真实 HTTP 端到端**：未启动完整 Spring Boot `web` 应用，经真实 Tomcat 请求 `/api/ai/attraction-turn`；现有测试为直接构造控制器、standalone MockMvc 或 Mockito mock，`AttractionRecommendations`/`AiAttractionTurnController` 的 Spring 装配未由完整上下文验证。真实模型超时、真实地点超时与推荐流程的集成只有分层替身测试，没有同一条真实 HTTP 链路的端到端断言。
- **测试边界**：`AmapPlaceSearch.page()` 的 `count` 存在且 `count <= page*10` 的 `hasMore=false` 分支没有专门测试（现有 `pageUsesUnfilteredCount...` 只测 count=14 > 10 的 true 分支；`sharedThrottle...` 用无 `count` 且空 `pois` 测 false）。ID 长度 64/65、名称长度 128/129、`validItems` 坐标越界、`incomplete` 传播到 `hasMore`/`degraded`、`replace` 清空 `exclude`/`returnStation` 等边界没有专门断言。`reserveRequest` 先占限流槽再检查预算的顺序没有测试。
- **模型失败/地点失败的真实路径**：`modelTimeoutDegradesOnlyOnceAndRetainsExclusions` 用 mock 模型；`partialProviderTimeoutDoesNotTurnIntoExhaustion` 用 mock 地点；`NanjingRecommendationTest` 的模型和地点均成功。`AiIntentServiceTest` 的模型超时/错误测试与 `AmapPlaceSearchTest` 的地点超时测试没有与推荐回合串联。
- **前端**：路线入口 403 回退、`basicSearch` 的“排除条件无法保证时不交付”守卫、换批/加入/折叠/账号切换等属 R2/R4；本审核只确认了前端会把原始 `message` 和 `current` 形状传给后端，未独立验收前端行为。
- **`all=true`（全程/沿途）**：后端 `AttractionCommand.all` 被解析但不参与 `AttractionRecommendations.search()` 的查询/分组；按当前 18-08 主责范围（2.1–2.4 等）不属于本项验收，未将其计为缺陷。若后续要求后端直接处理全程分组，需另立任务。
- **并发推荐回合压力**：未做多客户端同时调用推荐回合的限流/截止/线程中断压力实测；共享限流与超时仅由 `AmapPlaceSearchTest` 的受控用例和静态代码核对支持。
- **移动端/浏览器**：未做真实浏览器或移动设备；属 R2/R4。
- **真实安全边界**：`/api/ai/attraction-turn` 的 403 由 `requireLocal` 与 MockMvc 远端地址断言覆盖，未在真实反向代理/TLS 终止环境下验证 `getRemoteAddr()` 行为。

## 8. 结论

- **20261218-08 统一城市推荐、核验与偏好回合：退回。** 核心路径（默认全城 SEARCH、NEARBY 明确中心、NEXT 继承条件/seen、ASK 零地点、模型 ≤1/地点 ≤3/15 秒、模型失败降级、未核验不展示、同名/去重/附属点/排除、tips 同序、无密钥泄露）有代码和可复现测试支持；独立定向 143 项、全量 272 项（264 通过、8 项数据库跳过）均通过。但存在两项 P2：多行 `message` 被 422 拒绝（相对旧实现回归，且与 `/api/ai/intent` 不一致）；主查询失败后 NEXT 跳过主查询第 1 页（违反“部分失败不视为耗尽”和分页游标约定）。另有 4 项 P3 和 1 项矩阵标注问题。按 [AGENTS.md](../AGENTS.md) §2.5，建议台账将 18-08 记为退回，修复 P2 并复审后再关闭；若协调方/决策方认定多行消息限制属于有意收紧、且主查询失败后的页码推进语义可接受，则需由决策方明确记录该口径并补充相应验收，否则不应视为通过。
- 本结论只对第 2 节列出的工作区文件哈希负责；文件后续变化（包括 R3 报告之外的其他并发写入）需重新核对。任务状态、是否提交及是否拆出后续任务由协调方/用户按 AGENTS.md §2.5 处理。

## 9. 待处理与下一步

1. **R1-P2-01**：修复 `message` 的控制字符校验（建议只对 `requestId`/`city`/名称等标识类字段保留，`message` 按 `/api/ai/intent` 规则接受自由文本；或统一两接口与前端为单行并记录产品决定），补多行/制表符回归测试。
2. **R1-P2-02**：明确主查询失败后的游标语义；至少在“主查询第 1 页失败、探测返回结果”的响应中不把 `page` 推进到 2，或在 NEXT 时回到失败页。补 `partialProviderTimeout...` 后点击 NEXT 的断言。
3. **R1-P3-01**：决策“显式点名与旧排除冲突”时的行为（显式名称优先，或返回明确 ASK/冲突）；补测试。
4. **R1-P3-02**：在 `AmapPlaceSearch.page()` 对名称控制字符与 `validItems` 使用同一规则，避免首次响应可产出、下一轮却 422。
5. **R1-P3-03**：决策方统一 `attraction-recommendation.md:50` 的 400 与现有 422 契约。
6. **R1-P3-04**：统一兴趣规范标签/提示词示例，或补充 `山水` 等关键词的归一化；补“兴趣相符”断言。
7. **矩阵**：将第 8 组 8.2 的 `N` 改为 `J`（或为 N 增加超时场景）；保留 2.2/2.4/4.3 的“部分支持”限定；不要把 N 的回环 HTTP 替身表述为真实高德/真实模型。
8. **补测**：`count` 存在的 `hasMore=false`、ID/名称长度边界、客户端坐标越界、`incomplete` 传播、`replace` 清空 `exclude`/`returnStation`、真实 HTTP 推荐链路的模型/地点失败、Spring 装配与并发推荐回合。数据库测试仍按隔离实例另行安排，本 R1 未执行。

## 10. 审核边界

本报告由未参与 18-08 编写的独立 review 上下文完成；仅只读审核和隔离测试，未改生产代码、测试、设计或任务台账，未提交/推送/切分支/清理工作区。测试使用 `output/` 下独立副本，未使用默认业务库、真实用户数据、真实高德或真实模型；`ReviewR1ProbeTest` 只存在于审核副本，不属于项目测试树。结论仅对第 2 节列出的工作区文件哈希负责。前端验收与 19-04 的 A/S/F 前端证据由 R2/R4 负责；本报告只核对与推荐后端有关的 N/J 证据。任务状态与是否提交由协调方/用户按 AGENTS.md §2.5 处理。
