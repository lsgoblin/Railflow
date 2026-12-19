# 景点与收藏修复交接

- 2026-12-19 Asia/Shanghai，开发 → 决策与联合验收。接续 [04](20261219-04-attractions.md) 和 R1～R4，依据[当日 39](../tasks/20261219-tasks.md#20261219-39)、[推荐契约](../docs/design/attraction-recommendation.md)、[收藏约束](../docs/design/attraction-favorites.md)。
- codex/attraction-optimization 从 640c6f3 接续未提交实现。用户授权修复并确认点名冲突先询问、主动退出清空工作区。cb978ea 推荐后端，cf3c8ab 默认关闭收藏后端，1c5fce4 前端联动。保留其他工作区记录。未合并或推送。
- Maven 全量 267/275 通过，隔离 MySQL 收藏 5 项连续两轮通过，3 项行程库跳过。推荐、收藏、南京停留离线页通过。两位独立 review 复核通过，命令、复现、补测与证据边界见台账 39。
- 待 04/05 继续核对真实模型、高德权限与联调。18-10 数据留存和 V5 迁移阻塞，不启用正式收藏。旧游标在服务重启后失效。
