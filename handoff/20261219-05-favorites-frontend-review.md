# 收藏前端与联调独立审核（R4）

- 日期/时区：2026-12-19 14:34–15:06 Asia/Shanghai
- 关联任务：[20261218-11](../tasks/20261218-tasks.md#20261218-11)、[20261219-02](../tasks/20261219-tasks.md#20261219-02)、[20261219-03](../tasks/20261219-tasks.md#20261219-03)、[20261219-08](../tasks/20261219-tasks.md#20261219-08)、[20261219-10](../tasks/20261219-tasks.md#20261219-10)；[20261219-09](../tasks/20261219-tasks.md#20261219-09) 仅记录观察与缺口，不作通过结论；[20261219-04](../tasks/20261219-tasks.md#20261219-04) 仅核对第 7、9、10、11、12 组中与收藏前端/联调有关的证据。
- 交出角色 → 接收角色/上下文：独立 review（R4，未参与本批编写）→ lead/协调方。
- 授权与范围依据：lead 的 R4 审核分配（[20261219-05](../tasks/20261219-tasks.md#20261219-05)）、[AGENTS.md](../AGENTS.md) §2.3/§5、[收藏设计](../docs/design/attraction-favorites.md)、[前端规范](../docs/design/frontend-spec.md) §4.3/§8.3、[停留景点设计](../docs/design/stay-attractions.md)、[功能清单](../docs/design/feature-list.md) FR-FAV 与复用边界。
- 工作区：分支 `codex/attraction-optimization`，HEAD `640c6f3de726ad0ab20b090ca00a6130ffbcf184`。审核开始时 `git status --porcelain=v1 -uall` 为 42 项（24 项已跟踪修改 + 18 项未跟踪）；`git diff --stat` 为 24 个已跟踪文件、1244 插入、197 删除；`git diff --cached --stat` 为空（无暂存）。审核期间其他独立审核上下文新增了 `handoff/20261219-05-favorites-backend-review.md`、`handoff/20261219-05-recommendation-backend-review.md` 两份未跟踪报告，并在 `handoff/README.md` 索引中追加了对应条目；本审核未修改这些文件，也未读取两份报告正文。本报告写入后工作区再新增本报告一项。未执行 add/commit/push/切分支/清理工作区。
- 已交付：本审核报告；未修改生产代码、测试、设计或任务台账。
- 审核边界：只读审核；未调用真实高德、真实模型、真实地图或真实收藏后端；未运行 Java/Maven 后端测试；未验证真实登录、真实行程数据库、生产迁移升级或移动端；测试页使用合成账号、合成行程、合成地点和离线地图。R4 不替 R1/R2/R3 的 D/J 证据背书。

## 1. 审核范围与文件哈希

审核时工作区中的关键文件 SHA-256（写入本报告前）：

| 文件 | SHA-256 |
| --- | --- |
| `src/frontend/favorites.js` | `762d1931e62fbe2f4e4f3825d4b7b751627f319fad82bb472bfcef98d496e9da` |
| `src/frontend/favorites.css` | `0eb88095fddb7da52b6ffb1f35ca73889f66e1e1a716b01da5158031605c3206` |
| `src/frontend/app.js` | `b07a62789c969ee54e7a74b35937eba09150375dd2f82e752b034fb27f6bac73` |
| `src/frontend/api.js` | `e531c00eba05bb283acca6d44ec4cea8c430cec0e2dc8c5b2b59e0495f95d21e` |
| `src/frontend/auth.js` | `d683155e5ccb95fcba2e51e7f5b1f88e2e64171b9537c0136126460a902b9b01` |
| `src/frontend/index.html` | `13cae5689381b54181d02b3840fe9719b1bd556121f30ead18e1ecc665bc3441` |
| `src/frontend/tests/favorites-check.html` | `0f897afc7e03b5f44b5212fb27640837ed958984ee3c022cd63534876976c303` |
| `src/frontend/attractions.js` | `e5a95754a5fb7e07b0c45fe5c85cd2f7ec31ea80f19d691604d341b05b12b1e5` |
| `src/frontend/map.js` | `9a5b96fb40a787d8552adaadd1f6d63f71b1c10cdaa5221b9527ca1de3e5646a` |
| `src/frontend/tests/frontend-compat-check.html` | `0b3b5ef506431a3184645d420d41317a08710a4ca8e738fabdaca9ffc3fe8508` |
| `docs/design/attraction-favorites.md` | `daf9a25444b5ad9b6e913113c2a106e1a8df721e5a354995be5329d311259cf5` |
| `tasks/20261219-tasks.md` | `04897d89bf50c43a4c24bcc277ae8e83cabeec34ed620c55d57ae2dbcfee6700` |
| `tasks/20261218-tasks.md` | `de5c5a38da7c6d995fe8f3ae686bbfeb48832ba6744fcec25b8736a7783a4e31` |
| `handoff/20261219-04-attractions.md` | `ee0bcc5d47ea171479136198ebd738db7df9a7d8d4df240ae7b24e335df25fad` |

审核开始时完整范围（42 项，原样记录）：

```text
 M docs/design/README.md
 M docs/design/ai-intent.md
 M docs/design/design-spec.md
 M docs/design/feature-list.md
 M docs/design/frontend-spec.md
 M docs/design/stay-attractions.md
 M handoff/README.md
 M src/backend/src/main/java/com/railflow/ai/AiAttractionTurnController.java
 M src/backend/src/main/java/com/railflow/ai/AiIntentService.java
 M src/backend/src/main/java/com/railflow/places/AmapPlaceSearch.java
 M src/backend/src/test/java/com/railflow/ai/AiAttractionTurnControllerTest.java
 M src/backend/src/test/java/com/railflow/ai/AiIntentServiceTest.java
 M src/backend/src/test/java/com/railflow/places/AmapPlaceSearchTest.java
 M src/frontend/api.js
 M src/frontend/app.js
 M src/frontend/attractions.css
 M src/frontend/attractions.js
 M src/frontend/auth.js
 M src/frontend/index.html
 M src/frontend/tests/ai-turn-check.html
 M src/frontend/tests/attractions-check.html
 M src/frontend/tests/stay-integration-check.html
 M tasks/20261217-tasks.md
 M tasks/README.md
?? docs/design/attraction-favorites.md
?? docs/design/attraction-recommendation.md
?? handoff/20261219-04-attractions.md
?? src/backend/src/main/java/com/railflow/ai/AttractionRecommendations.java
?? src/backend/src/main/java/com/railflow/favorites/FavoriteController.java
?? src/backend/src/main/java/com/railflow/favorites/FavoriteCursor.java
?? src/backend/src/main/java/com/railflow/favorites/FavoriteMapper.java
?? src/backend/src/main/java/com/railflow/favorites/Favorites.java
?? src/backend/src/test/java/com/railflow/ai/NanjingRecommendationTest.java
?? src/backend/src/test/java/com/railflow/favorites/FavoriteControllerTest.java
?? src/backend/src/test/java/com/railflow/favorites/FavoriteDatabaseTest.java
?? src/backend/src/test/java/com/railflow/places/NanjingPlaces.java
?? src/backend/src/test/resources/favorites/synthetic.sql
?? src/frontend/favorites.css
?? src/frontend/favorites.js
?? src/frontend/tests/favorites-check.html
?? tasks/20261218-tasks.md
?? tasks/20261219-tasks.md
```

## 2. 实际执行的命令与结果

### 2.1 Git 与环境

- `git status --porcelain=v1 -uall`：见上；审核开始时 42 项，无暂存。
- `git branch --show-current`：`codex/attraction-optimization`。
- `git rev-parse HEAD`：`640c6f3de726ad0ab20b090ca00a6130ffbcf184`（短 `640c6f3`）。
- `git diff --stat`（审核开始时）：24 files changed, 1244 insertions(+), 197 deletions(-)；审核结束时因其他上下文更新 `handoff/README.md` 索引为 1246 insertions，本审核未改该文件。
- `git diff --cached --stat`：空。
- `git diff --check`：退出码 0，仅 CRLF 换行提示，无空白错误。
- `Get-FileHash ... -Algorithm SHA256`：见 §1。
- 环境：Python 3.13.5；Chrome `159.0.8154.59`（`C:\Program Files\Google\Chrome\Application\chrome.exe`）。未新增依赖。

### 2.2 静态服务与测试页

使用临时端口 `18377` 启动 `python -m http.server 18377 --bind 127.0.0.1 --directory src/frontend`（PID 55160），用后已停止；未占用 18250 等既有端口。

用 headless Chrome 独立运行：

| 页面 | 方式 | 页面输出 |
| --- | --- | --- |
| `tests/favorites-check.html` | `--headless=new --disable-gpu --no-sandbox --virtual-time-budget=24000 --dump-dom` | `PASS · 预览互不干扰、迟到详情隔离、收藏、慢翻页隔离、四项详情、改线、删除和跨行程复用、离线图钉、刷新、重登与退出` |
| `tests/favorites-check.html` | 同上，`--virtual-time-budget=30000` | 同上 PASS |
| `tests/frontend-compat-check.html` | 同上，`--virtual-time-budget=30000` | `PASS · 草稿、铁路查询、夹具、登录续办与账号隔离` |
| `tests/attractions-check.html` | 同上 | `PASS` |
| `tests/stay-integration-check.html?offline=nanjing19final51` | 同上 | `PASS · 南京全城、历史文化排除商业街、三小时返站、折叠恢复、附近连续换批，新增铁路请求 0` |

补充：用临时 PowerShell CDP 脚本（`Runtime.enable`/`Log.enable`/`Page.enable`/`Network.enable`，临时文件已删除）独立观察页面控制台与网络：

| 页面 | 页面输出 | JS 异常/控制台错误 | 外部请求 | 本地请求 |
| --- | --- | --- | --- | --- |
| `favorites-check.html` | PASS | 0 个 `Runtime.exceptionThrown`；1 条 `favicon.ico` 404（预期，非 JS 异常） | 0 | 71（含 iframe 重载；唯一路径 32） |
| `frontend-compat-check.html` | PASS | 2 条 404（本地资源中仅 `favicon.ico` 实测 404） | 0 | 11 |
| `attractions-check.html` | PASS | 1 条 `favicon.ico` 404（预期） | 0 | 15 |
| `stay-integration-check.html?offline=nanjing19final51` | PASS | 1 条 `favicon.ico` 404（预期） | 0 | 33 |

说明：F 页面的 `fetch` 被测试用同源合成响应替换；请求数由页面内 `writes`/`details`/`batches`/`queries`/`rail`/`saves` 计数和上述 CDP 网络观察共同支持。CDP 的 `Network` 只看到静态资源，因为 API 请求在测试中被拦截；`EXTERNAL_REQUESTS: 0` 证明没有加载真实高德/模型/地图服务。`favicon.ico` 的 404 是唯一控制台噪声；`/config.local.js` 实测为 200，不是 404。

### 2.3 清理

- 已停止临时 Python 服务 PID 55160。
- 已结束本审核启动的临时 Chrome 进程（按临时 `--user-data-dir` 匹配；含一个遗留 renderer），确认无本审核 Chrome 进程残留。
- 已删除本审核的临时 Chrome profile、DOM/日志和 CDP 脚本；未删除或修改工作区内其他角色文件。

## 3. 逐项验收核对

### 3.1 20261218-11 收藏状态与账号生命周期（9.4、12.4，配合 12.3）

| 验收点 | 实际证据 | 核对结果 |
| --- | --- | --- |
| 匿名点击卡片/入口提示登录，且不显示已收藏 | `favorites-check.html:331-336`：卡片与入口各触发一次登录回调，无写入，`aria-pressed` 为空；`favorites.js:100-102` 在无 session 时调用 `login()`；`favorites.js:44-53` 无 session 时按钮为“收藏”且移除 `aria-pressed` | 通过（模块级；真实登录对话框文案未在 F 中直接断言） |
| 提交中同键禁用、同键只写一次 | `favorites-check.html:344-349`：两个同键按钮均 disabled，第二次点击不写，`writes === 2`（1 次 PUT + 1 次状态重读）；`favorites.js:105,113,115` | 通过 |
| 写失败保留旧状态并可重试 | `favorites-check.html:340-343`：409 后按钮仍 `aria-pressed=false`、显示“重试”；`favorites.js:121-125` 以 `saved: !add` 恢复旧状态并给出重试提示；503 同样走该分支 | 通过（直接证据为失败新增；失败取消保留 `saved=true` 未单独断言） |
| 超时/结果未知时先重读 | `favorites-check.html:344-349` 用“服务端已写入但响应丢失”触发 `NETWORK_OFFLINE`，随后 `/status` 重读并显示已收藏；`favorites.js:121-122` 对所有无 `httpStatus` 的失败调用 `readStatus([id], true)`；`api.js:218-220` 的 `REQUEST_TIMEOUT` 也走同一分支 | 通过（分支等价；未直接等待 10 秒真实超时） |
| 503 收藏不可用时推荐仍可操作 | `favorites-check.html:153-158`：收藏接口 503 时推荐卡片仍显示且无收藏写入；`favorites-check.html:470-473` 服务不可用时按钮显示“重试”且不显示已收藏 | 通过 |
| 切账号丢弃迟到状态/翻页响应 | `favorites-check.html:444-465`：旧账号慢翻页、旧账号慢状态响应在切到 B 后均不写回；`favorites.js:28-42` 以 `session !== current` 丢弃迟到响应，`favorites.js:181-198` 以 `signal.aborted`/`dialog.open` 丢弃迟到列表；`favorites.js:18-26` 切换时 abort 旧会话并重置列表/预览 | 通过 |
| 退出/切换清理收藏列表、收藏标记与专属预览 | `favorites-check.html:208-214`：跨标签切到 B 后个人预览关闭、无预览图钉、列表为空，但已选图钉仍在；`favorites-check.html:441-443`：`setAccount(undefined)` 清列表/关闭弹窗/清预览；`favorites-check.html:240-254`：主动退出后列表清空且账号收藏仍保留；`favorites.js:18-26` | 通过（收藏模块自身）；主动退出时工作区与已选停留的保留见 §5 验收口径冲突 |
| 退出/切换不清理已选停留 | `favorites-check.html:197-199,208-214`：取消收藏后已选保留；跨标签切账号后已选图钉保留；`favorites.js:18-26` 不触碰 `attractions.selected` | 部分：跨标签切换已证明；主动退出场景测试时无停留（`favorites-check.html:224-254`），且既有 `discardAccountWorkspace` 会清空工作区（§5） |
| 状态按卡片 ID 批量读取（不推断第一页） | `favorites-check.html:477-481`：23 个按钮分 `20,4` 两批调用 `/status`；`favorites.js:63-77` 以 20 个为批；`favorites.js:79-98` 只读卡片 ID 集合，不依赖列表第一页 | 通过 |
| 401 会话失效清理 | `favorites-check.html:474-476`：401 后 `expiry === 1`；`favorites.js:36-40` 清理会话并通知 `expired()`；`auth.js:160-164` 置“重新登录” | 通过；401 后未自动打开登录对话框，见 §4 P3-2 |
| 实际接口差异记录 | 交接与台账已注明真实收藏默认 503、F 使用合成响应；`api.js:488-506` 的路径/查询/请求头与 `FavoriteController.java` 契约一致（`X-RailFlow-Account`、`cityId`、`poiId` 重复参数、`limit=10`、PUT `{cityId}`、DELETE 204） | 已记录；真实成功链未验证 |

### 3.2 20261219-02 收藏按钮与个人中心列表（9.1、9.3、10.1–10.4）

| 验收点 | 实际证据 | 核对结果 |
| --- | --- | --- |
| 卡片“收藏/已收藏”切换、`aria-pressed` | `favorites-check.html:159-163`：推荐卡片从“收藏”切到“已收藏”；`favorites-check.html:331-336` 匿名不显示已收藏；`favorites.js:44-54,100-127`；`attractions.js:140-158` 在候选/已选/地图详情中挂载 | 通过（路线卡片；AI 对话临时停留卡片的 `cityId` 名称回退未直接测试） |
| 双入口取消同步 | `favorites-check.html:434-436`：从列表取消后卡片 `aria-pressed=false`；`favorites.js:120` 写成功后 `refreshList()`，`favorites.js:174-179` 列表打开时重载；卡片/列表共用 `states` | 通过（列表→卡片有直接断言；卡片→列表在列表打开时的方向未直接断言） |
| 个人中心独立入口，无行程可打开 | `index.html:53-56` 新增 `#my-favorites`；`favorites-check.html:337-338` 无行程打开空态；`favorites-check.html:224-228` 重载后无行程打开并恢复列表；`favorites.js:167-172` | 通过 |
| 全局总数/筛选数 | `favorites-check.html:371`：`全部 3 处 · 当前城市 1 处`；`favorites.js:213` | 通过 |
| 按城市与游标分页 | `favorites-check.html:358-366`：首屏后加载更多、游标编码；`favorites-check.html:444-456` 旧账号游标页不写回；`favorites.js:181-227`；`api.js:496-501` 发送 `cityId`/`cursor`/`limit=10` | 通过 |
| 筛选变更重置游标 | `favorites-check.html:367-371`：切换城市后最后一次查询无 cursor；`favorites.js:181-198` 非追加调用不传 `after` 并 abort 旧页 | 通过 |
| 空收藏与空筛选区分 | `favorites-check.html:337-338` “还没有收藏景点”；`favorites-check.html:434-436` “该城市暂无收藏”与“返回全部”；`favorites.js:214-215` | 通过 |
| 名称/城市/类别/可用地址 | `favorites-check.html:137-144` 对四项逐一断言；`favorites.js:292-295` | 通过 |
| 失效记录仅可取消，不可定位/加入 | `favorites-check.html:356-357` 初始不自动拉详情，失效行两个按钮禁用；`favorites-check.html:439-440` 失效仍可取消；`favorites.js:250-295` 按 `availability` 禁用定位/加入并保留取消 | 通过 |
| 删除末项与焦点 | `favorites-check.html:431-436` 删除城市最后一项后显示空筛选，焦点在筛选控件；`favorites.js:174-179` | 通过 |
| 列表错误重试、失败不改变总数 | `favorites-check.html:372-377` 详情 503 后“重试核验”，重试成功；`favorites.js:236-248` 失败只重绘行；`favorites.js:200-202` 列表失败提供重试；失败前后总数不变为代码级（`load` 只在成功时更新 `count`，`verify` 不调用 `load`），测试未直接断言总数不变 | 通过（重试直接证据；总数不变为代码级） |
| 无行程入口的首次身份检查 | `#my-favorites` 初始未禁用；`favorites.js:167-172` 在 session 未就绪时直接 `login()`；`index.html:56` | 观察：见 §4 P3-3 |

### 3.3 20261219-03 从收藏夹定位及加入指定停留（11.1–11.4）

| 验收点 | 实际证据 | 核对结果 |
| --- | --- | --- |
| 地图查看仅预览、不加入、不自动保存 | `favorites-check.html:165-168`：预览弹窗、预览图钉、无已选图钉、`rail`/`saves` 不变；`attractions-check.html:210-217`：`previewFavorite` 仅预览、关闭收藏预览不影响停留预览；`attractions.js:264-283`；`app.js:1915` | 通过 |
| 选择目标行程及对应城市停留；同城多次明确选择 | `favorites-check.html:175-185`：第二趟行程打开后列表仍可选，目标选择框 3 个选项，第二项为“第 4 站”，选择第二个南京停留后 `slots()[2]` 已选 1；`favorites.js:270-290`；`app.js:1874-1888` | 通过 |
| 确认前复核行程版本、节点、地点可用性 | `favorites-check.html:399-419`：确认加入的详情挂起后切换筛选/关闭弹窗，迟到详情不加入；`favorites-check.html:420-424`：版本变化后“行程已变化”且不加入；`favorites-check.html:236-248`：详情 503/404/身份不符不加入；`app.js:1892-1896` 复核 trip/entry/node/index/version/revision；`favorites.js:236-248` | 通过（应用层“选择后改线”只在 F 独立页用 mock `version++` 验证；真实 app.js 复核路径为代码级，未做端到端改线） |
| 无匹配提示 | `favorites-check.html:386-390`：“请先安排该城市停留。”；`favorites.js:270-274` | 通过 |
| 重复加入不新增 | `favorites-check.html:186-187` 与 `425-430`：两次加入同一停留后仍 1 项，显示“已在清单中”；`attractions.js:118-126,284-294` | 通过 |
| 服务端核验后走专用加入路径 | `favorites.js:236-248,270-290` 先调 `/detail`，`usable` 通过才 `add`；`app.js:1890-1908` 复核后调 `attractions.addToStay`；`attractions.js:284-294` 只做身份/城市校验后复用 `updateSelection` | 通过（代码级与 F 慢详情断言） |
| 不伪造当前候选 | `attractions.js:284-294` 不写 `s.list`，只更新 `s.selected`；`favorites-check.html` 未直接断言 `s.list` 未被改写；`attractions-check.html:213-214` 只断言已选与去重 | 代码级通过；直接断言缺口见 §6 |
| 不放松旧列表保护 | `attractions.js:114-117` 的 `change()` 仍以 `current(s,item)` 保护旧候选/旧列表；新 `addToStay` 是独立入口，要求 `stays` 中存在对应 `nodeId+cityId`、`validPlace`、同城校验 | 通过（代码级） |
| 不新增行程写接口 | `api.js:488-506` 只新增 `/api/me/attraction-favorites` 的 GET/PUT/DELETE；F 断言 `rail === before` 且 `saves === 0`（`favorites-check.html:168,200`）；无行程保存调用 | 通过 |
| 收藏与停留互不自动触发 | 代码：`attractions.js:284-294` 不调用收藏接口；`favorites.js:100-127` 不调用停留加入；`favorites-check.html:153-158` 503 下推荐仍可用；`favorites-check.html:197-199` 取消收藏不移除已选 | 部分：取消→停留有直接断言；“加入停留→不自动收藏”未有非收藏项目的直接断言（§6） |
| 取消收藏不移除已选 | `favorites-check.html:188-200`：取消收藏后 `slots()[0]` 已选 0、`slots()[2]` 已选 1，已选图钉仍在；`attractions-check.html:213-217` | 通过 |
| 删除行程不影响收藏 | `favorites-check.html:229-239`：删除模拟行程后收藏仍在且无新增写入；`favorites-check.html:203-207` 修改换乘时间重算后仍在 | 通过（合成行程删除） |
| 不自动保存/不重算铁路 | `favorites-check.html:168,200`：预览与加入后 `rail`/`saves` 不变；`app.js:1890-1908` 不调用 `edited()`/`recalculate()` | 通过 |

### 3.4 20261219-08 追加分页中断已加载行的详情核验

- 实现：`favorites.js:181-187` 只在 `!after`（首屏/筛选/刷新）时 abort 并新建 `page`；`after` 追加复用同一 `page`，不替换已加载行。`verify` 使用 `page.signal`（`favorites.js:237`），并在回包后检查 `signal.aborted`、`row.isConnected`、`dialog.open` 和 `states.saved`（`favorites.js:239-240`）。
- 测试：`favorites-check.html:358-366` 在首行详情挂起时点击“加载更多”，等三行出现后释放首行详情，断言首行显示地址。页面 PASS。
- 结论：通过。未发现 P1/P2。说明：测试 mock 的详情请求不响应 abort，回包后由 `verify` 守卫丢弃；代码同时有 `page.abort()` 路径，但该测试主要证明“追加不打断在途详情”。

### 3.5 20261219-10 收藏整页夹具主动退出超时

- 实现/夹具：`favorites-check.html:83,92` 对 `/api/me/` 的 204 与 `/api/auth/logout` 的 204 使用 `frame.contentWindow.Response`，使空体解析抛出的 `SyntaxError` 与 iframe 的 `instanceof SyntaxError` 同源；生产 `api.js:201-204` 的 204 处理未改动。
- 测试：`favorites-check.html:241-254` 打开退出表单，检查表单有效、注册 iframe `unhandledrejection` 监听，提交后等入口变“登录”，断言列表清空且账号收藏保留。
- 结果：favorites-check PASS；CDP 未捕获 `Runtime.exceptionThrown`。结论：通过。未发现生产逻辑改动；这是夹具上下文修复，符合 19-10 描述。

### 3.6 20261219-09 收藏预览与迟到详情处理（进行中，不作通过结论）

观察：

- 预览 A 后取消 B 不误关 A：`favorites.js:10-16` 的 `previewId` 匹配；`favorites.js:264-268` 只有 `preview()` 成功才记录 `previewId`；`favorites-check.html:378-385` 直接断言取消 B 后 `preview.poiId === A`。通过。
- 迟到详情防护：`favorites.js:28-42` 会话代次；`favorites.js:236-248` 取消信号、行连接、弹窗状态、`states.saved`、`fresh.poiId/cityId`、`usable` 多重校验；`favorites-check.html:399-419` 覆盖“确认加入”详情挂起后切换筛选/关闭弹窗的迟到详情，断言未加入。
- 预览与停留互不影响：`attractions-check.html:210-217`；`favorites-check.html:165-168`；`favorites-check.html:208-214` 切账号关闭个人预览但保留已选图钉。
- 仍缺的直接断言/缺口：
  1. 详情在途时取消**同一**收藏，随后详情返回，`states.saved` 守卫（`favorites.js:240`）没有被直接测试；这是台账“缺迟到详情直接断言”最可能指向的场景。
  2. 会话切换/账号切换后迟到详情不写回：F 覆盖了迟到状态与迟到翻页，未覆盖迟到详情；账号切换的 detail 请求由 `setAccount` → `resetList` → `page.abort()` 处理，但无直接断言。
  3. 详情在途时收藏被另一标签页取消、或同一 item 取消后重新收藏，再返回旧详情：未覆盖。
  4. `previewId` 在通过地图弹窗自身“关闭”按钮关闭预览时不会由 `favorites.js` 清除（`attractions.js:271-275` 只清 `attractions.preview`）；当前无越权或误关证据，属于状态卫生缺口。
- 结论：19-09 仍为“进行中”，本审核不作通过结论，也不计入本批通过项。

## 4. 缺陷清单

未发现 P1/P2 级功能缺陷。以下为 P3 观察（不阻断本批通过项，建议后续修复或由协调方确认）：

### P3-1 从收藏夹加入停留未沿用现有加入动作的活动上下文

- 位置：`src/frontend/attractions.js:284-294`（`addToStay`）对比 `src/frontend/attractions.js:90-100,127-135`（`choose`/`edit`）。
- 复现：同城有两个停留，当前活动停留为第 1 个；打开收藏夹，选择第 2 个停留并“确认加入”，随后不先点开第 2 个停留，直接向 AI 发相对指令（如“移除它/第二个”）。
- 实际：`addToStay` 只 `interrupt()`，不调用 `choose(s)`；`active` 仍是第 1 个停留，`temporary` AI 临时停留不清空，`preview` 也不清空，`s.retry` 未清。
- 期望：与 `edit`/`choose` 一致，目标停留成为活动停留，清空临时停留/预览，避免后续相对引用落到旧上下文。
- 证据：代码对比；`attractions-check.html:213-214` 只断言已选数量/去重，未断言 `active`；F 集成未覆盖加入后的 AI 相对指令。
- 严重度：P3（上下文一致性；不改变本次加入目标本身，显式“移除第 N 站”仍可工作）。

### P3-2 收藏请求 401 后只置“重新登录”，不自动弹出登录提示

- 位置：`src/frontend/favorites.js:36-40`、`src/frontend/auth.js:160-164`；对比既有 `recovery.expired` 路径 `src/frontend/auth.js:11-16`（会调用 `showLogin()`）。
- 复现：登录后使会话过期（或在另一标签退出），点击卡片“收藏”或打开收藏夹。
- 实际：请求 401，`send` 调 `setAccount(undefined)` 并调 `expired()` → `expireSession()`；账号入口变为“重新登录”，但登录对话框不自动打开，用户需要再点一次。
- 期望：与既有受保护动作的 401 恢复一致，或至少给出明确的登录提示；匿名点击已有 `showLogin`。
- 证据：`favorites-check.html:474-476` 只断言 `expiry === 1`，未断言登录对话框；代码路径明确。
- 严重度：P3（可用但反馈弱；下一次点击会走 `login()`）。

### P3-3 首次身份检查期间收藏入口可点击并可能误开登录框

- 位置：`src/frontend/index.html:56`（`#my-favorites` 初始未禁用）、`src/frontend/favorites.js:167-172`、`src/frontend/auth.js:67-69,154`。
- 复现：页面加载后、`/api/auth/session` 尚未返回时立即点击“景点收藏夹”。
- 实际：`favorites.session` 仍为空，入口直接调用 `login()` → `accountUi.showLogin()`；已登录用户可能被弹出登录对话框。账号入口 `#account-entry` 此时是禁用/“检查登录…”态，但收藏入口没有等待。
- 期望：首次身份检查期间禁用/显示加载态，或等待 `accountUi.ready` 后再决定是否提示登录。
- 证据：代码路径；F 的集成测试等待 `#account-entry` 为 A 后才点击，未覆盖慢会话检查。
- 严重度：P3（竞态；快速网络下不易触发）。

### P3-4 列表行“取消收藏”按钮的 `aria-pressed` 语义

- 位置：`src/frontend/favorites.js:51-52,291`。
- 复现：收藏列表打开时，通过另一入口或状态重读使同一 `poiId` 的共享状态变为 `saved=false`（例如另一标签取消）；列表行按钮仍为“取消收藏”，`aria-pressed` 随状态变为 false，点击只走 `refreshList()`。
- 实际：列表动作按钮被当作切换按钮暴露给辅助技术；行内容在刷新前仍显示已收藏项。
- 期望：列表“取消收藏”不应使用 `aria-pressed` 切换语义；关系失效后行应移除或明确显示未收藏。
- 证据：代码路径；F 未覆盖此竞态；功能上点击会自愈，未发现数据错误。
- 严重度：P3。

## 5. 验收口径冲突/待协调方确认

**主动退出清空已选停留，与 18-11 验收字面“退出…不清空停留已选”不一致。**

- 验收依据：`tasks/20261218-tasks.md:289`（18-11 验收“退出清理列表和专属预览，不清空停留已选”）。
- 设计依据：`docs/design/attraction-favorites.md:15` 明确写“退出或切换账号时关闭个人详情、清空收藏列表和标记、取消未决请求。迟到响应按账号会话代次丢弃。其他来源的行程标记按原规则处理。”
- 既有退出流程：`src/frontend/auth.js:129-131` 在 `!loggingIn` 时调用 `discardChanges()`；`src/frontend/app.js:1926` 传入 `discardAccountWorkspace`；`src/frontend/app.js:1854-1872` 会 `trips.clear()`、清空 `nodes` 并重算，因此已选停留随工作区一起清空。
- 现有测试：`favorites-check.html:208-214` 的跨标签账号切换不调用 `discardChanges`，所以已选图钉保留；`favorites-check.html:240-254` 的主动退出测试当时没有停留，只断言收藏列表清空和账号收藏保留。因此“退出时保留已选停留”没有直接证据。
- 复现：登录账号 A，创建含已选景点的行程并打开其停留，点击账号入口执行退出登录。实际：`auth.js:129-131` 调 `discardChanges()` → `app.js:1854-1872` 清空 `trips`/`nodes` 并重算，已选景点、停留图钉与停留上下文消失；收藏列表也被清空。期望（按 18-11 验收字面）：只清收藏列表/专属预览，保留已选停留。
- 判断：收藏模块自身的 `setAccount(undefined)`（`favorites.js:18-26`）确实只清收藏列表/预览、不触碰 `attractions.selected`，符合“收藏清理不误伤停留”的设计；但应用层的主动退出按既有规则清空整个工作区。若把 18-11 的“退出…不清空停留已选”按字面解释为主动退出也必须保留停留，则当前实现不满足；若按设计“其他来源的行程标记按原规则处理”豁免，则属于既有规则而非收藏回归。
- 建议：由协调方/决策 agent 明确采用哪一种口径；若要求退出保留停留，需要另立缺陷/任务并评估账号隔离影响（当前 `discardAccountWorkspace` 还承担“不把旧账号行程带入新账号”的职责）。本报告不单方面要求改生产代码。

## 6. 证据不足与未覆盖项

- 真实高德、真实模型、真实地图、真实收藏后端：未调用；F 的 API 全部为同源合成响应，真实收藏默认 503 的成功链未验证。
- 真实登录/Session、真实行程数据库、生产迁移升级、跨设备恢复：未验证；F 的账号与行程是合成的，D/J 证据由其他 review 上下文核对，R4 未重跑。
- 实际 `REQUEST_TIMEOUT` 分支：F 用“响应丢失”模拟未知结果并重读；代码分支等价，但未直接等待真实 10 秒超时。
- AI 对话/临时停留卡片上的收藏按钮：`attractions.js:140-158` 复用了带收藏按钮的 `detail`，`app.js:113-119` 在 `cityId` 缺失时按城市名回退；F 只测试路线停留卡片，未测试 AI 对话卡片或临时停留的 `cityId` 回退。
- 卡片→列表方向的取消同步：F 只直接断言列表→卡片；卡片取消后列表打开时的刷新由 `favorites.js:120,174-179` 保证，未直接断言。
- 失败取消保留旧状态：F 只测失败新增（409）；代码 `favorites.js:124` 对取消也恢复 `saved=true`，但无直接测试。
- 退出时保留已选停留：见 §5；测试未覆盖主动退出且有停留的场景。
- 19-09：`saved` 守卫的直接断言、账号切换后的迟到详情、取消同一收藏后的迟到详情未覆盖（§3.6）。
- 移动端/窄屏、视觉布局、完整键盘导航、`favorites.css` 媒体查询的实际观感：未做视觉/设备验证；仅验证 DOM 行为与筛选焦点。
- 前端控制台：CDP 只发现 `favicon.ico` 404；未发现 JS 异常。未验证其他浏览器引擎。

## 7. 对 20261219-04 验收矩阵第 7、9、10、11、12 组的核对

依据为 [19-04 最终版矩阵](../tasks/20261219-tasks.md#20261219-04)（`tasks/20261219-tasks.md:136-149`）与本次独立运行的 A/S/F 页面。表中“F/A/S”均为本次实际运行的页面输出 PASS；D/J 为其他上下文证据，R4 未重跑。

| 组 | 矩阵标记（最终版） | 本次可核对证据 | 结论/缺口 |
| --- | --- | --- | --- |
| 7 | A、A/S、A/S、A | A（`attractions-check.html`）PASS：地图查看、加入/移除、图钉计数、同城与换批、折叠/恢复、铁路增量 0；S（`stay-integration-check.html?offline=…`）PASS：南京全城/偏好/换批/同城；F 只补充 11.1 收藏预览（`favorites-check.html:165-168`） | 第 7 组是停留/地图基础能力，A/S 证据充分；没有把收藏专属预览误算进第 7 组。无缺口（移动端/真实地图除外）。 |
| 9 | F、D/F、F、F | F PASS：卡片切换（`favorites-check.html:159-163`）、同键锁定/一次写入（`344-349`）、双入口取消（`434-436`）、失败/重读/503（`340-349,470-476`）；D 为 48 后端并发/时间证据，R4 未重跑 | 9.1/9.3/9.4 的 F 证据支持矩阵；缺口：9.4 未直接测真实超时（用丢失响应覆盖同一分支）；9.3 卡片→列表方向未直接断言；9.2 的 D 不在 R4 范围。 |
| 10 | F、F、F、F | F PASS：无行程空态（`337-338,224-228`）、两城分页/筛选/计数/游标重置（`355-371`）、按需详情/失效取消（`356-357,372-377,439-440`）、双空态（`337-338,434-436`）、名称城市类别地址（`137-144`） | 矩阵的 F 标记有直接证据支持；筛选选项上的城市计数文本未单独断言（`favorites.js:204-207` 有实现）。 |
| 11 | F、F、F、F | F PASS：仅预览不加入/不保存（`165-168`）、另一行程与第二次同城明确选择（`175-185`）、无匹配/重复加入/慢详情（`386-390,399-419,425-430`）、取消不移除/删除行程保留（`188-200,229-239`）；A PASS 补模块级 `previewFavorite`/`addToStay`（`attractions-check.html:210-217`） | 11.1/11.3/11.4 有证据；缺口：11.2 的“应用层选择后改线”只在 F 独立页用 mock `version++` 验证（`420-424`），真实 `app.js:1892-1896` 复核路径为代码级；11.4 的“加入停留不自动收藏”没有用非收藏项目的直接断言；11.3“不伪造当前候选/不放松旧列表保护”为代码级。 |
| 12 | F/D、F/D、F/D、F/J | F PASS：重载/重登（`224-228,215-221`）、切第二趟/改换乘/删除模拟行程（`169-174,203-207,229-239`）、跨标签切账号清预览保留已选/主动退出清列表（`208-214,240-254`）、匿名不误报（`331-336,474-476`）；D/J 为其他上下文证据，R4 未重跑 | 12.1/12.2 的 F 为合成刷新/重登与合成行程，不代表真实登录/数据库端到端（台账亦已注明）；12.3 的主动退出保留已选停留未证明，且与 §5 口径冲突；12.4 的匿名登录对话框未直接断言（模块调用 `login()` 已断言）。 |

总体：最终矩阵第 7、9、10、11、12 组的 F/A/S 标记基本能由当前工作区页面和断言支持；D/J 不应被 R4 当作已独立复核。矩阵自带的“各格仅限合成范围，非线上质量、许可或独立审核结论”是必要的限制说明。建议在协调方回填时保留上述缺口，不把 F 的合成通过扩大为真实服务通过。

## 8. 任务结论

| 任务 | 结论 | 依据 |
| --- | --- | --- |
| 20261218-11 收藏状态与账号生命周期 | **通过**（附 §5 主动退出/已选停留验收口径待协调方确认；若按字面验收执行则该项不能视为满足） | 匿名提示、失败保留、丢失响应重读、同键锁定、切账号迟到丢弃、20+4 批查、退出清列表/预览、跨标签切换保留已选均有代码与 F 直接证据；真实超时分支未直接测；401 不自动弹登录框为 P3。 |
| 20261219-02 收藏按钮与个人中心列表 | **通过** | 卡片切换、独立入口无行程、总数/筛选数、城市/游标分页、筛选重置游标、双空态、四字段、失效仅取消、删末项与焦点均有 F 直接断言；P3 见 §4；部分方向为代码级/未直接断言（§6）。 |
| 20261219-03 从收藏夹定位及加入指定停留 | **通过** | 仅预览不加入/不保存、目标行程与同城第二次停留、无匹配、重复加入、慢详情核验、版本拒绝（mock）、取消不移除、删除行程保留、无新写接口均有 F/A 证据；应用层改线复核、加入不收藏、不伪造候选为代码级或证据不足；P3-1。 |
| 20261219-08 追加分页中断已加载行的详情核验 | **通过** | `favorites.js:181-187,237,239` 与 `favorites-check.html:358-366` 直接覆盖；页面 PASS。 |
| 20261219-10 收藏整页夹具主动退出超时 | **通过** | `favorites-check.html:83,92` 使用 iframe 上下文 Response；`favorites-check.html:241-254` 退出表单有效、无未处理拒绝、入口变登录；页面 PASS；生产逻辑未改。 |
| 20261219-09 收藏预览与迟到详情处理 | **不具备审核条件/不作通过**（台账为“进行中”） | 预览 `previewId` 匹配与部分迟到详情已实现并有 F 证据；缺 `saved` 守卫、账号切换迟到详情等直接断言；按 lead 指令不计入本批通过项。 |

## 9. 审核边界与后续

- 本报告为独立 review 结论，不替代用户最终验收，也不替代 R1/R2/R3 对其余任务/后端的审核。
- 未修改 `tasks/20261219-tasks.md`、`handoff/README.md` 或其他共享文件；任务状态与交接索引由协调方回填。
- 未执行任何提交、推送、分支操作或工作区清理。
- 建议协调方优先处理 §5 的验收口径冲突，并决定是否将 §4 的 P3 登记为后续缺陷；19-09 继续由开发补齐迟到详情直接断言后再审。
