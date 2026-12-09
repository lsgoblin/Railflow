# AI 回合正文超时与实际派发计数修复

- 日期与时区：2026-12-01 / Asia/Shanghai。
- 关联任务：[20261201-09](<D:/test/RailFlow/tasks/20261201-tasks.md#20261201-09>)，接续 [03 独立审核](<D:/test/RailFlow/handoff/20261201-03-ai-turn-review.md>)。
- 交出与接收：开发 → 独立 review railflow-37、协调。工作树分支 `ao/20261201-03-02/ai-turn-lifecycle`，Git 基线 `1de386adc2e505434dd3c437c3a78bde2f8bdca9`，修复起点 `1905af9759acd289f086c9d7885113af7cba285b`。从原审核树提取前端到系统临时目录，在独立索引固定候选。02 和预算桥的原固定树、差异及未提交工作保全。
- 新固定树：`3fe9294c428101710088e380dba3c5d03a49e80a`。基线补丁 `C:/Users/李/AppData/Local/Temp/railflow-34-dev-09-5a8d3140-bd79-4d03-9aa8-5d51168bf5f5/09-from-base.patch`，SHA-256 `932D2CCFDF6E99E46F9E405E2C67C7B8C39247FA87D49360A0A344ED7996BDA3`。同目录 `09-only.patch` 为相对原审核树的差异，SHA-256 `B9A9C4A713CD94C2D70F2741DC6D8BCFB0A53607A4513DCA8E39FDD08D04AA67`。
- P2：`api.js` 仅将 JSON 语法异常转换为空正文，读取中止继续交给原有超时分类。读取完成后再次检查信号。主动取消和整轮超时继续由回合生命周期决定页面终止原因。
- P3：`ai-turn.js` 先更新阶段，再在实际工作函数调用前确认回合时限、活跃状态和剩余次数。调用后的计数通知允许同步订阅者取消已经派发的工作。派发前取消或过期时，工作函数和计数均为 0。
- 验证：`git diff --check 1de386a 3fe9294` 通过。浏览器 `/tests/ai-turn-check.html` 通过。复制原审核的回环夹具，以 `python -I <09 临时目录>/server.py` 在独立端口启动并打开 `/__review__/module.html`，5 项全过。包括第六次实发、第七次拦截、同步取消或跨截止、三个迟到响应和新回合。
- 实际 HTTP：`/__review__/run.html` 14 项全过。生产页面正常入口和浏览器 `fetch` 访问回环 HTTP。发送响应头前和发送 HTTP 200 响应头后分别延迟 11 秒，两者均显示 `service_timeout`。另以测试定时器缩短整轮时限，打开真实正文读取时页面显示 `time_budget`。复跑真正 HTTP 502、保留原车次/轨迹/输入、手编与重试、两个主动取消与一次手动改线、三个迟到结果逆序释放及多轮停留、指定站、日期锚点和换乘约束。
- 未覆盖：正式 05/08 端点、真实 LLM/GTFS、独立复审。仅工作区候选与本机验证，交付提交等待复审。
