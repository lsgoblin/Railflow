// Native cells are 0.2° in the same cylindrical coordinates as the DEM.
export const cellWidth = 17, cellHeight = 22.24, columns = 330;
export const tileSize = 768, slots = 32;

// Intersect an oriented footprint with the grid, including a small pan margin.
// Bound even a very wide, nearly horizontal view by the resident page budget.
export function visibleCells({ x, y, yaw, width, height }) {
  const a = yaw * Math.PI / 180, c = Math.cos(a), s = Math.sin(a);
  const w = width / 2 + 4, h = height / 2 + 5;
  const u = w * Math.abs(c) + h * Math.abs(s), v = w * Math.abs(s) + h * Math.abs(c);
  const across = w + (cellWidth * Math.abs(c) + cellHeight * Math.abs(s)) / 2;
  const along = h + (cellWidth * Math.abs(s) + cellHeight * Math.abs(c)) / 2;
  const cells = [];
  for (let j = Math.max(0, Math.floor((y-v)/cellHeight)); j <= Math.min(254, Math.floor((y+v)/cellHeight)); j++) {
    for (let i = Math.max(0, Math.floor((x-u)/cellWidth)); i <= Math.min(columns-1, Math.floor((x+u)/cellWidth)); i++) {
      const dx = (i+.5)*cellWidth-x, dy = (j+.5)*cellHeight-y;
      const side = Math.abs(dx*c+dy*s)/across, depth = Math.abs(dy*c-dx*s)/along;
      if (side <= 1 && depth <= 1) cells.push({ key: j*columns+i, score: side*side+depth*depth });
    }
  }
  return cells.sort((a,b) => a.score-b.score).slice(0,slots).map(cell => cell.key);
}

export function terrainWindow(target, width, height, segment, distance, speed) {
  const view = pose => visibleCells({...pose, width, height});
  const visible = view(target), wanted = new Set(visible);
  if (segment) {
    // Never interpolate through a gap or a transfer. Sample bends, not just the endpoint.
    for (let t = 1; t <= 5 && wanted.size < slots; t++) {
      const at = Math.min(segment.length, distance + t * speed * 5);
      for (const key of view(segment.pose(at))) {
        wanted.add(key);
        if (wanted.size === slots) break;
      }
      if (at === segment.length) break;
    }
  }
  return [...wanted];
}
