function describe(plan, cityName) {
  return plan.legs.map((leg, index) => {
    const trains = leg.trains.map(t => `${t.trip.trainName} ${t.departureDateTime.slice(0,16).replace("T"," ")} → ${t.arrivalDateTime.slice(0,16).replace("T"," ")}`);
    const stay = plan.nodes[index + 1]?.stayDays;
    return `${cityName(leg.fromCityId)}至${cityName(leg.toCityId)} ${trains.join(" / ")}${stay ? "，停留 " + stay + " 天" : ""}`;
  }).join("\n");
}

export function changes(before, after, cityName) {
  if (!before?.legs?.length) return "";
  return `原方案\n${describe(before, cityName)}\n预览\n${describe(after, cityName)}\n确认采用后才更新行程。`;
}
