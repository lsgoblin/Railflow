export function railNodes(draft) {
  const { origin, stops, destination, travel } = draft;
  if (!travel?.roundTrip) return [origin, ...stops, destination];
  return [origin, ...stops, { ...destination, stayDays: travel.destinationDays ?? 1 },
    { city: origin.city, arrivalStopId: origin.departureStopId }];
}

export function travelSummary(draft, plan) {
  const { totalDays, roundTrip } = draft.travel ?? {};
  const arrival = plan.legs.at(-1)?.trains.at(-1)?.arrivalDateTime?.slice(0, 10);
  const days = (Date.parse(arrival) - Date.parse(plan.departureDate)) / 86400000 + 1;
  const details = draft.stops.map(node =>
    `${node.suggested ? "建议" : "指定"}在${node.city.name}停留 ${node.stayDays ?? 1} 天`);
  if (roundTrip) details.push(`${draft.destination.city.name}停留 ${draft.travel.destinationDays ?? 1} 天后返回`);
  if (totalDays) {
    if (!Number.isInteger(days) || days < 1) return { error: "无法核实到达日期，请重新查询。" };
    if (days > totalDays) return { error: `含交通需 ${days} 天，超出 ${days - totalDays} 天。可缩短停留或延长旅程。` };
    details.push(`含交通共 ${totalDays} 个自然日，第 ${days} 天（${arrival}）到达，余下 ${totalDays - days} 天可在${roundTrip ? "出发地" : "目的地"}自由安排`);
  }
  return { text: details.join("，") };
}
