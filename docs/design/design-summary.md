# 设计摘要

RailFlow 在 Part I 完成了需求规格（[基本功能需求](requirements.md)）与可运行的前端原型（原生 ES Modules + localStorage 模拟服务），验证了「查询 — 下单锁座 — 模拟支付 — 订单管理」的购票闭环。Part II 的设计目标是把原型升级为真实的三层系统，并在原有核心功能上引入 AI 能力。

## 自 Part I 以来的主要变化

1. **后端语言改为 Java。** Part I 仅约定「后端方案留待迭代」，环境检查时曾倾向 Python；本轮确定采用 Java 17 + Spring Boot 3，原因是团队技术栈调整、Spring 生态对事务与定时任务的支持成熟（决策记录见 [architecture.md](architecture.md) ADR-001）。
2. **数据与状态从前端模拟迁移到服务端。** localStorage 让位于 MySQL + 数据库事务，使「十分钟锁座、并发争抢最后一张票、超时自动失效」等业务规则由服务端原子操作真正保证，而不是前端脚本模拟（ADR-002/003/004）。
3. **新增 AI 功能层。** 已确认落地「一句话查票」：输入「明天下午去杭州」，出发站、到达站、日期三个框自动填好；解析失败退回表单。其余候选 AI 功能（无票邻车推荐、管理端销售摘要等）已完成价值/风险评估，待团队评审取舍（见 [ai-features.md](ai-features.md)）。
4. **为 AI 划定边界。** AI 只做查询预填，不接触下单、支付、退票等交易接口；解析结果须通过站名白名单与结构校验，失败一律回退人工表单（护栏设计见 architecture.md §7）。

## 当前状态

设计文档已完成：逻辑/部署/技术三视图与关键决策（[architecture.md](architecture.md)）、领域模型与核心时序（[design-models.md](design-models.md)）、需求变更日志（[requirements-update.md](requirements-update.md)）、UI/UX 设计（[ui-ux.md](ui-ux.md)）、未决问题与风险（[open-issues-risks.md](open-issues-risks.md)）。参考文献与成员贡献为草稿待团队补齐。实现将在 Part III 以智能体化开发方式构建原型与 PoC，重点验证并发扣减与 AI 降级两条设计决策。
