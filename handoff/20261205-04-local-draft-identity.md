# 20261205-04 修复本机草稿跨趟双重绑定交接

- 日期/时区：2026-12-05 / Asia/Shanghai
- 关联任务：[20261205-04](../tasks/20261205-tasks.md#20261205-04)（接续退回的 [20261204-05](../tasks/20261204-tasks.md#20261204-05) 与[复审 20261205-02](20261205-02-local-drafts-rereview.md)）
- 交出角色 → 接收角色/上下文：开发 agent（[railflow-42](ao://sessions/railflow/railflow-42)）→ 未参与编写的独立 review
- 授权与范围依据：用户 2026-12-05 要求继续开发；[一趟一份草稿决策](../tasks/20261204-tasks.md#20261204-04)；[复审报告](20261205-02-local-drafts-rereview.md) 新增 P2；[前端规范 §4.4](../docs/design/frontend-spec.md#44-我的行程)。
- 工作区：分支 `ao/20261205-04/local-draft-identity`，基线 `2ddd4f26f7095cec3cb03ef202978f55b368409b`，从固定退回树 `e667c66a7e9183d7510e360d79719072a71d6bbe` 开工。**未提交、未推送、未合并、未建 PR、未改共享台账。** 原分支 `ao/20261204-05/local-drafts-repair`、退回树引用 `refs/railflow/review/20261204-01-local-drafts`（`7327f0ea`）与 `refs/railflow/review/20261204-05-local-drafts-repair`（`e667c66a`）均保留未动。

## 已交付

新候选树 `81b5daefd188d4856b30ef87c13fc4d32622d8e8`，用本地引用 `refs/railflow/review/20261205-04-local-draft-identity` 固定（对象类型 `tree`）。相对退回树 `e667c66a` 只改 `src/frontend/app.js`（+16 / −2），六个前端文件整体不变；索引已还原，工作区保留未提交改动。

改动要点（`src/frontend/app.js`）：

- 新增 `claimDraftIdentity(draftId, signature)`：写入草稿身份前，先遍历 `trips`，删除**其他趟**上同一 `draftId` 的 `draftId`/`draftSignature`，再调用 `setVisibleDraftIdentity` 写到当前可见趟。由此保证「同一草稿 ID 在活动会话内最多一个可写趟次」。
- `saveCurrentDraft` 与 `restoreDraft` 的身份写入由 `setVisibleDraftIdentity` 改为 `claimDraftIdentity`。打开草稿（含「替换并打开」「先暂存当前行程」）时，若该 ID 已绑定在另一趟，另一趟的旧绑定被释放，但它已保存的路线与表单内容仍保留在该趟内存中；旧趟再次显式暂存不会写回原 ID，而是按既有「暂存」路径新建一份草稿。

行为对照（诊断实测，`diag-identity-fixed.log`）：

| 步骤 | 修复前（`e667c66a`） | 修复后（`81b5daef`） |
| --- | --- | --- |
| 第一趟暂存 A=30，第二趟暂存 B=40 | A=30、B=40 | A=30、B=40 |
| 第二趟打开 A「替换并打开」，改 45 暂存 | A=45、B=40 | A=45、B=40 |
| 切回第一趟（表单 30），不编辑点「暂存到本机」 | A 被写回 30，B=40 | A 保持 45；新建一份 30 的新草稿；B=40 |
| 刷新后按原 ID 打开 | — | A=45、B=40 各自恢复，新草稿 30 也在列 |

未新增副本按钮、未扩大账号保存范围；「替换并打开 / 先暂存当前行程 / 取消」沿用既有确认交互。

## 验证与证据

环境：同源正式页 `http://127.0.0.1:57673`（`RailPreferencesLoopback`，`web` profile，前端目录 `D:\temp\opencode\review-env\frontend`，已同步修复后 `app.js`，SHA-256 `3E907E…` 与工作区一致），受控模型回环 `127.0.0.1:62706`，真实隔离 MySQL `127.0.0.1:3307/railflow_mvp_dev`（活动数据集 `gtfs-20261116-085531`）。

- **复审身份探针**（沿用审核者 `__independent-draft-identity.html`，`cdp-run.mjs`）：
  - 修复前 `baseline-draft-identity.log`（7315 ms）：`FAIL 在第二趟打开第一趟已绑定的记录，不应让两趟都能写同一 ID | …记录=45，切回第一趟表单=30，仅点击暂存后记录退回=30；独立第二记录=40`。
  - 修复后 `fixed-draft-identity-fix.log`（6539 ms）与 `fixed-draft-identity-fix-rerun.log`（6941 ms）两次均 `PASS 两趟实际暂存后…` 与 `PASS 在第二趟打开第一趟已绑定的记录…`。
- **审核原探针四模式**（`probe.mjs`，`result-workspace.log`/`result-storage.log`/`result-ai.log`/`result-keyboard.log`）：
  - workspace 4/4 PASS（2470 ms）：正常暂存/刷新/指定站/继续编辑、旧城市名与旧 `stationId`、同城重复停留、打开不同草稿三分支与丢弃、同一草稿先暂存再打开取最新。
  - storage 8/8 PASS（2029 ms）：损坏数据取消/清除、未确认不覆盖、混合坏记录、满配额原值保留、先暂存失败就地报错、禁用 localStorage、全局写配额仍可读、第 51 条不淘汰。
  - ai 5/5 PASS（3692 ms）：真实 `APPLY` 正向、打开草稿取消 in-flight 且迟到 `APPLY` 无法写入、切第二趟暂存不覆盖第一趟、手动 30 分钟 AI 只查、打开草稿沿用已存换乘。
  - keyboard PASS（417 ms）。
- **真实正式页两趟**（`__two-trip.html`，`fix-two-trip.log`，2776 ms）：第一趟 VNP→NKH/30、第二趟 BXP→SAA/40，刷新后两草稿按原 ID 独立恢复，`drafts=2`，PASS。
- **原 AI 多趟历史回归**（审核者 `__review-preferences-final.html`，`fix-independent-ai-history.log`，13589 ms）：14/14 PASS，含初始/预填、会话 35 与两趟 30/40、无匹配/跨午夜/冲突/撤销、软偏好真实换乘、两趟版本恢复、续答目标、改版后旧回复、切趟迟到 DELETE、两类回执篡改拒绝、多轮停留实发与手动回放。
- **项目夹具**（8123 静态服务器服务工作区 `src/frontend`）：`tests/drafts-check.html` 通过（`fix-drafts-check.log`，1906 ms）；`tests/ai-turn-check.html` 通过（`fix-ai-turn-check.log`，1256 ms）。
- **静态检查**：`node --check src/frontend/app.js`、`node --check src/frontend/drafts.js` 均退出 0；`git diff --check 2ddd4f2 81b5daef` 与 `git diff --check e667c66a 81b5daef` 均退出 0。

## 未覆盖

- 多标签并发、跨设备、真实磁盘写满、线上模型、在线高德与生产环境；配额/权限仍为浏览器 API 层受控注入。
- 旧趟在失去绑定后显式暂存会新建一份草稿（不覆盖原 ID），本次未加独立「另存副本」入口，也未改账号保存范围。
- 项目夹具 `tests/drafts-check.html` 为单趟固定数据，无法模拟两趟；双重绑定回归以审核者独立探针为准。

## 待处理与下一步

- 交未参与编写的独立 review，按 [20261205-04](../tasks/20261205-tasks.md#20261205-04) 验收，用同一身份探针对照旧失败与新结果，并复验原九项缺陷、AI 多趟、手动/AI 条件与迟到隔离。
- 复审通过后才在功能分支本地提交六个前端文件（含 `tests/drafts-check.html`），提交信息用 `fix:`；不 push、不合并、不建 PR。

## 审核边界

本文为开发自检与证据记录，不代表独立审核通过；任务状态以 [20261205-04](../tasks/20261205-tasks.md#20261205-04) 台账为准。
