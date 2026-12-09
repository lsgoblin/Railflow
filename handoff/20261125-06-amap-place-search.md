# 高德普通地点查询开发交接

- 日期与角色：2026-11-25 / Asia/Shanghai。开发交独立 review，关联 [06](../tasks/20261125-tasks.md#20261125-06)，向 [05](../tasks/20261125-tasks.md#20261125-05) 与 [07](../tasks/20261125-tasks.md#20261125-07) 提供地点查询结果。
- 来源：用户授权开发 06。已确认范围见 [FR-LOC-06 与 OPEN-15](../docs/design/feature-list.md)，字段及错误响应见[普通地点查询接口](../docs/design/design-spec.md#普通地点查询接口)。高德 v3 关键字搜索需部署账号的 Web 服务 Key。 [高德关键字搜索](https://lbs.amap.com/api/webservice/guide/api/search/) · [高德错误码](https://lbs.amap.com/api/webservice/guide/tools/info)
- 工作区：`main / f2928dc`。复用当前统一行程主页，保留原暂存的阶段索引删除及其他工作区修改。主要新文件为 `AmapPlaceSearch.java`、`PlaceSearchController.java`、`AmapPlaceSearchTest.java`，前端在当前搜索栏新增明确查询动作和独立结果区。
- 复验：8088 的隔离 JAR 使用现有 dev 库，直接调用 `/api/places?q=故宫` 可验证未配置响应。在页面搜索上海并点击「搜索高德地点」，错误内联展示且本地上海虹桥 `AOH` 仍可加入行程。浏览器成功、空结果、超时、权限、配额和旧响应隔离通过本机 `output/replay-places-20261125/PlaceBrowserFixture.java` 复验。它仅为测试夹具，运行时将普通地点以外的页面和 GET 请求转发至 8088。
- 真实服务边界：本机未发现 `AMAP_WEB_SERVICE_KEY`。账号访问权限、出口 IP 与可用配额尚未实测。地点 ID 保留在当前查询结果，关联与长期引用保存沿用后续功能的设计边界。命令及验证记录见台账。
