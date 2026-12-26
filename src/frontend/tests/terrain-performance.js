/* 在 terrain-jz.html?free 页加载模块之前安装。只统计真实 WebGL 提交，不推断显示器呈现时间。 */
(() => {
  const now = () => performance.now();
  const raf = () => new Promise(requestAnimationFrame);
  const frames = [], changes = [];
  const api = WebGL2RenderingContext.prototype;
  const clear = api.clear, upload = api.texImage2D;
  let bytes = 0, pageBytes = 0, pending = false;
  const uploadPage = api.texSubImage3D;
  api.texSubImage3D = function(...args) {
    pageBytes += args.at(-1).byteLength;
    return uploadPage.apply(this,args);
  };
  api.texImage2D = function(...args) {
    const image = args.at(-1);
    bytes += image.width * image.height * 3 + 450 * 450 * 4;
    pending = true;
    return upload.apply(this, args);
  };
  api.clear = function(...args) {
    frames.push(now());
    if (pending) changes.push(frames.at(-1));
    pending = false;
    return clear.apply(this, args);
  };
  function stats(values) {
    values.sort((a,b) => a-b);
    const at = p => values[Math.ceil(p * values.length)-1];
    return [values.length,at(.5),at(.95),at(1),values.filter(n => n>100).length];
  }
  function intervals(first) {
    return stats(frames.slice(first+1).map((t,i) => t-frames[first+i]));
  }
  window.terrainTrace = true;
  window.measureTerrain = async () => {
    const gl = document.querySelector("canvas").getContext("webgl2");
    const stage = gl.canvas.parentElement;
    const info = gl.getExtension("WEBGL_debug_renderer_info");
    const report = {
      gpu:info ? gl.getParameter(info.UNMASKED_RENDERER_WEBGL) : "unknown",
      viewport:[innerWidth,innerHeight,devicePixelRatio], first:frames[0],
    };
    const pointer = (type,x) => stage.dispatchEvent(new PointerEvent(type,{pointerId:1,clientX:x}));
    stage.setPointerCapture = () => {};
    for (const key of ["out","back"]) {
      const first = frames.length, response = [];
      pointer("pointerdown",500);
      let start;
      for (let i=1; i<=20; i++) {
        start = now();
        pointer("pointermove",500 + (key==="out"?1:-1)*i*30);
        await raf();
        if (frames.at(-1) >= start) response.push(frames.at(-1)-start);
      }
      pointer("lostpointercapture",0);
      while (changes.at(-1)<start && now()-start<4000) await raf();
      if (changes.at(-1)<start) throw Error("换片超时");
      report[key] = {frames:intervals(first),response:stats(response),settle:changes.at(-1)-start};
    }
    delete stage.setPointerCapture;
    const speed = new URLSearchParams(location.search).get("speed") || "1";
    document.querySelector("#terrain-speed").value = speed;
    const first = frames.length;
    const start = now();
    document.querySelector("#terrain-play").click();
    while (now()-start < 5500) await raf();
    report.play = intervals(first);
    report.playStart = frames[first]-start;
    report.pageBytes = pageBytes;
    report.bytes = bytes + pageBytes;
    report.switches = changes.length;
    report.heap = performance.memory?.usedJSHeapSize;
    report.timings = Object.fromEntries(["fetch","unpack","raster","upload","drape","draw","labels","transfer","cacheBytes","hit","miss"]
      .map(k => [k,stats(performance.getEntriesByName(k).map(e => e.detail ?? e.duration))]));
    document.querySelector("#terrain-play").click();
    return JSON.stringify(report,(_,x) => typeof x === "number" ? Math.round(x*10)/10 : x);
  };
})();
