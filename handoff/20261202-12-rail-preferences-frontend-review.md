# 20261202-12 铁路偏好正式页面独立审核

- 日期与时区：2026-12-02 验证，2026-12-03 整理，Asia/Shanghai。角色为未参与实现的独立 review，仅审核正式页面、AI 回合与回执门禁、多趟隔离。
- **结论：前端分项退回。** 两处 P2 在固定树的同源正式页面和 Java HTTP 联调中复现。铁路算法、工具回合及后端 HTTP 独立结论由 railflow-31 提供。
- 依据：[12 台账](../tasks/20261202-tasks.md#20261202-12)、[08 多趟隔离](../tasks/20261202-tasks.md#20261202-08)、[10 推荐及硬条件](../tasks/20261202-tasks.md#20261202-10)、[11 取值及补问](../tasks/20261202-tasks.md#20261202-11)、[需求 §7.1、§7.4](../docs/design/design-spec.md#71-意图理解与个性化输出)、[阶段验收](../docs/step/ai-conversation.md#交付检查)和[开发交接](<C:/Users/李/.ao/data/worktrees/railflow/railflow-39/handoff/20261202-12-rail-preferences.md>)。
- 固定候选 tree `67dbca389168873360f2a8b461ebdf1ed5330c2e`，引用 `refs/railflow/review/20261202-12-rail-preferences`。基线 commit `23bee3d7e4b26ff19a6a6e79b13c095dec572992`，基线 tree `8d6fc0464b315dc1e7a3b0dde70f4c72517a2210`。

## P2 · 解释第一趟后，省略趟次的续答仍派发到第二趟

- 位置：候选 `src/frontend/app.js:770–782`、`1064–1069`，新请求使用的草稿目标见 `app.js:911–915`。
- 复现：先应用北京南→南京南第一趟和北京西→珠海机场第二趟，当前目标及可见路线为第二趟。发送「解释第一趟」，真实意图响应为 `EXPLAIN`、`railPreferences.targetTrip=1`，回复引用第一趟 G531。随后发送「换乘留35分钟」，受控模型只返回明确换乘值和查询操作，趟次沿用上下文。该续答属于同一会话。
- 实际：解释正确且无铁路调用，第二趟继续可见。下一笔 `POST /api/ai/intent` 的 `context.targetTrip=2`，之后真实 `POST /api/ai/rail-turn` 也为 `targetTrip=2`。实际查询对象与刚解释的第一趟不一致。
- 期望：明确指向第一趟后，依赖该指代的续答使用第一趟。如果平台无法确定续答指向，应先补问并保持业务零派发。单独解释时原可见路线继续保留。
- 原因：`EXPLAIN` 用 `requested` 生成解释，随后在 `selectAiTarget` 之前返回。下一轮只收到未更新的当前目标。

## P2 · 同趟改版后旧回复的查看路线打开了新版方案

- 位置：候选 `src/frontend/app.js:621–623`、`638–654`、`968–980`。
- 复现：应用并保留两趟实际方案。第一趟原出发日为 2026-12-02。明确把第一趟改为 2026-12-03，确认生成新方案。切回第二趟，再点击第一趟 **12-02 旧回复**的「查看路线」。
- 实际：旧回复仍带原 `planVersion` `2e434fb8-61ce-441d-876c-fda20758c917`，按钮仍可用。点击后路线和地图切换至 12-03 新方案 `52f32de6-b380-4d3e-b765-22a8fdcdd035`。独立复跑多次得到同一版本失配，UUID 随运行变化。与此同时，第二趟自身的已确认结果可正常恢复。
- 期望：可操作的路线入口应与其回复显示的日期、线路及方案版本对应。旧版已失效时，页面应明确让旧入口失效或提示该方案已更新，避免旧回复与新图同屏时被当作同一方案。
- 原因：按钮回调只绑定趟次，恢复时读该趟最新路线。旧路线按钮在改版时未失效，也未校验自身回复上的 `planVersion`。

## 固定性与可复验方法

- 开发补丁 SHA-256 经本机核对为 `78AECE58C55A74FFC156E67C94ECCD547B9E7C601197C5054C55F6A040C9905D`。在临时索引执行 `git read-tree <基线>`、`git apply --cached <补丁>`、`git write-tree`，重建同一 tree。`git diff --check 23bee3d 67dbca3` 通过。用 `git archive 67dbca3 src docs/design` 导出，27 个版本化前端文件按 Git 行尾规则逐一匹配候选 blob。
- JDK 17.0.10 独立执行 Maven 3.9.9 `mvn -o -Dmaven.repo.local=D:/test/RailFlow/output/.m2/repository -f <临时目录>/src/backend/pom.xml package`，**171/171**，失败、错误和跳过均为 0。日志 `package.log`。
- 使用本会话新建的受控模型和从隔离候选打包 JAR 提取的 Java 类，编译临时 `RailPreferencesLoopback.java`，用回环随机端口启动真实 Spring `web` 端点。数据库只读使用已核对归属的本机历史库 `railflow_route_jdbc` 和固定 `gtfs-20261116-085531`。浏览器打开同源探针，iframe 加载候选原样首页，真实 HTTP 调用 Java。探针只记录请求，另在拒绝及迟到用例中延迟/篡改已取得的回执。未改任何版本化源码。
- 重放材料在系统临时目录 `railflow-37-review-12-67dbca3`。模型用 `python -I model.py`，从 `model-port.txt` 读取回环端口，Java 启动参数为 `--spring.profiles.active=web --server.address=127.0.0.1 --server.port=0`、隔离前端根和只指向本回环的模型地址。应先确认本地专用历史库，再打开 `/__review-preferences-final.html`。最终浏览器日志 `independent-with-prefill.txt`，意图上下文和固定响应见 `model-requests.jsonl`。保留早期日志 `independent-initial.txt`、`independent-final.txt`。首跑的多轮夹具给 `UNCLEAR` 带了非法 `stayDays`，手动规划断言也用了错误的 HTTP 路径。仅修正探针后，两条通过，两个产品反例仍复现。

## 验证结果与边界

| 证据 | 结果 |
| --- | --- |
| 独立正式页探针 | **12/14**。两条失败即上述 P2。其余独立实测覆盖查车前才补问、问候/解释/仅记录零铁路调用、可见预填 99 不成为 AI 的默认、35 会话与 30/40 目标趟优先级、撤销继承、冲突及跨午夜补问、无匹配保留路线和硬条件。软偏好回复的 636 分钟与同一实际回执的可用换乘秒数一致。 |
| 两趟、版本与取消 | 第二趟 `QUERY_ONLY` 保留第一趟，明确采用后才切换，分别恢复两趟，并确认修改第一趟后第二趟保持原版本。切趟触发 `route_changed` DELETE，放行真实旧 Java 回执后第二趟保持。主动取消后迟到保护在同树复跑的开发脚本和候选回合夹具中通过。 |
| 实际回执篡改 | 独立正式页拒绝目标编号篡改，以及最终申请和两处实际铁路调用日志一并改写换乘值的回执。候选回执夹具另覆盖未授权备选、违规派发顺序、方案应用去重、版本和查询预览门禁。 |
| 原链路回归 | 正式页实际铁路请求保持北京南 `VNP`→天津停 1 天→济南停 1 天→南京南 `NKH`、出发 12-02、参考 11-16、换乘 30。手动表单原先为空，填写 30 后以无时间窗的 `POST /api/replay/plans` 查到 G531，并取到 `/api/rail` 实际区间几何。 |
| 候选夹具复跑 | `ai-turn-check`、`ai-plan-receipt-check`、`ai-turn-budget-check`、`ai-plan-http-check`、`ai-rail-result-check` 全过，单列预算、既有预览授权、失败隔离和显示回归。 |
| 开发脚本和原开发凭证 | 原开发 **24/24** 见开发交接。独立审核在自己的同树 Java/模型实例上重放同一份 39 脚本，亦为 **24/24**，日志 `developer-replay.txt`。该覆盖与本审核新写独立探针 12/14 分开记录。 |

范围内使用本机历史库、合成模型和正式页面。真实外部模型、在线高德、生产环境、账号级偏好和跨设备持久化未覆盖。当前结论仅交协调，不安排提交或修复。审核未写生产源码、开发分支、主检出和共享台账。
