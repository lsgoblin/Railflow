# 城市行程主页、跨站校验和固定包联调交接

- 2026-11-24 / Asia/Shanghai。开发交独立 review，关联 [20261124-18～20](../tasks/20261124-tasks.md#20261124-18)，承接 [20261123-17～19](../tasks/20261123-tasks.md#20261123-17)。依据[回放契约](../docs/design/city-replay.md)与用户确认的定向接驳及缓冲口径。开工于 `main / f2928dc`，保留工作区已有修改。
- `CityPlanner` 用有据的有向站点组边搜索系统跨站换乘，比较实际时刻间隔与 GTFS 最短接驳时间和调用方缓冲之和。响应增加相邻车次衔接及实际站点坐标。固定版 `gtfs-20261116-085531`（SHA-256 `4D60E72512C4595B516A5E13BE41235C87620A1C39D38FD2310E1094A5D9666D`）无 `transfers.txt`，正向可行和不足用取证夹具验证，真实包核验缺证据排除。停留规则按原契约。
- 主页由地图点选和地点搜索统一编辑。同一请求中列车与轨迹按实际参考服务日及上下车区间关联。编辑可取消前次请求，规划与轨迹结果都检查取消信号。有效轨迹绘制于离线投影和高德底图，缺几何保留车次。原站间直达、停站及区间几何接口用于回归。
- 复验构建使用 JDK 17 与 `& output/tools/apache-maven-3.9.9/bin/mvn.cmd -o '-Dmaven.repo.local=D:/test/RailFlow/output/.m2/repository' -f output/replay-unified-20261124/pom.xml package`，59 项通过。隔离构建源自当前 `src/backend`，Jar 位于 `output/replay-unified-20261124/target/railflow-backend.jar`。8080 旧预览进程持有原目标路径，普通目标重打包失败；8084 运行隔离 JAR。8085 不可达库验证 503 后关闭。
- 真实数据证据和浏览器复验见[联调记录](../tasks/20261124-tasks.md#20261124-20)与[前端记录](../tasks/20261124-tasks.md#20261124-19)。哈尔滨跨站反例可复跑 `output/replay-unified-20261124/verify-connections.ps1`。尚未做移动设备矩阵、受控延迟注入、重导和并发压测。三个开发任务待审核，未提交。
