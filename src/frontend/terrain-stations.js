import { worldX, worldY } from "./terrain-data.js?v=near2";
import { groundPoint } from "./terrain-surface.js?v=stations1";

// A stop list belongs to the train and service date. A ride uses only part of it.
export function rideStations(plan, stops) {
  const rides = plan.legs.flatMap(leg => leg.trains);
  const result = [];
  for (const train of rides) {
    const { trip } = train;
    const previous = result.at(-1);
    if (previous?.stopId !== trip.from.stopId) result.push(trip.from);
    for (const stop of stops.get(train) ?? []) {
      if (stop.stopSequence > trip.boardSequence && stop.stopSequence < trip.alightSequence) result.push(stop);
    }
    result.push(trip.to);
  }
  return result.map((stop, i) => ({
    ...stop, kind: i === 0 ? "start" : i === result.length - 1 ? "end" : "via",
  }));
}

export function stationLayer(stage, directory, signal, schedule) {
  const layer = document.createElement("div");
  layer.className = "terrain-stations";
  stage.append(layer);
  const header = stage.parentElement.querySelector("header");
  let active, controller, markers = [];
  const stops = new Map();
  signal.addEventListener("abort", () => controller?.abort());

  function rebuild() {
    const stations = rideStations(active, stops);
    const endpoints = new Map();
    for (const leg of active.legs) for (const train of leg.trains) {
      for (const station of [train.fromStation, train.toStation]) {
        if (station) endpoints.set(station.stopId, station);
      }
    }
    markers = stations.map(({ stopId, stopName, kind }) => {
      const dot = document.createElement("span");
      dot.style.visibility = "hidden";
      dot.className = "terrain-station";
      dot.dataset.kind = kind;
      dot.dataset.stop = stopId;
      const label = document.createElement("span");
      label.textContent = stopName;
      if (kind !== "via") {
        const badge = document.createElement("b");
        badge.textContent = kind === "start" ? "起" : "终";
        label.prepend(badge);
      }
      dot.append(label);
      return { dot, label, kind, stopId, station: endpoints.get(stopId) };
    }).sort((a,b) => Number(a.kind === "via") - Number(b.kind === "via"));
    layer.replaceChildren(...markers.map(m => m.dot));
    for (const m of markers) m.width = m.label.offsetWidth;
    schedule();
  }

  function setPlan(plan) {
    if (active === plan) return;
    controller?.abort();
    active = plan;
    stops.clear();
    markers = [];
    layer.replaceChildren();
    if (!plan || !directory) return;
    rebuild();
    controller = new AbortController();
    const request = controller.signal;
    const trips = new Map();
    for (const leg of plan.legs) for (const train of leg.trains) {
      const { trip, referenceServiceDate } = train;
      if (trip.alightSequence - trip.boardSequence <= 1) continue;
      const key = JSON.stringify([trip.tripId, referenceServiceDate]);
      if (!trips.has(key)) {
        trips.set(key, directory.api.loadTripStops({
          datasetVersion: plan.datasetVersion, tripId: trip.tripId, referenceServiceDate,
        }, request));
      }
      trips.get(key).then(response => {
        if (request.aborted || !response.ok) return;
        stops.set(train, response.data.stops);
        rebuild();
      });
    }
  }

  function draw(surface, project, w, h) {
    if (!markers.length) return;
    const occupied = [header.getBoundingClientRect()];
    const visible = [];
    for (const m of markers) {
      const station = m.station ?? directory.lookup(m.stopId);
      if (station && (m.surface !== surface || m.location !== station)) {
        m.surface = surface;
        m.location = station;
        m.point = groundPoint(surface, worldX(station.longitude), worldY(station.latitude));
      }
      const point = station && m.point;
      const [x,y] = point ? project(point) : [NaN,NaN];
      const hidden = !(x >= 0 && x <= w && y >= 0 && y <= h);
      if (m.dot.hidden !== hidden) m.dot.hidden = hidden;
      if (m.dot.hidden) continue;
      m.dot.style.visibility = "visible";
      m.dot.style.transform = "translate(" + x + "px," + y + "px)";
      visible.push({ m, x, y });
      occupied.push({ left:x-6, right:x+6, top:y-6, bottom:y+6 });
    }
    for (const { m, x, y } of visible) {
      const center = Math.max(5, Math.min(x - m.width/2, w - m.width - 5));
      const above = [center, y-41], below = [center, y+11];
      const sides = [[x+12, y-15], [x-m.width-12, y-15]];
      const candidates = w < h ? [...sides, above, below] : [above, below, ...sides];
      const placement = candidates.find(([l,t]) => l >= 4 && l+m.width <= w-4 && t >= 4 && t+30 < h &&
        !occupied.some(b => l < b.right+3 && l+m.width > b.left-3 && t < b.bottom+3 && t+30 > b.top-3));
      if (m.label.hidden !== !placement) m.label.hidden = !placement;
      if (!placement) continue;
      const [left, top] = placement;
      const right = left + m.width;
      m.label.style.transform = "translate(" + (left-x) + "px," + (top-y) + "px)";
      occupied.push({ left, right, top, bottom: top+30 });
    }
  }
  return { setPlan, draw };
}
