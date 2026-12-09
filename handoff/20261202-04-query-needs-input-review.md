# 20261202-04 查询补问状态独立复审

- 日期与时区：2026-12-02 / Asia/Shanghai。
- 角色：独立 review，未参与候选修复。依据 [04 台账及验收](../tasks/20261202-tasks.md#20261202-04)、[04 开发交接](20261202-04-query-needs-input.md)、[02 退回证据](20261202-02-integration-base-review.md)。
- **结论：通过。** 02 的 P2 反例在退回树复现，在 04 候选关闭。原查询草稿、行程、业务调用边界与普通终态符合验收。
- 唯一候选 commit `0faa572dc5a0d7e7a8434ce917d7fa1c69fdfcb8`，tree `069da110708e3ccb7d00ad96f240378679a256cc`。父提交 `1d86daa6b708de30999c3a9531d921fad0e3876e`，父 tree `73d18fa6a75c386af15443a88597078be2db416f`。

## 固定性与范围

- 交接补丁 `query-needs-input.patch` SHA-256 为 `5B2CD3BB61F1D3241087651304D09B0BB04E6B58711741CC2C2C3A95DF0AA3C1`。从父提交用临时索引执行 `git read-tree`、`git apply --cached`、`git write-tree`，重建树与候选一致。两树用 `git archive` 恢复到独立临时目录，各自 23 个前端文件按仓库行尾规则转换后与 Git blob 逐一匹配。`git diff --check 1d86daa 0faa572` 通过。
- 相对父提交仅 `src/frontend/app.js` 有差异（8 行增、1 行删）。`app.js:748–759` 先将查询草稿保留并呈现补问，再向 `runAi` 返回待补标记。`app.js:855–869` 接收该标记，保持原有回合和版本检查，最终调用 `turn.needsInput()`。条件完整仍保留普通完成路径。
- 后端、`api.js`、预算桥、回执模块、候选夹具和契约文件均与父提交相同。候选的正式应用入口、`requestAiDraft` 以及 `/api/ai/rail-turn` 接线均未出现。01 候选 `b40c010` 及后续正式组合另审。

## 独立复验

同一份审核自有探针分别在两个自动分配的回环端口打开原样 `index.html`。页面使用真实 HTTP，意图与铁路资料为固定合成响应。保留上一轮全部 12 条断言，另加一条补答上下文和普通终态检查。第一轮探针新增断言因命令行内插产生语法错误，修正探针后对两树从头执行，重跑结果如下。

| 验收 | 退回树 | 04 候选 |
| --- | --- | --- |
| 完整首查、`QUERY/QUERY_ONLY`、`NO_MATCH`、空备选 | 询问「首查无匹配时，你允许改查哪个日期或车站？」后显示 `completed/goal_reached`，复现原 P2。 | 同一补问后显示「待补充行程条件」，状态与原因为 `needs_input/needs_input`，符合预期。 |
| 缺备选时原行程、查询草稿和业务派发数 | 均保持。 | 原车次及轨迹保留，摘要仍为待查询条件、目的地上海；铁路、目录补载、轨迹和地点调用增量为 0。 |
| 补答继承与终态 | 通过。 | 补答只新增备选条件。实际下一笔意图请求继承 `QUERY/QUERY_ONLY`、北京南、上海、首查出发日 2026-12-02、参考日 2026-11-17、37 分钟、`NO_MATCH` 及原空备选。页面随后确认已记录首查与授权，普通终态为 `completed/goal_reached`，原行程和业务派发计数保持。 |
| 分流、补值、取消、正文超时、多轮回归 | 通过。 | 创建与修改、查询和比较、解释、景点、问候和无关分流通过。37 分钟手动补值保留原授权，隔离旧回执。普通改线保留停留顺序、站码及日期锚点。主动取消保持原方案，HTTP 200 正文超时为 `service_timeout`。 |
| 探针汇总 | 12/13，唯一失败为原 P2。 | **13/13**。 |

- **四个候选夹具全通过。** 在 Browser 面板复跑 `ai-turn-check.html`、`ai-turn-budget-check.html`、`ai-plan-receipt-check.html`、`ai-plan-http-check.html`，覆盖回合状态、取消、六次调用预算、截止时间、重复和迟到保护、固定回执的预览与应用。应用测试从夹具入口运行。
- **JDK 17 离线构建通过。** Maven 3.9.9 执行 `mvn -o -Dmaven.repo.local=D:/test/RailFlow/output/.m2/repository -f <候选隔离目录>/src/backend/pom.xml package`，141 项通过，0 失败、错误或跳过，成功打包。
- 复验材料在系统临时目录 `railflow-37-review-1202-04-069da11`。在 `base` 和 `head` 各用 `python -I server.py` 启动，用各自 `endpoint.txt` 对应的 `/__review__/integration.html` 重跑。浏览器结果见各自 `result.txt`，请求记录见 `http-requests.json`，构建见 `maven-jdk17.log`。
- 未覆盖生产 Java 回合端点联调、真实模型、历史库和地图服务。共享台账和索引由协调回填。
