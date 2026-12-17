# 地点查询交接

- 2026-12-16 / Asia/Shanghai，开发 → 21、22、23 及独立审核。依据[任务 20](../tasks/20261216-tasks.md#20261216-20)及[景点设计](../docs/design/stay-attractions.md)，仅 FR-POI-01、07、10 查询部分。
- main / ee3d419，共享工作区已有多项未提交变更。交付 places 的 AmapPlaceSearch、PlaceSearchController 及同名测试。保留普通地点接口，新增 /api/places/attractions，参数、错误、来源和命令见任务 20。
- 原始高德响应与 Java 17 实测通过，26 项自测通过。未验证部署账号、白名单、配额和全量地区。站点由调用方提供 GCJ-02，中心归属、实际到达站、停留版本及过期响应交调用方和 23 联调核对。仅查询，不保存结果。
- 本次为开发自检，独立审核通过后按仓库约定提交。共享台账和索引仅选取本项。
