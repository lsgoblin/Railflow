---
name: railway-planning
description: 为包含出发日期、城市、指定站、停留或票价偏好的出行请求查询动态铁路候选。
---

# 铁路查询与推荐

1. 旅客补答日期时接续先前的起终点、停留和偏好。明确日期和路线后，在**同一条助手消息中并行发出两个工具调用**：`search_city` 用 `queries` 一次提交全部城市名，`search_station` 用 `queries` 一次提交相应站名、站码或无指定站的城市名。每批 1–6 词，每词 1–64 字符。不要依次调用，不要逐城调用。
2. 使用同一目录版本中的 `cityId` 和站点所属城市；同名时按明确的行政区或站码消歧，无法确定就补问。截断不是唯一匹配。仅在旅客指定站时填对应的 `arrivalStopId`、`departureStopId`，取自该城市的 `stopId`。城市输入不锁定同名车站；该城市有多个站不要求旅客选站。
3. 下一条消息只调用一次 `search_trains`，以首段上车日 `travelDate`（YYYY-MM-DD）和 `nodes` 传入全程 2–6 个有序城市节点。每个节点必须填真实 `cityId`。只有中间停留节点填正整数 `stayDays`，未指定天数默认 1。换乘不是停留。可选 `seatType`、`availableOnly`、`minimumTransferMinutes`、首段上车时间窗 `earliest`、`latest`（HH:mm）只按明确要求传入，不传空字段。不能表达的硬条件不得忽略。
4. 例如“厦门到杭州，经福州停两天，尽量便宜”：先问出发日；补答后同时批查厦门、福州、杭州的城市和车站，再用查得的三个城市 ID 作一次全程查询，仅福州填 `stayDays:2`。检查两段与停留条件：福州续程日为首段抵达福州的北京时间自然日加两天，不是从厦门出发日加两天。由铁路工具核验跨夜、换乘缓冲和跨站接驳，不自行拼接两条路线。
5. 收到铁路回执后直接输出最终 JSON。仅推荐 `MATCHED` 且满足条件的完整候选。`PENDING_DATE`、`NO_MATCH`、`CONNECTION_FAILED`、`UPSTREAM_ERROR` 不等同，不能把失败当成无车或把前缀当全程。票态 `UNKNOWN` 不等于无票或有票，公布价不是出票保证。
6. 省钱偏好只比较本批 `fares` 中同席别、各段已核实的完整 `total`，优先较低的已知总价。`missingPrices` 非零或 `total` 为 null 时不可用 `knownSubtotal` 代替总价，未知不算零。没有可比完整报价时仍可按其他已核实条件推荐，不能宣称最低价。
