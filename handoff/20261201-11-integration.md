# 20261201-11 前后端隔离联调基线

- 日期/时区：2026-12-01 / Asia/Shanghai。
- 关联任务：[20261201-11](../tasks/20261201-tasks.md#20261201-11)；依赖 [08](../tasks/20261201-tasks.md#20261201-08)、[09](../tasks/20261201-tasks.md#20261201-09)、[10](../tasks/20261201-tasks.md#20261201-10)、[02](../tasks/20261201-tasks.md#20261201-02)、[05](../tasks/20261201-tasks.md#20261201-05)。
- 交出角色 → 接收角色/上下文：开发联调基线（OpenCode v2）→ 协调、railflow-34（正式页面接线）、railflow-36（05/12 正式端点接线）及独立审核。
- 授权与范围依据：用户要求开始当日开发；协调指定本会话组装固定联调树。仅按下列已固定差异组装，不接入未固定的 05 生产端点，不扩业务规则。

## 固定树与复现

- 基线：`1de386adc2e505434dd3c437c3a78bde2f8bdca9`（本地 `main`）。
- 分支：`ao/current-progress/20261201-11-integration`，位于本会话工作树 `C:/Users/李/.ao/data/worktrees/railflow/railflow-29`。
- 最终提交：`1d86daa6b708de30999c3a9531d921fad0e3876e`。
- 最终树：`73d18fa6a75c386af15443a88597078be2db416f`。
- 补丁：`C:/Users/李/.ao/data/artifacts/railflow-29/20261201-11/20261201-11-integration.patch`，SHA-256 `BD36BBA37968553D2555EA836B5B9E60E377480B44CDD20FFE676B4CE2124061`。
- 复现：从 `1de386a` 应用上述补丁，或直接检出最终提交；`git diff --check 1de386a 1d86daa` 通过。原 08/09/10/02/05 树与分支均保留，未移动 `main`、源 feature 分支或远端。

## 输入与落地

| 输入 | 落地内容 |
| --- | --- |
| 08 提交 `639e2ae` | `AiRailTools`、`CityPlanner` 适配、`ErrorCode`、工具测试及契约工具回执章节 |
| 08→`56e1908` 增量 | `authorizedRailQueryCount()`、`railRequestForDispatch(index)` 及测试/契约 |
| 10 树 `bc194d1`（提交 `235331a`） | 意图分流八类、`operation/boundary/continueWhen/alternatives`、查询草稿与手动单项补值 |
| 09 提交 `6c35d20`（树 `3fe9294`） | `ai-turn.js`、取消/预算/状态、旧响应保护、P2/P3 修复，`api.js/app.js/index.html` 接线 |
| `3fe9294`→`62539ef` | `ai-plan-receipt.js`、预算桥、02 回执/预算夹具、契约回执小节 |
| `62539ef`→`3607d02` | 02 HTTP 夹具两文件 |
| 本次联调粘合 | `app.js` 合并 10 分流与 09 生命周期；未识别回合改用 `AiTurnError` 保留可见原因；09 夹具补 `operation/boundary` 以匹配 10 分流 |

未纳入：`54313dc`（05 HTTP 候选，已退回转 12）、`40a6b72`（02 新增传输增量，按协调要求留待正式阶段）、`563` 以外的 05 工作树、任何未固定端点或业务规则。最终树无 `AiRailTurn*` 或 `/api/ai/rail-turn`。

## 重叠与解决

- `src/frontend/app.js`：以 10 的 `aiQueryDraft`、`routeAiIntent`、手动 `patchQuery`、新建任务隔离为基础；接入 09 的 `createAiTurn`、`aiCancel`、`renderAiTurn`、`turn.call`、`previewAiDraft/applyAiDraft` 分离、`routeVersion` 校验和旧回合取消。`runAi` 内先 `turn.call("intent")` 再 `routeAiIntent`，正常创建/修改才进入规划；只查询、问候、解释、景点及条件式回合不误写入。
- `src/frontend/ai-turn.js`：09 基础加预算桥；`runBatch`、`remainingCalls`、`deadlineEpochMs` 与实际派发计数保留。
- `docs/design/ai-intent.md`：同时保留 08 工具执行/回执、09 回合状态/预算、10 意图字段/查询草稿、02 页面回执校验；08/56 的预读接口与 02 的单次应用条件并存。
- `src/frontend/tests/ai-turn-check.html`：仅补 `operation: CREATE`、`boundary: ITINERARY_CHANGE`，使其固定响应满足 10 的分流契约；不改变 09 的状态/取消断言。

## 验证与证据

- 后端：JDK 17、离线 Maven，`mvn -o -Dmaven.repo.local=D:/test/RailFlow/output/.m2/repository -f src/backend/pom.xml test`，**141/141**，0 失败/错误/跳过。日志：`C:/Users/李/AppData/Local/Temp/railflow-11-backend-test.log`。
- 前端固定夹具（仓库内最终树）：
  - `tests/ai-turn-check.html`：通过（回合预算、五状态、六类失败、重试、手动编辑、迟到回执）。
  - `tests/ai-turn-budget-check.html`：通过（剩余次数、绝对截止、单次归并、重复/迟到回执）。
  - `tests/ai-plan-receipt-check.html`：通过（查询预览、完整回执校验、应用去重、版本变更、取消保护）。
  - `tests/ai-plan-http-check.html`：通过（真实回环 HTTP 读取固定回执、预算归并、终态前应用一次）。
- 10 分流/手动补值反例：使用 `%TEMP%/railflow-33-intent` 的原始 `checks.js` 副本，仅把成功/待补充状态判定从 `ai-status.textContent` 改为 `dataset.state`（09 生命周期会显示状态文案）；固定模式 **7/7**，手动补值模式 **1/1**。原断言、固定意图代理、真实开发库历史规划请求保留。
- 验证环境：静态服务器 `127.0.0.1:18380`；联调后端 `127.0.0.1:18391`（`web` profile、开发库 3307）；10 夹具代理 `127.0.0.1:18392`（固定 `/api/ai/intent`，其余转发 18391）。未调用真实 LLM、高德或生产部署。

## 待处理与正式接线

- 02 正式页面：按 [02 正式页面接入准备](20261201-02-ai-plan-receipt-03.md) 接线 `runBatch` / `createAiPlanApplication`；本基线只提供模块、预算桥和固定夹具，未写生产 `app.js` 的 02 应用分支。
- 05/12 正式端点：`54313dc` 已退回，待 12 获审树；接入时 `AiIntentService` 保留 10 的 `PROMPT`、字段/枚举、`decode` 意图实体及 `intentRouting` 缺失 operation 校验，仅用 05 的公共 `requestModel`/`responseContent` 外壳解码，再执行 `parse` 现有校验。`app.js` 由 02/05 联合接线，不由本基线直接接入 `AiRailTurnService`。
- 本基线未独立复审；联调证据为开发自测，正式功能仍以各任务独立审核和用户验收为准。共享台账由协调回填。
