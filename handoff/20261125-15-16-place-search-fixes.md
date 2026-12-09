# 高德地点查询 P2 修复交接

- 日期与角色：2026-11-25 / Asia/Shanghai。开发交独立 review，关联 [15](../tasks/20261125-tasks.md#20261125-15)、[16](../tasks/20261125-tasks.md#20261125-16)。接续[原审核记录](20261125-12-amap-place-review.md)，用户明确授权修复两项 P2。
- 依据：[地点查询需求与接口](../docs/design/design-spec.md#81-本地点位与高德地点查询)。同词失败保留有效记录，空白请求按约定返回 422。
- 工作区：`main / f2928dc`，保留既有改动及暂存区。修复集中于 `src/frontend/app.js` 的结果替换时机、`PlaceSearchController.java` 的入口校验及 `PlaceSearchControllerTest.java` 的回归。
- 证据：同词成功、429、成功替换和成功空结果用浏览器夹具复现，旧响应与本地选站同步回归。79 项 Maven 测试、带真实 Web 服务 Key 的 HTTP 复验及历史回放回归通过。命令和实际结果见关联台账。
- 复验入口：本机 `http://127.0.0.1:8090/` 为修复版，隔离 JAR 在 `output/replay-places-fixes-20261125`。重查失败的浏览器夹具见 `output/replay-places-fixes-browser-20261125/PlaceBrowserFixture.java`。真实额度耗尽由夹具代测。15、16 待独立审核，未提交。
