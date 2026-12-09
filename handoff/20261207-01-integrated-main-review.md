# 20261207-01 登录与多方案比较独立联合审核

**通过。** 本结论仅针对联合提交 `3b1944caeb690bf25e197005cc5c78d40225b43e`，树 `6d8b59157541ad94d45bbd5bb7a0c0fd03a3110d`，固定分支 `ao/20261207-01/integrate-auth-comparison`。本范围内无阻断问题。独立审核者未参与合并，后续快进和推送由合并工作者执行。

- 基线 `2ddd4f26f7095cec3cb03ef202978f55b368409b`。
- 第一父提交登录 `44e62227a6778d10b03185106dfb2ad5277d4381`，第二父提交比较 `7a87e9473ce6b3eaf5eedf093372d90b6a8fcf6c`。
- [联合任务](../tasks/20261207-tasks.md#20261207-01) · [原任务](../tasks/20261205-tasks.md#20261205-07) · [账号独立审核](20261205-03-account-session-review.md) · [比较独立审核](20261205-05-adopt-hidden-candidate-rereview.md)

## 对象与合并范围

核对分支和 commit/tree、亲本顺序及两个功能祖先。相对共同基线共 31 路径。29 个未重叠路径逐个与各自父提交的 blob 相等，后端全部包含在其中。 `git diff --check 2ddd4f2 3b1944c` 通过。用 `git show --cc 3b1944c -- src/frontend/app.js src/frontend/api.js` 和两侧亲本差异核对重叠路径。组合结果保留双方模块导入，认证 API 仍同源，比较 opt-in 单独设 30 秒。身份清理调用 `recalculate()`，清理当前方案和比较组并取消旧请求，过时候选、几何和采用仍受相同对象或取消信号保护。

独立执行 `git archive --format=tar --output=<临时 tar> 6d8b59157541ad94d45bbd5bb7a0c0fd03a3110d src docs/design`，相对基线 31 个路径均对比导出文件归一化 Git blob。实际同源 HTTP 返回的正式首页、app.js、api.js、auth.js、route-comparison.js 的字节散列与导出文件相等。工作区只读检查的本地 `main` 仍为共同基线，既有设计和 Word 修改保持。

账号父树既有的 P3 重复 `INVALID_CREDENTIALS` 文案在 `api.js:20–22` 原样保留，沿用前次非阻断判断，无新增合并缺陷。

## 独立实测

| 场景 | 结果 |
| --- | --- |
| JDK 17 离线构建 | Maven 3.9.9 离线 package 179/179，0 失败、0 错误、0 跳过。确切候选包含双方已获审后端文件。 |
| 同源联合页面 12/12 | 访客真实身份检查为 401，公开铁路可用。访客与登录后的账号 B 都独立比较、预览退出和明确采用第四项，已选、计划版本、地图与详情同步。访客登录 A 保留已有工作。 |
| A 退出与旧轨迹 | 取消保留 A 的采用和预览，未确认放弃不发退出请求。确认退出后，放行此前真实 HTTP 200 READY 几何并触发旧采用按钮，账号为访客，路线、地图、比较组和对话均未恢复。 |
| 续登与换号 | 由同源测试夹具使当前 Servlet Session 失效，实际 `/api/auth/session` 返回 401。同号续登保留比较、地图及版本。切换 B 未确认时零登录请求。确认换号后旧工作区清空。释放 A 的真实晚到候选，B 身份与空态不受影响，随后 B 能重新查询和采用。 |
| AI 账户链路与晚到 | B 的 AI 解释使用已采用的 `C2593 → G3562`，真实 `QUERY_ONLY` 保持采用及当前身份。A 的真实 `APPLY / COMPLETE` 正向应用 G531。补跑 A 退出后释放另一条真实 AI APPLY，旧回执未恢复路线或对话，观察到原回合 `route_changed` DELETE。原多趟 AI 正式页探针 14/14。 |
| 比较和焦点回归 | 桌面、390 px、切趟、改日期、过时采用、晚到候选与几何及 0/1 候选原探针通过。真实键盘在 390 px 采用第四项后折叠显示 1、2、4，只有第四项当前，焦点在其可见标题，地图和分段为 `C2593 → G3562`。 |
| 公开接口与时限 | 实际匿名 `POST /api/replay/plans` 与比较 opt-in 首项完全一致，首项 G531，opt-in 四个候选。受控浏览器计时记录 opt-in 30 秒、单体 10 秒、AI 意图 24 秒，AI 铁路由原回合预算控制。加速触发 opt-in 得 `REQUEST_TIMEOUT`。 |

## 复跑与证据

- 对象和路径校验用前次准备的 `%TEMP%/railflow-37-prep-1205-07/verify-joint-scope.ps1 -CandidateCommit 3b1944caeb690bf25e197005cc5c78d40225b43e -CandidateTree 6d8b59157541ad94d45bbd5bb7a0c0fd03a3110d`。本次材料为 `%TEMP%/railflow-37-review-1207-01-6d8b591`，证据 `git-scope.log` 和 `export-blobs.log`。
- 使用 `mvn -o -Dmaven.repo.local=D:/test/RailFlow/output/.m2/repository -f <隔离副本>/fixed/src/backend/pom.xml package`，日志 `jdk17.log`。私有库由自有停机固定版本副本恢复，核对 PID、回环端口及目录后，只在该库运行两次候选 JAR 的 `schema`、两次 `account-create`。之后切回只读，活动 GTFS 为 `gtfs-20261116-085531`。证据 `provision-status.log` 仅记结果。合成凭据经临时 JVM 环境和回环内存夹具传递，未写入测试输出。
- Orchestrator Browser 打开同源 `/__independent-joint.html`、`/__independent-joint-late-ai.html`。对应 `independent-joint.log`、`independent-joint-late-ai.log`。场景使用原样正式页和候选真实 Java HTTP，延迟交付回执由审核探针控制。
- 原比较为 `/__independent-preview-adopt.html?mode=desktop|mobile|switch|zero|one`，键盘为 `/__independent-fourth-keyboard.html?mode=mobile`，AI 为 `/__review-preferences-final.html`，时限为 `/__independent-timeouts.html`。对应 `independent-*.log`，匿名回放见 `public-api.log`。
- 本报告只计本次独立实跑。两项父树的完整账号协议与算法审查沿用独立交接。未将合并工作者的自测计入。

未覆盖本次真实自然超时等待、HTTPS 证书及反向代理、线上外部模型、高德在线、实体移动设备、生产、跨设备和高并发。会话失效由隔离夹具触发、随后由正式身份接口实测。账号云保存与本机草稿集成另项。
