# 02 正式页面接入准备

- 日期与时区：2026-12-01 / Asia/Shanghai。关联 [02](<D:/test/RailFlow/tasks/20261201-tasks.md#20261201-02>)、[05](<D:/test/RailFlow/tasks/20261201-tasks.md#20261201-05>)。开发 → 协调与 05 开发。接续 [02 及预算桥组合候选](20261201-02-ai-plan-receipt-02.md)。
- 当前 05 `AiRailTurnService.Result` 提供 `requestId`、`dispatchedCalls`、`request`、`receipt`、`action`、`reason` 和 `calls`。`request` 是同一受信任回合在派发前由 `railRequestForDispatch` 捕获的实际授权快照。该对象包含选中的备选条件。页面从自己保存的回合输入取 `operation` 和 `boundary`，从 `result.request` 取实际授权快照；回执中的 `calls[].planRequest` 供 02 交叉核验。仅收到候选的工具数据时，授权仍来自回合输入。
- `app.js` 接线位置为合并后的 `runAi`、规划入口和 `applyAiDraft`。01 完成意图分流和必填项收集后，铁路规划入口调用 `runBatch`，携带回合 `requestId`、起始 `itineraryVersion`、已授权条件及本轮剩余预算。沿用回合 `signal`。汇总响应归并后再次核对当前回合与起始版本。`PREVIEW` 交给 `accept` 生成只读候选；`APPLY` 只在本地明确授权改线且 `accept` 返回 `applied` 后完成。`ASK`、`EXPLAIN`、`END` 按 05 的 `reason` 呈现和收尾。`CONTINUE` 由服务端在同一轮内处理。
- `applyAiDraft` 使用同一候选的 `plan`、`geometry`、`planVersion`。先准备节点与回复文字，应用时中止旧 `planRequest`，同步写入实际授权的日期、换乘间隔、站点与行程，直接渲染同一候选的路线、轨迹和回复，并递增 `routeVersion`。这一路径无需从 `recalculate` 重新请求轨迹；普通路线编辑维持自己的重算入口。完成应用后再调用 `turn.complete()`。
- 新夹具固定树 `3607d02c23088c6c07804f2e7555cb7f201fe70b`，基于组合树 `62539efede4b428389b88a9599e04ea1b40fc7ad`。仅修改 `src/frontend/tests/ai-plan-http-check.html` 与 `src/frontend/tests/ai-plan-http-receipt.json`。补丁 `C:/Users/李/AppData/Local/Temp/railflow-34-02-page-24e3c395-e584-4470-a6a5-236a0788f4a6/02-page-contract-fixture.patch`，SHA-256 `931FE1ADC4AC5C356F99503C52C4F609B6FF8758B9C710C3B1A60B811863BDD2`。
- 验证：隔离次工作副本的前端文件与固定树 blob 逐一核对，差异检查通过。浏览器通过真实回环 HTTP 读取含 `request`、`action`、`reason` 的固定响应。换乘间隔快照不符合实际调用记录时保留原行程；有效回执进入 `processing` 内单次应用，地图和回复同时显示 G2 方案。原查询预览与版本校验夹具也通过。
- 联调依赖：等待 01 审核结果、05 HTTP 正式入口及协调指定的联合候选。本增量提供固定回执测试与接线说明，正式 `app.js` 尚待组合接入；独立功能提交仅包含已复审的 09 树。
