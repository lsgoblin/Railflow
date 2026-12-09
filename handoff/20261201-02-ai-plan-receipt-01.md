# AI HTTP 回执页面接线交接

- 日期与时区：2026-12-01 / Asia/Shanghai
- 关联任务：[20261201-02](<D:/test/RailFlow/tasks/20261201-tasks.md#20261201-02>)、[20261201-05](<D:/test/RailFlow/tasks/20261201-tasks.md#20261201-05>)
- 交出与接收：开发 → 05 开发与协调。接续 [02 原校验模块](20261201-02-ai-plan-receipt.md)、[03/05 预算桥](20261201-03-ai-turn-01.md)。
- 工作树：`C:/Users/李/.ao/data/worktrees/railflow/railflow-34`，分支 `ao/20261201-03-02/ai-turn-lifecycle`，Git HEAD `1de386adc2e505434dd3c437c3a78bde2f8bdca9`。
- 独立增量：基于 02 树 `1b83e0901d344f653305dee63b10d62ecc59d73a` 应用预算桥补丁，得到组合树 `e81bf414960aab81dc3357e7c464ee9b8ffdbdd1`。HTTP 接线夹具固定树为 `67096be609f515ef59a8b7036fe112d17cee30db`，相对组合树补丁 `C:/Users/李/AppData/Local/Temp/railflow-20261201-02-http-a74d5c80-b1e3-4218-b334-34164c375937.patch`，SHA-256 `C54E91D0218F7CF58111D991C2073BC64B4E7E4EC5F84C5A448828DB7106BB8F`。包含 `src/frontend/tests/ai-plan-http-check.html` 与 `src/frontend/tests/ai-plan-http-receipt.json`。
- 05 入口：页面先以 `runBatch` 发送真实 HTTP，解包 `{requestId, dispatchedCalls, receipt}`。随后核对当前回合和 `routeVersion`，再把同一 `turn`、内部业务 `receipt`、本轮明确的 `authorization` 和派发前已授权的实际 `request` 传给 `accept({turn, receipt, authorization, request})`。查询授权使用 `status: preview` 的 `candidate` 生成候选回复。明确修改的 `apply(candidate, input)` 在 `processing` 内同步更新，成功后 `accept` 返回 `applied`，调用方随后进入回合终态。重复或过期返回 `ignored`。
- `app.js` 接点：`runAi` 的最终回执分支调用 `accept`。`applyAiDraft` 接收候选的 `plan` 和 `geometry`，根据已经校验的请求更新日期、节点与换乘间隔。`recalculate` 的已验证方案分支先让旧 `planRequest` 失效，再直接用同一候选的 `plan/geometry` 渲染，不重新获取该候选轨迹。路线、地图和回复共享候选的 `planVersion`，并在同一次同步应用中推进 `routeVersion`。
- 验证：`git diff --check <组合树> <HTTP fixture tree>` 通过。浏览器实际 GET 本机 Spring Boot Web 入口 18334 的 JSON，验证意图 1 次加业务 2 次合计 3 次，归并时原行程仍在；应用在处理中发生一次，完成前后重复都拒绝，路线、SVG 轨迹与回复均使用 `server-plan-version`，实际显示 G2。02 原有夹具还验证 `QUERY_ONLY`、不完整回执、数据或行程版本变化、取消等分支。
- 待联调：HTTP 样例为固定 JSON，正式 05/08 API、正式 `app.js` 页面和真实历史样例等待协调按既定顺序接入。原始候选、新增量均未提交或推送。
