# 补充铁路轨迹接入与地图展示

- 2026-12-16 / Asia/Shanghai，开发 → 独立 review。用户授权及自测命令见 [08](../tasks/20261216-tasks.md#20261216-08)，接续 [01 数据工程](20261216-01-rail-data.md)。
- main / 34a209c。V4、导入工具、数据说明与其他台账已有未提交改动，保留原工作区。当前实现尚未提交。
- [裁剪契约](../docs/design/mvp-contract.md#L152) 增加补充来源、站位和里程校验。核对 TripMapper、GeometryService、SegmentGeometryCalculator、MvpDtos 与 app.js 的来源传递、版本隔离、站序、异常留空及地图展示。日期与规划逻辑不变。
- Maven 208 通过、2 跳过。首末站实测补充 2611 趟全部 READY，原始 977 趟边界不确定。重点复核 G3131 第 7 至 21 站、多解与无效里程测试。未穷举所有区间，未核实推算线路真实经由。待独立审核。
