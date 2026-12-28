# 账号行程接口

访客从保存入口进入[注册](mvp-contract.md#普通用户自主注册)不触发行程写入。注册后用户输入密码并选择“登录并保存”，才按原身份及快照校验继续。关闭登录框取消待办，保留页面编辑；切换账号不续写前一账号的待办。

新快照保留逐段开行来源，旧快照恢复原日期，编辑重算使用自然日，见[列车开行日历与自然日期规划](service-calendar.md)。

适用范围见[账号行程验收](design-spec.md#账号行程验收)。所有请求使用同源 Session Cookie 和 `X-RailFlow-Account`，值为最近核对的账号 ID 字符串。属主始终由 Session 决定。预期身份与 Session 不一致或登录失效返回 401，写请求还须通过同源 Origin 校验，否则返回 403。响应禁止缓存。行程和请求回执均按属主查找，越权与不存在统一返回 404。

## 读取

| 请求 | 结果 |
| --- | --- |
| `GET /api/itineraries` | `items` 和 `hasMore`。按 `updatedAt`、`id` 双倒序，每次最多 20 条。下一页同时传上一页末项的 `before=updatedAt` 和 `cursor=id`。 |
| `GET /api/itineraries/{id}` | `item`、`snapshot`、`needsRecalculation`。历史版本或内容摘要变动、无活动版本时保留快照并提示重算。 |
| `GET /api/itineraries/requests/{clientRequestId}` | 原写请求成功回执。404 也可能表示事务仍在进行。 |

摘要含不透明 UUID `id`、整数 `version`、`name`、起终城市 `route`、`departureDate`、服务端 UTC 时间 `updatedAt`（ISO 本地日期时间格式，精度毫秒，界面转北京时间）。

## 写入

`POST /api/itineraries` 接收 JSON。所有操作须有随机 UUID `clientRequestId`。已有对象还须传 `id` 和最后读取的 `baseVersion`。成功返回 `id`、`version`、`updatedAt` 和 `deleted`。首次版本为 1，更新与改名加一。删除返回删除前的版本及空时间。

| operation | 额外字段和行为 |
| --- | --- |
| SAVE | `selection`。首次创建及另存省略 ID 和版本，默认名为起点 → 终点。更新保留已有名称。 |
| RENAME | `name` 去首尾空白后为 1–40 个 Unicode 码点。 |
| DELETE | 明确确认后删除行程。回执只保留操作结果标识、版本、时间和删除标记。 |

`selection.conditions` 使用[历史规划请求](city-replay.md#城市目录与历史规划接口)，含 D0/R0、版本、节点、指定站、停留、最短换乘和可选首班时间窗。`selection.plan` 为当前完整单方案。服务端按同一请求核对默认、候选和推荐方案，保存匹配的服务端事实及对应的城市、车次、原始时刻、参考服务日和分段轨迹。无匹配或缺少完整方案返回 422。打开时直接返回上述快照，保留 `cities`、以段序和车序为键的 `geometry`、含来源、导入时间和摘要的 `dataset`。当前无历史票价源，费用仍显示未知。

`intent`、`preference`、`suggestedRegion` 和 `explanation` 是与本次路线一起展示的说明，不能作为列车事实或操作授权。省略无关的候选、对话、工具回执以及其他趟次。打开后修改条件才重新查询。

写入和成功回执使用同一事务。相同账号、相同请求编号与同一内容重放返回原结果，编号改用于另一内容返回 409 `REQUEST_CONFLICT`。版本不符返回 409 `ITINERARY_CONFLICT`，保留编辑，允许查看最新、另存或继续编辑。结果未知时先查回执，未查到时仅可用原编号及原快照重试。身份改变时清除旧待办。
