# 09 获审树本地提交

- 日期与时区：2026-12-01 / Asia/Shanghai。关联 [09 台账](<D:/test/RailFlow/tasks/20261201-tasks.md#20261201-09>)、[独立复审](<D:/test/RailFlow/handoff/20261201-09-ai-turn-timeout-dispatch-review.md>)。
- 功能分支 `ao/20261201-03-02/ai-turn-timeout-dispatch`，提交 `6c35d200f9242cbc8b8605d738d99ff83569f711`，树 `3fe9294c428101710088e380dba3c5d03a49e80a`，单一父提交 `1de386adc2e505434dd3c437c3a78bde2f8bdca9`。提交说明 `fix: 修复 AI 回合正文超时与派发计数`。
- 在独立索引中核对获审树与空白差异，创建精确提交对象。以目标引用必须不存在为条件创建同一命名空间的兄弟分支。原工作树继续使用 `ao/20261201-03-02/ai-turn-lifecycle` 和原 HEAD。
- 保全检查：原索引 SHA-256、现有变更与未跟踪文件 SHA-256、旧组合树的 24 个源码与夹具 blob 均匹配；02、预算桥、HTTP 夹具的固定树及 09 后接续树均可读取。主检出 `main` 为原父提交，远端跟踪引用一致。本地提交供协调接入联合候选。
