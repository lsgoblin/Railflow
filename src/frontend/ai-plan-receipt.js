const previewOperations = new Set(["CREATE", "MODIFY", "QUERY", "COMPARE"]);
const changeOperations = new Set(["CREATE", "MODIFY"]);
const segmentFields = ["tripId", "referenceServiceDate", "fromStopId", "toStopId", "boardSequence", "alightSequence"];
const dateTime = /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}/;

function present(value) {
  return typeof value === "string" && value.trim().length > 0;
}

function sameSegment(left, right) {
  return segmentFields.every((field) => left[field] === right[field]);
}

function matchesStation(station, stopId) {
  return station?.stopId === stopId && Number.isFinite(station.longitude) && Number.isFinite(station.latitude);
}

function matchesNode(node, expected, stayDays) {
  return present(expected?.cityId) && node?.cityId === expected.cityId && node.stayDays === stayDays &&
    (node.arrivalStopId ?? null) === (expected.arrivalStopId ?? null) &&
    (node.departureStopId ?? null) === (expected.departureStopId ?? null);
}

function matchesQuery(calls, request) {
  const lastPlan = Array.isArray(calls) && calls.findLast((call) => call?.tool === "RAIL_PLAN");
  const actual = lastPlan?.planRequest;
  return lastPlan?.outcome === "COMPLETE" && actual?.datasetVersion === request.datasetVersion &&
    actual.departureDate === request.departureDate && actual.referenceDate === request.referenceDate &&
    Number.isInteger(request.minimumTransferMinutes) && request.minimumTransferMinutes > 0 &&
    actual.minimumTransferMinutes === request.minimumTransferMinutes && Array.isArray(actual.nodes) &&
    actual.nodes.length === request.nodes.length && request.nodes.every((node, index) => {
      const actualNode = actual.nodes[index];
      return matchesNode({ ...actualNode, stayDays: actualNode?.stayDays ?? null }, node, node?.stayDays ?? null);
    });
}

function plannedSegments(plan, request) {
  const { nodes, legs } = plan;
  if (!Array.isArray(nodes) || nodes.length !== request.nodes.length || !Array.isArray(legs) ||
      legs.length !== nodes.length - 1 || plan.emptyReason != null || plan.failedLegIndex != null) return null;
  if (!request.nodes.every((node, index) => matchesNode(nodes[index], node,
    index === 0 || index === nodes.length - 1 ? 0 : node?.stayDays ?? 1))) return null;

  const segments = [];
  for (const [index, leg] of legs.entries()) {
    if (leg?.index !== index || leg.fromCityId !== nodes[index].cityId || leg.toCityId !== nodes[index + 1].cityId ||
        !Array.isArray(leg.trains) || !leg.trains.length || !Array.isArray(leg.connections) ||
        leg.connections.length !== leg.trains.length - 1) return null;
    const first = leg.trains[0];
    const last = leg.trains.at(-1);
    if (first?.fromCityId !== leg.fromCityId || last?.toCityId !== leg.toCityId ||
        (nodes[index].departureStopId && first.trip?.from?.stopId !== nodes[index].departureStopId) ||
        (nodes[index + 1].arrivalStopId && last.trip?.to?.stopId !== nodes[index + 1].arrivalStopId)) return null;
    for (const [trainIndex, train] of leg.trains.entries()) {
      const trip = train?.trip;
      if (!present(trip?.tripId) || !present(trip.trainName) || !present(train.referenceServiceDate) ||
          !present(trip.from?.stopId) || !present(trip.to?.stopId) || !present(trip.from.stopName) ||
          !present(trip.to.stopName) || !matchesStation(train.fromStation, trip.from.stopId) ||
          !matchesStation(train.toStation, trip.to.stopId) || !Number.isInteger(trip.boardSequence) ||
          !Number.isInteger(trip.alightSequence) || trip.boardSequence >= trip.alightSequence ||
          typeof train.departureDateTime !== "string" || typeof train.arrivalDateTime !== "string" ||
          !dateTime.test(train.departureDateTime) || !dateTime.test(train.arrivalDateTime) ||
          (trainIndex > 0 && typeof leg.connections[trainIndex - 1]?.crossStation !== "boolean")) return null;
      segments.push({ key: `${index}-${trainIndex}`, legIndex: index, tripId: trip.tripId,
        referenceServiceDate: train.referenceServiceDate, fromStopId: trip.from.stopId, toStopId: trip.to.stopId,
        boardSequence: trip.boardSequence, alightSequence: trip.alightSequence });
    }
  }
  return segments;
}

function matchedGeometry(facts, segments, datasetVersion) {
  if (!Array.isArray(facts) || facts.length !== segments.length) return null;
  const shapes = new Map();
  for (const [index, expected] of segments.entries()) {
    const { segment, outcome, geometry } = facts[index] ?? {};
    if (outcome !== "COMPLETE" || segment?.legIndex !== expected.legIndex || !sameSegment(segment, expected) ||
        geometry?.datasetVersion !== datasetVersion || !sameSegment(geometry, expected) || geometry.status !== "READY" ||
        geometry.coordinateSystem !== "WGS84" || !Array.isArray(geometry.points) || geometry.points.length < 2 ||
        !geometry.points.every((point) => Array.isArray(point) && point.length === 2 && point.every(Number.isFinite))) return null;
    shapes.set(expected.key, geometry);
  }
  return shapes;
}

export function verifyAiPlanReceipt({ turn, receipt, authorization, request }) {
  const { operation, boundary } = authorization;
  const { id, routeVersion } = turn.state;
  const plan = receipt?.plan;
  if (receipt?.outcome !== "COMPLETE" || !present(receipt.planVersion) || receipt.failedLeg != null ||
      receipt.requestId !== id || receipt.itineraryVersion !== routeVersion || !previewOperations.has(operation) ||
      receipt.operation !== operation || receipt.boundary !== boundary ||
      (boundary !== "QUERY_ONLY" && !(boundary === "ITINERARY_CHANGE" && changeOperations.has(operation))) ||
      !present(request?.datasetVersion) || receipt.datasetVersion !== request.datasetVersion ||
      plan?.datasetVersion !== request.datasetVersion || !present(request.departureDate) || !present(request.referenceDate) ||
      receipt.departureDate !== request.departureDate || receipt.referenceDate !== request.referenceDate ||
      plan.departureDate !== receipt.departureDate || plan.referenceDate !== receipt.referenceDate ||
      !Array.isArray(request.nodes) || request.nodes.length < 2 || !matchesQuery(receipt.calls, request)) return null;

  const segments = plannedSegments(plan, request);
  const geometry = segments && matchedGeometry(receipt.geometries, segments, plan.datasetVersion);
  return geometry && { plan, geometry, planVersion: receipt.planVersion };
}

export function createAiPlanApplication({ getCurrentTurn, getRouteVersion, getDatasetVersion, apply }) {
  const applied = new WeakSet();

  function isCurrent(turn) {
    return getCurrentTurn() === turn && turn.state.routeVersion === getRouteVersion() && turn.isActive();
  }

  return (input) => {
    const { turn, authorization, request } = input;
    if (applied.has(turn)) return { status: "ignored", reason: "already_applied" };
    if (!isCurrent(turn)) return { status: "ignored", reason: "stale_turn" };
    if (!request) return { status: "ignored", reason: "invalid_receipt" };
    if (request.datasetVersion !== getDatasetVersion()) return { status: "ignored", reason: "dataset_changed" };
    const candidate = verifyAiPlanReceipt(input);
    if (!candidate) return { status: "ignored", reason: "invalid_receipt" };
    if (!isCurrent(turn)) return { status: "ignored", reason: "stale_turn" };
    if (authorization.boundary === "QUERY_ONLY") return { status: "preview", candidate };

    applied.add(turn);
    apply(candidate, input);
    return { status: "applied", candidate };
  };
}
