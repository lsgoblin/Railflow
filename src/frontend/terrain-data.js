import { columns, tileSize, cellWidth, cellHeight } from './terrain-window.js';
// 本地经纬度等距圆柱展示坐标（km），标准纬线约 40°。原始铁路点不做高德偏移。
export const east = 66 * 85;
export const south = 51 * 111.2;
export const worldX = lng => (lng - 72) * 85;
export const worldY = lat => (54 - lat) * 111.2;
export const mesh = 450;
const pixels = 1024;
const colors = new Map([
  [10, 0x68977a], [20, 0x93b38b], [30, 0xb4cb98], [40, 0xe5ddae],
  [50, 0xd7d6cd], [60, 0xcabea6], [70, 0xf4f8f6], [80, 0x53aec2],
  [90, 0x86b9a7], [95, 0x5c9274], [100, 0xbab49d],
]);

const palette = Uint32Array.from({ length: 256 }, (_, n) => colors.get(n) ?? 0xece6d8);

async function read(base, file, signal) {
  const url = new URL(file, new URL(base, globalThis.document?.baseURI ?? location.href));
  const response = await fetch(url, { signal, mode: "same-origin", cache: file.endsWith("native.json") ? "no-cache" : "default" });
  if (!response.ok) throw Error(file);
  return response;
}

async function guanting(base, signal) {
  const [bytes, image, roads] = await Promise.all([
    read(base, "height.bin", signal).then(r => r.arrayBuffer()),
    read(base, "land.jpg", signal).then(r => r.blob()),
    read(base, "roads.json", signal).then(r => r.json()),
  ]);
  if (bytes.byteLength !== 405000 || !Array.isArray(roads)) throw Error("样区格式错误");
  const bitmap = await createImageBitmap(image);
  const texture = globalThis.document ? document.createElement("canvas") : new OffscreenCanvas(1,1);
  texture.width = texture.height = 2000;
  const ctx = texture.getContext("2d");
  try {
    signal.throwIfAborted();
    ctx.drawImage(bitmap, 0, 0, 2000, 2000);
  } finally {
    bitmap.close();
  }
  // Keep roads separate from the old shaded raster so detailed pages and the
  // center texture can draw the same lines without obscuring new land cover.
  const overlay = globalThis.document ? document.createElement('canvas') : new OffscreenCanvas(1,1);
  overlay.width = overlay.height = 2000;
  const lines = overlay.getContext('2d');
  lines.beginPath();
  for (const path of roads) {
    path.forEach(([lng, lat], i) => {
      const x = (lng - 115.5) * 4000, y = (40.6 - lat) * 4000;
      if (i) lines.lineTo(x, y);
      else lines.moveTo(x, y);
    });
  }
  lines.strokeStyle = "#87796088";
  lines.lineWidth = 3;
  lines.stroke();
  lines.strokeStyle = "#fffbed";
  lines.lineWidth = 1.8;
  lines.stroke();
  ctx.drawImage(overlay,0,0);
  return { heights: new DataView(bytes), texture, overlay };
}

function drawRoads(ctx, overlay, x, y, width, height) {
  const sx = ctx.canvas.width/width, sy = ctx.canvas.height/height;
  ctx.drawImage(overlay, (worldX(115.5)-x)*sx, (worldY(40.6)-y)*sy, 42.5*sx, 55.6*sy);
}

async function unpack(base, name, count, signal) {
  const unpackStart = performance.now();
  const file = await read(base, "national/" + name + ".bin", signal);
  const streamStart = performance.now();
  const stream = file.body.pipeThrough(new DecompressionStream("gzip"));
  const data = new Uint8Array(await new Response(stream).arrayBuffer());
  if (data.length !== count) throw Error(name);
  if (globalThis.terrainTrace) {
    performance.measure("fetch", {start: unpackStart, end: streamStart});
    performance.measure("unpack", {start: streamStart});
  }
  return data;
}

// The DEM and cover planes have different resolutions. Interpolate elevation
// across tile edges, keeping discrete land-cover classes at their native scale.
function nearElevations(bounds, tiles, elevations, native = false) {
  const side = native ? 720 : 900, stride = native ? 330 : 66;
  const rate = native ? 3600 : 900;
  // North of 50° the native DEM has 480 columns per tile. Interpolate
  // each row in its own longitude grid, including at the latitude seam.
  function meters(x, y, width) {
    const data = tiles.get(Math.floor(y / side) * stride + Math.floor(x / width));
    const i = (y % side) * width + x % width;
    return (data[i] | data[i + width*side] << 8) << 16 >> 16;
  }
  function horizontal(x, y) {
    const width = native && y < 4*rate ? 480 : side;
    const columns = width * (native ? 5 : 1);
    const u = Math.max(0, Math.min(66*columns-1, x*columns-.5));
    const left = Math.floor(u), right = Math.min(66*columns-1, left+1);
    return meters(left,y,width)*(1-(u-left)) + meters(right,y,width)*(u-left);
  }
  const rows = [new Float64Array(pixels), new Float64Array(pixels)];
  const indices = [-1,-1];
  function row(y) {
    const n = y % 2;
    if (indices[n] !== y) {
      for (let i = 0; i < pixels; i++) rows[n][i] = horizontal(cols[i],y);
      indices[n] = y;
    }
    return rows[n];
  }
  const cols = new Float64Array(pixels);
  for (let i = 0; i < pixels; i++) {
    cols[i] = (bounds.x + i * bounds.width / (pixels-1)) / 85;
  }
  for (let j = 0; j < pixels; j++) {
    const y = (bounds.y + j * bounds.height / (pixels-1)) / 111.2;
    const v = Math.max(0, Math.min(51*rate-1, y*rate-.5));
    const y0 = Math.floor(v), y1 = Math.min(51*rate-1, y0+1), fy = v-y0;

    const a = row(y0), b = row(y1);
    for (let i = 0; i < pixels; i++) {
      const north = a[i], south = b[i];
      const k = j*pixels+i;
      elevations[k] = north*(1-fy) + south*fy;
    }
  }
}

// Land cover is categorical. Blend display colors only, never class numbers.
function nearColors(bounds, tiles, elevations, rgba, native = false) {
  const side = native ? 2400 : 1500, stride = native ? 330 : 66;
  const rate = native ? 12000 : 1500, offset = native ? 1036800 : 1620000;
  function cover(x, y) {
    const data = tiles.get(Math.floor(y / side) * stride + Math.floor(x / side));
    return data[offset + (y % side) * side + x % side];
  }
  function axis(start, width, degrees, limit) {
    return Array.from({length: pixels}, (_, i) => {
      const p = (start + i * width / (pixels - 1)) / degrees * rate - .5;
      const value = Math.min(limit * rate - 1, Math.max(0, p));
      const lo = Math.floor(value);
      const fraction = value - lo;
      return { lo, hi: Math.min(limit * rate - 1, lo + 1), fraction };
    });
  }
  const columns = axis(bounds.x, bounds.width, 85, 66);
  const rows = axis(bounds.y, bounds.height, 111.2, 51);
  for (let j = 0; j < pixels; j++) {
    const { lo: top, hi: bottom, fraction: fy } = rows[j];
    for (let i = 0; i < pixels; i++) {
      const { lo: left, hi: right, fraction: fx } = columns[i];
      const nw = cover(left, top), ne = cover(right, top);
      const sw = cover(left, bottom), se = cover(right, bottom);
      const a = palette[nw], b = palette[ne];
      const c = palette[sw], d = palette[se];
      const k = j * pixels + i;
      const water = (nw === 80 && ne === 80 && sw === 80 && se === 80);
      const shade = water ? 1 : reliefLight(elevations, k, bounds.width, bounds.height);
      const light = native ? 1 + (shade-1)*.55 : shade;
      for (let channel = 0; channel < 3; channel++) {
        const shift = 16 - 8 * channel;
        const north = (a >> shift & 255) * (1-fx) + (b >> shift & 255) * fx;
        const south = (c >> shift & 255) * (1-fx) + (d >> shift & 255) * fx;
        rgba[4*k+channel] = ((1-fy) * north + fy * south) * light;
      }
      rgba[4*k+3] = 255;
    }
  }
}


function reliefLight(z, k, width, height) {
  const x = k % pixels, y = Math.floor(k / pixels);
  const gradient = (r) => {
    const left = Math.min(x, r), right = Math.min(pixels-1-x, r);
    const up = Math.min(y, r), down = Math.min(pixels-1-y, r);
    return (z[k+right] - z[k-left]) / ((left+right) * width)
      + (z[k+down*pixels] - z[k-up*pixels]) / ((up+down) * height);
  };
  // Combine local facets with broader ridge shadows; no procedural height noise.
  const slope = gradient(1) * .52 + gradient(4) * .31 + gradient(12) * .17;
  return 1 + .52 * Math.tanh(slope * 3.2);
}


function baseRaster(bounds, density, tiles, local, elevations, rgba) {
  const { x, y, width, height } = bounds;
  const nx = density <= 50 ? 66 * density : 3 * density;
  const count = density <= 50 ? nx * 51 * density : nx * nx;
  const types = new Uint8Array(pixels * pixels);
  const gx = worldX(115.5), gy = worldY(40.6);
  for (let j = 0; j < pixels; j++) {
    const py = y + j * height / (pixels - 1);
    const row = Math.min(51 * density - 1, Math.round(py / 111.2 * density));
    const ty = Math.floor(row / nx);
    const v = Math.floor((py - gy) / 111.2 * 900);
    for (let i = 0; i < pixels; i++) {
      const px = x + i * width / (pixels - 1);
      const col = Math.min(66 * density - 1, Math.round(px / 85 * density));
      const data = tiles.get(ty * 22 + Math.floor(col / nx));
      const index = row % nx * nx + col % nx;
      const k = j * pixels + i;
      elevations[k] = (data[index] | data[count + index] << 8) << 16 >> 16;
      types[k] = data[2 * count + index];
      if (local && v >= 0 && v < 450) {
        const u = Math.floor((px - gx) / 85 * 900);
        if (u >= 0 && u < 450) elevations[k] = local.heights.getInt16((v * 450 + u) * 2, true);
      }
    }
  }
  for (let k = 0; k < types.length; k++) {
    const color = colors.get(types[k]) ?? 0xece6d8;
    const slope = k >= pixels && k < types.length - pixels && k % pixels && k % pixels !== pixels - 1
      ? (elevations[k + 1] - elevations[k - 1]) / width + (elevations[k + pixels] - elevations[k - pixels]) / height : 0;
    const light = types[k] === 80 ? 1 : 1 + .46 * Math.tanh(slope * 1.45);
    rgba[4*k] = (color >> 16) * light;
    rgba[4*k+1] = (color >> 8 & 255) * light;
    rgba[4*k+2] = (color & 255) * light;
    rgba[4*k+3] = 255;
  }
}

function raster(bounds, density, tiles, local, elevations) {
  const { x, y, width, height } = bounds;
  const rasterStart = performance.now();

  const texture = globalThis.document ? document.createElement("canvas") : new OffscreenCanvas(1,1);
  texture.width = texture.height = pixels;
  const ctx = texture.getContext("2d");
  const image = ctx.createImageData(pixels, pixels);
  const rgba = image.data;
  if (density === 900 || density === 3600) {
    nearElevations(bounds, tiles, elevations, density === 3600);
    nearColors(bounds, tiles, elevations, rgba, density === 3600);
  } else {
    baseRaster(bounds, density, tiles, local, elevations, rgba);
  }
  const gx = worldX(115.5), gy = worldY(40.6);
  ctx.putImageData(image, 0, 0);
  if (local) ctx.drawImage(local.texture, (gx - x) * pixels / width, (gy - y) * pixels / height,
    42.5 * pixels / width, 55.6 * pixels / height);
  const heights = new Float32Array(mesh * mesh);
  for (let j = 0; j < mesh; j++) {
    for (let i = 0; i < mesh; i++) {
      const row = Math.round(j * (pixels - 1) / (mesh - 1));
      const col = Math.round(i * (pixels - 1) / (mesh - 1));
      heights[j * mesh + i] = elevations[row * pixels + col] * .005;
    }
  }
  if (globalThis.terrainTrace) performance.measure('raster', {start: rasterStart});
  return { bounds, heights, texture, density, detail: Boolean(local) };
}

// Fixed geographic pages stay registered when the camera moves. Average the
// palette colors, not the class IDs. Use the local DEM for hill shading.
function landPage(data, key, overlay) {
  const row = Math.floor(key/columns);
  const out = new Uint8ClampedArray(tileSize * tileSize * 4);
  const cols = row < 20 ? 480 : 720;
  const z = k => (data[k] | data[k + cols*720] << 8) << 16 >> 16;
  const color = k => palette[data[1036800 + k]];
  for (let y = 0; y < tileSize; y++) {
    const line = Math.min(718, Math.max(1, Math.floor((y+.5)*720/tileSize))) * cols;
    const cover = Math.floor((y+.5)*2400/tileSize)*2400;
    for (let x = 0; x < tileSize; x++) {
      const k = line + Math.min(cols-2, Math.max(1, Math.floor((x+.5)*cols/tileSize)));
      const i = cover + Math.floor((x+.5)*2400/tileSize);
      const a = color(i-2401), b = color(i-2399), c = color(i+2399), d = color(i+2401);
      const slope = (z(k+1)-z(k-1))*cols/34000 + (z(k+cols)-z(k-cols))*720/44480;
      const light = a === palette[80] && b === a && c === a && d === a ? 1 : 1 + .36*Math.tanh(slope*3);
      const p = (y*tileSize+x)*4;
      for (let n=0; n<3; n++) {
        const shift = 16-8*n;
        out[p+n] = ((a>>shift&255)+(b>>shift&255)+(c>>shift&255)+(d>>shift&255)) * .25 * light;
      }
      out[p+3] = 255;
    }
  }
  const x = (key%columns)*cellWidth, y = row*cellHeight;
  if (!overlay || x >= worldX(116) || x+cellWidth <= worldX(115.5) ||
      y >= worldY(40.1) || y+cellHeight <= worldY(40.6)) return out;
  const canvas = globalThis.document ? document.createElement('canvas') : new OffscreenCanvas(1,1);
  canvas.width = canvas.height = tileSize;
  const ctx = canvas.getContext('2d',{willReadFrequently:true});
  ctx.putImageData(new ImageData(out,tileSize,tileSize),0,0);
  drawRoads(ctx,overlay,x,y,cellWidth,cellHeight);
  return ctx.getImageData(0,0,tileSize,tileSize).data;
}

export function terrainSource(base) {
  const elevations = new Float32Array(pixels * pixels);
  const cache = new Map(), loading = new Map();
  const queue = [];
  let busy = 0;
  function pump() {
    while (busy < 4 && queue.length) {
      const job = queue.shift();
      if (!job.users.size) continue;
      busy++;
      unpack(base, job.file, job.count, job.controller.signal)
        .then(job.resolve, job.reject).finally(() => {
          busy--;
          if (loading.get(job.file) === job) loading.delete(job.file);
          pump();
        });
    }
  }
  function acquire(file, count, signal) {
    signal.throwIfAborted();
    let job = loading.get(file);
    if (!job) {
      job = { file, count, users: new Set(), controller: new AbortController() };
      job.result = new Promise((resolve, reject) => Object.assign(job, { resolve, reject }));
      queue.push(job);
      loading.set(file, job);
    }
    job.users.add(signal);
    function release() {
      job.users.delete(signal);
      if (!job.users.size && loading.get(file) === job) {
        loading.delete(file);
        job.controller.abort();
        job.reject(signal.reason);
      }
    }
    signal.addEventListener("abort", release, { once: true });
    pump();
    return job.result.finally(() => signal.removeEventListener("abort", release));
  }
  let manifestTime = -Infinity;
  let wide, manifest, detail, localUnavailable = false;
  return async (bounds, signal, focus) => {
    const { x, y, width, height } = bounds;
    const span = Math.max(width, height);
    const fineLimit = focus?.pages ? 190 : 145;
    let density = span > 2300 ? 25 : span > 800 ? 50 : span > 265 ? 150 : span > fineLimit ? 450 : 900;
    const tiles = new Map();
    const jobs = [];
    async function cached(file, count, requestSignal = signal) {
      if (globalThis.terrainTrace) performance.measure(cache.has(file) ? "hit" : "miss", {start:0,duration:0});
      const data = cache.get(file) ?? await acquire(file, count, requestSignal);
      requestSignal.throwIfAborted();
      cache.delete(file);
      cache.set(file, data);
      let total = 0;
      for (const item of cache.values()) total += item.byteLength;
      while (total > 48 * 1024 * 1024) {
        const oldest = cache.keys().next().value;
        total -= cache.get(oldest).byteLength;
        cache.delete(oldest);
      }
      if (globalThis.terrainTrace) performance.measure("cacheBytes", {start: 0, duration: 0, detail: total});
      return data;
    }
    async function add(key, file, count, requestSignal) {
      tiles.set(key, await cached(file, count, requestSignal));
    }
    let fallback = false;
    const reuse = focus && wide && !wide.fallback && !wide.localUnavailable && wide.bounds.width === width && wide.bounds.height === height
      && Math.hypot(x-wide.bounds.x, y-wide.bounds.y) < 10;
    if (!reuse) {
      if (density === 900) {
        const requests = [];
        const pad = 1 / 900;
        const north = Math.max(0, Math.floor(y / 111.2 - pad));
        const west = Math.max(0, Math.floor(x / 85 - pad));
        const south = Math.min(50, Math.floor((y + height) / 111.2 + pad));
        const east = Math.min(65, Math.floor((x + width) / 85 + pad));
        for (let j = north; j <= south; j++) {
          for (let i = west; i <= east; i++) {
            requests.push(add(j * 66 + i, ["fine", 72 + i, 53 - j].join("-"), 2 * 900 ** 2 + 1500 ** 2));
          }
        }
        const results = await Promise.allSettled(requests);
        signal.throwIfAborted();
        if (results.some(result => result.status === "rejected")) {
          density = 450;
          fallback = true;
          tiles.clear();
        }
      }
      if (density <= 50) {
        jobs.push(add(0, density === 25 ? "overview" : "regional", 3 * 66 * 51 * density * density));
      } else if (density !== 900) {
        const lastX = Math.min(21, Math.floor(((x + width) / 85 + .5 / density) / 3));
        const lastY = Math.min(16, Math.floor(((y + height) / 111.2 + .5 / density) / 3));
        for (let j = Math.floor(y / 111.2 / 3); j <= lastY; j++) {
          for (let i = Math.floor(x / 85 / 3); i <= lastX; i++) {
            jobs.push(add(j * 22 + i, [density, 72 + 3 * i, 51 - 3 * j].join("-"), 27 * density * density));
          }
        }
      }
      const near = width < 500 && height < 500 && x < worldX(116) && x + width > worldX(115.5)
        && y < worldY(40.1) && y + height > worldY(40.6);
      if (near && !detail && !localUnavailable) {
        jobs.push(guanting(base, signal).then(data => { detail = data; }).catch(error => {
          if (signal.aborted) throw error;
          localUnavailable = true;
        }));
      }
      await Promise.all(jobs);
      signal.throwIfAborted();
      wide = { ...raster(bounds, density, tiles, near && detail, elevations), fallback, localUnavailable: near && localUnavailable };
    }
    const surface = { ...wide, heights: wide.heights.slice() };
    if (!focus) return surface;
    tiles.clear();
    // The base view is ready. Never let an optional stalled page block playback.
    const detailRequest = new AbortController();
    const cancel = () => detailRequest.abort();
    signal.addEventListener('abort',cancel,{once:true});
    const timeout = setTimeout(cancel,4000);
    // 10 km covers at most four 0.2° cells, including the interpolation halo.
    const patch = { x: focus.x - 5, y: focus.y - 5, width: 10, height: 10 };
    try {
      if (performance.now()-manifestTime > 60000) {
        manifest = new Set(await (await read(base, "national/native.json", detailRequest.signal)).json());
        manifestTime = performance.now();
      }
      // Commit the current DEM before optional future pages consume the time budget.
      try {
        await prepareCenter();
      } catch {
        signal.throwIfAborted();
        delete surface.patch;
        surface.nativeUnavailable = true;
      }
      tiles.clear();
      if (focus.pages) {
        const resident = new Set(focus.resident);
        const pages = [];
        const missing = [];
        for (const key of focus.pages) {
          const id = (360 + key%columns) + '-' + (269 - Math.floor(key/columns));
          if (!manifest.has(id)) continue;
          if (resident.has(key)) pages.push({key});
          else missing.push({key,id});
        }
        // Keep no full-route buffers. Only four decoded inputs can be in work at once.
        for (let i=0; i<missing.length; i+=4) {
          if (detailRequest.signal.aborted) break;
          await Promise.all(missing.slice(i,i+4).map(async ({key,id}) => {
            let bytes;
            try {
              bytes = await cached('native-'+id,6796800,detailRequest.signal);
            } catch { signal.throwIfAborted(); return; }
            pages.push({key, pixels: landPage(bytes,key,detail?.overlay)});
          }));
        }
        signal.throwIfAborted();
        surface.pages = pages;
        surface.partial = pages.length < focus.pages.length;
      }
    } catch {
      signal.throwIfAborted();
      surface.nativeUnavailable = !surface.patch;
      surface.partial = !!focus.pages;
    } finally {
      clearTimeout(timeout);
      signal.removeEventListener('abort',cancel);
      cancel();
    }
    return surface;

    async function prepareCenter() {
      if (focus.x < 5.04 || focus.x > east-5.04 || focus.y < 5.04 || focus.y > south-5.04) return surface;
      const requests = [];
      for (let j = Math.floor((patch.y-.04)/22.24); j <= Math.floor((patch.y+10.04)/22.24); j++) {
        for (let i = Math.floor((patch.x-.04)/17); i <= Math.floor((patch.x+10.04)/17); i++) {
          const id = (360+i) + "-" + (269-j);
          if (!manifest.has(id)) return surface;
          requests.push([j*330+i, "native-"+id, 6796800, detailRequest.signal]);
        }
      }
      const results = await Promise.allSettled(requests.map(args => add(...args)));
      if (results.some(result => result.status === 'rejected')) throw Error('近场缺片');
      surface.patch = raster(patch, 3600, tiles, null, elevations);
      const ctx = surface.patch.texture.getContext("2d");
      if (detail) drawRoads(ctx,detail.overlay,patch.x,patch.y,patch.width,patch.height);
      ctx.globalCompositeOperation = "destination-in";
      for (const vertical of [true,false]) {
        const fade = ctx.createLinearGradient(0,0,vertical ? 0 : pixels,vertical ? pixels : 0);
        fade.addColorStop(0,"transparent");
        fade.addColorStop(.08,"black");
        fade.addColorStop(.92,"black");
        fade.addColorStop(1,"transparent");
        ctx.fillStyle = fade;
        ctx.fillRect(0,0,pixels,pixels);
      }
      ctx.globalCompositeOperation = "destination-over";
      const scale = pixels / wide.bounds.width;
      ctx.drawImage(wide.texture, (patch.x-wide.bounds.x)*scale, (patch.y-wide.bounds.y)*scale,
        patch.width*scale, patch.height*scale, 0,0,pixels,pixels);
    }
  };
}
