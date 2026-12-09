# AI 预览与应用回执开发交接

- 日期与时区：2026-12-01 / Asia/Shanghai
- 关联任务：[20261201-02](<D:/test/RailFlow/tasks/20261201-tasks.md#20261201-02>)
- 交出与接收：开发 → 05 开发、协调与独立 review
- 工作树：`C:/Users/李/.ao/data/worktrees/railflow/railflow-34`，分支 `ao/20261201-03-02/ai-turn-lifecycle`。Git 基线 `1de386adc2e505434dd3c437c3a78bde2f8bdca9`，差异基线为 [03 固定候选](20261201-03-ai-turn.md) `1905af9759acd289f086c9d7885113af7cba285b`。
- 固定候选树：`1b83e0901d344f653305dee63b10d62ecc59d73a`。相对 03 仅含回执校验模块、验收夹具和契约小节，补丁 `C:/Users/李/AppData/Local/Temp/railflow-20261201-02-70a6aca8-d90b-41b5-bfc8-1e93b63e1fe6.patch`，SHA-256 `38E1692C3395E6A0BD3EAE91535DFA1C265695DE162945D045212EED8D648777`。通过临时索引生成。
- 回执依据：核对 04 开发工作树的 `AiRailTools.Receipt`、`GeometryFact`、`Call` 和 `CityPlanner.Plan`，`requestId` 为字符串，`itineraryVersion` 回显起始整数版本，`COMPLETE` 提供 `planVersion` 和同顺序的 READY 几何；实际查询在最后一个 `RAIL_PLAN` 条目的 `planRequest`。
- 应用入口：`createAiPlanApplication({getCurrentTurn,getRouteVersion,getDatasetVersion,apply})` 返回 `accept({turn,receipt,authorization:{operation,boundary},request})`。`request` 是派发前获授权的实际查询。`verifyAiPlanReceipt` 验证回执和实际派发一致，`accept` 再校验当前回合、取消、行程版本与当前数据版本。`QUERY_ONLY` 返回 `preview` 和候选。`ITINERARY_CHANGE` 仅明确创建或修改通过后同步调用一次 `apply(candidate,input)`，返回 `applied`。候选为 `{plan,geometry:Map<legIndex-trainIndex,Geometry>,planVersion}`。拒绝返回 `ignored` 与 `stale_turn`、`dataset_changed`、`invalid_receipt`、`already_applied` 之一。
- 页面接点：由 05 的最终结果分支在 `turn.complete()` 前调用 `accept`。成功应用时一次更新节点、日期、既有路线状态，直接使用候选的 `plan/geometry` 渲染路线和地图，再基于同一份方案回复并推进 `routeVersion`。仅预览时保持当前地图和路线，候选描述来自返回的 `candidate`。现有 `app.js` 的 `applyAiDraft` 与 `recalculate` 是应用接线点，协调按 01 → 03 → 02/05 顺序安排。
- 验证：`git diff --check <03 tree> <02 tree>` 通过。用 Spring Boot Web 入口在本机 18334 端口访问 `/tests/ai-plan-receipt-check.html`，实际浏览器通过固定回执验收。覆盖查询保留原行程、错误授权和不完整回执拒绝、源查询/日期/节点/轨迹不一致、应用与去重、数据版本变化、手动编辑、取消和旧回合隔离。替身页面的路线、地图及回复均取自同一候选。
- 未覆盖：04/05 的真实 HTTP 回执、当前正式页面实际预览与应用、真实历史样例和独立审核。02 独立模块可以预审，完整任务保持进行中。未提交或推送。
