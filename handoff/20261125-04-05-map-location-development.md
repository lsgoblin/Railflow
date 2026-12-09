# 地图铁路站点选与本地搜索分组开发交接

- 日期与角色：2026-11-25 / Asia/Shanghai。开发交独立 review，关联 [04](../tasks/20261125-tasks.md#20261125-04) 与 [05](../tasks/20261125-tasks.md#20261125-05)，接续[统一城市行程交付](20261124-18-20-unified-replay.md)。
- 范围依据：用户确认实施 04、05。功能见 [FR-LOC-04、05](../docs/design/feature-list.md#21-地图工作区与地点输入)，接口与站码口径见[历史回放契约](../docs/design/city-replay.md#城市目录与历史规划接口)。普通地点接口和接入条件由 [06](../tasks/20261125-tasks.md#20261125-06) 接续。
- 工作区：`main / f2928dc`，沿用 24 日待审源码及 25 日已有规范改动。此交付涉及后端 `ReplayController.java`，前端 `api.js`、`app.js`、`map.js`、`app.css`、`index.html`，以及对应契约、规范和运行说明。原暂存区已有 `docs/step/README.md` 索引删除，本次未提交。
- 04 交付：`GET /api/replay/stations` 复用固定目录。高德缩放级别 8 及以上、等距投影视野达到每经度 160 像素时显示目录站点。重叠命中可按站码选择。已选或已匹配站点仍通过原行程或车次标记打开详情。
- 05 局部交付：已有城市与铁路站分组，行政归属和站码便于选择。保留已取分页结果，失败可重试原页。旧查询在输入变化时失效。普通地点分组及异常联调依赖 06 的后端结果。
- 复验：关联台账记录隔离构建和 HTTP 命令、固定 GTFS 实际样例及浏览器矩阵。隔离 JAR 位于 `output/replay-locations-20261125/target/railflow-backend.jar`，8086 使用已有 dev 库。同源默认使用高德，`?map=offline` 可复跑等距投影，`?mapfail=1` 可复跑底图失败恢复。`output/replay-locations-20261125/ReplayDelayProbe.java` 为本机延迟及失败验证工具，代理仅监听 8087，转发至 8086。
- 核验边界：59 项后端单测、真实固定包 HTTP 回归和桌面浏览器自测通过。未覆盖独立的旧几何响应延迟注入与移动设备矩阵。04 待独立审核，05 整项仍有外部依赖。
