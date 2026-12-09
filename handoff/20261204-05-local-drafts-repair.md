# 20261204-05 本机草稿按趟保存与恢复修复交接

- 日期/时区：2026-12-05 / Asia/Shanghai
- 关联任务：[20261204-05](../tasks/20261204-tasks.md#20261204-05)（接续退回的 [20261204-01](../tasks/20261204-tasks.md#20261204-01) 与[独立审核](20261204-01-local-drafts-review.md)）
- 交出角色 → 接收角色/上下文：开发 agent（[railflow-42](ao://sessions/railflow/railflow-42)）→ 未参与编写的独立 review
- 授权与范围依据：用户 2026-12-04 要求开工；[20261204-04](../tasks/20261204-tasks.md#20261204-04) 确认的「一趟一份草稿」及恢复口径；[前端规范 §4.4](../docs/design/frontend-spec.md#44-我的行程)、[设计 §7.5](../docs/design/design-spec.md#75-保存与恢复)、[阶段清单](../docs/step/saved-itineraries.md)。
- 工作区：分支 `ao/20261204-05/local-drafts-repair`，HEAD 仍为基线 `2ddd4f26f7095cec3cb03ef202978f55b368409b`；退回树固定在 `refs/railflow/review/20261204-01-local-drafts`（`7327f0eab805fe95035386a0df90eabd21fae32d`），原树、原分支、已提交历史与用户改动均未动。**未提交、未推送、未合并、未建 PR、未改共享台账。**

## 已交付

候选树 `e667c66a7e9183d7510e360d79719072a71d6bbe`：六个前端文件以退回树 `7327f0ea` 的实现为起点，在其上修复审核缺陷；相对基线 `2ddd4f2` 只改这六个文件（显式 `git add` 六个文件后 `git write-tree` 生成，索引已还原）：

| 文件 | 变化 |
| --- | --- |
| `src/frontend/drafts.js` | 重写存储层：只读 `readStore`；`draftStorageStatus` 返回 `ok/mixed/corrupt/unavailable`；`invalidDraftCount`、`clearInvalidDrafts`、`clearDrafts`；写失败不再阻断读取；保存保留无法解析的原始记录；移除 50 条上限。 |
| `src/frontend/app.js` | 草稿身份按趟存到 `trips` 条目（`draftId`/`draftSignature`），替代模块级 `activeDraftId`/`activeDraftSignature`；暂存、打开、恢复、丢弃、可用性刷新；打开确认框「先暂存当前行程」保存后重新 `getDraft` 取最新；恢复写 `trip.transfer`；恢复后 `showTab("route", true)` 聚焦路线页签；修复 `loadContext` 城市目录竞态。 |
| `src/frontend/index.html` | 新增「我的行程」页签、`#save-draft`/`#draft-save-status`、`#drafts-panel`/`#drafts-status`/`#drafts-list`。 |
| `src/frontend/app.css` | 草稿面板与暂存区样式，含错误态提示。 |
| `src/frontend/README.md` | 本机草稿说明与夹具入口。 |
| `src/frontend/tests/drafts-check.html` | 扩展固定数据夹具（未跟踪，252 行，已并入候选树）。 |

关键修复与审核缺陷对应：

- **P1 跨趟覆盖**：`visibleDraftId()`/`visibleDraftSignature()` 读 `trips.get(visibleTrip)`，`saveCurrentDraft` 用当前趟身份；切到第二趟再暂存只更新第二趟，第一趟 ID、站码、路线和日期保留（`app.js:716–745, 865–886`）。
- **P2 先暂存再打开取最新**：`requestOpenDraft` 打开时先 `getDraft`；「先暂存当前行程」成功后再次 `getDraft` 再 `restoreDraft`，避免用保存前捕获的旧对象（`app.js:888–930`）。
- **P2 混合坏记录不阻断铁路初始化**：`drafts.js` 拆分读取，`listDrafts` 过滤坏项，`draftStorageStatus` 返回 `mixed`，`invalidDraftCount` 计数；`app.js` 在 mixed 态保留可读草稿并提示「清理损坏记录」，不再在记录过滤/排序前抛错（`drafts.js:8–77, 132–143`；`app.js:781–836`）。
- **P2 损坏原值未确认不覆盖**：`saveDraft` 在 `readStore` 失败时直接返回错误不写；mixed 时把无效原始项追加回存储（`[draft, ...valid, ...invalid]`）；`app.js` 保存失败在当前操作处报错（`drafts.js:79–111`）。
- **P2 不静默淘汰**：移除 50 条上限，`saveDraft` 保留全部有效项（`drafts.js:103–104`）。
- **P2 写失败仍可读**：去掉写探针，读取与写入分离；`unavailable` 只禁用暂存按钮，列表与打开仍可用（`drafts.js:13–35`；`app.js:1035–1039`）。
- **P2 AI 沿用恢复换乘**：`restoreDraft` 把 `minimumTransferMinutes` 写入 `trip.transfer`，`currentAiDraft` 读 `trip.transfer`（`app.js:997–1000, 1080–1082`）。
- **P3 当前操作处可见报错**：打开确认框内联 `role=alert` 的 `.field-error`，暂存失败把文案写进弹窗并保持打开（`app.js:894–919`）。
- **P3 键盘焦点**：`restoreDraft` 调 `showTab("route", true)`，`showTab` 的 `focus` 参数聚焦可见路线页签（`app.js:1007`；`showTab`）。
- **兼容旧草稿**：`draftCityFor` 支持 `cityId` 与唯一 `cityName`；`restoreDraft` 兼容旧 `stationId`/`startDate`；`normalizedDraftPlan` 归一化首末站与停留（`app.js:677–706, 932–1012`）。
- **自测中发现并修复的竞态**：`loadContext` 原在 `await loadCities()` 之前就把 `search.disabled=false`，草稿恢复在 `cities` 为空时被 `restoreDraft` 拒绝，导致夹具在不同次运行间抖动；改为 `try { await loadCities() } finally { search.disabled=false }`（`app.js:1650–1658`）。

## 验证与证据

- 静态检查：`node --check src/frontend/app.js` 与 `node --check src/frontend/drafts.js` 均退出 0；`git diff --check 2ddd4f26f7095cec3cb03ef202978f55b368409b e667c66a7e9183d7510e360d79719072a71d6bbe` 退出 0。
- 审核原探针（沿用 20261204-01 审核者的 `__independent-drafts.html`，同源 `http://127.0.0.1:57673`，真实 Java 回环 + 隔离 MySQL `127.0.0.1:3307/railflow_mvp_dev`，活动数据集 `gtfs-20261116-085531`，受控模型 `127.0.0.1:62706`）：
  - `mode=workspace` 4/4 PASS（2464 ms）：正常暂存/刷新/指定站/继续编辑、旧城市名与旧 `stationId`、同城重复停留、打开不同草稿三分支与丢弃确认、同一草稿先暂存再打开取最新。
  - `mode=storage` 8/8 PASS（2088 ms）：无法解析数据的取消与显式清理、未确认清除时暂存不覆盖原值、混合坏记录仍加载铁路并显示有效草稿、历史库满配额保存失败原值保留、先暂存写入失败在当前弹窗显示错误、禁用 `localStorage` 时明确不可用且手动规划可启动、全局写配额满仍能读取已有草稿、第 51 次新存不静默删除。
  - `mode=ai` 5/5 PASS（6608 ms）：真实 Java `APPLY` 正向、打开草稿取消 in-flight 且真实 `APPLY` 迟到无法写入、切到第二趟暂存不覆盖第一趟 ID 与内容、手动重新确认 30 分钟的 AI 只查对照、打开现有草稿后只查沿用其明确保存换乘值。
  - `mode=keyboard` PASS：`route-tab` 起，End→`drafts-tab`，Tab→列表按钮，Enter 打开后焦点为 `route-tab`（`routeSelected=true`），非 `BODY`。
  - 日志：`result-workspace.log`、`result-storage.log`、`result-ai.log`、`result-keyboard.log`（`D:\temp\opencode\review-env`）。
- 真实正式页两趟对照（`__two-trip.html`，同源 57673）：第一趟北京南 VNP→南京南 NKH、换乘 30 暂存；只查第二趟北京西 BXP→珠海 SAA、10 点后、换乘至少 40，再确认采用并暂存；刷新后两个草稿按原 ID 独立恢复。结果 PASS（`two-trip-pass.log`，3701 ms）：`first={names:北京市,南京市,dep:VNP,arr:NKH,fields:2026-12-02,2026-11-16,30}`、`second={names:北京市,珠海市,dep:BXP,arr:SAA,fields:2026-12-02,2026-11-16,40}`、`drafts:2`。过程中一次中间尝试因探针等待 AI 状态超时失败（`two-trip.log` 保留该次），修正探针等待后连续通过；属测试脚本时序，不是产品失败。
- 项目自身夹具（8123 静态服务器，父页驱动）：`tests/drafts-check.html` 通过（1858 ms，`fixture-drafts.log`）；`tests/ai-turn-check.html` 通过（1228 ms，`fixture-ai-turn.log`）。

## 待处理与下一步

- 交未参与编写的独立 review，按 [20261204-05](../tasks/20261204-tasks.md#20261204-05) 验收与原审核全部缺陷复验；review 通过后才在功能分支本地提交六个前端文件，提交信息用 `fix:`。
- 未覆盖：多标签并发、真实磁盘写满、线上模型、在线高德、跨设备与生产环境；配额/权限为浏览器 API 层受控注入。06 多方案比较与 07 账号保存未介入，未改其接口，未预合分支。
- 回环进程与临时材料在 `D:\temp\opencode\review-env`，本交接不复制日志、凭据或忽略目录中间产物。

## 审核边界

本文是开发自检与证据记录，不是独立审核结论；任务状态以 [20261204-05](../tasks/20261204-tasks.md#20261204-05) 台账为准。
