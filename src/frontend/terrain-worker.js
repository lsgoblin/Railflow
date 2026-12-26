import { terrainSource } from "./terrain-data.js?v=window1";

let source, active, wideTexture, revision = 0;
self.onmessage = async ({ data }) => {
  active?.abort();
  if (data.cancel) return;
  const { id, base, bounds, focus, known, trace } = data;
  const controller = active = new AbortController();
  self.terrainTrace = trace;
  source ??= terrainSource(base);
  try {
    const surface = await source(bounds, controller.signal, focus);
    controller.signal.throwIfAborted();
    if (wideTexture !== surface.texture) {
      wideTexture = surface.texture;
      revision++;
    }
    const transfer = [];
    for (const page of surface.pages ?? []) if (page.pixels) transfer.push(page.pixels.buffer);
    if (known === revision) {
      delete surface.texture;
      delete surface.heights;
    } else {
      surface.texture = await createImageBitmap(surface.texture);
      transfer.push(surface.texture, surface.heights.buffer);
    }
    if (surface.patch) {
      surface.patch.texture = surface.patch.texture.transferToImageBitmap();
      transfer.push(surface.patch.texture, surface.patch.heights.buffer);
    }
    controller.signal.throwIfAborted();
    const metrics = trace ? performance.getEntriesByType("measure").map(m => [m.name,m.duration,m.detail]) : [];
    performance.clearMeasures();
    self.postMessage({ id, revision, surface, metrics, sent: performance.timeOrigin + performance.now() }, transfer);
  } catch (error) {
    if (!controller.signal.aborted) self.postMessage({ id, error: error.message });
  }
};
