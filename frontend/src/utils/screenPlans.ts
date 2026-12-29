import { onBeforeUnmount, shallowReactive, watch } from 'vue';
import { CanvasTexture, SRGBColorSpace } from 'three';
import http from '../api/http';
import {
  activeMap, inPlan, normalizeInfoPoint, normalizeMarker, projectFeatures, rackLocations,
  type FloorMarker, type InfoPointDetail, type MapAsset, type ProjectedFeature, type PublishedDrawingFeature
} from './floorPlan';

export interface ScreenPlan {
  status: '加载中' | '无图纸' | '加载失败' | '已加载';
  asset?: MapAsset;
  url?: string;
  ratio?: number;
  texture?: CanvasTexture;
  features: ProjectedFeature[];
  locations: ReturnType<typeof rackLocations>;
  geometryLoading?: boolean;
  geometryError?: boolean;
  details?: { markers: FloorMarker[]; points: InfoPointDetail[]; error: boolean };
}

// 只对转换器输出的透明 SVG 适配中性色线条，保留彩色图层和有底色的原图。
function paperSvg(source: string) {
  const monochrome = /^(?:#(?:fff(?:fff)?|000(?:000)?)|white|black)$/i;
  const recolor = (css: string) => css.replace(/\b(stroke|fill)\s*:\s*([^;}\s]+)/gi,
    (match, key, value) => monochrome.test(value) ? key + ':#213e59' : match);
  // SheetBackend 以集中样式、透明底和 class 路径输出。只改样式区，避免展开整张路径树。
  const end = source.indexOf('</defs>');
  if (end > 0 && source.includes('<defs><style>')) {
    const body = source.slice(end + 7);
    const background = /^<rect [^>]* fill-opacity="0(?:\.0+)?"\s*\/>/.exec(body);
    if (background && !/<(?:rect|style)\b|\s(?:stroke|fill)\s*=/.test(body.slice(background[0].length))) {
      return source.slice(0, end).replace(/<style>([^<]*)<\/style>/g,
        (_, css) => '<style>' + recolor(css) + '</style>') + source.slice(end);
    }
  }
  const doc = new DOMParser().parseFromString(source, 'image/svg+xml');
  if (doc.documentElement.localName !== 'svg' || doc.querySelector('parsererror')) throw Error('无效图纸');
  if (Array.from(doc.querySelectorAll('rect')).some(rect => {
    const fill = rect.getAttribute('fill') || '';
    return !/^(none|transparent|#[0-9a-f]{6}00)$/i.test(fill)
      && Number(rect.getAttribute('fill-opacity') ?? 1) !== 0 && Number(rect.getAttribute('opacity') ?? 1) !== 0;
  })) return source;
  for (const node of doc.querySelectorAll('path, line, polyline, polygon, g, text')) {
    for (const attr of ['stroke', 'fill']) {
      if (monochrome.test(node.getAttribute(attr) || '')) node.setAttribute(attr, '#213e59');
    }
  }
  for (const style of doc.querySelectorAll('style')) {
    style.textContent = recolor(style.textContent || '');
  }
  return new XMLSerializer().serializeToString(doc);
}

async function drawing(asset: MapAsset, signal: AbortSignal, size: number) {
  const response = await fetch(asset.fileUrl, { signal });
  if (!response.ok) throw Error('底图读取失败');
  const blob = asset.assetType === 'CAD_SVG'
    ? new Blob([paperSvg(await response.text())], { type: 'image/svg+xml' })
    : await response.blob();
  const url = URL.createObjectURL(blob);
  try {
    const image = new Image();
    image.src = url;
    await image.decode();
    signal.throwIfAborted();
    const ratio = image.naturalWidth / image.naturalHeight;
    const canvas = document.createElement('canvas');
    canvas.width = Math.max(1, Math.round(size * Math.min(1, ratio)));
    canvas.height = Math.max(1, Math.round(size * Math.min(1, 1 / ratio)));
    const ctx = canvas.getContext('2d')!;
    ctx.fillStyle = '#fff';
    ctx.fillRect(0, 0, canvas.width, canvas.height);
    ctx.drawImage(image, 0, 0, canvas.width, canvas.height);
    const texture = new CanvasTexture(canvas);
    texture.colorSpace = SRGBColorSpace;
    texture.anisotropy = 4;
    return { url, texture, ratio };
  } catch (error) {
    URL.revokeObjectURL(url);
    throw error;
  }
}

function release(plan?: ScreenPlan) {
  plan?.texture?.dispose();
  if (plan?.url) URL.revokeObjectURL(plan.url);
}

async function loadGeometry(id: number, sheetId: number, signal: AbortSignal) {
  try {
    const result = await http.get<PublishedDrawingFeature[]>('/cad/floors/' + id + '/geometry', { signal });
    const bound = result.data.filter(feature => feature.targetId &&
      (feature.featureType === 'ROOM' || feature.featureType === 'CABINET'));
    const features = projectFeatures(bound, sheetId);
    return { features, locations: rackLocations(features) };
  } catch {
    return { geometryError: true };
  }
}

export function useScreenPlans(ids: () => number[], selectedId: () => number | undefined, detailId: () => number | undefined, changed: (id: number) => void) {
  const plans = shallowReactive(new Map<number, ScreenPlan>());
  const controllers = new Map<number, AbortController>();
  const queue = new Set<number>();
  let running = 0;

  async function load(id: number) {
    const controller = new AbortController();
    const { signal } = controller;
    controllers.set(id, controller);
    const previous = plans.get(id);
    const next = shallowReactive<ScreenPlan>({ status: '加载中', features: [], locations: new Map() });
    let published = false;
    if (!previous) plans.set(id, { ...next });
    const timeout = window.setTimeout(() => controller.abort(), 30000);
    try {
      const { data } = await http.get('/maps', { params: { floorId: id, current: 1, size: 200 }, signal });
      const asset = activeMap(data.records, id);
      if (!asset) {
        next.status = '无图纸';
      } else {
        next.asset = asset;
        let geometryReady = false;
        const geometry = asset.sourceType === 'CAD_IMPORT' && asset.sourceSheetId
          ? loadGeometry(id, asset.sourceSheetId, signal).then(result => {
            Object.assign(next, result);
            geometryReady = true;
          }) : undefined;
        const cached = previous?.asset;
        if (previous?.texture && cached?.id === asset.id && cached.versionNo === asset.versionNo &&
          cached.fileUrl === asset.fileUrl) {
          Object.assign(next, { texture: previous.texture, ratio: previous.ratio, url: previous.url });
        } else {
          const size = Math.min(1536, Math.max(256, Math.floor(4096 / Math.sqrt(ids().length))));
          Object.assign(next, await drawing(asset, signal, size));
        }
        next.status = '已加载';
        if (geometry) {
          if (controllers.get(id) !== controller) return;
          if (!geometryReady && previous?.texture !== next.texture) {
            next.geometryLoading = true;
            plans.set(id, next);
            published = true;
            release(previous);
            changed(id);
          }
          await geometry;
          next.geometryLoading = false;
        }
      }
    } catch {
      controller.abort();
      next.status = '加载失败';
    } finally {
      window.clearTimeout(timeout);
      if (controllers.get(id) === controller) {
        controllers.delete(id);
        if (!published && previous?.texture !== next.texture) release(previous);
        plans.set(id, next);
        changed(id);
      } else if (!published && previous?.texture !== next.texture) release(next);
    }
  }

  function drain() {
    while (running < 3 && queue.size) {
      const selected = selectedId();
      const id = selected != null && queue.has(selected) ? selected : queue.values().next().value!;
      queue.delete(id);
      running++;
      void load(id).finally(() => { running--; drain(); });
    }
  }

  function refresh() {
    for (const id of ids()) if (!controllers.has(id)) queue.add(id);
    drain();
  }

  function remove(id: number) {
    queue.delete(id);
    controllers.get(id)?.abort();
    controllers.delete(id);
    release(plans.get(id));
    plans.delete(id);
  }

  watch(ids, current => {
    const valid = new Set(current);
    for (const id of [...plans.keys(), ...queue]) if (!valid.has(id)) remove(id);
    for (const id of valid) if (!plans.has(id)) queue.add(id);
    drain();
  }, { immediate: true });

  watch(() => plans.get(detailId() ?? -1), async (plan, _, cleanup) => {
    if (!plan?.url || !plan.asset || plan.details) return;
    const { floorId, id } = plan.asset;
    const controller = new AbortController();
    const { signal } = controller;
    cleanup(() => controller.abort());
    const [rooms, points] = await Promise.allSettled([
      http.get<unknown[]>('/floors/' + floorId + '/markers', { signal }),
      http.get<unknown[]>('/info-points/map-markers', { params: { floorId }, signal })
    ]);
    if (signal.aborted || plans.get(floorId) !== plan) return;
    const details = {
      markers: rooms.status === 'fulfilled' ? rooms.value.data.map(normalizeMarker).filter(m =>
        m.floorId === floorId && m.targetType === 'ROOM' && m.markerType !== 'INFO_POINT' && inPlan(m.xPercent, m.yPercent)) : [],
      points: points.status === 'fulfilled' ? points.value.data.map(normalizeInfoPoint).filter(p =>
        p.floorId === floorId && p.mapAssetId === id && inPlan(p.xPercent, p.yPercent)) : [],
      error: rooms.status === 'rejected' || points.status === 'rejected'
    };
    plan.details = details;
  }, { immediate: true });

  onBeforeUnmount(() => {
    queue.clear();
    for (const id of plans.keys()) remove(id);
  });
  return { plans, refresh };
}
