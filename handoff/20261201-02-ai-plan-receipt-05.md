# 02 与 05 固定 HTTP 契约核对

- 日期与时区：2026-12-01 / Asia/Shanghai。关联 [02](<D:/test/RailFlow/tasks/20261201-tasks.md#20261201-02>)、[05](<D:/test/RailFlow/tasks/20261201-tasks.md#20261201-05>) 和 [11](<D:/test/RailFlow/tasks/20261201-tasks.md#20261201-11>)。开发 → 协调。接续 [独立前端传输增量](20261201-02-ai-plan-receipt-04.md)。
- 以 05 固定树 `54313dc0558dfa06774bd4650f298e9263faabd1` 的控制器、服务、`AiRailTools` 回执和 `ai-rail-result.js` 为依据，核对前端固定树 `40a6b727688704ae0a3b94da3732e98035d0cf3f`。POST 字段、回合 UUID、起始版本、预算和截止、DELETE 路径与两类原因均一致。该前端增量与 05 的前端文案模块没有重叠文件。`git diff --check 3607d02 40a6b72` 通过。
- 10 的 `alternatives` 起点、终点是地点字符串。正式页面在构造 POST 前利用现有地点目录解析为 `{cityId, stopId}`，按方向取起点的出发站或终点的到达站，日期已由意图服务归一。含糊的授权端点走补问。备选仍按用户原顺序交给 05，在首条真实铁路调用为 `NO_MATCH` 时由服务端执行；选中的替代出发日由服务端同步平移参考日。
- `result.request` 是实际派发前授权快照。应用与预览使用该快照及页面留存的 `operation`、`boundary`，再与回执最后一条 `RAIL_PLAN.planRequest`、实际日期、节点和轨迹核对。`PREVIEW` 保留原路线、轨迹和查询草稿。`APPLY` 根据选中请求使用现有目录装配节点和指定站，在同次写入使用完整 `plan` 和 `geometry`，并推进 `routeVersion`。仅完整、有效、授权匹配的结果进入此分支。
- `ASK`、`EXPLAIN`、`END` 使用 05 的 `formatAiRailResult`。预算或取消等终止可只携带 `calls`，因此文案路径允许空 `request`、空 `receipt`。继续查询由服务端完成；客户端一个回合只发一次 POST。服务端确认取消后晚到的结果仍受浏览器回合标识、起始版本与终态门禁约束。
- 这是对固定源码和交接的契约核查。已保留 `40a6b72` 的五项浏览器夹具与 `6c35d20` 本地提交。正式 `app.js` 和前后端端到端验证等待 29 的 11 固定基础树和协调接入。
