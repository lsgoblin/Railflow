# 20261202-02 正式联合候选

- 日期/时区：2026-12-02 / Asia/Shanghai。
- 关联任务：[20261202-02](../tasks/20261202-tasks.md#20261202-02)、[20261202-01](../tasks/20261202-tasks.md#20261202-01)、[20261202-04](../tasks/20261202-tasks.md#20261202-04)。
- 角色/范围：OpenCode v2 正式隔离联合；本文件取代 [后端试接](20261202-02-backend-trial.md) 作为正式候选记录，不改原试接分支。
- 基础：获审 `0faa572dc5a0d7e7a8434ce917d7fa1c69fdfcb8` / 树 `069da110708e3ccb7d00ad96f240378679a256cc`（04，父 `1d86daa`）。
- 工作树：`C:/Users/李/AppData/Local/Temp/railflow-1202-formal`。
- 分支：`ao/20261202-02/formal-joint`。
- 候选提交：`0ea392817380144bed38b8799fa24726eb7f3daa`。
- 候选树：`fbe2052849c9044250e113b85caa7edd74fe0b0a`。
- 补丁：`C:/Users/李/.ao/data/artifacts/railflow-29/20261202-02/formal-joint.patch`，SHA-256 `4A75C361693DCDA472C6740446DA01448946C58A44390EF1F83FC26DE7AA062A`。

## 组合内容

- 34 页面树 `b40c010aa91ca9b3ac93199467cac4cbd873e5f9` 相对 `1d86daa` 的完整 8 文件增量：正式 `app.js`、`ai-rail-turn.js`、`ai-turn.js`、`api.js`、`ai-plan-receipt.js`、`docs/design/ai-intent.md`、`ai-turn-check.html`、`ai-rail-turn-http-check.html`。
- 03 获审后端 `56e1908→f99a366` 端点增量：`AiController`、`AiIntentService`、`AiRailAdvice/Decision/TurnBudget/TurnController/TurnService` 及测试、`ai-rail-result.js`/夹具、契约 HTTP 段。
- 最终 `app.js` 与 34 树 blob 同为 `0d0af4b6…`；`AiIntentService` 与试接树 `e5fb854` 同为 `5de5458f…`；`AiRailTurnService` 与 `f99a366` 同为 `48708987…`。

## 重叠语义（只保留一套）

- 04 的 `AI_NEEDS_INPUT` 哨兵只用于原基础树独立修复；正式 `app.js` 采用 34 的 `requestAiDraft` 返回待补与 `runAi` 的 `turn.needsInput()`，不叠加哨兵。`AI_NEEDS_INPUT` 在最终树为 0 处引用。
- 34 页面保留原查询草稿、首查条件、授权备选和 `routeVersion` 保护；后端 `ASK` 使用 `turn.needsInput(reason)` 保留业务原因；两者只保留一套 `needs_input`/`ASK` 终态。
- 34 与 04 的 `app.js` 冲突按“34 页面替换 04 哨兵”解决；`ai-turn-check.html` 采用 34 合并版本；`docs/design/ai-intent.md` 同时保留 34 页面入口与 03 后端/12 回退契约。
- `ai-rail-result.js` 与 `ai-rail-result-check.html` 由 03 后端候选提供，与 `e5fb854` 相同，34 补丁未重复。

## 验证

- JDK 17、Maven 3.9.9 离线 `test`：**168/168**，0 失败/错误/跳过；包含 `AiIntentServiceTest` 39 项、`AiRailTurnServiceTest` 6 项，10 的 `intentRouting`/授权与 03 的 504/500 回退测试均在。日志 `C:/Users/李/AppData/Local/Temp/railflow-formal-backend-test.log`。
- 34 页面回环服务（`server.py`，`RAILFLOW_PAGE_TEST_FRONTEND` 指向本候选 `src/frontend`）六夹具全部通过：
  - `ai-turn-check.html`：通过（含空备选补问/`needs_input`、问候、取消、迟到、多轮）。
  - `ai-rail-turn-http-check.html`：`PASS`（真实回环 POST/DELETE、授权/版本/迟到、ASK）。
  - `ai-plan-http-check.html`、`ai-plan-receipt-check.html`、`ai-turn-budget-check.html` 均通过。
  - `ai-rail-result-check.html`：`PASS 8 checks`。
- 34 独立核对 `0ea3928` / `fbe20528`：以 `b40c010` 对比 `src/frontend` 仅新增与 `e5fb854` 同 blob 的 result formatter/fixture；`app.js` 同为 `0d0af4b689e91bc69c14b5b6b98ec11e2d6d60c3`，API/传输/门禁/生命周期均相同；契约差异仅增 03/12 HTTP 段，补丁 SHA 匹配。34 用指向正式树的独立回环夹具端口 56211 复跑六个浏览器页面，全部通过，正式树未改。
- 原无备选反例由 34 的 `ai-turn-check.html`（空备选 `missing-alt` 断言）覆盖并通过；04 的 37 独立回环在合入前已 13/13（退回树 12/13），正式页面继续由 34 页面夹具验证。
- 后端构建/测试日志与页面服务运行证据在系统临时目录；未调用真实 LLM、生产历史库或高德。

## 待 36 / 后续

- 交 railflow-36 用正式联合矩阵复跑：真实回环 `/api/ai/rail-turn`、G531 三分支、授权耗尽、手动补值、重复/迟到、取消/预算、不完整结果、模型故障回退、旧意图接口与多轮停留。
- 交 railflow-34 核对页面差异与六夹具；交协调回填台账。
- 本候选只存在于隔离分支/工作树，未移动 `main`、主检出或源分支，未推送或发布；最终合入另需用户授权。
