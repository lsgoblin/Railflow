---
name: railway-planning
description: 动态铁路旅行的目录、自然日期、车次和费用核验。
---

# 铁路旅行

缺日期用 changes.pending="travelDate" 补问；缺后续终点用 changes.pending="destination" 补问。若收到 DESTINATION_REQUIRED，表示最后一个节点是中途停留，记录到 via，清除已转为中途站的终点，只问之后去哪。相对日期按原消息 today 换算。已过期请旅客更正，不擅改硬条件。

按需用 search_city 一次批查所需城市，可复用 task.last.query 仍适用的 cityId。指定站才用 search_station；城市不自动指定同名站。歧义或截断不当唯一命中。

search_trains 一次查全程，travelDate 用具体日期，新增或改日期附 dateQuote 逐字引用完整片段。nodes 按顺序填 cityId；只有中间节点填 stayDays（未说明默认一天），按真实抵达日续程，不手拼。指定站附 arrivalStopId、departureStopId。只看某席别才带 seatType；仅比较时用 compareSeat。还可指定 availableOnly、minimumTransferMinutes、首班 earliest/latest（上午同时给 06:00 和 11:59），查车条件与 changes 必须一致。用户要几项就传 limit。

MATCHED 引用本轮 receipt、candidateIds，按推荐次序，未限定尽量给多项，只要一项就只选一项。省钱时优先可比完整报价，compareSeat 指定同一真实席别。缺价不是零，不保证全网最低；硬预算仅选完整报价合格者，全不合格则不选。其他状态不选候选，由服务端说明原因。DATE_REQUIRED 需补问，ALREADY_REQUESTED 使用已有回执。每轮六次模型与工具合计派发，留一次作答。满足需求即交付，不重复查询。

针对已有规划的修改是对原查询的延续：若起点、终点、日期均已明确，需核验修改后的方案，先调用工具而非直接输出 JSON。特别是撤销某一站后，按剩余节点查新的全程，再提交本轮 changes 与候选。历史只提供参考，单纯回顾某项时不必查车。
