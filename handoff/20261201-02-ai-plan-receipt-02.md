# 02 回执校验接续 09

- 日期与时区：2026-12-01 / Asia/Shanghai。关联 [02](<D:/test/RailFlow/tasks/20261201-tasks.md#20261201-02>)、[09](<D:/test/RailFlow/tasks/20261201-tasks.md#20261201-09>)。开发 → 协调与 05 开发。
- 同一分支 `ao/20261201-03-02/ai-turn-lifecycle`。以 [09 修复树](20261201-09-ai-turn-timeout-dispatch.md) `3fe9294c428101710088e380dba3c5d03a49e80a` 为起点，02 单模块固定树 `be4e4188530322d5a05d924f44b5c20bf0fc0ceb`。`C:/Users/李/AppData/Local/Temp/railflow-34-dev-09-5a8d3140-bd79-4d03-9aa8-5d51168bf5f5/02-on-09.patch` 的 SHA-256 `38E1692C3395E6A0BD3EAE91535DFA1C265695DE162945D045212EED8D648777`，与 [02 原固定补丁](20261201-02-ai-plan-receipt.md) 逐字节一致。
- `accept({turn, receipt, authorization, request})` 接口保持，页面先由 `runBatch` 接收入账的同轮有效回执，再校验数据及行程版本、授权和完整结果。在 `processing` 内完成单次应用并推进版本后进入终态。HTTP 头前或正文读取超时、回合截止或取消均在应用前结束当前轮。
- 02 与预算桥、HTTP 夹具组合树 `62539efede4b428389b88a9599e04ea1b40fc7ad`，相对 09 的同目录补丁 `02-budget-http-on-09.patch` SHA-256 `CCA67F33EE9EA07AB0F8531B63E78B5B37A03EF0C79A8928979AE60B8FAF383D`。组合树 23 个前端 blob 和浏览器所加载的隔离副本完全匹配。`/tests/ai-plan-receipt-check.html` 与 `/tests/ai-plan-http-check.html` 通过，后者显示同一 G2 方案的路线、轨迹及回复。差异检查通过。
- 正式 `app.js` 与 05/08 服务端的联调仍由协调按既定顺序安排，未提交或合并。原 02 模块树和工作区文件可独立恢复。
