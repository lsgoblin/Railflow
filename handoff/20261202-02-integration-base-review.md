# 20261202-02 隔离联调基础树独立审核

- 日期与时区：2026-12-02 / Asia/Shanghai。
- 角色：独立 review，未参与候选组装。关联 [02 审核任务](../tasks/20261202-tasks.md#20261202-02)、[11 基础树交接](20261201-11-integration.md)、[规划师阶段清单](../docs/step/ai-conversation.md)。
- **结论：退回固定基础树。** 重叠接线使已发出补问的查询回合被标为完成。该缺陷可用当前页面与固定意图响应复现，符合 FR-AI-07 的状态验收范围。
- 固定 commit `1d86daa6b708de30999c3a9531d921fad0e3876e`，tree `73d18fa6a75c386af15443a88597078be2db416f`，基线 `1de386adc2e505434dd3c437c3a78bde2f8bdca9`。

## P2 · 查询已提出补问，回合却显示已完成

- 位置：候选 `src/frontend/app.js:746–758`、`854–862`，相应状态显示见 `app.js:548–562`。
- 复现：用原样 `index.html` 打开 AI 助手，先生成一条有效行程。有完整首查条件时发送新查询，固定 `POST /api/ai/intent` 响应返回 `{"operation":"QUERY","boundary":"QUERY_ONLY","destination":"上海","continueWhen":"NO_MATCH","alternatives":[],"stops":[]}`。该响应要求补问可授权的备选日期或车站。
- 实际：对话显示「首查无匹配时，你允许改查哪个日期或车站？」，状态为 `completed/goal_reached`（「本轮已完成。」）。原行程保留，业务工具无新派发。
- 期望：此回合以 `needs_input/needs_input` 结束并提示待补，保留原行程、当前查询草稿和零业务派发。依据 [FR-AI-07](../docs/step/ai-conversation.md) 与候选 `docs/design/ai-intent.md:12,50`。
- 原因：`routeAiIntent` 写入待查询草稿，生成补问后隐式返回 `undefined`，`runAi` 因而无法走 `turn.needsInput()`。普通 `MODIFY` 途经补问仍能正确显示待补。条件式改线复用补问代码这一点来自代码核对，独立失败断言使用的是查询。

## 固定性、输入和服务契约

- 交接补丁的 SHA-256 为 `BD36BBA37968553D2555EA836B5B9E60E377480B44CDD20FFE676B4CE2124061`。独立索引以 `git read-tree 1de386a`、`git apply --cached <交接补丁>`、`git write-tree` 重建得到 `73d18fa6a75c386af15443a88597078be2db416f`，与提交 tree 一致。`git diff --check 1de386a 1d86daa` 通过。通过 `git archive` 恢复到审核会话的系统临时目录。
- 08 与授权预读：`AiRailTools.java`、`CityPlanner.java`、`ErrorCode.java`、`AiRailToolsTest.java` 与固定预读输入 `56e1908` 逐文件相同。预读绑定当回合下一索引，重复预读不扣预算、不记 `calls`、不推进索引。备选只在前一笔铁路结果为 `NO_MATCH` 后可预读，旧版本和越序请求被拒绝。独立离线测试通过相关授权、真实回执结构及铁路正常规划断言。原 `CityPlanner.plan` 的工具诊断开关为 false，探查仅在工具路径启用。
- 10：后端意图服务及测试与 `235331a` 相同。旧调用可用旧模型响应，`intentRouting: true` 的新调用需要有效 `operation`。意图服务测试覆盖八种操作、授权组合、服务错误、原字段与旧调用兼容。页面八类分流由下述独立回环夹具验证。
- 09 与 02：`api.js`、`index.html` 与 `3fe9294` 相同，原状态夹具仅增加 `operation: CREATE`、`boundary: ITINERARY_CHANGE`。回执模块、预算桥及其原夹具与 `62539ef` 相同，回环 HTTP 回执夹具与 `3607d02` 相同。组合契约保留工具预读、实际派发计数、日期与轨迹校验及显式应用条件。

## 独立验证

| 路径 | 结果 |
| --- | --- |
| 离线后端 | 在隔离源码上执行 `mvn -o -Dmaven.repo.local=D:/test/RailFlow/output/.m2/repository -f <隔离目录>/src/backend/pom.xml package`。JDK 17.0.10 在全新隔离副本上打包成功，141 项通过、0 失败/错误/跳过。先前 JDK 21 的 release 17 构建也同样成功。离线缓存缺少 clean 插件，最终在新目录直接 package。含意图服务 39、AI 铁路工具 22、城市规划 15 项。 |
| 四个候选浏览器夹具 | `ai-turn-check.html`、`ai-turn-budget-check.html`、`ai-plan-receipt-check.html`、`ai-plan-http-check.html` 均通过。覆盖六次额度、第七次阻断、派发前取消/截止、汇总截止与实际计数归并、重复/迟到回执、预览和版本保护，以及回环读取固定回执后单次应用。 |
| 独立正常入口 | 系统自动分配回环端口，原样页面的 `fetch` 发真实 HTTP；独立夹具 11 项通过、1 项失败。八类操作各有页面断言。问候、无关、解释和景点仅发意图解析，铁路、目录补载、轨迹和地点查询均无新增；解释引用当前车次 G301 和历史数据版本。查询和比较保留原路线。 |
| 手动补值与迟到隔离 | 查询保留目的地上海，首查出发日 2026-12-02、参考日 2026-11-17 及 `NO_MATCH`、次日上海虹桥站备选。在意图响应挂起时手动把换乘改为 37 分钟，旧轮显示 `cancelled/route_changed`。下一次 `/api/ai/intent` 的实际上下文仍为 `QUERY/QUERY_ONLY`，首查和授权不变，换乘为 37；放行先前响应后，摘要、对话、路线和派发数保持。 |
| 主动取消、超时及原多轮 | 挂起铁路请求后主动取消显示 `user_cancelled`，放行旧结果后保留输入、原车次和轨迹。立即返回 HTTP 200 响应头与首字节、延迟 11 秒发送正文，页面在请求时限后显示 `service_timeout`。回合预算独立分类由候选夹具覆盖。普通改线先补问再应用，实际规划请求为北京南 `VNP` → 天津停 1 天 → 济南停 1 天 → 南京南 `NHH`，换乘 30 分钟。出发日 12-02 → 12-05，历史参考日 11-17 → 11-20，节点和日期偏移保留。 |

证据目录为系统临时目录 `railflow-37-review-1202-73d18fa`。运行 `python -I <目录>/server.py`，按 `endpoint.txt` 打开 `/tests/` 下四个候选夹具和 `/__review__/integration.html`。页面结果见 `*-result.txt`，固定回环请求见 `http-requests.json`，JDK 17 离线构建见 `maven-jdk17-final.log`。历史 10 开发自测的临时目录已不存在，本轮另写独立回环夹具覆盖指定分流与补值。

## 边界

候选树无生产 `AiRailTurn*` 类或 `/api/ai/rail-turn` 路由，生产 `app.js` 尚无 `createAiPlanApplication` 和 `runBatch` 接线。正式 05/12 端点、02 显式应用、真实模型、真实历史库和真实地图留待后续联合候选。此次审核依据当前基础树已接入的分流与回合状态。共享台账、主检出及远端交给协调原流程处理。
