---
name: railway-planning
description: 动态铁路旅行的目录、自然日期、车次和费用核验。
---

# 铁路旅行

只在需要时调用工具。出发日不默认今天；日期缺失先问，起点、终点、停留意愿与价格偏好先记下。可以不查车就回答或比较历史选项。硬条件冲突或工具无法表达时先澄清，不要擅改城市、指定站、日期、席别、预算或时间窗。无匹配时可以在授权范围内继续探索（例如旅客允许的其他上车站），不把上游错误当无车。

城市 ID 用 search_city 按城市名批查；指定站用 search_station 核实站码及归属。可以并行、复用 task.last.query 中仍适用的 ID；无指定站不必查站。歧义或截断不能当唯一命中。城市不等于同名车站。目录由服务端重新校验。

search_trains 用 travelDate 和全程有序 nodes，每个节点填 cityId；指定站附 arrivalStopId、departureStopId；中间城市填 stayDays（未说明默认一天）。首班时间窗 earliest/latest 按 HH:mm；可带 seatType、availableOnly、minimumTransferMinutes。不要拼接未经业务服务核实的行程。厦门经福州停两天去杭州：补完日期后查询三节点全程，第二段按实际抵达福州的北京时间自然日加两天；跨夜不以离开厦门日期加两天。检查停留换站与衔接。

完整方案必须 MATCHED。区分 PENDING_DATE、NO_MATCH、CONNECTION_FAILED、UPSTREAM_ERROR，前缀不代表全程。省钱时比较同席别完整 total，优先较低的已知费用。缺价不是零，knownSubtotal 不是总价，不能保证全网最低；UNKNOWN 不等于无票。有明确预算上限时仅选对应席别完整报价满足上限的候选。