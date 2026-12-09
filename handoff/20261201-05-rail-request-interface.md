# 20261201-05 铁路请求预读接口交接

- 日期和时区为 2026-12-01 / Asia/Shanghai。railflow-35 开发交 railflow-36 与协调。关联 [05](D:/test/RailFlow/tasks/20261201-tasks.md#20261201-05) 和 [08 修复交接](20261201-08-rail-tools-fixes.md)。
- 分支 `ao/20261201-04-railflow/rail-tools`，Git 基线 `1de386a`。增量基于 08 固定树 `ffecf5ea6355f8e9b37cfed1075c7f04c2beb6db`，接口候选树为 `56e19081afb71dc3dc24f65ca333e84239e37c9e`。用 `git diff ffecf5ea6355f8e9b37cfed1075c7f04c2beb6db 56e19081afb71dc3dc24f65ca333e84239e37c9e` 取仅包含本次接点的差异。原 04 和 08 树通过本地候选引用保留。该增量归入组合候选核对。
- `Turn.authorizedRailQueryCount()` 返回已绑定且去重的授权查询数，未绑定时为 0。数量包含首查和有效备选。该读操作校验铁路操作、版本与取消。
- `Turn.railRequestForDispatch(int index)` 返回下一可派发索引的不可变规范 `CityPlanner.Request`。与 `plan(index)` 共用门禁，拒绝未绑定、越序、越界、已消费、未满足上一笔真实铁路 NO_MATCH 和已失效的回合。预读不扣预算、不记 calls、不推进索引。实际派发仍校验相同门禁，并在预算钩子返回后复核。05 由服务端按授权顺序生成索引，捕获 02 请求后使用同一 Turn 派发。
- JDK 17、Maven 3.9.9，`mvn.cmd -o -Dmaven.repo.local=D:/test/RailFlow/output/.m2/repository -f src/backend/pom.xml test` 全量 121/121，失败、错误、跳过均为 0。夹具验证空绑定、重复首查与备选去重、负数、越序、越界和已消费索引、请求节点不可变、版本失效、首查成功或几何超时后的备选拒绝。真实 NO_MATCH 后可预读已授权次日参数，预读对象与实际调用记录中的请求一致，预读期间预算及记录未变化。候选差异空白检查通过。
- 本次验证为 Java 工具和方法接点。05 真实回合、02 写入接线和组合候选证据待各自接续。单独增量尚未提交。
