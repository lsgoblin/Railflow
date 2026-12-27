# 同号异线分流独立审核：通过

2026-12-27 / Asia/Shanghai，独立 review → 主责。[任务 12](../tasks/20261227-tasks.md#20261227-12) 接续[开发交接](20261227-08-track.md)，依据 [06-F01～F04](../tasks/20261227-tasks.md#20261227-06)、[08 补充裁决](../tasks/20261227-tasks.md#20261227-08)和[轨迹契约](../docs/design/track-reference.md)。审核 `fix/g5204-l2-conflict` 相对 `8037fef` 的未提交改动，含新增只读测试及末轮来源选择修正。**未发现剩余阻塞缺陷。** 台账、索引和本地提交由主责处理，不含其他工作区变更。

## 验收与发现

- **F01、F02**：[LiveTrack](../src/backend/src/main/java/com/railflow/rail/LiveTrack.java#L31-L116) 先核对实例、日期、连续站序、乘车区间有效性及动态到发时刻。精确编号命中直接结束；存在同号有向乘车站对时只走原 L2，冲突、多解和缺轨不借线。否则比较服务端收到的全部站名首尾，不取返回给前端的区间。A→C、C→B、B→A 可排除，中间重合不阻断；任一同号仍为 A→B 或端点不全即停在 L2。无同号继续原缺录路径。无样例硬编码或新对外层级。
- **SQL**：[TripMapper](../src/backend/src/main/java/com/railflow/rail/mapper/TripMapper.java#L29-L74) 一次参数化只读查询，限定同一 dataset，按行程分组取最小、最大序号。左连接保留无停站及缺站名的行程，只有一个序号时末站为 null；非空 trip_id 使缺两端的记录仍可映射。端点回查对应[复合主键](../src/backend/src/main/resources/db/migration/V1__mvp_schema.sql#L84-L129)。未改库或动态数据；本次只读测试 mock 上游，不触发真实请求的既有额度计数。
- **F03**：[匹配与裁剪](../src/backend/src/main/java/com/railflow/rail/LiveTrack.java#L99-L154) 无全程候选才用同向连续区间。几何无效、坐标顺序或采样有差异立即拒绝，不降级、不投票、不启用容差或 L5。初审发现共用站对 SQL 按历史发时排序，原来完全相同的几何取首条，来源编号可能随排序改变。末轮已修正：先检查可用性和逐点一致，再用最小 `tripId` 标识等效来源，后续候选仍须逐一核验；[反转候选顺序测试](../src/backend/src/test/java/com/railflow/rail/ReferenceTrackTest.java#L64-L76)通过。历史时间不筛选、打分或择线。
- **F04**：核对[前端调用和来源标记](../src/frontend/live.js#L174-L260)、[地图读取](../src/frontend/app.js#L1484-L1538)和[模拟预览断言](../tests/live-preview.html#L47-L109)。动态车次、时刻、票态、价格与几何来源分开；保留参考和推算提示，失败保留经停，切换清线并忽略迟到响应。前端生产代码未改。

## 独立复跑与边界

- `git diff HEAD -- src tests docs/design/track-reference.md` 复核最终差异，另完整读取新增测试；同范围 `git diff HEAD --check` 通过。JDK 17.0.10，命令前缀 `.local/tools/apache-maven-3.9.9/bin/mvn.cmd -o "-Dmaven.repo.local=$pwd\.local\.m2\repository" -f src/backend/pom.xml`。来源修正前默认 `-Dfile.encoding=UTF-8 test`：327 项，314 通过、13 条件跳过，0 失败或错误。修正后定向 `-Dtest=ReferenceTrackTest,LiveTrackTest,GeometryServiceTest,SegmentGeometryCalculatorTest test`：38/38 通过，含参考匹配 16 项。
- 初次只读命令因子进程引号解析失败，未执行 SQL。改用 PowerShell here-string，隔离进程加载 `.local/mysql/load-env.ps1 -Database dev`，限定回环地址、`RAILFLOW_TEST_TRACK_READONLY=1`，仅 `-Dtest=ReferenceTrackDatabaseTest test`；修正前后均 1/1 通过。[JDBC 只读、真实 Mapper 与裁剪、模拟 stops](../src/backend/src/test/java/com/railflow/rail/ReferenceTrackDatabaseTest.java#L21-L98)：`gtfs-20261116-085531` 无 `58000G520400`，同号仅湛江北→广州。假定五站是全程时 L3，模拟福州后续站时 L4，两者裁剪点逐点一致；再加入同号旧线的中间站仍为 L4。来源 G5104 `58000G51040A` / `shape-2057`，实测 331 原始点→329 区间点，端点偏距 6.12/9.14 m。D8335 假设两站全程直接调用 `match`，L3 `shape-4962` 157 点。
- **未覆盖**：未调用真实上游或模型、未重启服务；模拟站序不证明实际全程、改号或运行走向。Edge 结果仅核对开发台账和模拟代码，未独立复跑浏览器。缺端点、多同号等异常按 SQL 与单测核对，未造库；按本机固定版本审核，未压测繁忙站对的逐候选查询。用户最终验收保留。
