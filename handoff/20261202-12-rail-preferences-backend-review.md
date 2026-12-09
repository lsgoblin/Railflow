# 20261202-12 铁路偏好后端独立审核

- 记录日期为 2026-12-03（Asia/Shanghai）。构建、夹具和回环实测在 2026-12-02 完成，2026-12-03 重读原始证据并复核树与接口对照。
- 任务为 [20261202-12](../tasks/20261202-tasks.md#20261202-12)，验收依据含同日 [08](../tasks/20261202-tasks.md#20261202-08)、[10](../tasks/20261202-tasks.md#20261202-10)、[11](../tasks/20261202-tasks.md#20261202-11)、[需求 §7.1/7.4](../docs/design/design-spec.md#7-ai-个性化多轮修改与保存)及 [AI 阶段清单](../docs/step/ai-conversation.md)。
- 角色为未参与实现的独立 review，[railflow-31](ao://sessions/railflow/railflow-31) 交 [railflow-2](ao://sessions/railflow/railflow-2)。开发自测来源为 [railflow-39 的 20261202-12 交接](<C:/Users/李/.ao/data/worktrees/railflow/railflow-39/handoff/20261202-12-rail-preferences.md>)。
- **结论为后端三个分项通过，未发现阻断缺陷。** 仅适用于 `67dbca389168873360f2a8b461ebdf1ed5330c2e`。基线提交 `23bee3d7e4b26ff19a6a6e79b13c095dec572992`，基线树 `8d6fc0464b315dc1e7a3b0dde70f4c72517a2210`。`refs/railflow/review/20261202-12-rail-preferences` 与补丁独立复建结果均指向候选树。

## 分项结果

| 分项 | 结论 | 独立证据 |
| --- | --- | --- |
| 铁路规划 | 通过 | 实际 `/api/replay/plans` 无窗为 G531（06:08），下界 10:00 或双边 `10:00–10:00` 为 G9，从 VNP 北京南 10:00 上车，显示日 2026-12-02，参考服务日 2026-11-16。`latest=06:08` 保留 G531，`latest=06:07` 排除 G531，仍找到 06:00 的 C2551→G1209→G3562。独立时刻夹具区分 09:59:59、前一服务日在中途站的 10:00:59、10:01:00 和下一自然日；窗口只限首段。两次换乘分别核对 39/40 分钟，跨站证据中的 900 秒接驳与 2,400 秒门槛叠加，恰好 3,300 秒可衔接，41 分钟或缺证据无法衔接。停留后按到达自然日计算续程。倒序跨午夜窗和空窗实发 HTTP 422。 |
| AI 工具回合 | 通过 | 23:59 窄窗产生两次真实 `NO_MATCH`。授权日期备选映射为 2026-12-03/2026-11-17，继续使用原站点、40 分钟和原窗口；顶层请求、所选 `RAIL_PLAN.planRequest` 和回执派发记录相符。首查完成、参数错误、参考日期越界及几何缺失均未触发备选。受控模型从两份有效铁路候选选择 G1043→S3833，推荐文字引用同一方案珠海换乘 636 分钟，原候选为 596 分钟。窗口、门槛、选中车次与两段实际几何相符，实发共 4 次。候选或事实索引越界、仅模型 500/504，均保留原有效方案及 4 次实发，无推荐文字。余量 3 时跳过模型并完成两段几何，余量 0 或预先取消无实发；模型在途取消或改版保留已发的铁路和模型两次，回执为空且未派发几何。 |
| HTTP 契约与回归 | 通过 | 26/26 独立回环断言通过，覆盖真实 Tomcat 请求、隔离 MySQL 查询及受控模型响应。与基线的 28 条记录对比，请求方法和正文、状态、内容类型及响应体 SHA-256 全部一致。覆盖六条 `/api/rail` GET、停站与区间几何、原 `/api/replay` 规划与站点/地点入口、404/409/422/503、未配置地点和意图、首页。旧 `/api/ai/intent` 带 `context:{}` 在受控模型成功时 HTTP 200 并省略 `railPreferences`，模型 504 时仍返回 HTTP 504 `AI_TIMEOUT`。实际空路径、非法请求、日期越界、缺图分别保留各自状态。 |

规划链核对位置为 `CityPlanner.java:62,98–113,234–249,290–323,472–493`。授权派发、窗口传递与几何门禁见 `AiRailTools.java:95–125,151–223,267–285`。模型索引与事实生成见 `AiIntentService.java:184–228`，预算、可选模型回退与停止后的回执见 `AiRailTurnService.java:65–138`，本机 HTTP 输入及 DELETE 控制见 `AiRailTurnController.java:63–108`。无待修缺陷位置。

## 命令与可复验证据

下列 `$r` 为 `%TEMP%/railflow-31-prefix-1202-fbe2052`。固定 GTFS 版本 `gtfs-20261116-085531`，dataset id `1`，源包 SHA-256 `4D60E72512C4595B516A5E13BE41235C87620A1C39D38FD2310E1094A5D9666D`。复用自己此前初始化、导入并保存 `fixed-import.json` 的隔离 MySQL 8.4.13。两轮服务均只监听回环，数据库以 PID、命令行、端口、`@@datadir` 和启动日志核实后只读查询，记录后已退出。模型夹具由临时启动类注入回环端点，使用测试值。几何查询使用候选正式实现。

1. 固定树检查。`git rev-parse '23bee3d7e4b26ff19a6a6e79b13c095dec572992^{tree}' 'refs/railflow/review/20261202-12-rail-preferences^{tree}'`，候选相对基线的 `git diff --name-status`、`git diff --check` 和实际差异逐项读取。`Get-FileHash -Algorithm SHA256 $patch` 为 `78AECE58C55A74FFC156E67C94ECCD547B9E7C601197C5054C55F6A040C9905D`。用临时 `GIT_INDEX_FILE`、`GIT_OBJECT_DIRECTORY` 和只读 Git 对象 alternates 执行 `git read-tree 23bee3d7e4b26ff19a6a6e79b13c095dec572992`、`git apply --cached $patch`、`git write-tree`，复建为 `67dbca389168873360f2a8b461ebdf1ed5330c2e`。用 `git archive` 导出 `src/backend src/frontend docs/design` 到隔离目录 `railprefs`。
2. 原样构建。设置 `JAVA_HOME=C:/Program Files/Java/jdk-17`，运行 `D:/test/RailFlow/output/tools/apache-maven-3.9.9/bin/mvn.cmd -o -Dmaven.repo.local=$r/m2 -f $r/railprefs/src/backend/pom.xml package`。JDK 17.0.10，Maven 3.9.9，独立 171/171，零失败、错误、跳过。现有测试包括铁路查询超时、部分方案、预算和取消。证据在 `$r/railprefs/src/backend/target/surefire-reports/TEST-*.xml`。
3. 独立时刻夹具。在单独的临时副本执行同一离线 Maven，参数 `-f $r/prefs-planner-fixture/pom.xml -Dtest=IndependentRailPreferencesPlannerTest test`，3/3。证据在 `$r/prefs-planner-fixture/target/surefire-reports/TEST-com.railflow.rail.IndependentRailPreferencesPlannerTest.xml`。
4. 相邻 API 基线回归。`powershell.exe -NoProfile -ExecutionPolicy Bypass -File $r/run-prefix-evidence.ps1 -Variant railprefs -Prefix rail`，随后 `powershell.exe -NoProfile -ExecutionPolicy Bypass -File $r/compare-responses.ps1 -Before candidate -After railprefs`，28/28。`$r/evidence/candidate` 是 05 独立审核保存的同一基线树、同一隔离数据和请求，`$r/evidence/railprefs` 是本次候选实际响应。两侧 `requests.json` 与 `*.body` 可重做对照。
5. 正式 Java 回环。`powershell.exe -NoProfile -ExecutionPolicy Bypass -File $r/run-prefs-independent.ps1 -Variant railprefs -Prefix rail`，调用 `python -I $r/probe-preferences.py <已核实的隔离 MySQL 端口>`。夹具通过正式 Tomcat HTTP 入口、MyBatis 与隔离 MySQL。最终 26/26，`$r/evidence/prefs-independent-final/checks.json`、`model-calls.json` 与各用例 JSON 包含完整请求、响应和模型输入输出。首轮 22/26 保存在 `$r/evidence/prefs-independent`。经读原始 HTTP，修正审核探针的三个数据/请求假设：06:07 仍有满足条件的换乘，11-14 仍处在当前库覆盖范围，旧意图调用需要 `context` 对象。候选源码未改。

开发交接自报离线构建 171/171、HTTP 15/15。本报告的构建 171/171、独立时刻夹具 3/3、HTTP 26/26、基线对照 28/28 各有独立实测或已保存的审核侧基线证据。

## 验收边界

- 跨午夜的后端 HTTP 拒绝及现有自然日规则已实测。页面如何针对自然语言补问、三层偏好继承、两趟隔离、撤销、实际改线和迟到回执的 UI 呈现，属于 [railflow-37](ao://sessions/railflow/railflow-37) 的独立页面审查。
- 真实外部模型的语义理解、真实高德、账号偏好与持久化、景点工具、生产与部署、不同 GTFS 版本的全量覆盖和压力测试未覆盖。铁路超时与部分结果由原样自动化测试覆盖，本轮未对隔离 MySQL 人为注入故障。
- 主检出已查状态，保留其既有变更。本文件为本次仓库路径下唯一新增交接。台账与联合结果由协调汇总。