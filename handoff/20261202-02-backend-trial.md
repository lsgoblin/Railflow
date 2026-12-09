# 20261202-02 后端试接（11 + 05/12 后端）

> 后续正式联合候选见 [20261202-02 正式联合候选](20261202-02-formal-joint.md)；本文件保留试接证据，不再作为正式页面候选。

- 日期/时区：2026-12-02 / Asia/Shanghai。
- 关联任务：[20261202-02](../tasks/20261202-tasks.md#20261202-02)；依赖 [20261201-11](20261201-11-integration.md)、[20261202-03](../tasks/20261202-tasks.md#20261202-03)。
- 角色/范围：OpenCode v2 隔离演练；本文件是后端试接快照，不是最终联合候选，不代表独立审核通过。
- 基线：`1d86daa6b708de30999c3a9531d921fad0e3876e` / 树 `73d18fa6a75c386af15443a88597078be2db416f`（11 基础树，保持原分支不动）。
- 试接分支：`ao/20261202-02/backend-trial`，独立工作树 `C:/Users/李/AppData/Local/Temp/railflow-1202-trial`。
- 试接提交：`e5fb85454a7d1c294dceeb504871f7d82a2874d3`。
- 试接树：`1e410336dc5878cbe52d66e31f85594d91156e7e`。
- 试接补丁：`C:/Users/李/.ao/data/artifacts/railflow-29/20261202-02/backend-trial.patch`，SHA-256 `F305D7A30FEBE9DAC175BB93FAB008994FD4C245CCA5E36B3ADA519235B26055`。
- 03 已本地提交 `f99a36622a2381f8be017b11554804df7ebd5bf8`，父 `639e2ae`，树确认等于获审 `78772f32`。正式组合使用 `56e1908→f99a366` 的端点增量；对应补丁 `C:/Users/李/.ao/data/artifacts/railflow-29/20261202-02/endpoint-56e1908-f99a366.patch`，SHA-256 `82F12DA8C637F61670BE25C1150EEF16A1FDD1D75259F8DE2421FD3CF9D854F2`。该内容与试接树内的 `56e1908→78772f32` 相同。

## 输入与合成

- 在 11 树上应用 `56e1908→78772f32` 的固定差异（12 模型故障回退修复树）。相对 11 共 12 文件、+1223/−24；新增 05 回合服务、控制器、预算、决策/建议、12 测试及 `ai-rail-result.js`/夹具。
- `AiIntentService` 人工合成：
  - 保留 10 的 `PROMPT`、字段白名单、`decode` 的 operation/boundary/continueWhen/alternatives 解析与校验。
  - 保留 `intentRouting` 缺失 operation 的 422 守门，位置改在 `parse` 解码之后。
  - 接入 05 的通用 `requestModel`（传输、剩余时限、取消检查、严格 JSON 读取）和 `responseContent`（JSON 外壳与 finish_reason/内容长度校验）。
  - `adviseRail` 仅接收铁路回执事实，供可选模型选择 `ASK/EXPLAIN`；模型故障回退由 78772f32 的 `AiRailTurnService` 处理。
- `app.js`、`api.js` 与 11 完全一致；页面正式接线仍由 34 负责，本试接未改页面。

## 验证

- JDK 17、Maven 3.9.9 离线：`mvn.cmd -o -Dmaven.repo.local=D:/test/RailFlow/output/.m2/repository -f src/backend/pom.xml test`，**168/168**，0 失败/错误/跳过；含 `AiIntentServiceTest` 39 项、`AiRailTurnServiceTest` 6 项、铁路工具 22 项。
- `git diff --check 1d86daa e5fb854` 通过；`app.js`/`api.js` 无差异。
- 本试接未重跑正式回环 HTTP 矩阵、真实 LLM、高德或正式页面；这些待两项复审和 34 页面增量。

## 已知回归（37 正式退回基础树，待 34 页面修复）

- **37 结论：退回基础树**，仅针对 `1d86daa` / 树 `73d18fa6`。P2 为 QUERY/QUERY_ONLY + `NO_MATCH` + 空备选已显示日期/车站补问，但 `app.js` 约 746–758、854–862 仍把回合标为 `completed`/`goal_reached`，应为 `needs_input`。独立离线 package 141/141，四候选夹具全过，独立回环 11/12；37 分钟、上海/首查/授权、旧回执隔离、正文超时、主动取消、多轮站码日期通过。详见 [37 审核交接](20261202-02-integration-base-review.md)。
- `73d18fa`/11 与 `e5fb854` 的 `app.js` blob 同为 `15e69707787c11efe4b49f9f64686e645406c97a`，回归与后端 78772f32 无关。
- `routeAiIntent` 在 QUERY/COMPARE 或条件式缺少备选时把“首查无匹配时，你允许改查哪个日期或车站？”加入 `missing` 并显示，但函数仍返回 `undefined`；`runAi` 只在 `draft && !candidate` 时调用 `turn.needsInput()`，否则走 `turn.complete()`，所以状态为 `completed`。
- 修复应由 34 的页面增量处理：route 级补问须返回明确的待补充信号（或在没有候选且存在缺失时调用 `turn.needsInput()`），同时保持 QUERY_ONLY 不触发铁路/地点工具。本会话不修改 11 或 e5fb854。

## 待处理

- railflow-37：11 基础树复审已**退回**；P2 修复归 34 页面增量。
- railflow-31：复审 `78772f32`（12 模型故障回退与后端输入固定）——**已通过**，仅获审该树，148/148；03 已本地提交 `f99a366`（树同 `78772f32`，父 `639e2ae`），本试接树使用同一树，无跨候选差异。
- railflow-34：提供正式页面精确补丁，并处理上述 P2 回归。
- 两项复审结论齐备且收到 34 补丁后，再由本会话组合最终候选；`54313dc` 已退回，不纳入；`40a6b72` 按协调要求留待正式阶段。
- 本试接不修改主检出、`main`、源 feature 分支或远端；最终固定树/补丁另行记录。
