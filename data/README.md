# RailFlow 铁路数据 · data-v1.0.0

[清单](manifest.json)固定两个文件的大小和 SHA-256。将整个 `output/data-v1.0.0/` 复制到独立备份介质即可保存恢复输入。此目录被 Git 忽略，清理 output 前先在其他位置验证备份。源码、迁移、脚本和清单随仓库保存。

| 文件 | 作用 |
| --- | --- |
| gtfs-20261116-085531.zip | 上游固定版九文件整包，含 11,806 趟时刻和 9,195 趟原始轨迹 |
| rail-geometry.ndjson.gz | 2,611 趟全程候选，含 609 趟历史匹配、22 趟历史折线配推算站位、1,980 趟推算 |

## 新机器恢复

使用 Java 17、Maven 3.9、MySQL 8、PowerShell 7。在仓库根目录运行。先创建专用空库，按[后端说明](../src/backend/README.md)在当前进程注入 DB_URL、DB_USERNAME、DB_PASSWORD。连接指向恢复目标，建议 JDBC 参数包含 rewriteBatchedStatements=true。当前脚本只使用上述环境变量，不自行选库。不要将连接配置写入仓库。

1. 把补充包放到 `output/data-v1.0.0/`。固定 GTFS 可从本机 output 根目录复用或从上游下载。补充包没有公开下载地址，已有可信 HTTPS 镜像时可给下载命令传入 `-SupplementUrl`。仅克隆仓库无法取得补充包。
2. 构建并依次运行以下命令。脚本接受 `-Directory` 指定其他输入目录。导入和验证也接受 `-Jar` 指定已构建的可执行 JAR。

~~~powershell
mvn -f src/backend/pom.xml package
./scripts/download-data.ps1
./scripts/import-data.ps1
./scripts/verify-data.ps1
~~~

下载先写临时文件，摘要不符即停止。导入先核验两个文件，再执行 schema、固定包 import 和 supplement。各阶段独立提交。若中断，保留已成功的阶段并重跑。补充表为空才写入；已有数据会逐条校验，冲突时报错且不覆盖。补充导入和回读共用一个事务与导入命名锁。核验成功应返回 VERIFIED、11806 和清单中的 contentSha256。完整性检查覆盖固定版标识、车次数、原形状与点数、补充轨迹关联及全部补充内容，不检查每个原始 GTFS 字段的数据库值。

## 从已有库重新导出

在含完整补充表的数据库上运行 `./scripts/export-data.ps1 -Directory output/reexport`。只读取激活版本的铁路数据，目标文件已存在时拒绝覆盖。将生成的文件 SHA-256 与清单对比，内容摘要是按 trip_id 二进制顺序逐行序列化的 UTF-8 JSON 加 LF 后计算。换版本时应另存清单并重新验证，不要直接替换既有版本。

每行保留 trip、route、type、method、points、geometry、sha256 和 provenance。geometry 是 WGS84 经度在前的 LineString JSON 字符串。provenance 包含原来源和核查信息，171 趟有逐站投影。导入时重新绑定本库激活版本主键。不含账号、密码、个人行程或本机数据库 ID。若需要恢复账号和行程，应另做私有数据库备份。

## 适用范围和来源

V4 新增 rail_geometry_supplement。原始 gtfs_trip.shape_id、gtfs_shape_point 和站址保持不变，Web 接口在原始轨迹缺失时读取同版补充轨迹并校验乘车区间。补充轨迹只通过离线筛查，不能据此确认真实经由或任意上下车区间。全程数据已包含补齐后的站间线路，恢复时不再叠加旧局部图层。反复试算的中间文件和原始路网不属于运行所需输入。

固定及历史数据来自 [Jeremy Gao 的 Chinese Railway GTFS](https://github.com/wensimehrp/chinese-railway-gtfs/releases/tag/gtfs-20261116-085531)，许可 [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/)。铁路网来自 [OpenStreetMap contributors](https://www.openstreetmap.org/copyright)，经 [OpenCRMapData](https://github.com/lihugang/OpenCRMapData/releases) 和 Geofabrik 的[老挝](https://download.geofabrik.de/asia/laos.html)、[海南](https://download.geofabrik.de/asia/china/hainan.html) 数据提取，适用 ODbL。加工包含跨版本匹配、站位推算、铁路选路、轮渡衔接和裁剪。对外分发前需核对归属、衍生数据库及相应许可要求。
