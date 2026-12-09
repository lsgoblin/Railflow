# 20261205-01 多方案比较页面独立复审

**页面分项退回（P2）。** 本结论仅针对固定候选树 `a19ba078849cfb2cc4aceb887b07d3975396ca1c`。A/B/C 的预览和明确采用已按新验收区分。第四项从折叠状态采用后，当前方案卡不可见，键盘焦点丢失。

- 基线提交 `2ddd4f26f7095cec3cb03ef202978f55b368409b`。对照退回树 `076cdc4a2f4d35c6f8f3f2ba89aa2b72924c5138`。
- 固定引用 `refs/railflow/review/20261204-06-route-comparison-repair`。
- [复审任务](../tasks/20261205-tasks.md#20261205-01) · [确认口径](../tasks/20261204-tasks.md#20261204-04) · [修复任务与验收](../tasks/20261204-tasks.md#20261204-06) · [前端规范 §7.4](../docs/design/frontend-spec.md#74-多方案列表与比较)
- [原页面审核](20261204-02-route-comparison-frontend-review.md) · [开发交接](ao://sessions/railflow/railflow-40/artifacts/20261204-06-route-comparison-repair.md)

## P2 采用已折叠的第四项后，列表没有当前方案卡

位置 `src/frontend/route-comparison.js:64–70, 93–95`，`src/frontend/app.js:580–601`。

1. 在同源正式页以 390 px 打开 2026-12-02 北京南 VNP → 天津市停留 1 天 → 南京南 NKH，最短换乘 30 分钟。返回四个真实方案。
2. 点「更多方案」，勾选方案 1、2、4。点「收起更多方案」，再点「比较」。此时比较表仍包含已勾选的方案 4。
3. 点「查看方案 4 路线」，待真实几何加载，点「采用方案」。

**实际**。地图的已采用 ID 变成第四项，分段为 `C2593 → G3562`；列表只有前三项，标为当前的卡片数是 0，焦点落到 `BODY`。采用过程结束比较并聚焦第四项，但折叠状态仍只渲染前三张。再次展开后才能在列表确认当前方案。

**期望**。采用后可在同一结果列表直接确认当前方案。键盘焦点留在可见的采用结果或结果区。该行为应保留服务器顺序并保持地图和分段与采用态一致。规范 §7.4 要求当前卡呈现选中状态并展开对应区间。

独立探针两次复现，带实际值的证据为 `mobile.log`、`mobile.json`，首跑为 `independent-mobile.log`。普通第二项的键盘采用按预期工作。

## 独立实测与对照

| 场景 | 实际结果 | 核对点 |
| --- | --- | --- |
| 旧树对照 | 2026-12-02 北京南 VNP → 南京南 NKH、换乘 30。首页当前 G531，旧树点击查看 G547，当前 ID 立即变为 G547，无单独预览和采用。 | 同一只读库、同源 Java、审核者原自有旧树探针。 |
| 新树 A/B/C | 同一查询真实四项，首页 A/B/C 按服务器顺序。逆序勾 B、A，比较列仍为 A、B。查看 B 后实际 GET 返回 200 READY；详情和 SVG 预览 G547，当前 ID 和 AI 行程版本保持 A。返回后恢复 A 的地图及原勾选，比较表按钮获焦。 | `app.js:552–584, 1213–1241, 1272–1317` |
| 明确采用与 AI | 进入 AI 时自动结束 B 预览，解释仍引用已采用 G531。再次预览并明确采用，ID、地图和详情切到 G547，AI 行程版本增加，无新增网络写入，随后解释引用 G547。 | `app.js:586–624, 814–832` |
| 晚到、旧采用、条件变化 | 暂缓 B 的真实 200 READY 响应，关闭 B 并打开 C。人为触发已脱离 DOM 的旧采用按钮，再释放 B，仍以 C 预览且 A 当前。暂缓 12-03 的真实候选，切到 12-04 后释放，也不能改写当前候选、地图、行程版本。 | `app.js:480–567, 575–599, 1408–1420` |
| 切趟 | 两趟真实 Java 建立。第一趟预览 B 时暂缓 READY 轨迹，切到第二趟，触发旧采用并释放响应。第二趟版本和结果保持，解释第一趟仍使用 A，零铁路业务派发。 | `app.js:722–745, 814–832` |
| 390 px 与 0/1 候选 | 390 px 比较表按指标纵排，时间和费用无横向溢出。天津停留 30 小时 20 分，+1 天和两段历史费用未知。23:59 窗口真 Java 零候选沿用未匹配。把真实多候选回包裁为单项时仍展示原 A 详情与真实几何，均无比较入口。 | `route-comparison.js:18–32, 55–66`；`app.js:1213–1250` |
| 键盘与勾选 | 真实 Space、Tab、Enter 完成两项勾选、进比较、预览 B、返回及采用 B。普通 B 显示当前方案。三项上限与服务端顺序保持。第四项例外见上。 | `route-comparison.js:39–105` |
| 原 AI 多趟 | 审核者自有历史探针 14/14，包括原两项 P2、回执篡改、真实晚到取消、预览/应用、多轮停留、指定站和手动地图。 | `independent-ai-regression.log` |

## 时限、命令和证据

- `git rev-parse "refs/railflow/review/20261204-06-route-comparison-repair^{tree}"` 核对为候选。基线至候选、退回树至候选的 `git diff --check` 均通过。用 `git archive --format=tar --output=<临时 tar> a19ba078849cfb2cc4aceb887b07d3975396ca1c src docs/design` 独立导出，候选相对基线的八个改动文件逐一比对 `git hash-object --path=<路径> -- <导出文件>` 与 `git rev-parse <树>:<路径>`。对照使用自己上次导出的退回树及构建，重新核对该实例四个前端文件的 blob。
- JDK 17.0.10 / Maven 3.9.9 运行 `mvn -o -Dmaven.repo.local=D:/test/RailFlow/output/.m2/repository -f <隔离目录>/fixed/src/backend/pom.xml package`，174 项通过，0 失败、0 跳过。两个 Java 实例使用同一个审核者自建只读 MySQL 副本，活动历史版本 `gtfs-20261116-085531`。独立 HTTP 对照中，默认单体响应全体相等且首项 G531；两树 opt-in 均返回 4 项。
- 独立浏览器时钟探针调用实际 `createApi`，在浏览器内记录生产模块设置的定时器。比较 opt-in 30000 ms，原单体 10000 ms，AI 意图 24000 ms，AI 铁路 fetch 无本层定时器且由原 AI 回合预算管理。加速触发比较定时器得到 `REQUEST_TIMEOUT`。定位 `src/frontend/api.js:182–184, 468–472`。此处是受控计时验证，未把开发方的长查询耗时计为独立测量。
- 开发桌面探针在本次的新树隔离服务复跑，通过。证据 `developer-desktop-replay.log`，与上述自写探针分开。
- 工作材料在 `%TEMP%/railflow-37-review-1205-01-a19ba07`。从 Orchestrator Browser 打开候选回环源的 `/__independent-preview-adopt.html?mode=desktop`、`?mode=mobile`、`?mode=switch`、`?mode=zero`、`?mode=one`、`?mode=keyboard`，键盘步骤见 `independent-keyboard.log`。时限用 `/__independent-timeouts.html`，AI 历史回归用 `/__review-preferences-final.html`。旧侧用 `/__independent-compare.html?mode=desktop`。结果见 `independent-*.log`、`mobile.log`、`old-a-b-c.log`、`independent-http-old-new.json` 与 `jdk17.log`。

覆盖限制为实体移动设备、高德在线、真实外部模型、生产、高并发及历史库性能分布。账号保存与本机草稿为单列任务。本交接只给页面结论，后端搜索完整性由独立后端审核。
