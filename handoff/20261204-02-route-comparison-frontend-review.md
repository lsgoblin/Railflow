# 20261204-02 多方案比较前端独立审核

**分项通过。** 固定候选树 `076cdc4a2f4d35c6f8f3f2ba89aa2b72924c5138`，基线提交 `2ddd4f26f7095cec3cb03ef202978f55b368409b`。本次独立页面验证没有发现需要退回的前端缺陷。任务整体状态以已登记的后端 P2 退回为准。本结论仅适用于上述固定树。

- [任务 20261204-02](../tasks/20261204-tasks.md#20261204-02)
- [阶段验收](../docs/step/results-and-comparison.md) · [前端规范 §7.4](../docs/design/frontend-spec.md)
- [开发交接](ao://sessions/railflow/railflow-40/artifacts/20261204-02-route-comparison.md) · [后端独立审核](20261204-02-route-comparison-backend-review.md)

## 固定性与环境

独立审查会话 railflow-37，未参与实现。以 `git rev-parse "refs/railflow/review/20261204-02-route-comparison^{tree}"` 核对固定引用。执行 `git diff --check 2ddd4f26f7095cec3cb03ef202978f55b368409b 076cdc4a2f4d35c6f8f3f2ba89aa2b72924c5138` 通过，差异为 8 个文件。通过 `git archive --format=tar --output=<临时 tar> <固定树> src docs/design` 导出运行范围，使用 `git hash-object --path=<路径> -- <导出文件>` 与 `git rev-parse <固定树>:<路径>` 逐项比对，8 个改动文件的 blob 全部吻合。全树归档首次解包卡在 Windows 长文件名的旧档案，本次重新导出并运行上述范围。

使用 JDK 17.0.10、Maven 3.9.9，命令为 `mvn -o -Dmaven.repo.local=D:/test/RailFlow/output/.m2/repository -f <隔离目录>/fixed/src/backend/pom.xml package`，173 项通过，0 失败、0 跳过。测试实例只绑定 127.0.0.1。Java 使用候选 JAR 的类和依赖，以及独立审核者原有的回环模型适配器。站点、候选和几何来自 Java 与独立只读 MySQL 副本，版本 `gtfs-20261116-085531`。浏览器加载同源正式首页 `/?map=offline`，离线 SVG 使用真实铁路区间几何。

## 本次独立实测

| 场景 | 复现与实际结果 | 代码位置 |
| --- | --- | --- |
| 1280 px 列表和比较 | 2026-12-02 由北京南 VNP 到南京南 NKH，换乘 30 分钟。真实 HTTP 返回 4 项，首页先显示前三项，更多按原顺序展开。先勾方案 4 再勾方案 1，比较列仍为 1、4。单项不能比较，满 3 项时第 4 项禁用。返回保留勾选，清除仅清选框。进入、退出、清除均无网络调用，活动 ID、地图几何与列表顺序保持。 | `src/frontend/route-comparison.js:34–93`、`src/frontend/app.js:1173–1187` |
| 390 px 跨日指标 | 北京南 → 天津市停留 1 天 → 南京南。实际首末为 12-02 08:44 至 12-03 15:04（+1 天），全程 1820 分钟。两段费用未知，未显示 0 元。表格按指标纵向堆叠，内容和元素测量均无横向溢出，桌面同一指标的方案值并排。 | `src/frontend/route-comparison.js:18–31`、`src/frontend/app.css:1722–1763` |
| 真实键盘 | 在正式页焦点进入第一项后按 Space、Tab、Space，两项均选中。比较按钮按 Enter，标题获焦且浏览器快照包含表格列标题。按 Tab、Enter 返回，两项仍勾选。 | `src/frontend/route-comparison.js:43–75`、`src/frontend/app.js:1178–1183` |
| 明确查看与轨迹 | 比较中的原活动方案保持 G531。返回并明确查看方案 2 后，分段变为 G547，浏览器请求对应铁路 trip ID 的真实几何且地图换线。移动端查看后切为 C2575 → G3562。暂缓交付方案 2 的真实 READY 轨迹，先完成方案 3，再释放旧轨迹。方案 3 的 ID、详情与地图几何保持一致。 | `src/frontend/app.js:529–569`、`src/frontend/app.js:1222–1264` |
| 输入、失败与晚到 | 暂缓 12-03 的真实 HTTP 200，改填 12-04 并注入一次 503。输入清除旧候选，失败页可重试。释放 12-03 应答后仍停在失败态。重试 12-04 成功，只展示当前结果并清空原勾选。 | `src/frontend/app.js:479–526`、`src/frontend/app.js:546–551`、`src/frontend/app.js:1351–1364` |
| 零候选和单候选 | 真实 Java 在 23:59–23:59 首发窗口返回 `NO_ROUTE` 与空候选。重放其回包时页面展示未匹配说明，隐藏比较栏。在临时探针把真实多候选 HTTP 回包裁为一项，仍显示默认方案和真实铁路轨迹，比较栏隐藏。 | `src/frontend/app.js:519–526`、`src/frontend/app.js:1175–1198` |
| 切趟和迟到候选 | 先创建第一趟。第二趟实际 `QUERY_ONLY` 保留第一趟，明确授权后应用第二趟；两个入口恢复各自版本。暂缓第二趟改期后真实返回的候选，再切回第一趟并释放旧响应。第一趟输入日期、铁路详情、版本与地图 SVG 均相同，无旧比较栏。 | `src/frontend/app.js:669–702`、`src/frontend/app.js:991–1036` |
| 原业务及历史 P2 | 复跑审核者自有的历史探针，14/14。可见第二趟时解释第一趟，随后「换乘留35分钟」的 Java POST 仍指向第一趟且保留第二趟。改期后旧消息入口失效，新旧有效入口恢复对应趟版本。其余包括预填隔离、查询预览、明确应用、无匹配、撤销、取消与真实迟到的 DELETE、目标及实发硬条件篡改拒绝、手动规划与多轮停留指定站。 | `src/frontend/app.js:682–702`、`src/frontend/app.js:991–1036`；回执门禁 `src/frontend/ai-plan-receipt.js` |

## 开发脚本的独立环境复跑

原交接的 `probe-http.py` 和 `__route-comparison.html` 在本次审核者自己的固定树和历史库实例上通过。HTTP 覆盖默认单方案与 opt-in 主方案相等、稳定 ID、时间窗、完整停留、无匹配和 422。直接、停留和时间窗各 4 项，无匹配 0 项。浏览器脚本桌面、移动均通过，包括响应晚到和合成扩展年份。Windows 执行策略阻止直接启动开发的 PowerShell 包装脚本，按其等价浏览器步骤复跑。开发交接中的 24 项和五个内置浏览器夹具未在本次全部复跑。

## 复验与证据

工作材料位于 `%TEMP%/railflow-37-review-1204-02-076cdc4`。用 Orchestrator Browser 打开本次回环源的 `/__independent-compare.html?mode=desktop`、`?mode=mobile` 和 `?mode=keyboard`，后者使用浏览器键盘动作。切趟使用 `/__independent-switch.html`，单候选使用 `/__independent-single.html`，原 AI 回归使用原有的 `/__review-preferences-final.html`。

- 独立证据 `jdk17.log`、`independent-desktop.json`、`independent-mobile.json`、`independent-keyboard.log`、`independent-switch.json`、`independent-single.json`、`independent-ai-regression.json`。
- 开发脚本复跑证据 `replay-developer-http.log`、`http-evidence.json`、`replay-developer-desktop.log`、`replay-developer-mobile.log`。
- 首跑证据保留在 `independent-switch-initial.json` 和 `independent-switch-errors.json`。独立探针首轮把轨迹 URL 的路径参数错读为查询参数，并对预览采用静态提示词断言。临时探针改用实际请求路径、派发范围、目标与路线版本后通过。候选源码未改。

覆盖限制包括外部模型、高德在线底图、生产数据、历史库穷举、高并发，以及实体移动设备。390 px 通过桌面浏览器真实 iframe 视口验证。单候选属于受控前端边界。后端搜索完整性由后端独立审核负责。
