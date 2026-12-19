# 景点折叠、推荐与个人收藏联合交接

- 2026-12-19 13:34 Asia/Shanghai，开发 47–50 → 联测与文档 51 → 协调方及后续独立审核。任务见 [18-07～11](../tasks/20261218-tasks.md#20261218-07)、[19-01～04](../tasks/20261219-tasks.md#20261219-04) 和 [缺陷及复测](../tasks/20261219-tasks.md#20261219-06)。
- 用户于 12 月 18 日确认三方向与四项口径，次日确认继续。范围依据为[折叠](../docs/design/frontend-spec.md#83-停留景点)、[推荐](../docs/design/attraction-recommendation.md)与[收藏](../docs/design/attraction-favorites.md)。仅本地，不提交或推送。主区 codex/attraction-optimization / 640c6f3 含多方尚未提交的修改与新增文件，不能按 HEAD 单独重建本次结果。
- 47 提供推荐回合、地点核验和南京双 HTTP 替身，50 负责折叠及推荐前端，48 提供默认关闭的收藏接口和隔离测试表，49 接入卡片、个人中心与指定停留。51 汇总契约、台账和联合回归，未改生产源码。
- 13:31 主区副本，JDK 17.0.10、Maven 3.9.9，执行 mvn -o -Dmaven.repo.local=D:/test/RailFlow/output/.m2/repository -f output/railflow51-1219-133143/pom.xml test。25 份报告，264 通过、8 数据库跳过，无失败或错误，含 AI/地点 143 项。48 的隔离库证据单列，不重复计入。git diff --check 通过，仅换行提示。
- 主区静态页经本机 18250 验证，attractions-check、stay-integration-check?offline=nanjing19final51、favorites-check、frontend-compat-check、ai-turn-budget-check、ai-turn-check、map-sync-check 全部通过。南京多轮约束、旧结果隔离、收藏跨趟复用与模拟删除均为替身测试。各点对照及失败历史见 [19-04](../tasks/20261219-tasks.md#20261219-04)。
- 后续核对 [19-09](../tasks/20261219-tasks.md#20261219-09) 的预览和迟到详情直接断言及行程库剩余结果，以台账增量为准。未验证真实模型或高德权限、生产迁移升级、移动端和真实收藏成功链。缺少留存与详情展示许可、配额及适用条件，合法收藏请求默认 503。未执行独立审核，用户保留最终验收。
