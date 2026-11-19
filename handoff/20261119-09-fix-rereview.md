# 20261119-09 06/07/08 修复与 01/03 重跑独立复审

- 日期/时区：2026-11-19 / Asia/Shanghai（约 17:55–18:20）
- 关联任务：[20261119-06](../tasks/20261119-tasks.md#20261119-06)、[07](../tasks/20261119-tasks.md#20261119-07)、[08](../tasks/20261119-tasks.md#20261119-08)、[01](../tasks/20261119-tasks.md#20261119-01)、[03](../tasks/20261119-tasks.md#20261119-03)；接续 [04 审核报告](20261119-04-mvp-review.md)、[06 缺陷修复交接](20261119-06-defect-fixes.md)
- 角色与独立性：未参与本轮 06/07/08 修复与 01/03 重跑的独立 review 上下文；只读源码/数据库，未改生产代码、契约或 active 数据（仅修正台账结构，见 §4）。
- 受审基线：`main / 329dfd1` + 未提交修复；`src/` 75 个文件聚合 SHA-256 `54FF46EEB0727357911613E85C865258F28C5B6DB30F1A4D49ED2F669DC4B004`。
- 依据：04 报告的三项缺陷、06 缺陷修复交接、[MVP-C1.2](../docs/design/mvp-contract.md)、功能清单 16 项。

## 1. 结论

| 任务 | 结论 | 依据摘要 |
| --- | --- | --- |
| 20261119-06（P2） | **通过** | `?dev=1` 独立实测进入 fixture：`data-api-mode=fixture`、夹具徽标可见、摘要 `dev-fixture`、夹具深链 1 车次/4 点轨迹；live 深链仍 `live`、168 条、224 点。 |
| 20261119-07（P3） | **通过** | 重试恢复后 `#map-canvas` 无 `pointerdown/wheel` 监听、`window` 无 `pointermove/pointerup`、class 无 `offline`、overlay 重绘。 |
| 20261119-08（P3） | **通过** | 44/44 单测；隔离表全小写允许值 exit 4 `SCHEMA_NOT_READY` 且不登记；窄集合/`OR 1=1`/latin1/MyISAM 仍拒绝；正常结构与真实 dev/test 库 `SCHEMA_READY`、指针 1/5 不变。 |
| 20261119-01 | **通过** | 04 的主链路结论仍成立，夹具入口已修复并独立复测；README §2/§6 与实现一致。 |
| 20261119-03 | **通过** | 重跑证据时间 16:16–16:21 晚于最后代码修改 16:14–16:15；交接已更正并标注取代关系；16 项矩阵与主链路抽样复核一致。 |

01/02/03/05 与 06–08 全部闭合；MVP 16 项的独立审核完成，余下为用户最终验收与 04 报告已登记的未覆盖项。

## 2. 独立验证

### 2.1 06：`?dev=1` 优先级

headless Chrome 157 渲染（当前 `src/frontend` 由 web 同源挂载）：

| URL | 结果 |
| --- | --- |
| `/?dev=1` | `data-api-mode=fixture`、`#fixture-badge` 可见、摘要“版本 dev-fixture · 开发夹具（非真实数据）” |
| `/?dev=1&from=NKH&to=AOH&date=2026-11-16&trip=dev-G7179` | 1 张夹具车次卡、几何 4 点、来源“开发夹具（?dev=1），不是真实轨迹” |
| `/?from=NKH&to=AOH&date=2026-11-16&trip=5l000G717920` | `data-api-mode=live`、徽标隐藏、168 条、224 点、来源 GTFS shapes.txt |

代码核对：`api.js` 为 `devFixture ? "fixture" : (explicitMode ?? "live")`；`config.example.js` 不再固定 `dataMode`。

### 2.2 07：底图恢复后的适配器清理

CDP `DOMDebugger.getEventListeners`（`?mapfail=1` 首屏降级 → 点击重试）：

| 时点 | `#map-canvas` class | canvas 监听 | window 监听 |
| --- | --- | --- | --- |
| 重试前 | `map-canvas offline` | `pointerdown=1, wheel=1` | `pointermove=1, pointerup=1, resize=2` |
| 重试后 | `map-canvas amap-container amap-ready` | 无 | `resize=1, scroll=1`（高德） |

恢复后 overlay 重绘、`© 高德地图`；`start()` 先 `adapter?.destroy?.()` 并移除 `offline` class，离线 `destroy()` 同步移除。

### 2.3 08：CHECK 字面值大小写

| 场景 | 实际 |
| --- | --- |
| 全小写允许值（`checking/importing/...`） | exit **4**、`SCHEMA_NOT_READY`，violations 列出期望大写集合；`review26_schema_version` 0 行 |
| 窄集合（仅 `CHECKING/IMPORTING`） | exit **4** |
| 全值 + `OR 1=1` | exit **4** |
| `stop_name` latin1 | exit **4** |
| 25 的 MyISAM/INT 反例 | exit **4** |
| 正常结构（首次/重复） | exit 0、`SCHEMA_READY` |
| 真实 dev / test 库 | exit 0、`SCHEMA_READY`、指针 1 / 5 不变 |

`mvn -o test` **44/44**（SchemaGuard 15、几何 9、CSV/字段 8、已知源异常 8、累计时刻 4）。

### 2.4 01/03：重跑证据与交接

- 代码最后修改：`api.js`/`config.example.js` 16:14:51、`map.js` 16:14:58、`SchemaGuard.java` 16:15:14；重跑证据 16:16:13–16:21:29，**晚于**最后代码修改。
- 03 交接顶部新增“修复接续（16:25）”指向 06 缺陷修复交接，原正文保留为 04 审核时历史；README 单测数与夹具说明已同步（44/15、`?dev=1` 优先）。
- 抽样复核：live 深链 168 条/224 点、G531/T297 与 04 结论一致；夹具深链与底图恢复独立复测通过。

## 3. 文档问题（review 已修正/提示）

- 台账 `tasks/20261119-tasks.md` 的 06 修复说明被误追加到 08 段，并重复出现两个 07、两个 08 标题；review 已把 06/07/08 修复说明归位并删除重复标题（不改内容与结论）。
- `src/backend/README.md` §10 的 27 行仍写“归一化…大小写…后比较 IN 允许值集合”，与 08 的“字面值大小写敏感”口径不一致；建议下次文档修订时把 27 行改为“归一化结构、字面值大小写敏感”。

## 4. 环境与副作用

- 未改生产代码、契约或 active 数据；未重建 jar（前端由同源静态目录实时提供，schema 用 `target/classes` 的探针执行）。
- 对 dev/test 各执行一次幂等 `schema`（`SCHEMA_READY`，指针 1/5 不变）；隔离 `review26_` 探针表已清理，复核无残留。
- dev 8080 / test 18080 仍为开发上下文启动的实例；未重启、未停止。
- 证据在 Git 忽略的 `output/`：`review29-dom-*.html`、`review28-cdp-listeners.ps1` 输出、`Review26Probe`（含 `schemaReal` 模式）。

## 5. 未覆盖

- 真实铁路走向的目视核对（本上下文无图像输入）；跨浏览器/真机移动端；并发/压力；C1.2 全量重导；18 故障注入；PS7 实机。
- 本轮只复审收敛后的 MVP，不据此批准课程全套交付或完整产品需求；最终验收由用户保留。
