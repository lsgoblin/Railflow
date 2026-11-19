# 2026-11-19 06/07/08 缺陷修复与 01/03 重跑交接

- 日期/时区：2026-11-19 / Asia/Shanghai（约 16:12–16:25）
- 关联任务：[20261119-06](../tasks/20261119-tasks.md#20261119-06)、[07](../tasks/20261119-tasks.md#20261119-07)、[08](../tasks/20261119-tasks.md#20261119-08)；回归归属 [01](../tasks/20261119-tasks.md#20261119-01)、[03](../tasks/20261119-tasks.md#20261119-03)；依据 [04 审核报告](20261119-04-mvp-review.md)
- 交出角色 → 接收：开发 agent（本会话）→ 04 独立 review 上下文（复审 01/03/06/07/08）
- 工作区：`main / 329dfd1` + 未提交修复（`dfe8f15` 快照之后的改动）；未 commit、未 push
- 角色边界：本文为作者修复自检，不是复审结论；02/05 的 P3 修复（07/08）仍需 04 复核。

## 1. 结论

| 任务 | 修复 | 自检 |
| --- | --- | --- |
| 20261119-06（P2） | `?dev=1` 优先级修正；`config.example.js` 不再固定 `dataMode:"live"` | `?dev=1` 实测 `data-api-mode=fixture`、夹具徽标可见、摘要 `dev-fixture`、夹具深链 1 车次/4 点轨迹；live 不受影响 |
| 20261119-07（P3） | 重试挂载高德前销毁旧离线适配器并移除 `offline` class | 恢复后 class 无 `offline`；`#map-canvas` 无 `pointerdown/wheel`；`window` 无 `pointermove/pointerup`；overlay 18 |
| 20261119-08（P3） | CHECK `IN` 字面值按原大小写比较，仅归一化结构 | 单测 15（总 44）；test 库隔离表全小写允许值 → `SCHEMA_NOT_READY`/exit 4、0 行；原窄集合/latin1/正常结构不回归 |
| 20261119-01 | 随 06 修复重跑主链路证据 | 168/67/12 条、三样例、错误路径、夹具入口均通过 |
| 20261119-03 | 按最终代码重跑全部证据并更正交接 | 见 §3；证据时间晚于最后一次代码修改 |

## 2. 修复内容

### 2.1 20261119-06：`?dev=1` 夹具模式

- `src/frontend/api.js`：`const mode = devFixture ? "fixture" : (explicitMode ?? "live");`，`?dev=1` 显式优先于配置默认值。
- `src/frontend/config.example.js`：`dataMode` 改为注释可选示例（缺省 live），并注明 `?dev=1` 始终强制 fixture。
- 实测（dev 8080）：
  - `/?dev=1` → `apiMode=fixture`、`fixtureBadgeHidden=false`、摘要“版本 dev-fixture · 开发夹具（非真实数据）”。
  - `/?dev=1&from=NKH&to=AOH&date=2026-11-16&trip=dev-G7179` → 1 条夹具车次、3 站、4 点夹具轨迹、来源“开发夹具（?dev=1），不是真实轨迹”。
  - 不带 `?dev=1` 的 live 深链仍 `apiMode=live`、徽标隐藏、168 条真实车次。

### 2.2 20261119-07：底图恢复后的适配器清理

- `src/frontend/map.js`：`start()` 在高德挂载前 `adapter?.destroy?.(); adapter = null;` 并 `container.classList.remove("offline")`；离线适配器 `destroy()` 同时移除 `offline` class。
- 实测（`?mapfail=1` 首屏降级后点重试）：

| 时点 | `#map-canvas` class | canvas 监听 | window 监听 | overlay |
| --- | --- | --- | --- | --- |
| 重试前 | `map-canvas offline` | `pointerdown=1, wheel=1` | `pointermove=1, pointerup=1, resize=2` | 0 |
| 重试后 | `map-canvas amap-container amap-ready` | 无 | `pointermove/pointerup` 已移除，`resize=1`（高德） | 18 |

### 2.3 20261119-08：CHECK 字面值大小写

- `SchemaGuard.checkClauseSatisfies` 不再把允许值与实际值 `toLowerCase`；`inListValues` 用归一化形式判断结构、从原始 `check_clause` 提取字面值并保留大小写；`normalizeClause` 仍只归一化关键字/空白/引号/字符集前缀/外层括号。
- 单测：新增 `lowercaseCheckValuesAreRejected`（直接比较 + 完整 schema 检查），`mvn -o test` **44/44**（SchemaGuard 15、几何 9、CSV/字段 8、已知源异常 8、累计时刻 4）。
- 真实库（test，隔离 `fix27_` 前缀表）：`compatible` exit 0；`check`/`charset`/`lowercase` 均 exit 4、`SCHEMA_NOT_READY`、`fix27_schema_version` 0 行。全小写允许值的 violations 明确列出期望大写集合。

## 3. 01/03 重跑证据（最终代码之后）

- 环境：dev 8080（`railflow_mvp_dev`，active 指针 1）、test 18080；真实高德底图；重构建 jar 25,597,018 B、SHA-256 `FB5DC4DAAACFA9D38BC42FC297FE858A8A68CB94246DA26BABE2900C71938D39`。
- 三样例（参考服务日 2026-11-16）：
  - G7179 `5l000G717920`：168 条列表中选中，NKH seq1 06:20 → AOH seq5 07:49，224 点、61.1/112.7 m。
  - G531 `240000G53106`：VNP seq1 06:08 → NKH seq10 10:42，700 点、140.5/42.7 m，几何止于南京南。
  - T297 `240000T2971H`：BJP seq1 12:24 → HBB seq8 26:06，显示 `2026-11-17 02:06`、`+1 天`，1248 点、17.5/1.0 m。
- 异常路径：无直达（`NO_DIRECT_TRIP` 保留站点）、2026-11-03 无开行（`NO_SERVICE_ON_DATE`）、超覆盖 2026-10-31（422 `DATE_OUTSIDE_COVERAGE`）、同站（客户端提示 + 服务端 422 `SAME_STATION`）、无 shape（K339 `NO_SHAPE`）、边界不唯一（G7178 `BOUNDARY_AMBIGUOUS`）；未知版本/站点/车次 404、未开行 409、缺参 422 均实测。
- 交互：换站/清空后结果清零；快速切换后仅最后选择；CDP 扣住旧 geometry 响应、放行新响应后再释放，界面仍为最后选择（`final-race2.json`）。
- 夹具：`?dev=1` 与夹具深链均进入 fixture（§2.1）。
- 底图失败/恢复：失败首屏 overlay 0、168 条结果保留；重试后 `© 高德地图`、overlay 18、离线监听器已清理（§2.2）。
- 证据（Git 忽略）：`output/fix27/final-live-{g7179,g531,t297}.json`、`final-{no-shape,boundary,no-direct,no-service,outside,same-station,dev-fixture,dev-fixture-flow}.json`、`final-flow2.json`、`final-race2.json`、`final-map-retry.json`、`final-api-errors.txt`、`probe-{compatible,check,charset,lowercase}.json`；截图 `output/mvp-shots/final-*.png`。

## 4. 对 20261119-03 交接的更正（取代关系）

- [20261119-03-mvp-integration.md](20261119-03-mvp-integration.md) §2 的 jar 哈希与 §4 的 `?dev=1` 声明由本快照更新：夹具入口现真实可用；证据已按最终代码重跑，不再早于最后一次 `api.js` 修改。
- 原交接正文保留为 04 审核时的历史快照，不据此改写当时结论。

## 5. 未覆盖与边界

- 真实铁路走向的目视核对仍未由本上下文完成（无图像输入）；截图与端点/方向/不越界证据保留，视觉走向交 04 或人工。
- 未重跑 C1.2 全量导入、18 故障注入、跨浏览器/真机、并发压力、PS7 实机。
- 02/05 已在 04 通过；本次 07/08 为其 P3 修复，需 04 复核后确认残留关闭。
- 未改契约、ADR、功能清单；OPEN-14 仍待决策。

## 6. 提交边界

- 本轮只改 06/07/08 相关源码、测试、README 与任务/交接记录；未 commit、未 push。
- 待 04 复审通过后，按功能点分别提交（06→01/03，07→02，08→05），提交信息使用 `fix:` 前缀并记录验证结果。
