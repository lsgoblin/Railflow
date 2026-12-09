# 20261201-05 铁路同轮 HTTP 独立审核

- 2026-12-01，Asia/Shanghai。独立审核由 [railflow-31](ao://sessions/railflow/railflow-31) 承担，交 [协调会话](ao://sessions/railflow/railflow-2)。依据 [当日 05、08、11](../tasks/20261201-tasks.md#20261201-05)、[需求 §7.6](../docs/design/design-spec.md#76-业务工具调用与结果决策)、[回合契约](../docs/design/ai-intent.md#规划师回合契约) 和开发 [HTTP 交接](ao://sessions/railflow/railflow-36/artifacts/20261201-05-rail-turn-http-handoff.md)。
- **结论为退回。** 固定树 54313dc0558dfa06774bd4650f298e9263faabd1 的铁路派发、授权、预算、取消和旧意图回归均通过。独立浏览器复现模型故障被告知为铁路故障，该文案属于候选树的验收范围。
- 唯一目标树为 54313dc0558dfa06774bd4650f298e9263faabd1，相对 56e19081afb71dc3dc24f65ca333e84239e37c9e。另核对 08 获审提交 639e2ae41c760a531b7a81f38460b20e4696c32c 至 56e1908 的铁路请求预读增量。

## P2　模型异常覆盖已核验的铁路结果，文案误报为铁路服务故障

- 位置为固定树 src/backend/src/main/java/com/railflow/ai/AiRailTurnService.java 第 63–76 行，及 src/frontend/ai-rail-result.js 第 8、9、16–19 行。模型 504 和 500 分别归为 END/service_timeout 和 END/service_error，与铁路超时和故障共用原因。文案据此指向铁路服务，已核验的铁路业务类别只留在内部回执。
- 独立复现使用真实回环 POST /api/ai/rail-turn，QUERY/QUERY_ONLY、itineraryVersion=7、remainingCalls=5，首查 gtfs-20261116-085531、VNP→NKH、出发日 2026-12-01、参考日 2026-11-14，夹具覆盖从 11-15 开始。铁路唯一调用为 RAIL_PLAN/DATE_OUTSIDE_COVERAGE。回环模型桩只在收到该核验结果后返回 HTTP 504。外层响应为 200，dispatchedCalls=2，reason=service_timeout，receipt.outcome=DATE_OUTSIDE_COVERAGE。模型 500 也实测得 service_error，铁路回执一致。
- 将捕获的 504 HTTP 响应原样交给同一固定树的 formatAiRailResult。Orchestrator Browser 实际显示“铁路服务查询超时，可重试。”，下方有查询日期和北京→南京区间，缺少历史参考日超出覆盖范围的结论。用户得到的是重试铁路的指引，重试本身无法改变已确认的日期越界。
- 期望明确显示已核验的铁路日期越界，模型建议失败另行表达或回退到确定性解释。真正的铁路查询超时仍指向铁路服务。现有 7 项文案夹具通过，其超时样例只使用 RAIL_PLAN/TIMEOUT，未覆盖模型在铁路业务结果之后失败。

## 已通过的实测

- git cat-file -t、git diff --name-status、git diff --check 及逐文件差异通过。Get-FileHash 校验补丁 SHA-256 为 4E4962BAAB9CD1CFA6E73B33754EDFF5A368F45C64AD960C7329CA127B004289。以临时 GIT_INDEX_FILE 和临时 GIT_OBJECT_DIRECTORY，原仓库对象只作 alternates，执行 git read-tree 56e19081afb71dc3dc24f65ca333e84239e37c9e、git apply --cached <补丁>、git write-tree，精确重建目标树。相对基线 12 个文件，app.js 和 api.js 均无差异。
- 预读增量沿用同一个 Turn。railRequestForDispatch 与 plan 共用操作、版本、授权索引顺序及此前真实 NO_MATCH 检查。预读节点不可变，未消耗预算或推进索引；实际派发仍检查预算及回合状态。基线测试复核未绑定、去重、越序、成功或超时后阻断、真实 NO_MATCH 后预读与实际请求一致。
- git archive 与 tar 解包至系统临时目录 railflow-31-http05-54313dc 的 old/new，复制 Maven 缓存。JDK 17.0.10 和 Maven 3.9.9 运行 mvn.cmd -o -Dmaven.repo.local=<临时目录>/m2 -f <old 或 new>/src/backend/pom.xml package。基线 121/121，候选 148/148，均为零失败、错误、跳过。候选内含实际回环 Tomcat 和受控模型。
- G531 回环 POST 三条分支均通过。出发 12-01／参考 11-16 首查得解，返回 PREVIEW，两次实际工具为 RAIL_PLAN/COMPLETE、RAIL_GEOMETRY/COMPLETE。12-01／11-15 受控夹具首查无匹配，只有实际 NO_MATCH 后使用授权 12-02／11-16，三次实际结果为 NO_MATCH→COMPLETE→COMPLETE。返回的 request 与最后一条 RAIL_PLAN.planRequest 相同。G531 为 VNP/1 06:08 至 NKH/10 10:42，轨迹为固定夹具。首查服务超时返回 END/service_timeout，只记 RAIL_PLAN/TIMEOUT 一次，未执行备选、轨迹或模型。夹具限定开行日，结论不推广到整库。
- 独立 Tomcat 补测用相同固定树代码，在临时测试目录添加 IndependentAiRailHttpReviewTest.java，受控 Mapper 和本机 HttpServer 模型桩，运行相同离线命令并加 -Dtest=IndependentAiRailHttpReviewTest。初轮 7/7。QUERY 申请写入边界返回 403 AI_TOOL_NOT_ALLOWED，未访问 Mapper。缺 continueWhen 时拒绝续查。剩余 0、1、2 次分别只记录实际 0、1、2 次，停止响应无可应用候选。没有模型 Key 时保留 EXPLAIN/date_outside_coverage，只计一次铁路，无模型发送。超权模型动作不能选择 APPLY 或更改请求。
- 真实 DELETE 分别验证先取消、先改线和两种在途状态。模型等待期间取消返回 user_cancelled，保留铁路与模型共 2 次实发，回执为空。几何在途改版，已派发的同步调用返回后得到 route_changed，保留实际铁路与几何两次调用，request 和 receipt 为空。先取消或改线后再 POST 均为零派发。已完成 UUID 重复返回 429 AI_BUSY。
- 第二轮独立运行加 -Dtest=IndependentAiRailHttpReviewTest#independentHttpCapsAndInFlightDuplicate，1/1。声明剩余 99 次、授权多项时只派发六个真实 NO_MATCH，按 1–6 顺序记录日期，第七次被 call_budget 阻断。几何在途时同 UUID POST 返回 429。用可控时钟将声明 300 秒的回合推进到第 76 秒，迟到几何回 time_budget，保留两次已实发记录，request 与 receipt 为空。
- 打包 JAR 以 web profile 绑定 127.0.0.1:49708，并核验监听 PID 70088。环境明确关闭真实模型和高德，数据源为不可达回环。POST 过期请求回 time_budget、零实发，重发同 UUID 返回 429 AI_BUSY。DELETE route_changed 回 204，随后 POST 回相同取消原因和零实发。旧 POST /api/ai/intent 缺配置回 503 AI_NOT_CONFIGURED，空白输入回 422 VALIDATION_FAILED。受控模型的旧意图回环成功回 200、Cache-Control: no-store，返回北京南、南京南；模型 504 回旧统一错误体 AI_TIMEOUT。
- Orchestrator Browser 从该 JAR 打开 /tests/ai-rail-result-check.html，显示 PASS 7 checks，未捕获页面错误。独立模型 504 文案复现页面也无运行错误。首次 JAR 探针的监听识别未过，改用预选回环端口并按 PID 校验后完成。JAR 和各 HTTP 夹具均已停止。

## 迭代边界

- 候选仅审核 05 的 Java HTTP 和回执文案，以及已审 08 到 HTTP 基线的预读接口。01/10 与 05 共用 AiIntentService 的合成、正式 app.js、02 写入与浏览器取消传播的联合验收留待对应联调。真实 LLM、高德和全量数据库未接触。未测试生产部署的反向代理或非回环访问，代码确认三个接口共用同一回环检查。
- 审核仅新增本机交接和专用临时目录的取证材料，协调统一回填共享台账。

