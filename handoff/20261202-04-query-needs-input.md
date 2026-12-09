# 20261202-04 查询补问进入待补充状态修复

- 日期/时区：2026-12-02 / Asia/Shanghai。
- 关联任务：[20261202-04](../tasks/20261202-tasks.md#20261202-04)；承接 [20261202-02 退回](20261202-02-integration-base-review.md)、[11 基础树](20261201-11-integration.md)。
- 角色/范围：OpenCode v2 修复基础树；本文件只交 37 独立复审，不混入后端或 34 页面。
- 基线：`1d86daa6b708de30999c3a9531d921fad0e3876e`，树 `73d18fa6a75c386af15443a88597078be2db416f`；原分支保持不动。
- 修复分支：`ao/20261202-04/query-needs-input`，独立工作树 `C:/Users/李/AppData/Local/Temp/railflow-1202-fix`。
- 修复提交：`0faa572dc5a0d7e7a8434ce917d7fa1c69fdfcb8`。
- 修复树：`069da110708e3ccb7d00ad96f240378679a256cc`。
- 补丁：`C:/Users/李/.ao/data/artifacts/railflow-29/20261202-04/query-needs-input.patch`，SHA-256 `5B2CD3BB61F1D3241087651304D09B0BB04E6B58711741CC2C2C3A95DF0AA3C1`。

## 修复

- `src/frontend/app.js` 仅 8 行增、1 行删：
  - `routeAiIntent` 在 `missing.length` 非空时返回 `AI_NEEDS_INPUT` 哨兵，不再隐式返回 `undefined`。
  - `runAi` 收到哨兵后设置 `needsInput`，清理 `draft`，最终调用 `turn.needsInput()`；正常的完整创建/修改仍按 `previewAiDraft`/`applyAiDraft` 路径。
  - 未改变 QUERY_ONLY 的零工具行为、查询草稿、行程、取消/预算或正常规划。
- 未修改 `api.js`、`ai-turn.js`、后端、`index.html`、测试夹具或 `e5fb854`。

## 验证

- 基础树后端：JDK 17、Maven 3.9.9 离线 `test`，**141/141**，0 失败/错误/跳过。日志：`C:/Users/李/AppData/Local/Temp/railflow-04-base-test.log`。
- 37 同一独立回环探针：复制其 `server.py`、`integration.html` 与固定意图服务，前端替换为本修复树的 `src/frontend`；页面 **12/12 通过**，原 `查询补问应进入 needs_input` 由 FAIL 转 PASS。覆盖 CREATE、QUERY、GREETING、OUT_OF_SCOPE、EXPLAIN、ATTRACTIONS、37 分钟手动补值、COMPARE、查询补问、MODIFY 多轮/站码/停留/日期锚点、主动取消、HTTP 200 正文超时。
- 同一修复树的四个浏览器夹具均通过：`ai-turn-check.html`、`ai-turn-budget-check.html`、`ai-plan-receipt-check.html`、`ai-plan-http-check.html`。
- 独立回环入口：`http://127.0.0.1:54328/__review__/integration.html`（Python 服务，修复树 `src/frontend`）；运行证据在 `C:/Users/Public/railflow-04-probe`。
- 未调用真实 LLM、真实历史库、高德或部署环境；37 的固定意图/合成铁路用于本回归。

## 接续

- 送 [railflow-37](ao://sessions/railflow/railflow-37) 独立复审本树；未通过前不视为正式联合候选。
- 34 已固定正式页面树 `b40c010aa91ca9b3ac93199467cac4cbd873e5f9`（基于 `1d86daa`，补丁 SHA-256 `162C5E1768F9A3C1ABA7720235454272C8FDF2C0ECA6D642627355BE8052E0E1`）。其 `requestAiDraft` 返回待补、`runAi` 使用 `turn.needsInput()`，后端 `ASK` 使用 `turn.needsInput(reason)`；已覆盖本 P2 的终态语义。
- [34 开发交接](C:/Users/李/.ao/data/worktrees/railflow/railflow-34/handoff/20261202-01-ai-rail-page.md)：页面树自测六夹具通过（`ai-turn-check`、`ai-rail-turn-http-check`、`ai-plan-http-check`、`ai-plan-receipt-check`、`ai-turn-budget-check`、`ai-rail-result-check`）。`ai-rail-result.js`（blob `ddaf2700…`）和 `ai-rail-result-check.html`（blob `05346442…`）与 `e5fb854` 相同，由后端候选提供；34 补丁排除这两文件。
- 联合组合时以 34 页面 `app.js` 为页面基线，不叠加本修复的 `AI_NEEDS_INPUT` 哨兵，避免两套补问终态；保留 34 的 `requestAiDraft`、后端 `ASK` 的 `needs_input(reason)`、查询草稿/授权和旧版本保护。本 04 树只作为原基础树独立修复审核，不混入 34 页面。原页面夹具也只保留 34 的合并版本。
- 通过后由本会话组合：
  - 34 正式页面候选；
  - 03 获审后端 `56e1908→f99a366` 端点增量（树同 `78772f32`，含 `ai-rail-result` 两文件）；
  - 修复后基础树的非页面差异（如有）。
- 组合时 `app.js` 与原页面夹具重叠，只保留一套正确的 `needs_input` 终态并重跑原反例；不移动 `main`、主检出、源分支或远端，不推送。
