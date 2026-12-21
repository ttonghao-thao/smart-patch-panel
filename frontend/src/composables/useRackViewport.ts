import { nextTick, ref, type Ref } from 'vue';

export function useRackViewport(canvas: Ref<HTMLElement | undefined>, enabled = () => true) {
  const panning = ref(false);
  let panStart: { pointerId: number; x: number; y: number; left: number; top: number } | undefined;
  let suppressPanClick = false;
  function startPan(event: PointerEvent) {
    suppressPanClick = false;
    const viewport = canvas.value;
    if (!viewport || !enabled() || (event.button !== 0 && event.button !== 1)) return;
    if (viewport.scrollWidth <= viewport.clientWidth && viewport.scrollHeight <= viewport.clientHeight) return;
    const target = event.target as Element;
    const control = target.closest('button, [role="button"], .link-path, .link-halo, .drag-handle, .hit, a, input');
    if (event.button === 0 && control && !control.classList.contains('rack-unit-hit')) return;
    if (event.button === 1) event.preventDefault();
    panStart = { pointerId: event.pointerId, x: event.clientX, y: event.clientY, left: viewport.scrollLeft, top: viewport.scrollTop };
  }

  function movePan(event: PointerEvent) {
    const viewport = canvas.value;
    if (!viewport || panStart?.pointerId !== event.pointerId) return;
    const dx = event.clientX - panStart.x;
    const dy = event.clientY - panStart.y;
    if (!panning.value && Math.hypot(dx, dy) < 4) return;
    if (!panning.value) {
      viewport.setPointerCapture(event.pointerId);
      panning.value = true;
      suppressPanClick = true;
    }
    viewport.scrollTo(panStart.left - dx, panStart.top - dy);
  }

  function endPan(event: PointerEvent) {
    if (panStart?.pointerId !== event.pointerId) return;
    panStart = undefined;
    panning.value = false;
  }

  function preventPanClick(event: MouseEvent) {
    if (!suppressPanClick || !event.detail) return;
    suppressPanClick = false;
    event.stopPropagation();
    event.preventDefault();
  }

  return { panning, handlers: {
    pointerdown: startPan, pointermove: movePan, pointerup: endPan,
    pointercancel: endPan, lostpointercapture: endPan,
    pointerleave: (event: PointerEvent) => { if (!panning.value) endPan(event); },
    clickCapture: preventPanClick
  } };
}

export async function zoomAt(event: WheelEvent, viewport: HTMLElement, stage: Element,
  current: number, min: number, max: number, apply: (value: number) => void) {
  if (!event.deltaY) return;
  event.preventDefault();
  const rect = stage.getBoundingClientRect();
  if (!rect.width || !rect.height) return;
  const x = (event.clientX - rect.left) / rect.width;
  const y = (event.clientY - rect.top) / rect.height;
  const delta = event.deltaY * (event.deltaMode === 1 ? 16 : event.deltaMode === 2 ? viewport.clientHeight : 1);
  const nextHeight = Math.min(max, Math.max(
    min, current * Math.exp(-delta * 0.002)
  ));
  if (nextHeight === current) return;
  apply(nextHeight);
  await nextTick();
  const nextRect = stage.getBoundingClientRect();
  viewport.scrollBy(nextRect.left + x * nextRect.width - event.clientX, nextRect.top + y * nextRect.height - event.clientY);
}
