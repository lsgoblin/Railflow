# 本机草稿（FR-SAVE-01）开发交接

- 日期/时区：2026-12-04 / Asia/Shanghai
- 关联任务：[tasks/20261204-tasks.md#20261204-01](../../tasks/20261204-tasks.md#20261204-01)
- 交出角色 → 接收角色/上下文：开发 agent → 独立 review agent
- 授权与范围依据：用户 2026-12-04 指令；[功能清单 §2.8](../../docs/design/feature-list.md#28-行程保存与草稿)（FR-SAVE-01）、[前端规格 §4.4](../../docs/design/frontend-spec.md)；协调会话 `ao://sessions/railflow/railflow-42` 指定的本机草稿范围
- 工作区：分支 `ao/20261204-01/local-drafts`，基线/HEAD `2ddd4f2`；候选树 `7327f0eab805fe95035386a0df90eabd21fae32d`（未提交，供复审固定）；主检出 `D:\test\RailFlow` 的 6 份设计改动与 2 份未跟踪 docx 为既有内容，未触碰

## 已交付

在现有正式页面内接入本机草稿，未整体挂载 `panel.js`，复用 `src/frontend/drafts.js` 的 `railflow.drafts.v1`。

| 文件 | 变化 |
| --- | --- |
| `src/frontend/index.html` | 第三页签「我的行程」、`#drafts-panel`（`#drafts-status`/`#drafts-list`）、路线面板「暂存到本机」按钮与「仅本机」说明 |
| `src/frontend/drafts.js` | 新增 `draftStorageStatus()`（ok/corrupt/unavailable）；`saveDraft` 保存 `departureDate`/`referenceDate`/`minimumTransferMinutes`；`makeTitle` 兼容无 `cityName` 的旧节点 |
| `src/frontend/app.js` | 草稿快照与规范化、草稿签名判断未暂存修改、列表渲染、暂存、打开确认（取消 / 先暂存当前行程 / 替换并打开）、恢复、丢弃确认、损坏数据清除、存储不可用禁用、三页签键盘切换；恢复时清空当前趟 AI 草稿并 `invalidateAi()`（`route_changed`）后 `recalculate()` |
| `src/frontend/app.css` | 草稿面板、暂存行、错误提示样式 |
| `src/frontend/README.md` | 新增「本机草稿」说明与夹具入口 |
| `src/frontend/tests/drafts-check.html`（新增） | 固定数据浏览器夹具，覆盖暂存条件、旧草稿、受控迟到、损坏数据 |

草稿节点快照为 `{ cityId, cityName, arrivalStopId, departureStopId, stayDays }`；恢复先按 `cityId`、再按唯一 `cityName` 匹配，旧记录的 `stationId` 同时用作到/发站、`startDate` 作出发日期。未持久化身份、凭据、对话、候选或工具回执，也不写服务端。

## 验证与证据

均为自测，运行于同源 8090 实例（后端 jar + 工作树 `src/frontend`）。

1. 语法：`node --check src/frontend/app.js`、`node --check src/frontend/drafts.js` 均退出码 0。
2. 新夹具 `tests/drafts-check.html`（`ao browser` 打开，同源 iframe + `fixtureFetch`）：输出「通过：暂存条件、草稿列表、旧草稿兼容、打开草稿终止 AI 回合、迟到回执隔离与损坏数据处理。」其中受控迟到回合在打开草稿后返回 `G999` 回执，断言恢复路线与回执区未被改写；另加即时对照回合，证明同一回执在未取消时确实能应用，避免假通过。
3. 既有夹具 `tests/ai-turn-check.html` 回归通过：「通过：回合预算、状态与失败恢复、手动编辑、迟到回执、多趟续答和路线版本。」
4. 正式页面手工实测（最终代码）：搜索添加广州→北京、换乘 30、`2026-11-16` 暂存；刷新后「我的行程」显示该草稿并恢复路线、日期、换乘 30；丢弃弹确认，确认后回到空态。此前同实例另测：改换乘 45 分钟后仍更新同一条记录、未暂存修改弹窗「取消」保留 3 段路线、「替换并打开」回到 2 段、「先暂存当前行程」写入 3 段后打开、丢弃取消保留；3 段路线状态显示「行程已匹配，以下时间为北京时间。」
5. 临时 8090 实例已停止（端口不再监听）。

未覆盖项：
- 存储不可用（配额/禁用）路径只实现禁用与提示，未在浏览器中实测。
- 多标签页并发写入、跨设备同步不在本范围。
- 高德真实底图下的草稿恢复未单独重跑（夹具用固定数据，正式页手工走的是 live 页面）。

## 待处理与下一步

1. 交独立 review 按 FR-SAVE-01 验收与上表核对候选树 `7327f0ea`。
2. 复审通过后仅本地提交 6 个前端文件（含新夹具与 README），不 push、不合 `main`、不建 PR；提交信息用 `feat:`。
3. 台账状态与日期索引由协调会话统一回填（按 §2.5 自检后应为「待审核」）。

## 审核边界

本快照为开发自检，不构成独立审核结论；任务状态以台账为准。作者未以角色切换代替独立 review。
