const outcomeText = {
  no_match: "未找到符合当前日期和车站条件的车次。",
  alternatives_exhausted: "已查完你授权的备选范围，仍未匹配到车次。",
  partial_result: "只匹配了部分铁路区间。",
  no_connection: "铁路车次无法按当前条件衔接。",
  date_outside_coverage: "查询超出历史数据日期范围。",
  geometry_missing: "已匹配车次，部分区间缺少可用的铁路轨迹。",
  service_timeout: "铁路服务查询超时，可重试。",
  service_error: "铁路服务暂时无法完成查询，可重试。",
  invalid_argument: "铁路查询条件无效，可调整后重试。",
  invalid_receipt: "铁路查询回执校验失败，可重试。",
  call_budget: "本轮规划达到调用次数上限，可重试或调整条件。",
  time_budget: "本轮规划达到时间上限，可重试或调整条件。",
};

export function formatAiRailResult({ receipt, reason, needsInput, applied, conditions, recommendation, natural }, cityName) {
  const message = reason === "goal_reached" ? (applied ? "已应用铁路行程。" : "铁路候选方案。")
    : outcomeText[reason] ?? "暂时无法完成本轮铁路查询，可重试。";
  if (reason === "invalid_receipt") return message;
  const lines = [reason === "date_outside_coverage" && natural
    ? "查询超出可规划日期范围。" : message];
  if (recommendation && reason === "goal_reached") lines.push(recommendation);
  if (receipt?.departureDate && receipt.referenceDate && receipt.datasetVersion) {
    const first = receipt.calls?.find(({ tool }) => tool === "RAIL_PLAN");
    if (first?.outcome === "NO_MATCH" && first.planRequest?.departureDate &&
        first.planRequest.departureDate !== receipt.departureDate) {
      lines.push(`首查 ${first.planRequest.departureDate} 无匹配。`);
    }
    lines.push(receipt.departureDate === receipt.referenceDate
      ? `出发日 ${receipt.departureDate}，时刻表版本 ${receipt.datasetVersion}。`
      : `查询出发日 ${receipt.departureDate}，历史参考日 ${receipt.referenceDate}，数据版本 ${receipt.datasetVersion}。`);
  }
  if (receipt?.failedLeg) {
    const { fromCityId, toCityId } = receipt.failedLeg;
    const from = cityName(fromCityId);
    const to = cityName(toCityId);
    if (from && to) lines.push(`受影响区间 ${from} → ${to}。`);
  }
  for (const leg of receipt?.plan?.legs ?? []) {
    for (const [index, { trip, departureDateTime, arrivalDateTime }] of leg.trains.entries()) {
      const connection = leg.connections?.[index - 1];
      if (connection) {
        const rule = connection.crossStation ? "跨站换乘额外缓冲" : "同站换乘最短间隔";
        lines.push(`${rule} ${connection.bufferSeconds / 60} 分钟。`);
      }
      lines.push(`${trip.trainName}${trip.calendarSource?.startsWith("SIMULATED_") ? "（模拟推算）" : ""} ${trip.from.stopName} ${departureDateTime.slice(11, 16)} → ${trip.to.stopName} ${arrivalDateTime.slice(11, 16)}。`);
    }
  }
  if (conditions && ["no_match", "alternatives_exhausted", "no_connection", "partial_result"].includes(reason)) {
    const window = conditions.firstDepartureWindow;
    const timing = [window?.earliest && `不早于 ${window.earliest}`, window?.latest && `不晚于 ${window.latest}`]
      .filter(Boolean).join("、");
    lines.push(`已保留${timing ? `首班${timing}、` : ""}最短换乘 ${conditions.minimumTransferMinutes} 分钟。`);
  }
  if (needsInput) lines.push("你希望调整日期、车站还是路线？");
  else if (conditions && ["alternatives_exhausted", "no_connection", "partial_result"].includes(reason)) {
    lines.push("请确认下一步要调整的条件。");
  }
  return lines.join("\n");
}
