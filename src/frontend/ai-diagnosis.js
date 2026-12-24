function duration(seconds) {
  return [Math.floor(seconds / 3600) && Math.floor(seconds / 3600) + " 小时",
    Math.floor(seconds / 60) % 60 && Math.floor(seconds / 60) % 60 + " 分钟",
    seconds % 60 && seconds % 60 + " 秒"].filter(Boolean).join(" ") || "0 分钟";
}

export function diagnose(plan, cityName) {
  const notes = [];
  let previous;
  for (const leg of plan.legs) {
    const start = leg.trains[0];
    const place = cityName(leg.fromCityId);
    if (previous && start) {
      const gap = (Date.parse(start.departureDateTime) - Date.parse(previous.arrivalDateTime)) / 1000;
      if (Number.isFinite(gap) && gap >= 0) {
        notes.push(`${place}：${previous.trip.trainName} 到达至 ${start.trip.trainName} 出发间隔 ${duration(gap)}，还需扣除出入站、休息和市内交通。若担心连续赶路，可延后出发或多留一天。`);
      } else notes.push(`${place}的到发间隔无法核实。`);
    }
    for (const [i, c] of (leg.connections ?? []).entries()) {
      const next = leg.trains[i + 1];
      if (!next || ![c.availableSeconds, c.transferSeconds, c.bufferSeconds].every(Number.isFinite)) continue;
      const margin = c.availableSeconds - c.transferSeconds - c.bufferSeconds;
      notes.push(`${leg.trains[i].trip.trainName} → ${next.trip.trainName}：${c.crossStation ? "跨站" : "同站"}换乘间隔 ${duration(c.availableSeconds)}，扣除接驳和要求的缓冲后${margin < 0 ? "不足 " + duration(-margin) : "余 " + duration(margin) + "。想更从容可增加最短换乘间隔"}。`);
    }
    previous = leg.trains.at(-1);
  }
  return notes;
}
