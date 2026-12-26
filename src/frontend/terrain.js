import { appendRoute } from "./map.js?v=terrain1";
import { createRenderer, drape, alignPatch } from "./terrain-surface.js?v=window1";
import { terrainSource, worldX, worldY, east, south } from "./terrain-data.js?v=window1";
import { terrainWindow } from './terrain-window.js';

import { stationLayer } from "./terrain-stations.js";
import { tourSegments } from "./terrain-tour.js";

const maxTilt = 72;
const tourTilt = 90 - 8;
const clamp = (v, min, max) => Math.min(max, Math.max(min, v));
const radians = degrees => degrees * Math.PI / 180;

function fit(camera, lines, stage) {
  const w = stage.clientWidth, h = stage.clientHeight;
  let left = Infinity, right = -Infinity, top = Infinity, bottom = -Infinity;
  for (const { points } of lines) {
    for (const [lng, lat] of points) {
      const x = worldX(lng), y = worldY(lat);
      left = Math.min(left, x);
      right = Math.max(right, x);
      top = Math.min(top, y);
      bottom = Math.max(bottom, y);
    }
  }
  const route = lines.length > 0;
  if (!route) {
    left = 0; right = east;
    top = 0; bottom = south;
  }
  const sideways = route && (w < h) !== (right - left < bottom - top);
  camera.yaw = sideways ? 90 : 0;
  camera.tilt = route ? 53 : 56;
  const spanX = sideways ? bottom - top : right - left;
  const spanY = sideways ? right - left : bottom - top;
  camera.x = clamp((left + right) / 2, 0, east);
  camera.y = clamp((top + bottom) / 2, 0, south);
  camera.px = Math.min(w * .84 / Math.max(30, spanX),
    Math.max(80, h - 260) / (Math.max(30, spanY) * Math.cos(radians(camera.tilt)) + 20));
}

function viewport(camera, stage, [c, s, ct]) {
  const w = stage.clientWidth / camera.px;
  const h = stage.clientHeight / camera.px / ct;
  // 为视野边缘留出平移和高山投影所需的余量。
  const margin = clamp(Math.max(w, h) * .25, 12, 60);
  const relief = 12 * Math.sqrt(1 - ct * ct) / ct;
  const width = Math.min(east, (w * Math.abs(c) + h * Math.abs(s)) * 1.12 + margin + relief * Math.abs(s));
  const height = Math.min(south, (w * Math.abs(s) + h * Math.abs(c)) * 1.12 + margin + relief * Math.abs(c));
  return {
    x: clamp(camera.x - width / 2, 0, east - width),
    y: clamp(camera.y - height / 2, 0, south - height),
    width, height,
  };
}

// 一次只发布一个相机请求。仅确认主线程已收到的远景版本。
function cameraSource(base, lifetime) {
  if (!globalThis.OffscreenCanvas || !globalThis.Worker) return terrainSource(base);
  let worker;
  try {
    worker = new Worker(new URL("./terrain-worker.js?v=window1", import.meta.url), { type: "module" });
  } catch {
    return terrainSource(base);
  }
  let id = 0, known, wide, fallback;
  lifetime.addEventListener("abort", () => worker.terminate());
  return (bounds, signal, focus) => {
    if (fallback) return fallback(bounds, signal, focus);
    return new Promise((resolve, reject) => {
      const token = ++id;
      function cancel() {
        worker.postMessage({ cancel: true });
        reject(signal.reason);
      }
      signal.addEventListener("abort", cancel, { once: true });
      worker.onerror = () => {
        worker.terminate();
        fallback = terrainSource(base);
        signal.removeEventListener("abort", cancel);
        if (!signal.aborted) resolve(fallback(bounds, signal, focus));
      };
      worker.onmessage = ({ data }) => {
        if (signal.aborted || token !== data.id) {
          data.surface?.texture?.close();
          data.surface?.patch?.texture.close();
          return;
        }
        signal.removeEventListener("abort", cancel);
        if (data.error) return reject(Error(data.error));
        if (globalThis.terrainTrace) {
          for (const [name,duration,detail] of data.metrics) performance.measure(name, {start:0,duration,detail});
          performance.measure("transfer", {start: Math.max(0,data.sent-performance.timeOrigin)});
        }
        const surface = data.surface;
        if (known !== data.revision) {
          known = data.revision;
          wide = { texture: surface.texture, heights: surface.heights };
        }
        resolve({ ...surface, ...wide });
      };
      worker.postMessage({ id: token, known, base: new URL(base, document.baseURI).href,
        bounds, focus, trace: !!globalThis.terrainTrace });
    });
  };
}

function mountCamera(dialog, gl, source, routes, signal, fail, enableNative, directory) {
  const stage = gl.canvas.parentNode;
  const status = dialog.querySelector('[role="status"]');
  const renderer = createRenderer(gl);
  const svg = document.createElementNS("http://www.w3.org/2000/svg", "svg");
  stage.append(svg);
  const stations = stationLayer(stage, directory, signal, schedule);
  const camera = {};
  let frame, timer, pending, current, paths = [];
  function angles() {
    const a = radians(camera.yaw), b = radians(camera.tilt);
    return [Math.cos(a), Math.sin(a), Math.cos(b), Math.sin(b)];
  }
  function paint() {
    frame = 0;
    const w = stage.clientWidth, h = stage.clientHeight;
    if (!w || !h || !current) return;
    // 大幅跳转时保留上一帧，直到目的地的地形和轨迹一起到达。
    const b = current.surface.bounds;
    if (camera.x < b.x || camera.x > b.x+b.width || camera.y < b.y || camera.y > b.y+b.height) return;
    const ratio = Math.min(devicePixelRatio, 2);
    if (gl.canvas.width !== Math.round(w * ratio)) gl.canvas.width = Math.round(w * ratio);
    if (gl.canvas.height !== Math.round(h * ratio)) gl.canvas.height = Math.round(h * ratio);
    const [c, s, ct, st] = angles();
    const px = camera.px;
    const drawStart = performance.now();
    renderer.draw(camera, [c, s, ct, st], 2 * px / w, 2 * px / h);
    if (globalThis.terrainTrace) performance.measure('draw', {start: drawStart});
    function project([x, y, z]) {
      x -= camera.x;
      y -= camera.y;
      return [w / 2 + px * (x * c + y * s), h / 2 + px * ((y * c - x * s) * ct - (z - current.surface.reference) * st)];
    }
    const labelsStart = performance.now();
    stations.draw(current.surface, project, w, h);
    if (globalThis.terrainTrace) performance.measure('labels', {start: labelsStart});
    for (const path of paths) {
      let d = "", previous, connected = false;
      for (const point of path.points) {
        const [u,v] = project(point);
        if (previous) {
          const [x,y] = previous;
          if ((u < -8 && x < -8) || (u > w+8 && x > w+8) ||
              (v < -8 && y < -8) || (v > h+8 && y > h+8)) {
            connected = false;
          } else {
            if (!connected) d += "M" + x.toFixed(2) + " " + y.toFixed(2);
            d += "L" + u.toFixed(2) + " " + v.toFixed(2);
            connected = true;
          }
        }
        previous = [u,v];
      }
      if (path.d === d) continue;
      path.d = d;
      for (const stroke of path.strokes) stroke.setAttribute("d", d);
    }
  }
  function schedule() {
    if (!frame) frame = requestAnimationFrame(paint);
  }
  async function load(target = camera, reusePaths = false) {
    const started = performance.now();
    const controller = new AbortController();
    pending = controller;
    const bounds = viewport(camera, stage, angles());
    const near = enableNative && (tour || camera.px >= 10);
    if (tour || near) {
      // 旋转时保持视口四角在同一块地形内，给下一次加载留出路程。
      const size = Math.hypot(stage.clientWidth, stage.clientHeight / angles()[2]) / camera.px + (tour ? 64 : 48);
      Object.assign(bounds, { width: size, height: size,
        x: clamp(target.x - size / 2, 0, east - size),
        y: clamp(target.y - size / 2, 0, south - size) });
    }
    const { lines, missing } = routes();
    try {
      const focus = near && { x: target.x, y: target.y };
      if (near && camera.px >= 10) {
        focus.pages = terrainWindow(camera, stage.clientWidth/camera.px, stage.clientHeight/camera.px/angles()[2],
          tour && !tour.paused && segments[tour.index], tour?.distance, Number(speed.value));
        focus.resident = renderer.resident();
      }
      const surface = await source(bounds, controller.signal, focus);
      if (controller.signal.aborted) return;
      // 高海拔近景围绕镜头中心的地面旋转，避免整个山体被抬出屏幕。
      const { heights, bounds: loaded } = surface;
      const side = Math.sqrt(heights.length);
      const col = Math.round((camera.x - loaded.x) / loaded.width * (side-1));
      const row = Math.round((camera.y - loaded.y) / loaded.height * (side-1));
      const reference = heights[row*side + col] * clamp((camera.px - 2) / 12, 0, 1);
      surface.reference = reference || 0;
      if (surface.patch) alignPatch(surface, 0);
      const uploadStart = performance.now();
      renderer.update(surface);
      if (globalThis.terrainTrace) performance.measure('upload', {start: uploadStart});
      current = { px: camera.px, tilt: camera.tilt, yaw: target.yaw, lines, missing, surface, patch: !!surface.patch };
      if (tour) {
        if (tour.cut) progress.textContent = `第 ${tour.index + 1} / ${segments.length} 段`;
        tour.loading = false;
        tour.delay = Math.min(.45, (performance.now()-started)/1000);
      }
      const previous = paths;
      const drapeStart = performance.now();
      paths = drape(lines, surface).paths;
      if (globalThis.terrainTrace) performance.measure('drape', {start: drapeStart});
      if (reusePaths && paths.length === previous.length &&
          paths.every((path,i) => path.role === previous[i].role)) {
        paths.forEach((path,i) => { path.strokes = previous[i].strokes; });
      } else {
        svg.replaceChildren();
        const flow = document.createElementNS(svg.namespaceURI, "g");
        for (const path of paths) {
          const group = document.createElementNS(svg.namespaceURI, "g");
          svg.append(group);
          appendRoute(group, flow, { fill: "none", "stroke-linecap": "round", "stroke-linejoin": "round" }, path.role);
          path.strokes = [...group.children, flow.lastElementChild];
        }
        svg.append(flow);
      }
      dialog.querySelector("#terrain-controls").hidden = false;
      const notes = ["全国地形"];
      if (surface.density === 900) notes.push("高清近景");
      if (surface.patch) notes.push("精细近场");
      if (surface.partial) notes.push("部分地表已回退");
      if (surface.nativeUnavailable) notes.push("精细近场不可用，已回退");
      if (surface.fallback) notes.push("高清数据暂不可用，已显示基础地形");
      const inGuanting = lines.some(line => line.points.some(([lng, lat]) =>
        lng >= 115.5 && lng < 116 && lat > 40.1 && lat <= 40.6));
      if (surface.detail && inGuanting) notes.push("含官厅精细区");
      if (surface.localUnavailable && inGuanting) notes.push("官厅精细数据不可用，已显示全国分区");
      if (!lines.length && !missing) notes.push("暂无方案");
      if (missing) notes.push(missing + " 段暂无轨迹" + (lines.length ? "，浏览时跳过" : ""));
      if (!tour) {
        play.disabled = speed.disabled = !segments.length;
      }
      if (lines.some(line => line.points.some(([lng, lat]) => lng < 72 || lng > 138 || lat < 3 || lat > 54))) {
        notes.push("部分线路超出覆盖范围");
      }
      status.textContent = notes.join(" · ");
      dialog.querySelector("#terrain-resolution").textContent =
        surface.patch ? "中心 10 km 精细高程每度 3600 行，北纬 50° 起每度 2400 列，地表分类每度 12000 点。网格 450 × 450，中心纹理 1024 × 1024。" :
        surface.density === 900
          ? "近景高程每度 900 行，北纬 50° 起每度 600 列。地表分类每度 1,500 点。按当前视野绘制 450 × 450 地形网格。"
          : "当前分区每度 " + surface.density + " 个采样点，按视野重采样至 450 × 450 网格。";
      if (surface.pages?.length) dialog.querySelector('#terrain-resolution').textContent +=
        ' 视野地表按 0.2° 分块，单片 768 × 768，未覆盖处沿用外围地形。';
      // 新地形与新轨迹同帧呈现，避免换块时出现空路径。
      cancelAnimationFrame(frame);
      paint();
    } catch {
      if (!controller.signal.aborted) fail("地形资源加载失败");
    }
  }
  function move() {
    pending?.abort();
    clearTimeout(timer);
    schedule();
    const p = current?.surface.patch?.bounds;
    if (!tour && p && camera.px === current.px && camera.tilt === current.tilt && camera.yaw === current.yaw &&
        camera.x === p.x + 5 && camera.y === p.y + 5) return;
    timer = setTimeout(load, 80);
  }
  function reset() {
    stop();
    play.disabled = true;
    const { lines, initialFocus, plan } = routes();
    stations.setPlan(plan);
    segments = tourSegments(lines);
    fit(camera, lines, stage);
    if (!current && initialFocus) {
      camera.x = worldX(initialFocus[0]);
      camera.y = worldY(initialFocus[1]);
      camera.yaw = 0;
      camera.tilt = 48;
      camera.px = 90;
    }
    pending?.abort();
    clearTimeout(timer);
    cancelAnimationFrame(frame);
    frame = 0;
    load();
  }
  function zoom(factor) {
    camera.px = clamp(camera.px * factor, .025, 96);
    move();
  }
  const on = (el, name, fn) => el.addEventListener(name, fn, { signal });
  on(dialog.querySelector("#terrain-reset"), "click", reset);
  const play = dialog.querySelector("#terrain-play");
  const speed = dialog.querySelector("#terrain-speed");
  const end = dialog.querySelector("#terrain-stop");
  const progress = dialog.querySelector("#terrain-progress");
  let segments = [], tour, animation;
  function stop(message = "") {
    cancelAnimationFrame(animation);
    tour = null;
    play.textContent = "行程浏览";
    end.hidden = true;
    progress.textContent = message;
  }
  function follow(cut) {
    const pose = segments[tour.index].pose(tour.distance);
    const w = stage.clientWidth, h = stage.clientHeight;
    // 压低镜头时维持原有的地面视野对角线，避免切换到更粗的地形层。
    const diagonal = tilt => Math.hypot(w, h / Math.cos(radians(tilt)));
    const px = Math.min(w, h) / 32 * diagonal(tourTilt) / diagonal(54);
    Object.assign(camera, pose, { tilt: tourTilt, px });
    const turning = Math.cos(radians(camera.yaw-tour.yaw)) < Math.cos(radians(12));
    if (cut || (!tour.loading && (turning || Math.hypot(camera.x - tour.x, camera.y - tour.y) > (current?.patch ? 2.5 : 10)))) {
      pending?.abort();
      clearTimeout(timer);
      // 沿当前乘车区间前瞻，不跨越换乘或轨迹缺口。
      const segment = segments[tour.index];
      const lead = cut ? 0 : Math.min(2, 5 * Number(speed.value) * (tour.delay ?? .15));
      const target = segment.pose(Math.min(segment.length, tour.distance + lead));
      Object.assign(tour, { x: target.x, y: target.y, yaw: pose.yaw, loading: true, cut });
      if (cut) {
        cancelAnimationFrame(frame);
        frame = 0;
        tour.last = null;
        progress.textContent = '正在准备沿途地形…';
      }
      load(target, !cut);
    }
    if (!cut) schedule();
  }
  function cancelAhead() {
    if (tour?.loading && !tour.cut) {
      pending.abort();
      tour.loading = false;
      tour.x = Infinity;
    }
  }
  function tick(now) {
    if (!tour || tour.paused || document.hidden) return;
    if (tour.last !== null || !tour.loading) {
      const dt = (now - (tour.last ?? now)) / 1000;
      tour.last = now;
      tour.distance += dt * 5 * Number(speed.value);
      const length = segments[tour.index].length;
      if (tour.distance >= length) {
        tour.distance = length;
        if (tour.index + 1 === segments.length) {
          follow(false);
          stop("浏览结束");
          move();
          return;
        }
        tour.index++;
        tour.distance = 0;
        follow(true);
      } else follow(false);
    }
    animation = requestAnimationFrame(tick);
  }
  on(document, "visibilitychange", () => {
    if (!tour) return;
    tour.last = null;
    cancelAnimationFrame(animation);
    if (document.hidden) cancelAhead();
    else if (!tour.paused) animation = requestAnimationFrame(tick);
  });
  on(play, "click", () => {
    if (!tour) {
      pointers.clear();
      tour = { index: 0, distance: 0, paused: false };
      end.hidden = false;
      follow(true);
    } else {
      tour.paused = !tour.paused;
      if (tour.paused && !(tour.cut && tour.loading)) {
        cancelAhead();
        // The last moving window may be aligned to a bend ahead of this pose.
        tour.x = Infinity;
        tour.loading = true;
        tour.cut = false;
        load({ ...camera }, true);
      }
      tour.last = null;
      cancelAnimationFrame(animation);
    }
    play.textContent = tour.paused ? "继续" : "暂停";
    if (!tour.paused) animation = requestAnimationFrame(tick);
  });
  on(speed, "change", () => {
    if (!tour || tour.paused) return;
    if (tour.loading && tour.cut) follow(true);
    else {
      cancelAhead();
      tour.x = Infinity;
    }
  });
  on(end, "click", () => {
    stop();
    move();
  });
  on(dialog, "keydown", e => {
    if (e.altKey || e.ctrlKey || e.metaKey || e.target === speed || play.closest("[hidden]")) return;
    if (e.key.toLowerCase() === "r") return reset();
    if (tour || !["ArrowLeft","ArrowRight","ArrowUp","ArrowDown"].includes(e.key)) return;
    e.preventDefault();
    if (e.key === "ArrowLeft") camera.yaw -= 5;
    if (e.key === "ArrowRight") camera.yaw += 5;
    if (e.key === "ArrowUp") camera.tilt = Math.max(0, camera.tilt - 4);
    if (e.key === "ArrowDown") camera.tilt = Math.min(maxTilt, camera.tilt + 4);
    move();
  });
  on(stage, "wheel", event => {
    event.preventDefault();
    if (!tour) zoom(Math.exp(-event.deltaY * .001));
  });
  const pointers = new Map();
  on(stage, "pointerdown", e => {
    if (tour || e.button !== 0 || pointers.size >= 2) return;
    stage.setPointerCapture(e.pointerId);
    pointers.set(e.pointerId, e);
  });
  on(stage, "lostpointercapture", e => pointers.delete(e.pointerId));
  on(stage, "pointermove", e => {
    const drag = pointers.get(e.pointerId);
    if (!drag) return;
    pointers.set(e.pointerId, e);
    if (pointers.size === 2) {
      const other = [...pointers.values()].find(p => p !== e);
      const x = drag.clientX - other.clientX, y = drag.clientY - other.clientY;
      const u = e.clientX - other.clientX, v = e.clientY - other.clientY;
      camera.yaw -= (Math.atan2(v,u) - Math.atan2(y,x)) * 180 / Math.PI;
      camera.tilt = clamp(camera.tilt + (v - y) * .15, 0, maxTilt);
      zoom(Math.max(1, Math.hypot(u,v)) / Math.max(1, Math.hypot(x,y)));
      return;
    }
    const [c, s, ct] = angles();
    const u = (e.clientX - drag.clientX) / camera.px;
    const v = (e.clientY - drag.clientY) / camera.px / ct;
    camera.x = clamp(camera.x - u * c + v * s, 0, east);
    camera.y = clamp(camera.y - u * s - v * c, 0, south);
    move();
  });
  let width = stage.clientWidth, height = stage.clientHeight;
  const observer = new ResizeObserver(() => {
    if (width === stage.clientWidth && height === stage.clientHeight) return;
    width = stage.clientWidth;
    height = stage.clientHeight;
    if (!width || !height) return;
    if (tour) follow(true);
    else reset();
  });
  observer.observe(stage);
  signal.addEventListener("abort", () => {
    clearTimeout(timer);
    pending?.abort();
    cancelAnimationFrame(frame);
    stop();
    observer.disconnect();
  });
  reset();
  return () => {
    const { lines, missing, plan } = routes();
    stations.setPlan(plan);
    if (current?.missing === missing && current.lines.length === lines.length &&
        lines.every((line, i) => line.points === current.lines[i].points && line.role === current.lines[i].role)) return schedule();
    svg.replaceChildren();
    reset();
  };
}

export function mountTerrain(routes, base, enableNative = false, directory) {
  const dialog = document.querySelector("#terrain");
  const open = document.querySelector("#terrain-open");
  const stage = dialog.querySelector(".terrain-stage");
  const status = dialog.querySelector('[role="status"]');
  const controls = dialog.querySelector("#terrain-controls");
  const retry = dialog.querySelector("#terrain-retry");
  const narrow = matchMedia("(max-width: 767px)");
  function positionEntry() {
    const host = narrow.matches ? "#panel-head" : ".map-tools";
    document.querySelector(host).prepend(open);
  }
  narrow.addEventListener("change", positionEntry);
  positionEntry();
  let request, refresh;
  function clear() {
    refresh = null;
    request?.abort();
    request = null;
    stage.replaceChildren();
    controls.hidden = true;
    retry.hidden = true;
    dialog.querySelector("#terrain-resolution").textContent = "";
  }
  function fail(message) {
    clear();
    status.textContent = message;
    retry.hidden = false;
  }
  function start() {
    clear();
    if (!base) {
      status.textContent = "尚未配置地形覆盖数据";
      return;
    }
    request = new AbortController();
    const { signal } = request;
    status.textContent = "正在加载全国地形…";
    try {
      const canvas = document.createElement("canvas");
      const gl = canvas.getContext("webgl2", { antialias: true });
      if (!gl) return fail("无法显示地形，请检查 WebGL 2 和硬件加速");
      signal.addEventListener("abort", () => gl.getExtension("WEBGL_lose_context")?.loseContext());
      canvas.addEventListener("webglcontextlost", () => fail("地形渲染中断"), { signal });
      stage.append(canvas);
      refresh = mountCamera(dialog, gl, cameraSource(base, signal), routes, signal, fail, enableNative, directory);
    } catch {
      fail("当前设备无法绘制地形");
    }
  }
  function exit() {
    clear();
    dialog.querySelector("details").open = false;
    dialog.close();
    open.focus({ preventScroll: true });
  }
  open.addEventListener("click", () => {
    if (dialog.open) return;
    dialog.showModal();
    start();
  });
  retry.addEventListener("click", start);
  dialog.querySelector("#terrain-close").addEventListener("click", exit);
  dialog.addEventListener("cancel", e => { e.preventDefault(); exit(); });
  for (const type of ["click", "keydown", "pointermove", "pointerup"]) {
    dialog.addEventListener(type, e => e.stopPropagation());
  }
  return () => refresh?.();
}
