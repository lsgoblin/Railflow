const ui = selector => document.querySelector(selector);
const next = () => new Promise(requestAnimationFrame);
async function wait(test, message) {
  const start = performance.now();
  while (!test()) {
    if (performance.now()-start > 8000) throw Error(message);
    await next();
  }
}
export async function check() {
  const ready = () => wait(() => !ui("#terrain-controls").hidden, "未恢复");
  const stage = ui(".terrain-stage");
  const status = ui("#terrain [role=status]");
  const changes = [];
  new MutationObserver(() => changes.push(performance.now())).observe(status, {childList:true});
  const times = [];
  for (const deltaY of [100,-100]) {
    const n = changes.length;
    for (let i=0; i<5; i++) {
      stage.dispatchEvent(new WheelEvent("wheel",{deltaY}));
      await next();
    }
    const stop = performance.now();
    await wait(() => changes.length>n, "滚轮换片");
    times.push(Math.round(changes.at(-1)-stop));
  }
  const n = changes.length, start = performance.now();
  ui("#terrain-reset").click();
  await wait(() => changes.length>n, "复位");
  times.push(Math.round(changes.at(-1)-start));
  const context = () => ui("#terrain canvas").getContext("webgl2");
  context().getExtension("WEBGL_lose_context").loseContext();
  await wait(() => !ui("#terrain-retry").hidden, "丢失提示");
  ui("#terrain-retry").click();
  await ready();
  const play = ui("#terrain-play");
  const count = changes.length;
  play.click();
  await wait(() => changes.length>count, "播放起点");
  Object.defineProperty(document,"hidden",{configurable:true,value:true});
  document.dispatchEvent(new Event("visibilitychange"));
  await next();
  const path = ui("#terrain path");
  const d = path.getAttribute("d");
  await new Promise(resolve => setTimeout(resolve,200));
  if (path.getAttribute("d") !== d) throw Error("后台仍在播放");
  delete document.hidden;
  document.dispatchEvent(new Event("visibilitychange"));
  await wait(() => path.getAttribute("d") !== d, "前台未恢复");
  ui("#terrain-stop").click();
  const heaps = [];
  const cycles = new URLSearchParams(location.search).has("long") ? 50 : 10;
  for (let i=0; i<cycles; i++) {
    const gl = context();
    ui("#terrain-play").click();
    ui("#terrain-close").click();
    await next();
    if (stage.childElementCount || !gl.isContextLost()) throw Error("退出残留 " + i);
    globalThis.gc?.();
    heaps.push(performance.memory?.usedJSHeapSize);
    ui("#terrain-open").click();
    await ready();
    if (stage.querySelectorAll("canvas").length !== 1 || !status.textContent.includes("精细近场")) throw Error("重入 " + i);
  }
  return JSON.stringify({times,heaps,forcedGC:!!globalThis.gc});
}
