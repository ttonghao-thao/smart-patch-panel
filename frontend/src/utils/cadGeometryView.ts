import type { CadPosition, CadRegistration } from '../types/cadRecognition';

const SVG = 'http://www.w3.org/2000/svg';

async function readSvg(url: string, hidden: Set<string>, signal: AbortSignal) {
  const response = await fetch(url, { signal });
  if (!response.ok) throw new Error('CAD SVG 读取失败');
  const document = new DOMParser().parseFromString(await response.text(), 'image/svg+xml');
  const root = document.documentElement;
  if (root.localName !== 'svg' || root.namespaceURI !== SVG || root.querySelector('parsererror')) {
    throw new Error('CAD SVG 格式异常');
  }
  root.querySelectorAll('script, foreignObject, iframe, image, use').forEach(node => node.remove());
  root.querySelectorAll('[data-layer]').forEach(element => {
    if (hidden.has(element.getAttribute('data-layer') || '')) element.remove();
  });
  return root;
}

export function cadTransform(registration: CadRegistration) {
  const [a, b, c] = registration.anchors;
  if (!a || !b || !c) return;
  const dx1 = b.sourceX - a.sourceX, dy1 = b.sourceY - a.sourceY;
  const dx2 = c.sourceX - a.sourceX, dy2 = c.sourceY - a.sourceY;
  const det = dx1 * dy2 - dx2 * dy1;
  if (Math.abs(det) < 1e-8) return;
  const coefficient = (first: number, second: number) => [
    (first * dy2 - second * dy1) / det, (dx1 * second - dx2 * first) / det
  ] as const;
  const [xx, xy] = coefficient(b.targetX - a.targetX, c.targetX - a.targetX);
  const [yx, yy] = coefficient(b.targetY - a.targetY, c.targetY - a.targetY);
  const x0 = a.targetX - xx * a.sourceX - xy * a.sourceY;
  const y0 = a.targetY - yx * a.sourceX - yy * a.sourceY;
  return {
    xx, xy, yx, yy, x0, y0,
    apply: ([x, y]: CadPosition): CadPosition => [xx * x + xy * y + x0, yx * x + yy * y + y0]
  };
}

export async function compositeCadDrawing(
  base: string, hidden: Set<string>, overlays: { url: string; registration: CadRegistration }[], signal: AbortSignal,
) {
  const root = await readSvg(base, hidden, signal);
  const referenceBox = (root.getAttribute('viewBox') || '').trim().split(/[ ,]+/).map(Number);
  if (referenceBox.length !== 4 || !referenceBox[2] || !referenceBox[3]) throw new Error('CAD SVG 视口缺失');
  for (const overlay of overlays) {
    const source = await readSvg(overlay.url, hidden, signal);
    const transform = cadTransform(overlay.registration);
    if (!transform) continue;
    const { xx, xy, yx, yy, x0, y0 } = transform;
    const width = referenceBox[2]!, height = referenceBox[3]!;
    const group = root.ownerDocument.createElementNS(SVG, 'g');
    group.setAttribute('opacity', '0.48');
    group.setAttribute('transform', `matrix(${xx} ${yx * height / width} ${xy * width / height} ${yy} ${x0 * width / 100} ${y0 * height / 100})`);
    // Image context isolates each CAD file's internal SVG CSS classes.
    const image = root.ownerDocument.createElementNS(SVG, 'image');
    image.setAttribute('href', 'data:image/svg+xml;charset=utf-8,' + encodeURIComponent(new XMLSerializer().serializeToString(source)));
    image.setAttribute('width', String(width));
    image.setAttribute('height', String(height));
    image.setAttribute('preserveAspectRatio', 'none');
    group.append(image);
    root.append(group);
  }
  const empty = !root.querySelector('path[d], image');
  return { empty, url: URL.createObjectURL(new Blob([new XMLSerializer().serializeToString(root)], { type: 'image/svg+xml' })) };
}
