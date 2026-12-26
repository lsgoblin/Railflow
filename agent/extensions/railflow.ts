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
    travelDate: { type: "string", pattern: "^[0-9]{4}-[0-9]{2}-[0-9]{2}$" },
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
    seatType: { type: "string", minLength: 1, maxLength: 16 },
    availableOnly: { type: "boolean" },
    minimumTransferMinutes: { type: "integer", minimum: 1, maximum: 2147483647 },
    earliest: time, latest: time,
  },
};

const tools = [
  ["search_city", "批量核对全部城市的名称、行政区和 cityId。", directory],
  ["search_station", "批量查站名或站码及所属城市；无指定站时用城市名检索。", {
    ...directory, properties: { ...directory.properties, cityId: term },
  }],
  ["search_trains", "按出发日期和有序城市一次查全程，返回核验的分段车次、衔接、票态与分席别公布价。", trains],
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
