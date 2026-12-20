# 全国地形接入交接

2026-12-20（Asia/Shanghai），开发 → 独立 review，关联[任务 13](../tasks/20261220-tasks.md#20261220-35)。用户已要求接入全国地形，接续[样区交接](20261220-10-terrain.md)，取代其中仅覆盖官厅的范围说明。依据[前端规范](../docs/design/frontend-spec.md#terrain)和 FR-TERR-03～07。

- 工作树 codex/immersive-terrain，基线 3db6a2f。保留 03～10 及之前未提交的索引、交接和任务。新增脚本、模块及测试需结合未跟踪文件审核。
- scripts/terrain-download.ps1、scripts/TerrainAtlas.java 生成同源分区。terrain-data.js 负责视野采样与缓存，terrain-surface.js、terrain.js 共享展示坐标与贴地几何。数据文件、预览辅助工具及本机配置不进入 Git。[运行说明](../src/frontend/README.md#3d-地形)和[实测证据](../tasks/20261220-tasks.md#20261220-35)可复核。
- 本机预览 18736 通过 output/terrain/national 目录联接读取 src/frontend/terrain-data/national。常规同源 Web 静态目录直接读取后者。8080 仍为原工作区服务，未切换分支。
- 请独立复核目录比对、分块解码和海区处理、分级切换及跨块边界、异常退出、地形与实际线路对齐、数据署名和分发范围。未承诺全国道路、原始 30 m 精度或线上分发。
- 当前为开发自检，未独立审核、未提交、未推送。按任务 11 与 13 记录后续结论。
