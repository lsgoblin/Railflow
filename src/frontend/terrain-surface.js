import { mesh as size, worldX, worldY } from "./terrain-data.js?v=near2";
const last = size - 1;

// 按网格两片三角形插值，避免沿斜坡跳到邻近顶点。
function sample({ heights, bounds }, u, v) {
  const i = Math.min(last - 1, Math.floor(u)), j = Math.min(last - 1, Math.floor(v));
  const a = u - i, b = v - j, k = j * size + i;
  const z = a + b <= 1
    ? heights[k] * (1 - a - b) + heights[k + 1] * a + heights[k + size] * b
    : heights[k + size + 1] * (a + b - 1) + heights[k + 1] * (1 - b) + heights[k + size] * (1 - a);
  return [bounds.x + u * bounds.width / last, bounds.y + v * bounds.height / last, z];
}

// Fade the outer 500 m to the exact triangles used by the wide view.
export function alignPatch(surface, reference) {
  const { bounds: b, patch } = surface;
  const p = patch.bounds;
  for (let j = 0; j <= last; j++) for (let i = 0; i <= last; i++) {
    const k = j * size + i;
    const weight = Math.min(1, Math.min(i,j,last-i,last-j) / 23);
    patch.heights[k] -= reference;
    if (weight === 1) continue;
    const u = ((p.x-b.x)*last + i*p.width)/b.width;
    const v = ((p.y-b.y)*last + j*p.height)/b.height;
    patch.heights[k] = patch.heights[k]*weight + sample(surface,u,v)[2]*(1-weight);
  }
}

export function groundPoint(surface, x, y) {
  for (const grid of [surface.patch, surface]) {
    if (!grid) continue;
    const b = grid.bounds;
    const u = (x - b.x) * last / b.width, v = (y - b.y) * last / b.height;
    if (u >= 0 && u <= last && v >= 0 && v <= last) return sample(grid, u, v);
  }
}

export function drape(lines, surface) {
  const { x, y, width, height } = surface.bounds;
  const paths = [];
  let outside = false;
  for (const { points, role } of lines) {
    let path;
    const grid = points.map(([lng, lat]) => [(worldX(lng) - x) * last / width, (worldY(lat) - y) * last / height]);
    for (let i = 1; i < grid.length; i++) {
      const start = grid[i - 1], end = grid[i];
      const delta = end.map((v, axis) => v - start[axis]);
      // 先裁剪再加密，跨出当前视野网格后重新进入时另起一段。
      let lo = 0, hi = 1;
      for (const axis of [0, 1]) {
        const x = start[axis], d = delta[axis];
        if (!d) {
          if (x < 0 || x > last) hi = -1;
        } else {
          const a = -x / d, b = (last - x) / d;
          lo = Math.max(lo, Math.min(a, b));
          hi = Math.min(hi, Math.max(a, b));
        }
      }
      if (lo > 0 || hi < 1) outside = true;
      if (lo >= hi) { path = null; continue; }
      const p = surface.patch?.bounds;
      const near = p && [p.x,p.y].every((origin, axis) => {
        const a = (axis ? y : x) + start[axis]*(axis ? height : width)/last;
        const b = (axis ? y : x) + end[axis]*(axis ? height : width)/last;
        return Math.max(a,b) >= origin && Math.min(a,b) <= origin + p.width;
      });
      const steps = Math.max(1, Math.ceil(Math.hypot(...delta) * (hi - lo) * 2 * (near ? width/p.width : 1)));
      const first = !path || lo > 0;
      if (first) {
        path = [];
        paths.push({ role, points: path });
      }
      for (let n = first ? 0 : 1; n <= steps; n++) {
        const t = lo + (hi - lo) * n / steps;
        const uv = start.map((x, axis) => Math.max(0, Math.min(last, x + delta[axis] * t)));
        const point = sample(surface, ...uv);
        const u = near && (point[0]-p.x)*last/p.width;
        const v = near && (point[1]-p.y)*last/p.height;
        path.push(near && u>=0 && v>=0 && u<=last && v<=last ? sample(surface.patch,u,v) : point);
      }
      if (hi < 1) path = null;
    }
  }
  return { paths, outside };
}

export function createRenderer(gl) {
  const program = gl.createProgram();
  function attach(type, source) {
    const shader = gl.createShader(type);
    gl.shaderSource(shader, "#version 300 es\n" + source);
    gl.compileShader(shader);
    if (!gl.getShaderParameter(shader, gl.COMPILE_STATUS)) throw Error(gl.getShaderInfoLog(shader));
    gl.attachShader(program, shader);
    gl.deleteShader(shader);
  }
  attach(gl.VERTEX_SHADER, `
    uniform vec2 center, scale;
    uniform vec4 bounds;
    uniform vec4 rotation;
    layout(location=0) in float elevation;
    uniform float reference;
    out vec2 uv;
    void main() {
      vec2 grid = vec2(gl_VertexID % 450, gl_VertexID / 450);
      uv = grid / 449.;
      vec2 p = uv * bounds.zw + (bounds.xy - center);
      float x = dot(p, rotation.xy);
      float y = dot(p, vec2(-rotation.y, rotation.x));
      float height = elevation - reference;
      float depth = y * rotation.w + height * rotation.z;
      gl_Position = vec4(vec2(x, height * rotation.w - y * rotation.z) * scale, -depth / 10000., 1.);
    }`);
  attach(gl.FRAGMENT_SHADER, `
    precision highp float;
    uniform sampler2D land;
    uniform bool detailed;
    uniform vec4 hole;
    in vec2 uv;
    out vec4 color;
    void main() {
      if (all(greaterThan(uv,hole.xy)) && all(lessThan(uv,hole.zw))) discard;
      if (detailed) {
        color = texture(land, uv);
        return;
      }
      vec2 stepUV = 0.65 / vec2(textureSize(land, 0));
      vec2 crossUV = vec2(stepUV.x, -stepUV.y);
      color = texture(land, uv) * .40 +
        (texture(land, uv + stepUV) + texture(land, uv - stepUV) +
         texture(land, uv + crossUV) + texture(land, uv - crossUV)) * .15;
    }`);
  gl.linkProgram(program);
  if (!gl.getProgramParameter(program, gl.LINK_STATUS)) throw Error(gl.getProgramInfoLog(program));
  gl.useProgram(program);
  gl.enable(gl.DEPTH_TEST);
  gl.clearColor(.86, .915, .90, 1);
  const indices = new Uint32Array(last * last * 6);
  for (let row = 0; row < last; row++) {
    for (let col = 0; col < last; col++) {
      const k = row * size + col;
      indices.set([k, k + 1, k + size, k + size, k + 1, k + size + 1], (row * last + col) * 6);
    }
  }
  function upload(target, data) {
    gl.bindBuffer(target, gl.createBuffer());
    gl.bufferData(target, data, gl.STATIC_DRAW);
  }
  upload(gl.ELEMENT_ARRAY_BUFFER, indices);
  gl.enableVertexAttribArray(0);
  function layer() {
    const texture = gl.createTexture();
    gl.bindTexture(gl.TEXTURE_2D, texture);
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_S, gl.CLAMP_TO_EDGE);
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_T, gl.CLAMP_TO_EDGE);
    return { texture, buffer: gl.createBuffer() };
  }
  const wide = layer();
  let close, active;
  const uniform = name => gl.getUniformLocation(program, name);
  const center = uniform("center"), rotation = uniform("rotation"), scale = uniform("scale");
  const boundsLocation = uniform("bounds");
  const detailLocation = uniform("detailed");
  const reference = uniform("reference");
  const hole = uniform("hole");
  function update(surface) {
    active = surface;
    gl.uniform1f(reference, surface.reference ?? 0);
    if (wide.source !== surface.texture) {
      transfer(wide, surface);
      wide.source = surface.texture;
    }
    if (surface.patch) transfer(close ??= layer(), surface.patch);
  }
  function transfer(target, { heights, texture }) {
    gl.bindBuffer(gl.ARRAY_BUFFER, target.buffer);
    gl.bindTexture(gl.TEXTURE_2D, target.texture);
    gl.bufferData(gl.ARRAY_BUFFER, heights, gl.DYNAMIC_DRAW);
    gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGB, gl.RGB, gl.UNSIGNED_BYTE, texture);
    if (globalThis.terrainTrace) performance.measure("uploadBytes", {
      start: 0, duration: 0, detail: heights.byteLength + texture.width * texture.height * 3
    });
    texture.close?.();
    gl.generateMipmap(gl.TEXTURE_2D);
    if (gl.getError() !== gl.NO_ERROR) throw Error("地形上传失败");
  }
  function render(target, { bounds, density, patch }) {
    gl.bindBuffer(gl.ARRAY_BUFFER, target.buffer);
    gl.vertexAttribPointer(0, 1, gl.FLOAT, false, 0, 0);
    gl.bindTexture(gl.TEXTURE_2D, target.texture);
    gl.uniform1i(detailLocation, density >= 900 ? 1 : 0);
    const p = patch?.bounds;
    if (p) {
      const u = (p.x-bounds.x)/bounds.width, v = (p.y-bounds.y)/bounds.height;
      gl.uniform4f(hole, u, v, u+p.width/bounds.width, v+p.height/bounds.height);
    } else gl.uniform4f(hole,0,0,0,0);
    gl.uniform4f(boundsLocation, bounds.x, bounds.y, bounds.width, bounds.height);
    gl.drawElements(gl.TRIANGLES, indices.length, gl.UNSIGNED_INT, 0);
  }
  function draw(camera, angles, sx, sy) {
    gl.viewport(0, 0, gl.canvas.width, gl.canvas.height);
    gl.clear(gl.COLOR_BUFFER_BIT | gl.DEPTH_BUFFER_BIT);
    gl.uniform2f(center, camera.x, camera.y);
    gl.uniform4fv(rotation, angles);
    gl.uniform2f(scale, sx, sy);
    render(wide, active);
    if (active.patch) render(close, active.patch);
  }
  return { update, draw };
}
