# 20261218-09 / 20261219-01 / 20261219-07 推荐前端独立审核（R2）

- 日期/时区：2026-12-19 / Asia/Shanghai；实际执行约 14:34–15:06。
- 关联任务：[tasks/20261218-tasks.md#20261218-09](../tasks/20261218-tasks.md#20261218-09)、[tasks/20261219-tasks.md#20261219-01](../tasks/20261219-tasks.md#20261219-01)、[tasks/20261219-tasks.md#20261219-07](../tasks/20261219-tasks.md#20261219-07)、[tasks/20261219-tasks.md#20261219-04](../tasks/20261219-tasks.md#20261219-04)、[tasks/20261219-tasks.md#20261219-05](../tasks/20261219-tasks.md#20261219-05)。
- 交出角色 → 接收角色/上下文：review（R2，未参与本批产出编写）→ 协调方（lead）/后续开发与复审。
- 授权与范围依据：用户 2026-12-19 审核启动与分配（R2）；[AGENTS.md](../AGENTS.md) §2.3、§5；[handoff/README.md](README.md) §3；[frontend-spec.md](../docs/design/frontend-spec.md) §8.3、[attraction-recommendation.md](../docs/design/attraction-recommendation.md)、[stay-attractions.md](../docs/design/stay-attractions.md)、[feature-list.md](../docs/design/feature-list.md) 的 FR-POI-11、FR-REC-01～07；[20261218-tasks.md](../tasks/20261218-tasks.md) 方向一、方向二；[20261219-tasks.md](../tasks/20261219-tasks.md) 19-01、19-04、19-07；[20261219-04-attractions.md](20261219-04-attractions.md)。
- 审核方式：只读审核工作区；未修改生产代码、测试、设计或任务台账；未 `git add/commit/push`、未切分支、未清理工作区；未调用真实高德、真实模型或真实地图服务；未新增依赖。工作区内只新增本报告文件，测试临时文件已清理。
- 审核期间并发变化：R1、R3（随后 R4）报告与协调方对共享台账/索引的回填在本审核期间发生（14:50、15:00 等），`tasks/20261218-tasks.md`、`tasks/20261219-tasks.md`、`handoff/README.md` 的哈希与行号随之变化；本报告不修改这些文件。推荐前端源码与测试文件哈希在开工与写入时一致（见 §1.3）。

## 1. 工作区、审核范围与文件哈希

### 1.1 工作区

- 分支：`codex/attraction-optimization`；HEAD：`640c6f3de726ad0ab20b090ca00a6130ffbcf184`。
- 开工 `git status --porcelain=v1 -uall`：42 行（24 个已跟踪修改、18 个未跟踪）。`git diff --stat`：`24 files changed, 1244 insertions(+), 197 deletions(-)`；该统计不含未跟踪文件，本次实际审核以工作区文件为准，不能按 HEAD 单独重建。
- 开工未提交范围包含：`src/frontend/api.js`、`app.js`、`attractions.css`、`attractions.js`、`auth.js`、`index.html`，`tests/attractions-check.html`、`stay-integration-check.html`、`ai-turn-check.html`，以及后端推荐/收藏、设计文档、台账等；上述已跟踪文件有未提交修改，推荐/收藏相关新文件（如 `AttractionRecommendations.java`、`favorites/*`、`favorites.js`、`favorites-check.html`）为未跟踪、不在 HEAD。
- 写入报告时工作区增加了 `handoff/20261219-05-favorites-backend-review.md`、`handoff/20261219-05-recommendation-backend-review.md`（其他审核角色写入）和本报告；随后还出现 `handoff/20261219-05-favorites-frontend-review.md`（R4）。这些报告不属于 R2 产出。推荐前端文件哈希未变。
- 本审核未读取真实数据库、未启动 Spring Boot、未使用 18250 端口；使用临时静态端口 18421 和独立 Chrome profile，测试后已停止服务并删除临时文件。

### 1.2 审核范围

- **20261218-09**：模块折叠与停留状态恢复 1.1–1.4；`attractions.js` 的 `sync`/`paint`/`paintSlot`/`showBody`、`attractions.css`、`app.js` 的 `mountStaySlots` 接线；`attractions-check.html`、`stay-integration-check.html`。
- **20261219-01**：推荐卡片、换批与停留联动（5.1–5.4、6.1、6.4、7.1–7.4，以及 2/3/4/8 的前端展示）；`attractions.js` 的 `search`/`accept`/`handle`/`detail`/`candidates`、`api.js` 的 18 秒回合超时、`app.js` 的相关接线；`attractions-check.html`、`stay-integration-check.html`。
- **20261219-07**：AI 重试后候选同步断言失败的前端修复与夹具；`attractions.js` 的 body 保留（hidden）、`app.js` 的 forced 重试路径、`ai-turn-check.html` 的 `mode="retry-stay"` 场景。
- **19-04 矩阵**：第 1、2、5、6、7、8 组中与推荐前端有关的证据；后端 N/J 证据由 R1 负责，本报告只核对前端 A/S/F 及与前端展示有关的断言。
- **不在本报告结论内**：18-08 后端推荐（R1）、18-10/19-06 收藏后端（R3）、18-11/19-02/19-03/19-08/19-10 收藏前端与联调（R4）、19-04 完整联合回归、19-09（进行中）。本报告为核对契约只读了 `PlaceSearchController.java`、`AiAttractionTurnController.java`、`AttractionRecommendations.java` 的相关调用点与 R1 报告，不替代其审核。

### 1.3 文件哈希（SHA-256，审核时工作区）

| 文件 | SHA-256 |
| --- | --- |
| `src/frontend/attractions.js` | `E5A95754A5FB7E07B0C45FE5C85CD2F7EC31EA80F19D691604D341B05B12B1E5` |
| `src/frontend/attractions.css` | `DBF8C9BC4A8E4BA509FEF8294000C0294969EA844B1427666EBC3AF7B84A2B2E` |
| `src/frontend/api.js` | `E531C00EBA05BB283ACCA6D44EC4CEA8C430CEC0E2DC8C5B2B59E0495F95D21E` |
| `src/frontend/app.js` | `B07A62789C969EE54E7A74B35937EBA09150375DD2F82E752B034FB27F6BAC73` |
| `src/frontend/tests/attractions-check.html` | `6D139A373AC9F7A386F6A92F381E2F92E3A88447375DAE6B0906F9A78E67A752` |
| `src/frontend/tests/stay-integration-check.html` | `E5FA5D4B7973CACA07BF9B94F876042B2BE583AD5923AFBF1DDA0220A7522EF9` |
| `src/frontend/tests/ai-turn-check.html` | `565D7B5CB330B5B9380B834DCF044822E835B6F60157C89490C5451E97128DD9` |
| `src/frontend/tests/frontend-compat-check.html`（额外回归） | `0B3B5EF506431A3184645D420D41317A08710A4CA8E738FABDACA9FFC3FE8508` |
| `src/frontend/tests/map-sync-check.html`（额外回归） | `99391BC9B8A6409732236782F765D9CC3CE736AC422D10C20B5009DFFD576762` |
| `docs/design/frontend-spec.md` | `31C7EC77FB3C6398528F47F73D63992CE0A5EE88B5304759284C4F1D1D994C2E` |
| `docs/design/attraction-recommendation.md` | `B57E7F9E1FE8AAEEF94754B093D720B6F77BBD49CD90BC1C20B21EC53009D48F` |
| `docs/design/stay-attractions.md` | `315C87AE171EFEBEDAF5264A9352699C6E67EC90D58478BD4A03D31A084181F4` |
| `docs/design/feature-list.md` | `25874527672BF404B66BEBC935822DE2ECF128D57783B61DC538968DFEDADB09` |
| `handoff/20261219-04-attractions.md` | `EE0BCC5D47EA171479136198EBD738DB7DF9A7D8D4DF240AE7B24E335DF25FAD` |
| `tasks/20261218-tasks.md` | 开工 `DE5C5A38DA7C6D995FE8F3AE686BBFEB48832BA6744FCEC25B8736A7783A4E31`；写入时 `AB41851A1C2409091BA988408172B887047B0E1ABDD0AA9A7999D18157544F9E` |
| `tasks/20261219-tasks.md` | 开工 `04897D89BF50C43A4C24BCC277AE8E83CABEEC34ED620C55D57AE2DBCFEE6700`；写入时 `63E3833959667EDC4E3C6469B50937531FF8F3B1089F9F5C855B44D47E4A9954` |
| `handoff/README.md` | 开工 `234D3BFF352E87445533D78DC6F007B60F9EFF0F373C20DA32A37EF082587EAC`；写入时 `484B880B354734CE6D552DA5C890A8C14F003DCBE46775D2FEF26B3236D17A94` |

> 共享台账/索引的写入时哈希仅表示本报告写入时点；R1/R3 与协调方仍在更新，后续复核应以当时哈希为准。前端源码与测试的哈希在开工和写入时一致。

## 2. 实际执行的命令与结果

环境：Windows PowerShell 7；`python 3.13.5`；Chrome `159.0.8154.59`。测试全部使用本地静态页、合成数据或替身；未调用真实高德/模型/地图。

| 命令/操作 | 实际结果 |
| --- | --- |
| `git status --porcelain=v1 -uall`；`git diff --stat`；`git branch --show-current`；`git rev-parse HEAD` | 开工 42 行（24 修改、18 未跟踪）；`24 files changed, 1244 insertions(+), 197 deletions(-)`；分支 `codex/attraction-optimization`；HEAD `640c6f3…` |
| `Get-FileHash -Algorithm SHA256` 关键文件 | 见 §1.3；前端 9 个文件与 4 份设计哈希稳定 |
| `python -m http.server 18421 --bind 127.0.0.1 --directory src/frontend` | 启动成功，页面 200；测试后已停止（未使用 18250） |
| Chrome headless：`tests/attractions-check.html`，`--headless=new --disable-gpu --no-sandbox --virtual-time-budget=24000 --enable-logging=stderr --v=0 --dump-dom` | 退出 0；`<output>PASS</output>`；stderr 无 `ERROR:CONSOLE`/未捕获异常 |
| Chrome headless：`tests/stay-integration-check.html?offline=nanjing19final51`，`--virtual-time-budget=30000 --dump-dom` | 退出 0；输出 `PASS · 南京全城、历史文化排除商业街、三小时返站、折叠恢复、附近连续换批，新增铁路请求 0`；无控制台错误 |
| Chrome headless：`tests/ai-turn-check.html`（无参数；另试 `?retry=51`），`--virtual-time-budget=24000/60000/180000 --dump-dom` | 页面在 15 秒内已完成，但 `--dump-dom` 进程未退出（重试 90 秒/数分钟仍挂起）；改用 `--remote-debugging-port=9333` 独立 CDP 读取：`#result` = `通过：自然对话、分步补问、只读纠正、回合预算、状态与失败恢复、手动编辑、迟到回执、多趟续答、路线版本与默认换乘。`；iframe `#ai-status` 为 `completed`；`[data-stay]` 的 `.stay-body` `hidden=true`；stderr 无错误（75 条 `?trace` INFO，仅日志） |
| Chrome headless：`tests/frontend-compat-check.html`、`tests/map-sync-check.html`（无 live） | 均退出 0；分别输出 `PASS · 草稿、铁路查询、夹具、登录续办与账号隔离`、`PASS · 平移、惯性、连续缩放、视口标签、拖动与点击、行程清空、销毁与离线绘制`；无控制台错误 |
| CDP 键盘探针（`attractions-check.html` 的 `.stay-toggle`，真实 `Input.dispatchKeyEvent`） | `aria-expanded` 与 `body.hidden` 随 Enter、Space 切换；`document.activeElement` 保持在 toggle；`aria-controls` 能解析到 body；`aria-expanded` 初值 `false` |
| 清理 | 停止临时静态服务（PID 52900）和本次 review 的 headless Chrome（`r2-chrome*` profile）；删除临时 profile、脚本、DOM/错误日志与 `output/` 下本次临时文件；未触碰其他进程/文件 |

**关于 19-07 的查询参数**：`ai-turn-check.html` 只识别 `?trace`（第 12 行），没有 `retry` 参数处理；19-07 的重试场景是页面内联的 `mode = "retry-stay"`（第 575 行）和点击聊天内“重试”按钮。页面不读取该参数，`?retry=51` 不改变页面行为；其用途（如缓存规避）应由调用方说明，不能据此认为页面存在重试分支。本审核的无参数页面同样通过；未把“带参数才通过”作为结论。

## 3. 逐项验收核对

### 3.1 20261218-09 模块折叠与停留状态恢复（1.1–1.4）

| 验收点 | 结果 | 证据与说明 |
| --- | --- | --- |
| 1.1 整个「找景点」模块收起/展开 | 通过 | `attractions.js:191-225` 的 `paintSlot` 以 `.stay-toggle` 控制 `.stay-body`；A `attractions-check.html:98-103` 初始 `aria-expanded=false`、`body.hidden`，点击后展开；S `stay-integration-check.html:171-180` 折叠/展开均断言 `body.hidden` 与计数 |
| 1.1/1.2 标题、展开入口、已选数量；收起仅显示这些 | 通过 | `attractions.js:218` 标题 `城市 · 已选 N`，toggle 文本“找景点”与 CSS 方向图标；A:126 折叠后计数仍为“已选 2”、焦点回到 toggle；S:177 折叠后“已选 1” |
| 1.3 展开恢复列表、筛选条件、滚动位置 | 通过 | A:129 恢复 `body.scrollTop === 40`、2 个 `[data-poi]`、`calls` 未增；S:179 恢复 `scrollTop === 48`、`body.textContent` 相同、四个偏好标签仍在、`calls.length` 未增 |
| 1.4 折叠不影响已选景点与地图标记 | 通过 | A:127 `stays.pins()` 仍含 2 个 selected；S:177 折叠前后 pin 的 aria-label 串相同 |
| 折叠/恢复不发新请求 | 通过 | A:123-129 `calls === before`；S:175/180 `calls.length` 不变 |
| 异步回包不强制展开 | 通过 | A:137-140 在折叠期间释放响应，断言 `.stay-body.hidden`；`ai-turn-check.html:580-585` 对话结果后 `.stay-body.hidden` 为 true，展开后已有候选且不重查 |
| aria-expanded / aria-controls / 键盘 Enter、Space | 通过（独立验证） | A:100-103、126 断言 `aria-expanded` 与焦点；A 未派发真实键盘事件；本次 CDP 真实 Enter/Space 探针确认两者均切换 `aria-expanded` 与 `hidden`，焦点留在 toggle，`aria-controls` 解析到 body |
| 按行程对象/节点/城市隔离 | 通过 | `attractions.js:41,53-83` 的 `stayStates` 以 `getRoute().entry` 为 WeakMap 键、节点 id+cityId 匹配；A:146-174 跨行程隔离、删节点、改城、重排同节点保留 |
| 重排同节点保留、换城清理 | 通过 | A:157-161 重排后两节点已选与 `aria-expanded` 保留；A:171-174 改城后 pins 清空且 body 折叠 |
| 加载中折叠再展开 | 部分（未直接断言展开时） | A:137-140 覆盖“折叠期间加载/回包不展开”；代码 `attractions.js:209-212` 用 `firstOpen && !s.loading` 防止加载中展开再次查询，但页面未在请求未完成时执行“再展开”断言 |
| 旧版本/旧节点在途丢弃 | 部分（代码通过） | A:162-170 删除节点后释放迟到响应；同节点 `version++` 时在途请求未直接断言；`sync` 的 key 含 `version`，`interrupt()` 会 abort 并递增 generation（`attractions.js:46-62,351-354`） |
| 焦点：收起移回按钮 | 通过 | `attractions.js:202-213` 折叠时 `toggle.focus({preventScroll:true})`；A:126 断言 `document.activeElement === toggle`；CDP 键盘探针也保持焦点 |

**结论**：1.1–1.4 的实现与 A/S 证据一致，未发现 P1/P2 缺陷；R2-P3-03（内部重绘丢焦点）属于既有行为，见 §4。

### 3.2 20261219-01 推荐卡片、换批与停留联动

| 验收点 | 结果 | 证据与说明 |
| --- | --- | --- |
| 5.1 标题显示城市与模式 | 通过 | `attractions.js:166-171` 标题 `title(s) + " · " + mode`；A:106/185/200 检查“热门推荐”“普通搜索”“个性化推荐”；S:155/158/183 检查“南京 · 热门推荐”“个性化推荐”“附近推荐” |
| 5.2 条件标签 | 通过（展示）；条件替换后的更新未断言 | `attractions.js:163-165` 生成 interests、排除、限时、返回标签；A:201 四项；S:164-169、191 四项；S 仅验证累计三轮后的展示，未覆盖纠正/移除条件后旧标签消失 |
| 5.3 名称、类别、地址、可用距离 | 通过 | `attractions.js:140-150`；A:108/188 检查“直线 120 米”；S:167-168 检查地址、类别、理由，:182 检查“直线 900 米” |
| 5.4 理由与核验项同序 | 展示通过；前端同序未直接断言 | `attractions.js:146,151` 用 `s.tips?.[i]` 按索引配对；`accept` 校验 tips 长度（`:427`）；A 夹具两项 `tips` 不同但只做子串检查（A:193），S 每页一项，未验证两项配对；后端 N 的 tips 同序由 R1 核对 |
| 6.1 推荐列表提供「换一批」 | 通过 | `attractions.js:170`；A:195 点击；S:184/187 连续点击 |
| 6.2 换一批保留城市、偏好、限制、中心、seen | 通过 | `attractions.js:300-303,338-373` 传 `current`；S:161-162 断言第三轮仍传 interests/exclude、不触发附近；S:186 断言 NEXT 的 `current.center` 与 `seen`；S:191 断言四标签与已选保留 |
| 6.3 优先未看过、末页耗尽 | 通过（前端请求与后端断言） | `attractions.js:329-333` 的 `seen` 保留；S:186/189 检查 `seen`、`page` 与 `!换一批`；A:194-197 空结果/耗尽；前端本身不做去重排序，交给服务端 |
| 6.4 指定地点附近与连续换批 | 通过 | `attractions.js:346-349` 的 NEARBY 传 `indices`；A:187-189 从候选“探索附近”并检查回退中心；S:181-186 附近、中心、900 米、NEXT 保留中心 |
| 7.1 地图查看/定位 | 通过 | A:109-111 候选图钉点击打开 popup、计数不变；S:276-279 第二项地图查看、preview pin 且未选 |
| 7.2 加入对应城市停留 | 通过 | A:112-120 popup 加入、count 1→2；S:156 路线卡片加入、count 1 |
| 7.3 移除并同步数量、图钉 | 通过（数量直接；移除后图钉数由 S 间接覆盖） | A:130-131 移除后 count 1；S:192-193 移除后 count 0 且铁路不变；S:309 在跨城移除后断言已选图钉数 2 |
| 7.4 重新推荐/换批/切换同城停留保留各自已选 | 部分（代码通过，前端证据不足） | `attractions.js:118-135` 的 selected 按 stay 保存，NEXT 不改 selected；S:191 验证单停留 NEXT 后 count 1；A:145-160 验证同城两停留计数、SUMMARY、重排保留；但 A 在“换一批”场景前已因改城清空该停留，未断言“一个停留 NEXT 时另一个同城停留的已选不变”，也未做“切走再切回”的显式保留断言 |
| 8.3 无更多匹配提示调整条件 | 通过（有重复提示 P3） | `attractions.js:175,436`；A:194-197 检查“没有更多匹配”与关闭“换一批”；S:189-190 检查 page 3 关闭入口；重复提示见 R2-P3-01 |
| 8.4 缺营业/交通/时长信息明确提示 | 通过 | S:170 检查“营业时间、交通和游览耗时未知”“无法保证游完或按时返站”；由服务端 reply 进入 `s.notice`（`attractions.js:436`） |
| 路线与对话同一结果 | 通过 | S:156-160 路线卡片与 `#ai-log` 同时出现“南京样例馆2”；两者共用 `s.list`/`s.tips`（`attractions.js:231,404-449`） |
| AI_LOCAL_ONLY 路线入口走普通 GET；全城省略中心；附近传确认中心 | 通过 | `attractions.js:357-363` 仅 403+AI_LOCAL_ONLY 回退；A:179-189 验证其他 403 不回退、全城 GET 无中心、附近 GET 传 POI；S 不涉及该分支；`api.js:466` 的 `attractions` 为普通 GET，`:467` 的 `attractionTurn` 为 18 秒 POST |
| 不重试服务端已降级请求 | 通过 | `attractions.js:357-367` 仅在 403 AI_LOCAL_ONLY 后 GET；A:190-193 `scenario="partial"`（`degraded:true`）检查 `gets` 仍为 2 |
| 旧响应/旧版本/旧节点丢弃 | 部分（代码通过） | `accept` 校验 `targetTrip/itineraryVersion/nodeId` 与 `requestId`（`attractions.js:404-411`）；A:162-170 删除节点后迟到响应不应用；同节点版本变化在途未直接断言；代码 `sync` 的 key 含 version、`interrupt()` abort |
| 加载中状态 | 部分（代码通过，正向文案/禁用未断言） | `search` 置 `s.loading` 并 `refresh`（`:343-350`），`handle` 置 loading 并 `paint`（`:509-520`）；`feedback` 显示“正在查找景点…”（`:180-183`），按钮以 `s.loading` 禁用（`:156,170,177`）；A 的加载中折叠场景间接覆盖，但未断言 loading 文案或 disabled |
| 纯景点操作不触发铁路重算/自动保存 | 通过 | S:149/193 以 `railCalls === baseline` 与车次 `G2` 断言；S 的 `stayFetch` 会把未知路径写入 `unexpected` 并抛错，最终 `check(!unexpected.length)` 会失败（S:194），自动保存会被检出；A 的 `api` 无铁路/保存接口 |
| 旧请求兼容、不绕过本机限制 | 通过 | A:179-189 区分 `FORBIDDEN` 与 `AI_LOCAL_ONLY`；`api.js:467` 18 秒超时；`search` 不在 503 等其他错误时 GET |

**依赖说明**：19-01 的端到端推荐链还依赖 18-08。R1 已把 18-08 退回（P2-01 多行 `message` 被 422 拒绝、P2-02 主查询失败后 NEXT 跳过第 1 页）；前端 `index.html` 的 `#ai-input` 是 textarea，`app.js` 的 `runAi` 直接把 `aiInput.value.trim()` 传给景点回合（`app.js:1391-1481,1755`），因此多行景点请求在当前工作区会失败。该缺陷属 R1 范围，本报告不重复计为 R2 缺陷，但 19-01 不能据此视为端到端完成。

**2/3/4/8 前端展示补充**：2 组由 A/S 验证默认全城、站台上下文不转成附近、标题/模式（2.1/2.3 前端）；2.2/2.4 的“代表性/独立景点优先”不在前端。3 组的“核验后才展示”由前端 `validList`/`accept` 守卫（`attractions.js:32-37,404-411`）体现，A/S 夹具均为已核验地点；前端未覆盖无效项。4 组由条件标签与路线/对话共享列表体现（5.2、路线与对话同一结果），A/S 覆盖累计三轮与四标签；条件替换/移除后的标签更新未断言。8 组的降级提示、耗尽提示、未知信息由 A/S 覆盖（8.3/8.4）；服务端已降级不重复 GET 由 A 的 `partial` 场景覆盖（8.1 前端侧）；8.2 的“未核验不展示”主要由后端过滤，前端只有 `validList` 守卫且无无效项用例。

### 3.3 20261219-07 AI 重试后候选同步断言失败

| 验收点 | 结果 | 证据与说明 |
| --- | --- | --- |
| 重试仅重试景点，铁路调用数不变 | 通过 | `ai-turn-check.html:569-579`：mixed 请求后记录 `previousCalls`，点击聊天内“重试”，断言 `previousCalls === railCalls`；页面结果通过 |
| 已有路线保留 | 通过 | 同处断言 `route().includes("G100")`；重试 forced 路径不进入 `/api/ai/intent` 或 `/api/ai/rail-turn`（`app.js:1391-1483`，`attractions.js:375-389,527-534`） |
| 候选同步到路线卡片 | 通过 | `ai-turn-check.html:578-579` 断言 `ui("[data-stay]").textContent.includes("测试景点")`；`attractions.js` 的 `accept` 更新 `s.list` 后 `handle` 调用 `refresh()` |
| 对话结果不强制展开路线卡片 | 通过 | `ai-turn-check.html:580-582` 断言 `.stay-body.hidden`；`accept` 不修改 `s.view.expanded` |
| 打开既有对话结果不重新查询 | 通过 | `ai-turn-check.html:583-585` 断言展开后 `[data-poi]` 存在、无“正在查找”、`attractionBody` 未变；`paintSlot` 保留 body（`attractions.js:191-225`） |
| 折叠内容以 hidden 保留，不销毁布局/焦点 | 通过（折叠层）；内部重绘丢焦点见 P3-03 | `.stay-body[hidden] { display:none }`（`attractions.css:28`）；折叠只切 `hidden` 与 `aria-expanded`，不重建 body（`attractions.js:184-190,202-213`）；A:124-126 断言折叠后焦点在 toggle |
| 无页面/浏览器错误 | 通过 | 本次 headless/CDP 未捕获 `ERROR:CONSOLE`、未捕获异常；`?trace` 的 75 条均为 INFO |

**关于修复点**：19-07 的修复是 `paintSlot` 保留 `.stay-body` 并以 `hidden` 隔离，而不是折叠时 `replaceChildren` 销毁整个 slot；`ai-turn-check.html` 新增的 hidden/不重查断言覆盖了该修复。`attractions-check.html` 的 A 测试还覆盖了折叠期间收到响应不展开。

## 4. 缺陷清单

P1：0 项；P2：0 项（R2 前端范围）；P3：3 项。另见“观察项”。

| 编号 | 严重度 | 位置 | 复现/实际/期望 | 证据 |
| --- | --- | --- | --- | --- |
| R2-P3-01 | P3 | `src/frontend/attractions.js:175,436`；对照 `src/backend/src/main/java/com/railflow/ai/AttractionRecommendations.java:205-206` | 服务端空结果 `reply` 已含“没有更多匹配，请调整条件。”时，前端 `s.notice` 显示该 `reply`，随后 `hasMore === false` 又追加同一行；A 的空结果夹具还同时显示“本批暂无匹配，请调整条件。”（`:436`）与“没有更多匹配，请调整条件。”（`:175`）。实际：耗尽提示重复；期望：只保留一条，并明确区分“本页空但可继续”与“已耗尽”。 | 代码静态核对；A `attractions-check.html:194-197` 的 `empty` 场景；S 的 reply 非空。 |
| R2-P3-02 | P3 | `src/frontend/attractions.js:163,166-167,313-315,332-335` | 当前列表有 `interests/timeLimitMinutes/returnStation` 但无 `exclude`，AI 端点返回 403 `AI_LOCAL_ONLY`，`basicSearch` 成功：标题显示“普通搜索”、notice 显示“未应用个性化偏好”，但 `.stay-tags` 仍按生效标签样式显示“历史文化/限时 180 分钟/返回 南京东”，没有“未应用”标记。实际：未生效条件与生效条件外观相同；期望：隐藏未应用标签或明确标注“未应用”，避免“按个性化结果呈现”。 | 代码静态核对；A `attractions-check.html:202-205` 只覆盖 `exclude` 无法保证时的拒绝，未覆盖非 `exclude` 回退。 |
| R2-P3-03 | P3 | `src/frontend/attractions.js:219,127-135,184-190` | 在展开的模块内点击“加入/移除”等触发 `refresh -> paint -> paintSlot -> body.replaceChildren`，被点击按钮及内部焦点被销毁；折叠/展开本身会把焦点移回 toggle（A:124-126 已验证），但每次数据重绘后内部焦点丢失。实际：键盘/辅助技术焦点回到 body 或丢失；期望：重绘后保留/恢复到对应操作按钮或列表项。 | 代码静态核对；A 的焦点断言只覆盖折叠；`ai-turn-check.html:580-585` 只断言 hidden/内容。该行为在旧 `paint()` 的整体 `replaceChildren` 中已存在，19-07 修复的是折叠层，非本次新引入。 |

**观察项（不计入缺陷，供协调方/后续决定）**

- 路线卡片对“对话发起”的失败只显示 `s.feedback`，不设置 `s.retry`（`attractions.js:527-534`），重试按钮只在 AI 消息内；路线 `search` 失败则设置 `s.retry`（`:367-370`）。若设计“重试在列表内反馈”要求路线卡片也有重试，需要决策方明确；当前 chat 内重试满足 19-07 的断言。
- `ai-turn-check.html` 没有 `?retry` 分支（只识别 `?trace`）；19-07 的重试是内联 `mode="retry-stay"`。台账中 `?retry=51` 的复测与无参数页面行为相同，建议后续证据写明参数用途，避免误以为存在重试开关。
- `attractions.js` 的 `basicSearch` 在非 `exclude` 回退时保留 `preferences`；若之后 AI 端点恢复、用户点“换一批”，服务端会按 `current.preferences` 继承这些此前未应用的偏好。当前没有对应测试，是否应在回退时清空未应用偏好需决策确认（与 P3-02 相关）。

## 5. 19-04 矩阵第 1、2、5、6、7、8 组前端证据核对

依据：当前 [20261219-tasks.md](../tasks/20261219-tasks.md) “12 月 19 日最终版主区复验”下的最终矩阵（审核期间协调方已按 R1 把 8.2 的 `N/J` 改为 `J`，并注明 2.2/2.4/4.3 仅部分支持；本报告按当前行核对）。N 为 `NanjingRecommendationTest`/`NanjingPlaces` 的双回环 HTTP 替身，J 为 Java 测试，A/S/F 为前端离线页；所有格仅限合成范围，不等于真实高德/模型或独立审核。

| 组 | 当前矩阵标记 | 前端相关格的核对 | 结论/缺口 |
| --- | --- | --- | --- |
| 1 | 1.1 A；1.2 A；1.3 S；1.4 A/S | 1.1 A：`aria-expanded`、折叠/展开、点击与焦点有断言；键盘 Enter/Space 未在 A 页面断言，本次 CDP 独立验证通过。1.2 A：折叠后计数与 body hidden 有断言。1.3 S：偏好标签、48px 滚动、内容恢复有断言。1.4 A/S：已选数与图钉保留有断言。 | 基本足以支持“合成范围内”的标记；建议在矩阵备注中区分“A 页面的点击断言”和“独立键盘验证”，或给 A 增加真实 key 事件/`aria-controls` 断言。A 的“加载中折叠/回包不展开”有断言，但“加载中展开不再查”未直接断言。 |
| 2 | 2.1 S；2.2 N；2.3 N/S；2.4 N | 2.1 S：路线卡片点击“找景点”、请求带当前城市、标题“南京 · 热门推荐/南京全城”有断言；A 也验证默认全城。2.3 N/S：S/A 验证有到达站仍 `attraction.station=false`、无 center、无“直线”；N 由后端支持站外候选。2.2/2.4 为 N，前端不覆盖“代表性”“独立景点优先”。 | 2.1、2.3 前端证据充分；2.2/2.4 仅靠 N，且 R1 已认定“代表性/独立景点优先”部分支持；前端不能补充这些后端结论。 |
| 5 | 5.1 S；5.2 S；5.3 S；5.4 N/S | 5.1 S：城市、热门/个性化/附近模式有断言。5.2 S：四项标签有断言（累计三轮）；条件纠正后旧标签消失未断言。5.3 S：名称、类别、地址、距离有断言。5.4 N/S：S 每页一项，只断言单条理由；A 两项夹具只做子串检查，未断言 `tips` 与 `items` 逐项配对。 | 5.1–5.3 充分；5.4 的“理由与核验项同序”在 N 侧有后端支持，但 S/A 前端证据不足以证明“前端渲染同序”；代码 `s.tips?.[i]` 正确，建议增加两项不同理由的逐项断言或明确由 N 覆盖、S 只证明展示。 |
| 6 | 6.1 S；6.2 S/J；6.3 S/J；6.4 S/N | 6.1 S：换一批按钮点击有断言。6.2 S：NEXT 保留中心、偏好标签、已选；S 检查 `current.center` 与 `seen`。6.3 S/J：S 检查 `page`、`seen`、第三页关闭入口；S 夹具每次返回新项，前端不独立过滤已见，去重由服务端 J 断言。6.4 S/N：附近中心、900 米、NEXT 保留中心有断言。 | 前端证据充分；S 的“900 米”与 N 的“1112 米”是不同夹具，矩阵已注明，不能相互替代。6.3 的“优先未见”由服务端 J 支持，S 只证明请求携带 `seen`。 |
| 7 | 7.1 A；7.2 A/S；7.3 A/S；7.4 A | 7.1 A：候选图钉点击、popup、计数不变；S 预览图钉。7.2 A/S：popup/路线卡片加入、计数。7.3 A/S：移除后计数；S:309 跨城移除后已选图钉数 2；A 未直接断言移除后的图钉数。7.4 A：A 覆盖同城两停留计数、SUMMARY、重排保留；S 覆盖单停留 NEXT 后 count 1；**没有**用例断言“一个停留点换一批时另一个同城停留的已选不变”，也没有“切走再切回”的显式断言。 | 7.1–7.3 基本充分（7.3 的“移除后图钉数”建议补 A 的直接断言）；**7.4 的“换批及同城多停留隔离”证据不足**：A 的“换批隔离”标签没有对应断言，S 只覆盖单停留。代码按 stay 保存 `selected`、NEXT 不改 selected，静态核对正确；矩阵应把该格降为部分支持，或补“同城两停留 + 其中一个 NEXT + 另一个保留”的断言。 |
| 8 | 8.1 J；8.2 J；8.3 A/S；8.4 N/S | 8.1 J：后端模型失败降级一次；前端 A:190-193 的 `partial` 场景验证服务端已降级时不重复 GET，但矩阵 8.1 只列 J。8.2 J（已按 R1 修正）：后端丢弃未核验项；前端 `validList` 守卫（`attractions.js:32-37`）会拒绝缺 ID/名称/坐标/城市不符的列表，但 A/S 无无效项用例。8.3 A/S：A 空结果“没有更多匹配”、S 第三页关闭入口；有重复提示 P3-01。8.4 N/S：S 断言未知信息与不保证返站。 | 8.3/8.4 充分；8.1/8.2 主要是后端 J，前端只验证了“服务端降级不重复 GET”（A:193）和防御性 `validList` 代码；建议矩阵在 8.1 备注 A 的“不重复 GET”证据，8.2 增加前端无效项用例或明确仅由 J 覆盖。8.2 的 `N` 已由 R1 指出不成立，当前改为 `J` 正确。 |

**矩阵总体结论**：第 1、5、6、7、8 组的前端 A/S 证据大部分成立，但以下四处需要限定或补证，不能按“全部已覆盖”理解：
1. 第 1 组 1.1 的键盘 Enter/Space 与 `aria-controls` 不在 A 页面断言（本次独立验证通过）。
2. 第 5 组 5.4 的“前端理由与核验项逐项同序”未由 A/S 直接断言（代码与后端 N 支持）。
3. 第 7 组 7.4 的“换批 + 同城多停留隔离”没有直接断言（A 只覆盖同城/重排，S 只覆盖单停留 NEXT）。
4. 第 2 组 2.2/2.4 与第 8 组 8.1/8.2 的后端结论依赖 N/J，R1 已对 2.2/2.4 的“部分支持”和 8.2 的 N 标注作出修正；前端不补充这些后端结论。

**跨角色依赖**：R1 报告已给出 18-08 退回（R1-P2-01 多行消息 422、R1-P2-02 主查询失败后 NEXT 跳过第 1 页）及 R1-P3 等；这些是 19-01 端到端推荐链的阻塞项，不由本报告重新判定。R3 已给出 18-10/19-06 的收藏后端结论，R4 的收藏前端/联调不在本报告范围。

## 6. 未覆盖/未验证

- **真实外部服务**：未调用真实高德、真实模型、真实地图；A/S/ai-turn-check 均使用合成数据或替身，不能证明真实 POI 字段、真实模型理由、真实限流/配额、真实 18 秒超时下的表现。
- **真实前后端联调**：未启动 Spring Boot `web` 应用，未通过真实 HTTP 跑推荐回合；S 的 live 分支（调用真实高德/模型）未运行，只运行 `?offline`；R1 指出的后端 P2/P3 未修复，端到端链路未闭合。
- **真实浏览器/设备**：仅在 headless Chrome 159 上运行；未测移动端、窄屏、触摸、真实键盘设备、屏幕阅读器；真实键盘 Enter/Space 仅用 CDP 在 attractions-check 页面探针验证，不是完整无障碍审计。
- **ai-turn-check 的 `--dump-dom` 工具问题**：页面结果已由 CDP 读取为通过，但 `--dump-dom` 进程未退出；未进一步定位是 Chrome headless/虚拟时间还是页面 pending timer 导致，未将其当作页面失败。
- **未直接断言的场景**：同节点版本变化时在途请求丢弃；加载中“展开”不重查；loading 文案与按钮 disabled 的正向断言；A 页面的 `aria-controls`/Enter/Space；A 的两项理由逐项配对；7.4 的“换批 + 同城多停留”和“切走再切回”；AI_LOCAL_ONLY 回退中非 exclude 偏好的标签/后续 NEXT；8.2 前端收到无效地点时的展示；路线卡片对对话失败的卡片内重试。
- **收藏相关**：`attractions.js` 的 `favoriteButton` 挂载点、`previewFavorite`/`closeFavoritePreview`/`addToStay` 的收藏接入由 R4 的 F 页与 19-03 覆盖；本报告只核对了 A 中的收藏预览/加入/去重/城市校验，不替代 R4。
- **后端范围**：18-08 的 N/J 证据、19-14/19-15 修复、19-04 完整矩阵、19-09 均不在本报告结论内。

## 7. 结论

- **20261218-09 模块折叠与停留状态恢复：通过。** 1.1–1.4 的收起/展开、标题/入口/已选数、`aria-expanded`、键盘 Enter/Space（独立 CDP 验证）、列表/筛选/滚动恢复、已选/图钉保留、折叠/恢复不重查、异步回包不展开、按行程对象/节点/城市隔离均有代码与 A/S 证据；A、S 页面通过且无控制台错误。R2-P3-03 是既有内部重绘焦点问题，不阻断本项。
- **20261219-01 推荐卡片、换批与停留联动：通过（仅 19-01 前端实现范围）；整条推荐链不具备完整通过条件。** 5.1–5.4、6.1、6.4、7.1–7.4 及 2/3/4/8 的前端展示由 A/S 与代码支持，无 R2 P1/P2；R2-P3-01（耗尽提示重复）、R2-P3-02（回退标签未标未应用）为 P3。19-01 依赖的 18-08 已由 R1 退回（2 项 P2），多行景点消息与 NEXT 页码问题会影响端到端验收；19-01 的前端通过不等于推荐功能可交付，需等 18-08 修复并复审。
- **20261219-07 AI 重试后候选同步断言失败：通过。** `ai-turn-check` 页面结果通过：仅重试景点时 `railCalls` 不变、G100 路线保留、候选同步、对话结果不强制展开、展开既有结果不重查、`.stay-body` 以 `hidden` 保留。折叠层焦点由 A 与独立键盘探针覆盖；19-07 页面自身未直接断言焦点，记为未覆盖项而非缺陷。

## 8. 待处理与下一步

1. **R2-P3-01/P3-02/P3-03**：建议在后续小修中处理；均不阻断本批 18-09/19-01/19-07 的前端通过，但应在台账保留。
2. **19-04 矩阵**：建议将 7.4 标为部分支持并补“同城多停留 + NEXT”断言；5.4 明确区分“后端 tips 同序”与“前端渲染同序”；1.1 备注键盘验证来源；8.1 备注 A 的“服务端降级不重复 GET”；8.2 保持 R1 修正后的 `J`。
3. **依赖**：19-01 的端到端验收等待 18-08 的 R1-P2-01/P2-02 修复与复审；19-14/19-15 已登记，未在本报告处理。19-04 仍为进行中，不据本报告报告全部交付。
4. **未决语义**：R2-P3-02 的“未应用偏好”呈现方式、观察项中“路线卡片是否也要对对话失败提供重试”、以及 `basicSearch` 回退时是否清空未应用偏好，建议由决策方确认；本报告不改变业务规则。
5. 本审核未修改任何生产代码、测试、设计或台账；报告返回后由协调方按 AGENTS.md §2.5 回填状态、安排提交与后续复审。

## 9. 审核边界

本报告由未参与 18-09、19-01、19-07 编写的独立 review 上下文完成；只读审核工作区并运行本地静态页/离线替身，未修改生产代码、测试、设计或任务台账，未 `git add/commit/push`、未切分支、未清理工作区，未调用真实高德/模型/地图，未新增依赖。测试使用临时端口 18421 与独立 Chrome profile，已停止并清理；未占用 18250。报告只对 §1.3 列出的前端/设计/交接哈希负责；共享台账与 handoff 索引在审核期间被其他角色并发更新，后续复核需按当时文件重新核对。后端 18-08、收藏 R3/R4、19-04 完整回归与 19-09 的结论以各自报告/台账为准。
