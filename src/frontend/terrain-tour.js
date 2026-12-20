import { worldX, worldY } from "./terrain-data.js?v=near2";

// 每段独立量距，换乘两端之间没有可插值的轨迹。
export function tourSegments(lines) {
  return lines.map(({ points }) => {
    const path = [];
    let length = 0;
    for (const [lng, lat] of points) {
      const previous = path.at(-1);
      if (previous) {
        const dx = (lng - previous.lng) * Math.cos((lat + previous.lat) * Math.PI / 360);
        const distance = Math.hypot(dx, lat - previous.lat) * 111.2;
        if (!distance) continue;
        length += distance;
      }
      path.push({ lng, lat, x: worldX(lng), y: worldY(lat), distance: length });
    }
    function sample(distance) {
      let lo = 0, hi = path.length - 1;
      while (hi - lo > 1) {
        const mid = (lo + hi) >> 1;
        if (path[mid].distance <= distance) lo = mid;
        else hi = mid;
      }
      const a = path[lo], b = path[hi];
      const t = (distance - a.distance) / (b.distance - a.distance);
      return { x: a.x + t * (b.x - a.x), y: a.y + t * (b.y - a.y) };
    }
    return { length, pose(distance) {
      const a = sample(Math.max(0, distance - 1));
      const b = sample(Math.min(length, distance + 2));
      return { ...sample(distance), yaw: Math.atan2(b.x - a.x, a.y - b.y) * 180 / Math.PI };
    } };
  }).filter(segment => segment.length > 0);
}
