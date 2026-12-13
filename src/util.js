// Small shared helpers: vertex-colour mesh builder, colour utilities, math.
// Everything that must be lit by the scene lights is built through MeshBuilder so we can
// merge dozens of props into a single draw call per chunk.

import * as THREE from '../vendor/three.module.min.js';

export function rgb(hex) {
  const r = ((hex >> 16) & 255) / 255;
  const g = ((hex >> 8) & 255) / 255;
  const b = (hex & 255) / 255;
  return [r, g, b];
}

export function shade(hex, k) {
  const r = Math.min(255, Math.max(0, Math.round(((hex >> 16) & 255) * k)));
  const g = Math.min(255, Math.max(0, Math.round(((hex >> 8) & 255) * k)));
  const b = Math.min(255, Math.max(0, Math.round((hex & 255) * k)));
  return (r << 16) | (g << 8) | b;
}

export function mixHex(a, b, t) {
  const ar = (a >> 16) & 255, ag = (a >> 8) & 255, ab = a & 255;
  const br = (b >> 16) & 255, bg = (b >> 8) & 255, bb = b & 255;
  const r = Math.round(ar + (br - ar) * t);
  const g = Math.round(ag + (bg - ag) * t);
  const bl = Math.round(ab + (bb - ab) * t);
  return (r << 16) | (g << 8) | bl;
}

export const clamp = (v, a, b) => (v < a ? a : v > b ? b : v);

/** window bays of one wall: even count so 2-bay facade tiles line up seamlessly */
export function bayLayout(len) {
  let bays = Math.max(2, Math.round(len / 3.4));
  if (bays % 2) bays += 1;
  return { bays, bw: len / bays };
}

/** snap a door position to the pier between two window bays */
export function snapToPier(start, len, pos) {
  const { bays, bw } = bayLayout(len);
  let k = Math.round((pos - start) / bw);
  k = clamp(k, 1, bays - 1);
  return start + k * bw;
}
export const lerp = (a, b, t) => a + (b - a) * t;

/**
 * Accumulates triangles (position, normal, uv, vertex colour) and produces one
 * BufferGeometry. The default material is MeshLambertMaterial({ vertexColors: true }).
 */
export class MeshBuilder {
  constructor() {
    this.p = [];
    this.n = [];
    this.u = [];
    this.c = [];
  }

  get empty() {
    return this.p.length === 0;
  }

  _vert(x, y, z, nx, ny, nz, u, v, r, g, b) {
    this.p.push(x, y, z);
    this.n.push(nx, ny, nz);
    this.u.push(u, v);
    this.c.push(r, g, b);
  }

  /** quad, counter clockwise seen from the front side. uvs = [u0,v0,u1,v0,u1,v1,u0,v1] */
  quad(p0, p1, p2, p3, nx, ny, nz, color, uvs) {
    const col = Array.isArray(color) ? color : rgb(color);
    const [r, g, b] = col;
    const d = uvs || [0, 0, 1, 0, 1, 1, 0, 1];
    this._vert(p0[0], p0[1], p0[2], nx, ny, nz, d[0], d[1], r, g, b);
    this._vert(p1[0], p1[1], p1[2], nx, ny, nz, d[2], d[3], r, g, b);
    this._vert(p2[0], p2[1], p2[2], nx, ny, nz, d[4], d[5], r, g, b);
    this._vert(p0[0], p0[1], p0[2], nx, ny, nz, d[0], d[1], r, g, b);
    this._vert(p2[0], p2[1], p2[2], nx, ny, nz, d[4], d[5], r, g, b);
    this._vert(p3[0], p3[1], p3[2], nx, ny, nz, d[6], d[7], r, g, b);
  }

  /** axis aligned box with 6 quads; top faces slightly brighter, bottom darker */
  box(x0, y0, z0, x1, y1, z1, color, uvScale) {
    const s = uvScale || 1;
    const w = Math.abs(x1 - x0), h = Math.abs(y1 - y0), d = Math.abs(z1 - z0);
    const cTop = shade(Array.isArray(color) ? 0xffffff : color, 1.07);
    const cBot = shade(Array.isArray(color) ? 0xffffff : color, 0.72);
    const cSideX = shade(Array.isArray(color) ? 0xffffff : color, 0.93);
    const cSideZ = shade(Array.isArray(color) ? 0xffffff : color, 0.98);
    const colTop = Array.isArray(color) ? color.map((v) => Math.min(1, v * 1.07)) : rgb(cTop);
    const colBot = Array.isArray(color) ? color.map((v) => v * 0.72) : rgb(cBot);
    const colX = Array.isArray(color) ? color.map((v) => v * 0.93) : rgb(cSideX);
    const colZ = Array.isArray(color) ? color : rgb(cSideZ);
    // top
    this.quad([x0, y1, z0], [x1, y1, z0], [x1, y1, z1], [x0, y1, z1], 0, 1, 0, colTop,
      [0, 0, w * s, 0, w * s, d * s, 0, d * s]);
    // bottom
    this.quad([x0, y0, z1], [x1, y0, z1], [x1, y0, z0], [x0, y0, z0], 0, -1, 0, colBot,
      [0, 0, w * s, 0, w * s, d * s, 0, d * s]);
    // -z
    this.quad([x0, y0, z0], [x1, y0, z0], [x1, y1, z0], [x0, y1, z0], 0, 0, -1, colZ,
      [0, 0, w * s, 0, w * s, h * s, 0, h * s]);
    // +z
    this.quad([x1, y0, z1], [x0, y0, z1], [x0, y1, z1], [x1, y1, z1], 0, 0, 1, colZ,
      [0, 0, w * s, 0, w * s, h * s, 0, h * s]);
    // -x
    this.quad([x0, y0, z1], [x0, y0, z0], [x0, y1, z0], [x0, y1, z1], -1, 0, 0, colX,
      [0, 0, d * s, 0, d * s, h * s, 0, h * s]);
    // +x
    this.quad([x1, y0, z0], [x1, y0, z1], [x1, y1, z1], [x1, y1, z0], 1, 0, 0, colX,
      [0, 0, d * s, 0, d * s, h * s, 0, h * s]);
  }

  /** flat rectangle on the XZ plane */
  floor(x0, z0, x1, z1, y, color, up = true, uvScale = 1) {
    const w = Math.abs(x1 - x0), d = Math.abs(z1 - z0);
    if (up) {
      this.quad([x0, y, z1], [x1, y, z1], [x1, y, z0], [x0, y, z0], 0, 1, 0, color,
        [0, 0, w * uvScale, 0, w * uvScale, d * uvScale, 0, d * uvScale]);
    } else {
      this.quad([x0, y, z0], [x1, y, z0], [x1, y, z1], [x0, y, z1], 0, -1, 0, color,
        [0, 0, w * uvScale, 0, w * uvScale, d * uvScale, 0, d * uvScale]);
    }
  }

  /** vertical quad in the z = const plane */
  wallZ(x0, x1, y0, y1, z, color, facing = 1, uvScale = 1) {
    const w = Math.abs(x1 - x0), h = Math.abs(y1 - y0);
    if (facing > 0) {
      this.quad([x0, y0, z], [x1, y0, z], [x1, y1, z], [x0, y1, z], 0, 0, 1, color,
        [0, 0, w * uvScale, 0, w * uvScale, h * uvScale, 0, h * uvScale]);
    } else {
      this.quad([x1, y0, z], [x0, y0, z], [x0, y1, z], [x1, y1, z], 0, 0, -1, color,
        [0, 0, w * uvScale, 0, w * uvScale, h * uvScale, 0, h * uvScale]);
    }
  }

  /** vertical quad in the x = const plane */
  wallX(z0, z1, y0, y1, x, color, facing = 1, uvScale = 1) {
    const d = Math.abs(z1 - z0), h = Math.abs(y1 - y0);
    if (facing > 0) {
      this.quad([x, y0, z0], [x, y0, z1], [x, y1, z1], [x, y1, z0], 1, 0, 0, color,
        [0, 0, d * uvScale, 0, d * uvScale, h * uvScale, 0, h * uvScale]);
    } else {
      this.quad([x, y0, z1], [x, y0, z0], [x, y1, z0], [x, y1, z1], -1, 0, 0, color,
        [0, 0, d * uvScale, 0, d * uvScale, h * uvScale, 0, h * uvScale]);
    }
  }

  /** cylinder, used for poles, trunks, pipes */
  cylinder(cx, cy, cz, radius, height, color, segments = 6, capped = true) {
    for (let i = 0; i < segments; i++) {
      const a0 = (i / segments) * Math.PI * 2;
      const a1 = ((i + 1) / segments) * Math.PI * 2;
      const x0 = cx + Math.cos(a0) * radius, z0 = cz + Math.sin(a0) * radius;
      const x1 = cx + Math.cos(a1) * radius, z1 = cz + Math.sin(a1) * radius;
      const nx = Math.cos((a0 + a1) * 0.5), nz = Math.sin((a0 + a1) * 0.5);
      this.quad([x1, cy, z1], [x0, cy, z0], [x0, cy + height, z0], [x1, cy + height, z1],
        nx, 0, nz, color, [0, 0, 1, 0, 1, 1, 0, 1]);
    }
    if (capped) {
      // top fan
      const col = Array.isArray(color) ? color : rgb(color);
      for (let i = 0; i < segments; i++) {
        const a0 = (i / segments) * Math.PI * 2;
        const a1 = ((i + 1) / segments) * Math.PI * 2;
        const x0 = cx + Math.cos(a0) * radius, z0 = cz + Math.sin(a0) * radius;
        const x1 = cx + Math.cos(a1) * radius, z1 = cz + Math.sin(a1) * radius;
        this._vert(cx, cy + height, cz, 0, 1, 0, 0.5, 0.5, col[0], col[1], col[2]);
        this._vert(x0, cy + height, z0, 0, 1, 0, 0, 0, col[0], col[1], col[2]);
        this._vert(x1, cy + height, z1, 0, 1, 0, 1, 1, col[0], col[1], col[2]);
      }
    }
  }

  build(extra) {
    const g = new THREE.BufferGeometry();
    g.setAttribute('position', new THREE.Float32BufferAttribute(this.p, 3));
    g.setAttribute('normal', new THREE.Float32BufferAttribute(this.n, 3));
    g.setAttribute('uv', new THREE.Float32BufferAttribute(this.u, 2));
    g.setAttribute('color', new THREE.Float32BufferAttribute(this.c, 3));
    g.computeBoundingSphere();
    g.computeBoundingBox();
    if (extra) Object.assign(g.userData, extra);
    return g;
  }
}

/** shared material for all vertex-coloured geometry */
export function makePropsMaterial() {
  return new THREE.MeshLambertMaterial({ vertexColors: true });
}

export function disposeObject(root) {
  root.traverse((o) => {
    if (o.geometry) o.geometry.dispose();
    if (o.material && o.material.__shared !== true) {
      if (Array.isArray(o.material)) o.material.forEach((m) => m.dispose());
      else o.material.dispose();
    }
  });
  if (root.parent) root.parent.remove(root);
}
