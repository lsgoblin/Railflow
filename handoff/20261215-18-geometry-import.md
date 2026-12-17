# 主库轨迹导入交接

- 2026-12-15 / Asia/Shanghai，开发 → 独立 review。用户授权与验证见 [20261215-18](../tasks/20261215-tasks.md#20261215-18)，依据 [同版轨迹契约](../docs/design/mvp-contract.md#L152)。
- 工作区 main / 34a209c。保留原有台账改动，无源码提交。主库新增 rail_geometry_supplement，以 dataset_id 和 trip_id 联合主键关联。未改原始数据及线上读取逻辑。
- 在本机 output/rail-import-20261215 以 ./run.ps1 verify 可只读核对四层与数据库几何摘要。不要重跑 publish。核验来源三类及缺口、重叠数，实测详见台账。备份与本地工具仅在忽略目录。
- 未作应用端或真实经由验收。后续部署到其他实例需另行安排迁移，未获远端操作授权。
