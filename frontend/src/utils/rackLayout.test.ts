import { describe, expect, it } from 'vitest';
import { cablePath, crossRackGap, routeRackLinks, deviceRect, normalizePortRect } from './rackLayout';

describe('rack layout', () => {
  it('places a device from bottom-based U coordinates into the SVG rack', () => {
    expect(deviceRect({ startU: 40, uHeight: 2 }, 42, 20, 100, 500)).toEqual({
      x: 100,
      y: 20,
      width: 500,
      height: 40
    });
  });

  it('normalizes percentage port geometry inside a device panel', () => {
    expect(normalizePortRect({
      x_percent: 50,
      y_percent: 40,
      width_percent: 4,
      height_percent: 20
    }, { x: 100, y: 20, width: 500, height: 40 })).toEqual({
      x: 340,
      y: 32,
      width: 20,
      height: 8,
      centerX: 350,
      centerY: 36
    });
  });

  it('creates a curved cable path between two port centers', () => {
    expect(cablePath({ x: 10, y: 20 }, { x: 110, y: 80 })).toBe(
      'M 10 20 C 60 20, 60 80, 110 80'
    );
  });
});

describe('cross-rack routing', () => {
  const gap = crossRackGap(6, true);
  const spans = [0,1,2].map(i => ({
    left:i*(180+gap),right:i*(180+gap)+180,top:100,bottom:232
  }));
  const pairs = Array.from({length:6}, (_,i) => ({
    id:i+1, from:{rack:0,x:20+i*12,y:220,top:216,bottom:224},
    to:{rack:1,x:gap+240+i*12,y:220,top:216,bottom:224}
  }));
  it('keeps same-U badges inside the gutter and separates each trunk', () => {
    const routes = routeRackLinks(pairs, spans);
    expect(routes.map(r=>r.badge?.y)).toEqual([111,133,155,177,199,221]);
    expect(new Set(routes.map(r=>r.trunk.split(' V')[0])).size).toBe(6);
    expect(routeRackLinks([...pairs].reverse().map(p=>({id:p.id,from:p.to,to:p.from})), spans)).toEqual(routes);
  });
  it('uses separate overhead lanes for nonadjacent cabinets', () => {
    const routes = routeRackLinks(pairs.map(p=>({...p,to:{...p.to,rack:2,x:p.to.x+180+gap}})), spans);
    routes.forEach((r,i)=>{
      expect(r.badge).toBeUndefined();
      expect(r.trunk).toContain(' V'+(91-7*i)+' H');
    });
  });
});
