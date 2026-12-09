# 20261205-05 采用折叠第四候选独立页面复审

**通过。** 固定候选树 `de036601887db089dde813b86e72d9b519682d4e`，引用 `refs/railflow/review/20261205-05-adopt-hidden-candidate`。基线提交 `2ddd4f26f7095cec3cb03ef202978f55b368409b`，旧退回树 `a19ba078849cfb2cc4aceb887b07d3975396ca1c`。原可见当前卡和键盘焦点 P2 在新树关闭，复审范围内未发现新的退回项。

- [复审任务 05](../tasks/20261205-tasks.md#20261205-05) · [原任务 01](../tasks/20261205-tasks.md#20261205-01)
- [原页面退回](20261205-01-route-comparison-frontend-rereview.md) · [前端规范 §7.4](../docs/design/frontend-spec.md#74-多方案列表与比较)
- [开发自测交接](ao://sessions/railflow/railflow-40/artifacts/20261205-05-adopt-hidden-candidate.md) · [已获审后端](20261205-01-route-comparison-backend-rereview.md)

## 原 P2 复现与独立结果

在 390 px 的同源正式首页设置 2026-12-02、北京南 VNP → 天津市停留 1 天 → 南京南 NKH、换乘 30 分钟。历史 Java HTTP 返回四个候选。展开「更多方案」，勾选 1、2、4，收起，在比较表查看第四项并采用。两树用同一份原独立探针，SHA-256 为 `7CE1E8B7BA3E5F0FAE8A5AA887112C939664CDB6CC775E365D2E33219215A76A`。

| 树 | 采用后实际 |
| --- | --- |
| 旧树 | 地图的当前 ID 为第四项，详情为 `C2593 → G3562`。可见选中卡 0 张，焦点落在 `BODY`。 |
| 新树 | 地图的当前 ID 为第四项，详情仍为 `C2593 → G3562`。可见选中卡 1 张，焦点在第四项可见的 `STRONG` 标题。 |

新树另用 Orchestrator Browser 真实发送 Enter、Space 完成展开、勾选、收起、比较、查看、返回与采用。查看第四项时已选仍为 A，路线版本保持 5，真实轨迹和分段是第四项；返回恢复 A 的轨迹和比较表。明确采用后版本为 6，当前 ID 为第四项，SVG 路径指纹和详情均与该候选预览一致。折叠按服务端相对顺序显示 1、2、4，展开为 1、2、3、4，再折叠仍为 1、2、4。各状态只有第四项标为当前。对应实现 `src/frontend/route-comparison.js:71–74, 97–99`，采用后已有聚焦逻辑 `src/frontend/app.js:580–601`。

## 独立回归与范围

| 验证 | 结果 |
| --- | --- |
| 1280 px 普通采用 | A/B 逆序勾选后比较列仍为 A、B。B 查看使用真实区间轨迹，返回保留 A 与勾选。明确采用 B 才更新 G547、地图和行程版本，AI 解释随之核对到 G547。 |
| 390 px 可读性 | 比较按指标纵排，无横向溢出。天津停留显示 +1 天、30 小时 20 分、两段历史票价未知。三项上限保留。 |
| 切趟、条件、过时操作 | 切趟后释放第一趟真 200 READY 几何并点击旧采用，第二趟地图、详情与版本不变。先开 C，再释放 B 真几何，也未覆盖 C。日期改到 12-04 后释放真实 12-03 候选与旧采用，当前仍为 12-04。 |
| 无和单候选 | 真实 Java 23:59 窗口返回零候选，沿用未匹配提示。受控单候选从真实响应裁为一项，默认详情和真实轨迹保留，两者都无比较入口。真实默认单体 POST 旧新回包完全一致，且等于新 opt-in 第一项。 |
| 30 秒 opt-in | 原独立浏览器计时探针调用实际模块，比较 opt-in 30000 ms，原单体 10000 ms，AI 意图 24000 ms，AI 铁路 fetch 继续由回合预算控制。加速触发得到 `REQUEST_TIMEOUT`。 |
| 原多趟 AI | 独立正式页历史回归 14/14，包括原两项 P2、预览/应用、切趟取消、真实迟到回执、回执篡改检测、指定站、多轮停留和手动地图。 |

开发提供的桌面探针在本次独立环境复跑通过，证据记在 `developer-desktop-replay.log`。开发 24 项、五个原生夹具和新树离线 174 项属于开发自测报告。本次复用上次独立离线构建 174/174 的相同后端 JAR，未再运行完整 Maven。后端算法与耗时分布未重新审查。

## 固定性与可复跑证据

- `git rev-parse "refs/railflow/review/20261205-05-adopt-hidden-candidate^{tree}"` 与固定树吻合。从基线、旧树至新树的 `git diff --check` 通过。旧新 `git diff --name-status` 只有 `src/frontend/route-comparison.js`。后端子树均为 `1436bdf3334cee3e1df425ec85e7f13abcd92c5f`，后端及 API、app.js、样式的限定差异检查为 0。
- 用 `git archive --format=tar --output=<临时 tar> <树> src docs/design` 分别恢复。两侧各八个相对基线改动文件，通过 `git hash-object --path=<路径> -- <导出文件>` 与 `git rev-parse <树>:<路径>` 核对。新 `route-comparison.js` blob 为 `1d60969acc6ec0cffac111ea6a7d9c8cc3e500f1`。
- 双实例均用审核者上次 JDK 17 构建的后端和同一自建只读 MySQL，活动数据等于 `gtfs-20261116-085531`。浏览器、后端与确定性模型均为回环环境。正式首页使用离线 SVG 绘制真实铁路区间几何。
- 证据目录 `%TEMP%/railflow-37-review-1205-05-de03660`。旧新分别打开 `/__independent-preview-adopt.html?mode=mobile`，对应 `old-mobile.log`、`fixed-mobile.log`。新树另跑 `?mode=desktop`、`?mode=switch`、`?mode=zero`、`?mode=one`。真实键盘使用 `/__independent-fourth-keyboard.html?mode=mobile`，原始状态见 `independent-fourth-keyboard.log`。回放 `/__independent-timeouts.html` 和 `/__review-preferences-final.html`，见 `independent-timeouts.log`、`independent-ai-history.log`。HTTP 回包见 `independent-http-old-new.json`。

未覆盖实体移动设备、真实外部模型、高德在线、生产、高并发、历史库性能分布、账号保存或本机草稿。390 px 为桌面浏览器实际 iframe 尺寸，单候选和加速计时为受控验证。
