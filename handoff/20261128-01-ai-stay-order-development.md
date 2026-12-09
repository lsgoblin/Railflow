# AI 多轮澄清保留停留顺序开发交接

- 日期与时区为 2026-11-28 / Asia/Shanghai。开发角色交 [20261128-02 独立复审](../tasks/20261128-tasks.md#20261128-02)。关联 [20261128-01](../tasks/20261128-tasks.md#20261128-01)，承接 [20261127-07](../tasks/20261127-tasks.md#20261127-07) 与 [11 月 27 日反例](../tasks/20261127-tasks.md#20261127-05)。
- 开发时共享主区为 main / 3ac123d。唯一生产改动是 [ai-itinerary.js](../src/frontend/ai-itinerary.js) 中 `mergeIntent`，Git blob `b6d68da668907fc4a77dc5662830fc02bc4863d4`。按 [AI 模块清单](../docs/step/ai-conversation.md) 和 [意图契约](../docs/design/ai-intent.md)，续答同一待补地点时带上原位置，明确新方向与参照成对覆盖，缺参照时继续补问。停留天数沿用原 STOP 语义。CLEAR 撤销待补，REMOVE 移除节点。全库生产调用只有 [app.js](../src/frontend/app.js) 的 runAi，它把位置写入下一轮上下文并按草稿顺序发送规划。服务端响应契约允许 STOP/UNCLEAR 提供位置，PASS/TRANSFER 继承的位置仅存于客户端草稿和请求上下文。

## 自测证据

- 修复前，用旧草稿 `output/verify-ai-stay-order.js` 在 Orchestrator 浏览器运行，8 项中 6 项通过。三轮回放和重复 UNCLEAR 都在位置继承断言处失败。聊天表单固定意图依次为 `UNCLEAR / BEFORE / 济南 → PASS → STOP`，实际历史规划返回 HTTP 200，节点为 `110000,370100,120000,320100`，浏览器回放至 G3562。
- 修复后，在同一入口运行 12 项断言，全部通过。覆盖单轮前插、后插、普通追加、缺失或无效参照、明确改到之后、无关待补城市和既有济南天数、CLEAR 及清除后重新添加、独立 PASS、重复 UNCLEAR、TRANSFER 与站码及城市别名、明确新方向但缺参照、REMOVE。浏览器未捕获页面错误。
- 同一聊天表单重跑。「夹具济南」先规划 VNP→济南→NKH。「在济南前途经天津」补问动作，「只是经过」提示当前规划能力并保留位置。下一轮「那就下车停一天」的请求上下文带有 `PASS / BEFORE / 济南`。两轮澄清期间无规划请求。最后一轮转发至 8099 的 `POST /api/replay/plans` 返回 HTTP 200，节点为 `110000,120000,370100,320100`。保留 VNP、NKH、济南 1 天、天津 1 天、出发日和参考日 2026-11-16、最短换乘 30 分钟及会话偏好。浏览器按同一顺序应用路线，聊天回显 C2563、G1337、G2660，固定数据版为 `gtfs-20261116-085531`。偏好保留在会话上下文。
- 实测入口为 `http://127.0.0.1:18128/stay-order-checks` 和 `http://127.0.0.1:18128/?map=offline`。在 Orchestrator 浏览器打开，前者等待文本 `Complete 12/12`，后者用 AI 表单按上述四条消息提交。临时夹具从主区读取模块，只有 AI 意图固定，其余请求通往原有 8099。日志在 `%TEMP%/railflow-28-stay-order-26/fixture.out`，用 PowerShell 的 `Get-Content -Encoding Default` 读取中文。临时目录还保留夹具源码 `StayOrderFixture.java`、`checks.html` 和扩充的断言脚本。若接续时夹具已停止，可在 PowerShell 用既有 Java 执行 `java -Dfile.encoding=UTF-8 <StayOrderFixture.java> <夹具目录> D:/test/RailFlow/src/frontend/ai-itinerary.js`。使用浏览器的页面打开、等待、快照、填表、点击及文本读取命令完成检查。旧 `.ps1` 只作参考，因 27 日记录的执行策略限制改用上述入口。
- `git diff --check -- src/frontend/ai-itinerary.js` 通过。Git 提示该源码的 LF 将来可能转为 CRLF。最后核对时原有 docs/step/README.md 暂存删除仍在，既有规则文档、后端及 Word 未由本任务修改。

## 未覆盖及接续

- 本次使用可重复的结构化意图，未调用真实上游模型，地图使用离线模式。未重跑后端全套测试，也未测试部署、移动设备或真实外部底图。
- 独立复审前保持本地未提交。共享台账及交接索引由协调会话同步。通过后仅本地提交本任务生产路径。工作区交接文件按规则保留在忽略目录。
