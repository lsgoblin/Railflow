import type { ExtensionAPI } from "@earendil-works/pi-coding-agent";

const term = { type: "string", minLength: 1, maxLength: 64 };
const time = { type: "string", pattern: "^([01][0-9]|2[0-3]):[0-5][0-9]$" };
const directory = {
  type: "object", additionalProperties: false, required: ["queries"],
  properties: { queries: { type: "array", minItems: 1, maxItems: 6, items: term } },
};
const trains = {
  type: "object", additionalProperties: false, required: ["travelDate", "nodes"],
  properties: {
    travelDate: { type: "string", pattern: "^[0-9]{4}-[0-9]{2}-[0-9]{2}$", description: "旅客明确给出的出发日；缺少时补问，不调用。" },
    dateQuote: { ...term, description: "新增或改日期时必须逐字引用用户日期片段，例如 明天、29号、12月29日，不含出发等其他字。继承任务日期可省略。" },
    limit: { type: "integer", minimum: 1, maximum: 4, description: "用户要求几个方案就填几，未指定可省略。" },
    nodes: {
      type: "array", minItems: 2, maxItems: 6,
      items: {
        type: "object", additionalProperties: false, required: ["cityId"],
        properties: {
          cityId: term, arrivalStopId: term, departureStopId: term,
          stayDays: { type: "integer", minimum: 1, maximum: 1000000 },
        },
      },
    },
    pricePreference: { type: "string", minLength: 1, maxLength: 100, description: "本轮明确的价格偏好，逐字引用旅客原话。仅为偏好，不是预算。" },
    constraints: { type: "string", minLength: 1, maxLength: 160, description: "本轮明确的同行背景与出行偏好，逐字摘录连续原话。只用于推荐取舍，不是铁路硬条件。" },
    compareSeat: { type: "string", minLength: 1, maxLength: 16, description: "要比较公布价的席别。仅比较不限定时只填本字段，不填 seatType。" },
    seatType: { type: "string", minLength: 1, maxLength: 16, description: "旅客限定只看某席别时填写；仅比较价格请省略。" },
    availableOnly: { type: "boolean" },
    minimumTransferMinutes: { type: "integer", minimum: 1, maximum: 2147483647 },
    earliest: time, latest: time,
  },
};

const tools = [
  ["search_city", "批量核对全部城市的名称、行政区和 cityId。", directory],
  ["search_station", "有指定站或需要消歧时，批量核对站名、站码及所属城市。", {
    ...directory, properties: { ...directory.properties, cityId: term },
  }],
  ["search_trains", "新查或按实际变更核验全程；解释或比较已有方案用历史即可。可复用 task.last.query 的有效 cityId。比价用 compareSeat，限席才用 seatType；limit 限展示数，不缩小比价范围。返回本轮 receipt 和候选 id。", trains],
] as const;

export default function railflow(pi: ExtensionAPI) {
  const { RAILFLOW_ORIGIN: origin, RAILFLOW_TOKEN: token } = process.env;
  if (!origin || !/^http:\/\/127\.0\.0\.1:[1-9][0-9]{0,4}$/.test(origin) ||
      Number(origin.split(":")[2]) > 65535 || !token || /\s/.test(token)) {
    throw new Error("RailFlow tool channel unavailable");
  }

  for (const [name, description, parameters] of tools) {
    pi.registerTool({
      name, label: name, description, parameters,
      async execute(callId, args, signal) {
        const timeout = AbortSignal.timeout(30000);
        try {
          const response = await fetch(`${origin}/api/agent/tools/${name}`, {
            method: "POST", redirect: "error", credentials: "omit",
            headers: { Authorization: `Bearer ${token}`, "Content-Type": "application/json" },
            body: JSON.stringify({ callId, args }),
            signal: signal ? AbortSignal.any([signal, timeout]) : timeout,
          });
          if (!response.ok) {
            await response.body?.cancel();
            throw new Error();
          }
          const result = await response.json();
          if (result.callId !== callId || typeof result.outcome !== "string" || !result.data) throw new Error();
          const text = JSON.stringify({ outcome: result.outcome, data: result.data });
          if (text.includes(token)) throw new Error();
          return { content: [{ type: "text", text }], details: undefined };
        } catch {
          // Never pass through HTTP bodies, headers or transport diagnostics to Pi.
          throw new Error(signal?.aborted ? "CANCELLED" : timeout.aborted ? "TIMEOUT" : "TOOL_FAILED");
        }
      },
    });
  }
}
