# 20261218-10 / 20261219-06 收藏后端独立审核（R3）

- 日期/时区：2026-12-19 / Asia/Shanghai；实际执行约 14:34–14:45。
- 关联任务：[tasks/20261218-tasks.md#20261218-10](../tasks/20261218-tasks.md#20261218-10)、[tasks/20261219-tasks.md#20261219-06](../tasks/20261219-tasks.md#20261219-06)；证据矩阵核对涉及 [tasks/20261219-tasks.md#20261219-04](../tasks/20261219-tasks.md#20261219-04)。
- 交出角色 → 接收角色/上下文：review（R3，未参与本批产出编写）→ 协调方（lead）/后续开发与复审。
- 授权与范围依据：用户 2026-12-19 审核启动与分配（R3）；[AGENTS.md](../AGENTS.md) §2.3、§5；[handoff/README.md](README.md) §3；[docs/design/attraction-favorites.md](../docs/design/attraction-favorites.md)（默认关闭、REST 契约、数据边界与验收标准）；[docs/design/feature-list.md](../docs/design/feature-list.md) 的 FR-FAV-01～04 与 OPEN-15；[handoff/20261219-04-attractions.md](20261219-04-attractions.md)。18-10 本轮限定为“默认关闭/模拟范围，真实留存阻塞”，本报告不把模拟结果表述为真实收藏可用。
- 审核方式：只读审核工作区；未修改生产代码、测试、设计或任务台账；未 `git add/commit/push`、未切分支、未清理工作区；未调用真实高德、真实模型或默认业务数据库；工作区内只新增本报告文件（`output/` 下为忽略的测试副本与日志）。测试在 `output/review-r3-20261219-143809` 独立副本执行。

## 1. 工作区与审核范围

- 分支：`codex/attraction-optimization`；HEAD：`640c6f3de726ad0ab20b090ca00a6130ffbcf184`。
- 开工 `git status --porcelain=v1 -uall`：42 行（24 个已跟踪修改、18 个未跟踪）；`git diff --stat`：24 files changed，1244 insertions(+)，197 deletions(-)。收藏后端文件均为未跟踪文件，因此 `git diff --stat` 不包含它们，审核以工作区实际文件为准，不能按 HEAD 单独重建。
- 本 R3 直接范围：`src/backend/src/main/java/com/railflow/favorites/` 全部 4 个源文件、`FavoriteControllerTest`、`FavoriteDatabaseTest`、`src/backend/src/test/resources/favorites/synthetic.sql`；同时核对 `auth/SessionAccess`、`auth/SameOrigin`、`common/ErrorBody`、`common/ErrorCode`、`common/GlobalExceptionHandler`、`common/ApiException`、`RailFlowApplication` 的 `@MapperScan`、`application.yml` 的 MyBatis 配置和 `db/migration` 现状。
- 复用代码与迁移的 `git diff` 为空（相对 HEAD 未改）；`db/migration` 仅有 `V1__mvp_schema.sql`、`V2__accounts.sql`、`V3__saved_itineraries.sql`、`V4__rail_geometry_supplement.sql`，无 `V5__attraction_favorites.sql`。
- 工作区状态记录：`output/review-r3-20261219-143809/git-status.txt`、`git-diff-stat.txt`。

## 2. 关键文件 SHA-256（审核时工作区）

| 文件 | SHA-256 |
| --- | --- |
| `src/backend/src/main/java/com/railflow/favorites/FavoriteController.java` | `41d20245246b18f7b49bdf916efe727d84e0f37340dd5729c2eb6f9e43a065d9` |
| `src/backend/src/main/java/com/railflow/favorites/FavoriteCursor.java` | `1d2443b590b0696e62839e0463900545e359612c4fa8b89f00c9f7a0d32ad341` |
| `src/backend/src/main/java/com/railflow/favorites/FavoriteMapper.java` | `97cbae2c07dbfc5d843ee0968f2233c45f169d519c8241bd8109184afd3ddbaa` |
| `src/backend/src/main/java/com/railflow/favorites/Favorites.java` | `8012ebd58141eb59d73a2a6f563135cf7f707b6e4972631f79cef450044e8012` |
| `src/backend/src/test/java/com/railflow/favorites/FavoriteControllerTest.java` | `0f75d56d97fa53194cc0a220eae58b936791ade06bcc1541138ad068523b71bf` |
| `src/backend/src/test/java/com/railflow/favorites/FavoriteDatabaseTest.java` | `a97bb723fb2af6c46a68cbb94f542608952ce1a780201dc0f1aac0b18c253afe` |
| `src/backend/src/test/resources/favorites/synthetic.sql` | `eb30f8e807a111455626217432e8982289077cf00748415f3d0afb0dd38807ee` |
| `docs/design/attraction-favorites.md` | `daf9a25444b5ad9b6e913113c2a106e1a8df721e5a354995be5329d311259cf5` |
| `docs/design/feature-list.md` | `25874527672bf404b66bebc935822de2ecf128d57783b61dc538968dfedadb09` |
| `handoff/20261219-04-attractions.md` | `ee0bcc5d47ea171479136198ebd738db7df9a7d8d4df240ae7b24e335df25fad` |
| `tasks/20261218-tasks.md` | `de5c5a38da7c6d995fe8f3ae686bbfeb48832ba6744fcec25b8736a7783a4e31` |
| `tasks/20261219-tasks.md` | `04897d89bf50c43a4c24bcc277ae8e83cabeec34ed620c55d57ae2dbcfee6700` |
| `src/backend/src/main/java/com/railflow/auth/SessionAccess.java`（复用，未改） | `e69f7ab03d7bcd9478ee4f51dfdc4c70d9d6ddd44f1f40fe64cf91c6846c2c92` |
| `src/backend/src/main/java/com/railflow/auth/SameOrigin.java`（复用，未改） | `e3f2f854c73c73f2bfc1763671eb58cc20a6067acb106d65325a0e6a0748df8c` |
| `src/backend/src/main/java/com/railflow/common/ErrorBody.java`（复用，未改） | `61022fe27c77f2e6094974e0278c6dd6d22e45395d57093cb4d42c56851d6359` |
| `src/backend/src/main/java/com/railflow/common/ErrorCode.java`（复用，未改） | `b652dddf8a9f63e3e8bc7724ddf41e797dad93a1c6556d46596d48527372fa26` |
| `src/backend/src/main/java/com/railflow/common/GlobalExceptionHandler.java`（复用，未改） | `2bd7a0c2eeb09f8dc645d5954e5a39cff9a4b561e955ac79e395e87418c344b8` |
| `src/backend/src/main/java/com/railflow/RailFlowApplication.java`（复用，未改） | `8cacbce9d65bd28c0060faf35309c7d08966bc0daba6637fdbe64a32abc63dd0` |

## 3. 实际执行的命令与结果

环境：JDK `C:\Program Files\Java\jdk-17`（17.0.10）；Maven `D:\test\RailFlow\output\tools\apache-maven-3.9.9\bin\mvn.cmd`（3.9.9）；离线仓库 `D:/test/RailFlow/output/.m2/repository`。复制 `src/backend/pom.xml` 和 `src`（不含 `target`）到 `D:\test\RailFlow\output\review-r3-20261219-143809`；逐文件 SHA-256 比对，副本 `src` 下 118 个文件（103 个 Java 源文件）与主区一致。运行前清除 `RF48_FAVORITE_SCHEMA/PORT/PASSWORD`，设置 `RAILFLOW_TEST_ITINERARIES=0`。

| 命令/范围 | 实际结果 |
| --- | --- |
| `git status --porcelain=v1 -uall`；`git diff --stat` | 42 行（24 修改、18 未跟踪）；`24 files changed, 1244 insertions(+), 197 deletions(-)`；收藏后端文件均为未跟踪 |
| `mvn -o -Dmaven.repo.local=D:/test/RailFlow/output/.m2/repository -f <副本>/pom.xml -Dtest=com.railflow.favorites.FavoriteControllerTest test` | `Tests run: 9, Failures: 0, Errors: 0, Skipped: 0`；BUILD SUCCESS（14.260s） |
| 同副本 `mvn ... test` 全量 | `Tests run: 272, Failures: 0, Errors: 0, Skipped: 8`；25 个测试类；BUILD SUCCESS（17.779s）。8 项跳过 = `FavoriteDatabaseTest` 5（未设置 `RF48_FAVORITE_SCHEMA`）+ `ItineraryDatabaseTest` 3（`RAILFLOW_TEST_ITINERARIES=0`）。全量中 `FavoriteControllerTest` 9/9；收藏库 5 项被跳过，不计入 264 通过 |
| 收藏库独立复核：新隔离 MySQL 8.4.13 实例 | 首次尝试端口 3347，`FavoriteDatabaseTest.setup:40` 失败（`assertTrue(port > 10000 && port <= 65535)`），1 failure；这是我选择的端口不满足测试自身护栏，非产品缺陷。重启到端口 13347 后执行 `-Dtest=com.railflow.favorites.FavoriteDatabaseTest test`：`Tests run: 5, Failures: 0, Errors: 0, Skipped: 0`；BUILD SUCCESS |

独立 MySQL 实例记录（不触碰默认业务库）：

- 二进制：`D:\tools\mysql-8.4.13-winx64\bin\mysqld.exe`，MySQL 8.4.13。
- 实例：`127.0.0.1:13347`，仅回环；数据目录 `D:\temp\rf48_e60624dc61da4412aadc65f7aac47dc9\data`；测试库 `rf48_e60624dc61da4412aadc65f7aac47dc9`；测试账号 `rf48`，密码为一次性随机值，未写入本报告，临时凭据文件已删除。
- 确认不是默认业务库：测试库名满足 `rf48_[a-f0-9]{32}`；端口 > 10000；`SELECT DATABASE(), @@port, @@datadir` 与上述一致；测试前 `SHOW TABLES` 为空；业务端口 3306/3307 的 mysqld 进程未被连接或操作。
- 测试后：`attraction_favorite` 246 行、`railflow_account`、`saved_itinerary` 三表；`SHOW INDEX` 显示主键 `(user_id, poi_id)`、`ix_favorite_page (user_id, created_at, poi_id)`、`ix_favorite_city (user_id, city_id, created_at, poi_id)`；EXPLAIN 无城市筛选走 `ix_favorite_page`（`Backward index scan`），城市筛选走 `ix_favorite_city`（`Backward index scan; Using index`）。证据：`output/review-r3-20261219-143809/mysql-evidence.txt`。
- 清理：`mysqladmin shutdown` 关闭 13347；确认端口不再监听；删除 `D:\temp\rf48_e60624dc61da4412aadc65f7aac47dc9`；复核 3306/3307 仍监听，未受影响。未使用真实用户数据、真实高德或真实模型。

> 计数口径：本报告的 272 项是全量回归；其中收藏库 5 项因开关未设置而跳过。上面的 5/5 是 R3 另起隔离实例的独立复核，不与 48 报告的 5 项相加，也不计入 272 的 264 通过数。

## 4. 逐项验收核对

| 验收项 | 结果 | 证据与说明 |
| --- | --- | --- |
| `GET /api/me/attraction-favorites` 列表、分页游标、城市筛选、计数 | 通过（合成范围） | `FavoriteController.list`（`FavoriteController.java:60-72`）白名单仅 `cityId/cursor/limit`、重复参数拒绝、`limit` 1–20 默认 10；`Favorites.list`（`Favorites.java:67-86`）返回 `total/filteredTotal/cities/items/nextCursor`，`cities` 按本人全部收藏计数；`FavoriteMapper.page/counts`（`FavoriteMapper.java:21-35`）。`FavoriteControllerTest.listAndStatusNeverFetchDetails` 断言 total=3、filteredTotal=1、cities 计数、`createdAt` ISO、列表不调用 verifier；`FavoriteDatabaseTest.sameTimeCaseSensitiveKeysetAndOwnerBoundCursor` 断言城市过滤与分页。未做完整 HTTP + 真实 DB 成功链（默认关闭，合法请求 503）。 |
| `GET /{poiId}/status` 批量上限 | 通过 | `FavoriteController.status`（`FavoriteController.java:74-82`）拒绝空、>20、非 `poiId` 参数，先校验每个 ID 再 `distinct()`；`FavoriteMapper.status` 仅 `user_id=#{owner} AND poi_id IN (...)`。`FavoriteControllerTest.acceptsTwentyIdsAndSixtyFourCharactersWithoutSplittingCommaValues` 验证 20 个（含 64 字符和逗号值）成功、21 个和 65 字符 400；`rejectsForgedFieldsInvalidBatchesAndCursors` 覆盖空/超限。 |
| `PUT /{poiId}` | 通过 | `FavoriteController.put`（`FavoriteController.java:91-109`）仅接受单个 `cityId` 文本字段，严格重复键/尾随 token，校验路径与 `cityId`；`Favorites.put`（`Favorites.java:92-116`）已存在同城直接返回原记录，异城 409，新增先目录校验再精确 ID 核验，重复键只按 `(owner, id)` 复查；`verify`（`Favorites.java:138-148`）拒绝替代 ID、空名称、空/越界坐标、非空 `distanceMeters`。`FavoriteControllerTest.verifiesExactIdentityAndNeverAcceptsSubstitutes`、`existingRecordKeepsTimeAndCityEvenWhenVerifierIsDown`；`FavoriteDatabaseTest.eightContendingInsertsReturnOneOriginalTimestamp`。 |
| `DELETE /{poiId}` | 通过 | `FavoriteController.delete`（`FavoriteController.java:111-117`）返回 204 空体；`FavoriteMapper.delete` 按 `user_id=#{owner} AND poi_id=#{id}`；`Favorites.delete` 不核验详情，失效地点仍可取消。`FavoriteControllerTest.invalidOrMissingDetailStillAllowsDeletion`；`FavoriteDatabaseTest.secondOwnerCannotReadOrCancelAndRepeatInstallPreservesRows` 覆盖重复 DELETE 和跨账号删除不删他人记录。 |
| Session 账号来自服务端；所有查询/计数/删除限定会话账号 | 通过 | `FavoriteController.owner`（`FavoriteController.java:46-58`）用 `SessionAccess.requireAccount(request).id()`，`X-RailFlow-Account` 只用于比对且缺失/多值/不匹配 401；`FavoriteMapper` 的 `find/page/counts/status/delete` 全部带 `user_id=#{owner}`，`insert` 的 owner 来自服务端（`FavoriteMapper.java:16-49`）。`FavoriteControllerTest.rejectsAnonymousStaleTabAndCrossOriginBeforeAccess`；`FavoriteDatabaseTest` 的 5 号/8 号账号读、状态、列表、详情、删除均验证隔离。项目当前 `SessionAccess.Account` 无 ADMIN 角色，收藏接口无管理员旁路。 |
| 匿名 401、非本人/管理员边界、400/403/404/409 语义 | 通过 | 401：`rejectsAnonymousStaleTabAndCrossOriginBeforeAccess`（匿名、会话/头不匹配）；403：同测试（缺 Origin、跨源）；400：`rejectsForgedFieldsInvalidBatchesAndCursors`；404：`verifiesExactIdentity...`、`invalidOrMissingDetail...` 与 DB 跨账号 detail；409：`verifiesExactIdentity...`、`existingRecord...`、DB 异城 PUT；非本人删除返回 204 不泄露他人状态。错误体经 `ErrorBody.Envelope`（`FavoriteController.java:134-138`）与 `GlobalExceptionHandler` 统一为 `{"error":{"code","message"}}`。 |
| 默认关闭时 503 `FAVORITES_UNAVAILABLE` 且不误报成功 | 通过 | `Favorites` 无 `@Service/@Component`，`FavoriteMapper` 不在 `@MapperScan`（`RailFlowApplication.java:15` 仅 rail/auth/saved）；`FavoriteController` 注入 `Optional<Favorites>`，`active()`（`FavoriteController.java:119-121`）为空即 503；`FavoriteControllerTest.noProviderNeverClaimsSuccess` 在 `web` profile 的最小 Spring 上下文确认无 `Favorites`/`FavoriteMapper` bean，并对 5 个接口逐一断言 503、`no-store`、`error.code=FAVORITES_UNAVAILABLE`。所有合法请求先过身份/头/同源/参数校验再 `active()`，不存在成功分支。 |
| `no-store` | 通过 | `FavoriteController.owner`（`FavoriteController.java:48`）对所有进入该控制器的请求先设置 `Cache-Control: no-store`；401/503 测试断言该头；400/404/409 也经同一 `@ModelAttribute`。未验证不支持方法等未进入 `owner()` 的路径（不属于个人数据响应），不将其计入通过范围。 |
| `poi_id` 精确大小写、64 字符 | 通过 | `synthetic.sql:4` 用 `utf8mb4_0900_bin`；`FavoriteDatabaseTest.sameTimeCaseSensitiveKeysetAndOwnerBoundCursor` 以 `A/a/Z/B` 验证大小写敏感排序与主键；`FavoriteControllerTest.acceptsTwentyIdsAndSixtyFourCharacters...` 64 字符接受、65 字符 400；`checkId`（`FavoriteController.java:128-132`）拒绝空、>64、空白/控制字符、`/`、`\\`。边界观察：长度按 UTF-16 `String.length()` 计，64 个非 BMP 码点会被拒；高德 POI ID 为 ASCII，当前不影响。 |
| 联合主键 `(user_id, poi_id)`、`created_at` 服务端生成、重复 PUT 不改时间、8 路并发同键只留一条 | 通过 | `synthetic.sql:7` 主键；`FavoriteMapper.insert`（`FavoriteMapper.java:45-46`）用 `UTC_TIMESTAMP(3)`，客户端不能传 `created_at`；`Favorites.put` 已存在直接返回原 `createdAt`，不更新；`FavoriteDatabaseTest.eightContendingInsertsReturnOneOriginalTimestamp` 用 8 线程 + `CyclicBarrier` 实测 8 个 `Saved` 相等、列表 total=1、重复 PUT 时间不变、异城 409；`FavoriteControllerTest.existingRecordKeepsTimeAndCity...` 在 verifier 不可用时仍返回原记录时间。 |
| 重复 DELETE、失效地点可取消 | 通过 | `FavoriteDatabaseTest.secondOwner...` 连续两次 `delete(5,"shared")` 无异常；`FavoriteControllerTest.invalidOrMissingDetailStillAllowsDeletion` 在 detail 为 UNAVAILABLE/RETRY 时 DELETE 仍 204 且调用 owner 删除。 |
| 游标篡改/跨账号/跨城市 | 通过 | `FavoriteCursor` 使用 AES-GCM，AAD 绑定 `owner:city`（`FavoriteCursor.java:22-27`），游标内含 `time + poi_id`，解码校验 canonical base64、长度与 GCM tag（`FavoriteCursor.java:44-62`）；`FavoriteDatabaseTest.sameTime...` 验证跨账号（owner 3）、跨筛选（无 city）、跨城市（OTHER）、篡改（`cursor+"x"`）均失败；控制器 `cursor` 正则（`FavoriteController.java:67-68`）先拒绝短/非法串。运维约束：密钥为 `Favorites` 实例/进程内随机（`FavoriteCursor.java:20`、`Favorites.java:59`），重启后旧游标失效，多实例部署需另行处理；当前无生产 bean。 |
| 同毫秒分页 | 通过 | `FavoriteDatabaseTest.sameTime...` 插入 4 条同一 `2026-12-18 03:00:00.123` 记录，limit=2 首末页与删除锚点后的续页正确；`FavoriteMapper.page` 条件 `(created_at < #{time} OR (created_at=#{time} AND poi_id < #{id}))` 与 `ORDER BY created_at DESC, poi_id DESC`（`FavoriteMapper.java:25-28`）；`Favorites.list` 取 `limit+1` 判断末页。 |
| 索引与 EXPLAIN | 通过（合成表） | `FavoriteDatabaseTest.bothQueryPlansUseOwnerIndexes` 对 240 条数据断言无筛选走 `ix_favorite_page`、城市筛选走 `ix_favorite_city`；R3 独立 EXPLAIN 复核到相同 key（`mysql-evidence.txt`）。注意：该索引只存在于 `synthetic.sql`，生产迁移不存在；`counts` 的 `GROUP BY` 计划未单独断言。 |
| SQL 注入/敏感信息 | 通过 | 全部用户值使用 MyBatis `#{}`（`FavoriteMapper.java:16-49`），`IN` 用 `<foreach>` 参数占位，`limit` 为 int，无字符串拼接；owner 只来自 Session，不接收客户端 userId；错误消息不包含 SQL、堆栈、路径或其他账号信息；测试数据为 `Test-A`、`Synthetic`、`A/a` 等合成值，无真实 POI/用户数据。特殊字符 ID 的真实 DB 绑定仅有 Mockito 断言（`id,0`），代码层面安全；未做真实 DB 的特殊字符注入实测。 |
| 不按行程级联、删除行程不影响收藏 | 通过（合成表） | `synthetic.sql` 无行程外键，只有 `fk_favorite_account` 指向 `railflow_account`（`synthetic.sql:10`）；`FavoriteDatabaseTest.httpSessions...` 建合成 `saved_itinerary`，删除其中一行后收藏仍在；生产迁移不存在，故生产 schema 的“不级联”未被实际验证；设计本身无行程外键。 |
| 迁移文件是否缺失及与默认关闭范围的一致性 | 部分/未覆盖（阻塞） | `db/migration` 仅 V1–V4，无 V5；`synthetic.sql` 明确注释“not an application migration”（`synthetic.sql:1`）。这与默认关闭范围一致：无生产 `Favorites` bean、`FavoriteMapper` 不在 `MapperScan`、合法请求在 SQL 前 503，真实 POI 标识不会落库；设计也要求留存授权核实前只用合成数据、真实环境 503（`attraction-favorites.md:5,19`）。但 18-10 步骤 1 要求的 V5 迁移、空库/升级、迁移重跑与 EXPLAIN 未按应用迁移交付，只对 `synthetic.sql` 做了隔离测试；真实留存仍阻塞。 |
| 19-06 UTC ISO 时间契约在测试与生产序列化中均成立 | 通过 | `Favorites.Item/Saved` 的 `createdAt` 为 `String`（`Favorites.java:18-20`），`Favorites.item`/`put` 用 `createdAt.toInstant(ZoneOffset.UTC).toString()`（`Favorites.java:115,151`），生产 JSON 为 ISO UTC 字符串；`FavoriteControllerTest.listAndStatusNeverFetchDetails`、`existingRecordKeepsTimeAndCityEvenWhenVerifierIsDown` 分别断言列表首项和重复 PUT 的 `2026-12-18T01:02:03.123Z`，均通过；全量 272 无失败。证据缺口：`FavoriteDatabaseTest` 未直接断言 `UTC_TIMESTAMP(3)` 落库值经 API 返回为同一 ISO 字符串（只断言 8 路 `Saved` 相等；转换代码与控制器测试共用），属低风险未覆盖。 |
| 不得用真实用户库做破坏性测试 | 通过 | `FavoriteDatabaseTest` 的 `@EnabledIfEnvironmentVariable` 要求 `RF48_FAVORITE_SCHEMA` 匹配 `rf48_[a-f0-9]{32}`（`FavoriteDatabaseTest.java:27`），端口 >10000（`:40`），`SELECT DATABASE()` 与库名一致、`@@datadir` 必须为 `java.io.tmpdir/<schema>/data`、`SHOW TABLES` 必须为空（`:45-48`），且只连 `127.0.0.1`；不读取应用 `DB_URL`。R3 使用独立 13347 实例和随机库名，测试后关闭并删除。 |

## 5. 19-04 矩阵第 9、10、12 组与收藏后端证据核对

依据：[tasks/20261219-tasks.md](../tasks/20261219-tasks.md) 最终矩阵（第 136–149 行）及其“各格仅限合成范围”说明（第 134 行）、48 的隔离库单列说明（第 151 行）、13:30 收藏增量说明（第 124 行）。最终矩阵对应标记：第 9 组 `F | D/F | F | F`，第 10 组 `F | F | F | F`，第 12 组 `F/D | F/D | F/D | F/J`。这里的 J 为 `FavoriteControllerTest`，D 为 48 的隔离库证据，F 为收藏测试页的合成响应。

| 组 | 后端相关证据是否足以支持标记 | 未覆盖/证据不足 |
| --- | --- | --- |
| 9 收藏与取消 | **9.2 充分（合成）**：D 的 8 路并发同键只留一条、时间不变，R3 已在独立实例复跑 5/5；J 也覆盖 PUT 的已存在/冲突/核验分支。**9.1、9.3、9.4 主要是 F 的前端合成证据**：后端 J 能证明 PUT/DELETE/400/409/503 与 no-store，但不能证明卡片/收藏夹两处同步、失败保留原状态、超时重读；默认关闭下也没有真实成功链。 | 9.1/9.3 的“双入口同步”是前端 F，不是后端；9.4 的“失败保留/超时重读”是前端 F，后端只提供错误语义；没有真实浏览器 → 真实后端的成功 PUT/DELETE（默认 503）。 |
| 10 个人收藏夹与城市筛选 | **10.2 的后端列表/筛选/计数有 J 与 D 支持**（R3 独立复核 9/9 + 5/5），但最终矩阵第 10 行只写 F，未引用 J/D。10.1、10.4 是前端入口/空态，F 覆盖；10.3 的名称/城市/类别/地址四字段由 F 的合成响应断言，后端 J 只断言 `place.poiId`/`longitude` 与 availability，D 未断言展示字段。 | 10.2 缺“真实 HTTP + 真实 DB”的成功链（默认关闭）；10.3 四字段后端测试未逐项断言，仅有前端合成；10.1/10.4 是前端证据。矩阵的 F 标记在“合成范围”内不虚高，但不能当成后端真实响应已验证。 |
| 12 账号保存与数据隔离 | **12.3、12.4 后端证据较强**：D 验证跨账号 detail 404、status/list 隔离、删除不删他人；J 验证匿名 401、会话/头不匹配 401、跨源 403、503 不误报。**12.1、12.2 仅合成/部分**：D 的“重登”是 `MockHttpSession` 失效后新建同账号合成会话（`FavoriteDatabaseTest.java:147-166`），不是真实登录；D 的“删除行程”是删除合成两列表 `saved_itinerary` 的一行（`:148-154`），不是真实 V3 schema/行程删除接口，也没有切换/修改行程；12.3 的“退出后清除页面”是 F，不是后端。 | 12.1 缺真实登录、真实持久化/重启、生产迁移；12.2 缺真实行程 schema/接口的切换、修改、删除；12.3 的页面清理是 F；12.4 的“未登录提示/不误报成功”页面行为是 F，J 只覆盖 401/503。D 是 48 的隔离库合成证据，R3 独立复跑 5/5 也只是复现这些合成断言，不能推出真实留存可用。 |

结论：第 9、10、12 组在“合成/离线”范围内有可复现证据，R3 的 J（9/9）与 D（5/5）独立复核进一步支持了 9.2、10.2 的后端列表/计数、12.3 的属主隔离和 12.4 的匿名/关闭语义；但 9.1/9.3/9.4、10.1/10.4、12.3 的页面行为、12.4 的页面提示主要是前端 F，12.1/12.2 的后端 D 只覆盖合成会话与合成行程删除，不能支撑真实登录、真实行程或真实持久化。48 的 D 证据按矩阵单列，不计入 R3 的 272 项全量数；R3 的独立数据库 5/5 也是另行执行，不与 48 的 5 项相加。最终矩阵“各格仅限合成范围”的限定必须保留；若把 D 或 F 读成真实收藏成功链，则证据不足。

## 6. 缺陷清单

P1：0 项。P2（默认关闭/模拟范围内）：0 项。P3：3 项。

| 编号 | 严重度 | 位置 | 复现/实际/期望 | 证据 |
| --- | --- | --- | --- | --- |
| R3-P3-01 | P3 | `src/backend/src/test/java/com/railflow/favorites/FavoriteDatabaseTest.java:36-64` | 集成测试不自清理：setup 要求 `SHOW TABLES` 为空并建 `railflow_account`、`attraction_favorite`，`secondOwner...` 还建 `saved_itinerary`；无 `@AfterAll` 删表/删库。实际：R3 运行后同一 schema 留 3 张表、246 行；对同一 schema 再跑会在 `:48` 的 `SHOW TABLES` 空断言失败。期望：测试自行清理，或把“必须使用一次性实例”的调用约束写成可执行清理步骤。 | `mysql-evidence.txt`（3 表、246 行）；测试类注释 `:26` 声明“fresh, loopback-only, disposable”。当前由调用方关闭实例并删除数据目录，本次已执行；属测试卫生/操作风险，不影响产品代码。 |
| R3-P3-02 | P3 | `src/backend/src/main/java/com/railflow/favorites/FavoriteCursor.java:19-20`、`Favorites.java:59` | 静态核对：游标密钥为每个 `Favorites` 实例/进程随机生成；若用实例 A 生成 cursor 交给实例 B 调用 `list`，AES-GCM 会因密钥不同解密失败，`decode` 走 `Favorites.invalid()` 返回 400。期望：在单例、单进程、重启后重新分页的前提下工作；若未来多实例或每次新建 service，游标会全部失效。 | 代码静态核对，未执行跨实例探针；DB 测试只使用同一 `Favorites` 实例。作者已说明“重启需重新分页”，当前无生产 bean；属启用时的运维约束，非当前默认关闭缺陷。 |
| R3-P3-03 | P3 | `src/backend/src/main/java/com/railflow/favorites/FavoriteController.java:129` | 静态核对：`id.length() > 64` 按 UTF-16 code unit 计数，不是 code point；64 个非 BMP 字符（如 64 个 emoji）的 ID `length()==128`，按代码会 400，而契约写“1–64 字符”、MySQL `VARCHAR(64)` 按字符计。期望：若未来接受非 ASCII ID，需统一为 `codePointCount` 或明确只允许 ASCII。 | 代码静态核对，未执行非 BMP 探针；现有测试只用 ASCII（64 个 `a` 通过、65 个 `a` 拒绝）。高德 POI ID 为 ASCII，当前无实际影响。 |

**范围缺口（不是默认关闭接口的代码缺陷，但不能当作已完成）**：`db/migration` 无 V5，18-10 步骤 1 的生产迁移、空库/升级、迁移重跑与迁移 EXPLAIN 未交付；真实留存、真实高德 ID/详情权限与配额仍阻塞。若按 18-10 完整任务标题验收，这是交付缺口（P2 级范围缺口），应保留阻塞或拆出迁移后续任务；若按本轮“仅默认关闭/模拟范围”验收，则与设计一致，见第 4 节对应行。

## 7. 未覆盖/未验证

- 生产迁移 `V5__attraction_favorites.sql` 不存在；生产 schema 的 `poi_id/city_id` 排序规则、联合主键、外键、两组索引未按应用迁移验证；只验证了 `synthetic.sql`。
- 未启动完整 Spring Boot `web` 应用做真实登录 Session → HTTP → 控制器 → 真实 DB 的往返；默认关闭的 503 由最小 Spring 上下文单测与代码核对支持，真实 web 上下文未实测。
- 未验证真实登录/退出、跨标签、真实 `railflow_account` 数据、真实 `saved_itinerary` V3 schema 及行程删除/修改接口；12.1/12.2 的 D 证据为合成会话和合成两列表。
- 未验证生产 `Favorites` bean 的装配方式（`@Service`/`@Bean`、事务代理、`FavoriteMapper` 加入 `MapperScan`、单例/多实例游标）；当前默认关闭，故无生产 bean。启用时必须同时处理这些点。
- 未验证未来 `Verifier` 实现对高德/网络异常的处理：`Favorites.put` 只把 `VerificationUnavailable` 映射为 503，`detail` 只把它映射为 RETRY；若实现抛出未包装的运行时异常，会走 `GlobalExceptionHandler` 的 500，而不是 503/RETRY。当前无生产 verifier，需在启用时验证“所有供应商失败都包装为 `VerificationUnavailable`”。
- 未验证 `created_at` 从 MySQL `UTC_TIMESTAMP(3)` 到 API ISO 字符串的端到端直接断言；仅验证控制器 mock 行与 DB 并发时间相等，转换代码共用。
- 未验证 10.3 的名称/城市/类别/地址四字段后端逐项断言；J 只断言 `place.poiId`/`longitude` 与 availability，D 未断言展示字段；四字段目前是前端 F 的合成响应。
- 未验证特殊字符（逗号、引号、反斜杠等）POI ID 的真实 DB SQL 绑定；代码全部使用 `#{}`，控制器测试用逗号值验证未拆分，但未在真实 DB 执行。
- 未验证真实高德 ID 留存许可、详情权限、展示条件、配额和出口 IP；设计明确在这些条件核实前只允许合成数据、真实环境 503。未调用真实高德、真实模型。
- 未验证多实例/重启后的游标；未验证 `counts` 查询的 EXPLAIN；未验证移动端/真实浏览器（属 R4 范围）。

## 8. 结论

- **20261218-10 个人收藏迁移与属主接口：通过（仅限默认关闭/模拟范围）。** 依据：收藏控制器/服务/游标/Mapper 的属主限定、400/401/403/404/409/503 语义、no-store、精确 ID、联合主键、服务端时间、8 路并发、同毫秒分页、游标绑定、双索引 EXPLAIN、SQL 注入与敏感信息检查均有代码和可复现测试支持；`FavoriteControllerTest` 9/9，独立隔离 MySQL 的 `FavoriteDatabaseTest` 5/5，全量 272 项 0 失败 0 错误 8 跳过。**但该结论不包含生产迁移和真实留存**：`db/migration` 无 V5，真实留存仍阻塞；若按 18-10 的完整“迁移”标题验收，迁移子项未完成，不能把 18-10 记为全部完成，建议台账保留“仅模拟范围/迁移阻塞”的限定或另立迁移后续任务。
- **20261219-06 收藏时间序列化断言失败：通过。** 依据：`Favorites.Item/Saved` 已改为 ISO UTC 字符串，`toInstant(ZoneOffset.UTC).toString()` 在生产序列化路径成立；原两条断言（列表首项、重复 PUT 的 `2026-12-18T01:02:03.123Z`）在 `FavoriteControllerTest` 中通过，重复 PUT 不改时间、8 路并发时间一致由独立 DB 测试验证；全量 272 项 0 失败 0 错误 8 跳过。未直接断言 DB 生成时间经 API 返回的端到端字符串，作为低风险未覆盖项记录。

## 9. 待处理与下一步

1. 协调方按本轮范围回填 18-10、19-06 状态；18-10 建议明确标注“通过（仅默认关闭/模拟范围）”，不要把生产迁移/真实留存记为完成。若需要完整迁移交付，另立任务，补齐 `V5__attraction_favorites.sql` 并验证空库、V4 升级、重复运行、`utf8mb4_0900_bin`、联合主键、外键、两组索引和 EXPLAIN。
2. 未来启用收藏前：确认 OPEN-15 的留存/详情/展示/配额条件；把 `FavoriteMapper` 加入 `MapperScan`；以单例、可被 Spring 事务代理的方式注册 `Favorites`（并确保游标密钥生命周期符合部署形态）；补真实登录/退出、真实行程删除/修改、真实高德 ID 核验的端到端验证。
3. R3-P3-01：为 `FavoriteDatabaseTest` 增加 `@AfterAll` 清理或把一次性实例销毁步骤写入测试运行说明；R3-P3-02：在启用说明中写明单实例/重启失效约束，或改用可配置的进程级密钥；R3-P3-03：确认 POI ID 是否允许非 ASCII，若允许则统一按 code point 计数。
4. 19-04 矩阵第 9、10、12 组建议保留“仅合成范围”标注；若要把 D 作为 12.1/12.2 的真实证据，需补真实登录与真实行程接口测试，不能用合成 `MockHttpSession`/`saved_itinerary` 代替。

## 10. 审核边界

本报告由未参与 18-10/19-06 编写的独立 review 上下文完成；仅只读审核和隔离测试，未改生产代码、测试、设计或任务台账，未提交/推送/切分支/清理工作区。测试使用独立副本与一次性回环 MySQL 实例，未使用默认业务库、真实用户数据、真实高德或真实模型；未运行完整 web 应用、真实登录、真实浏览器。结论仅对第 2 节列出的工作区文件哈希负责；文件后续变化需重新审核。任务状态与是否提交由协调方/用户按 AGENTS.md §2.5 处理。
