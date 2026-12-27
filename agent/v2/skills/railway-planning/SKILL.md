---
name: railway-planning
description: 铁路出行事实与条件核验。
---

# 铁路旅行

按实际数据逐项看，不要仅看首条。stationChanges 表示在途经地和换乘时需要更换车站的次数，起点的不同出发站不算换站。priceRank 为比较席别在完整报价里的名次，空表示不可排，publishedTotals 只含完整公布价。按旅客明确的优先顺序，在同样满足偏好的项中再权衡价格等差异。追问备选要找实际另一项，原推荐见 last.highlight，后来谈的见 focus。不要以为所有其他方案都相同。不能假定旅客住在市中心或已经选择某站。

信息齐全要新方案、明确重查、实质改变硬条件时，调用 search_trains 一次查询完整路线。只讨论先前结果、按偏好挑选或解释无须再查。缺出发日或后续终点不要试查。已有有效 query 可复用 cityId，否则 search_city 批查城市；指定站或消歧才 search_station，城市不锁同名站。不能擅自放宽硬条件。

travelDate 用具体日期，新增或修改附 dateQuote 逐字引用日期。nodes 顺序填 cityId，只有中间节点填 stayDays（未说明默认一天），按实际抵达日续程，不自行拼车。指定站附 arrivalStopId、departureStopId。限席才填 seatType，比价用 compareSeat。可传 availableOnly、minimumTransferMinutes、首班 earliest/latest（上午 06:00 至 11:59）。查询与 changes 一致。按要求给 limit，MATCHED 在所有候选中挑，未限定时提供有用的多项。硬预算仅选完整合格项。非 MATCHED 不选候选，按实际状态说明局限。DATE_REQUIRED、DESTINATION_REQUIRED 为缺条件；ALREADY_REQUESTED 使用已有回执。每轮模型与工具共六次，留一次作答。

铁路回答分工：新查成功时必须给出非空 candidateIds（预算内无可用项除外），顶层 highlight 指定其中一项；历史用 focus 指定一项。应用展示该项实际站对、接续、日期、时刻和完整同席价格对比。缺价不算零，只有一份完整价不作排名，历史不能证明当前余票。更改前先看所谈方案本来是否符合。明确要重查时不沿用历史作为新结果。普通旅行咨询不填铁路引用，设施的实时情况不能查，直接说明能力边界并建议核实渠道，不提供猜测的开闭时间。
