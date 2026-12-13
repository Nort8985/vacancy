// TextureGenerator — every texture in the game is painted on a <canvas> at runtime.
// No image assets are shipped: the whole look comes from code + a seed.
//
//   facade()    bakes a complete building side (wall material, windows, sills, grime,
//               cracks, graffiti, plinth) into one texture, so a whole building body is
//               a single box with 2-3 textures instead of thousands of window quads.
//   wallpaper()  tileable interior wall paper
//   floorTex()   parquet / laminate / tile / carpet / concrete, tileable
//   asphalt() / sidewalk() / grass() / roof()  ground materials, tileable
//   wood() / metal() / fabric() / doorTex()   furniture and door materials
//   sky()        vertical gradient for the sky dome

import * as THREE from '../vendor/three.module.min.js';
import { Rng } from './seed.js';
import { clamp, shade, mixHex } from './util.js';

const STYLES = {
  panel: {
    base: 0xb9b2a2,
    mortar: 0xa39c8d,
    glass: 0x2a3a48,
    trim: 0xd8d4c8,
  },
  brick: {
    base: 0x9c5f43,
    mortar: 0xcbc2b4,
    glass: 0x27323b,
    trim: 0xd9d2c2,
  },
  modern: {
    base: 0x8e9399,
    mortar: 0x7c8188,
    glass: 0x39525f,
    trim: 0xb9bec4,
  },
  plaster: {
    base: 0xc9c0ac,
    mortar: 0xb3aa96,
    glass: 0x2e3a44,
    trim: 0xe4dfd2,
  },
};

export class TextureGenerator {
  constructor(seedManager, quality = 'medium') {
    this.seeds = seedManager;
    this.quality = quality;
    this.cache = new Map();
    this.maxCache = quality === 'low' ? 28 : quality === 'high' ? 64 : 44;
    this.anisotropy = 4;
  }

  _canvas(w, h) {
    const c = document.createElement('canvas');
    c.width = Math.max(2, Math.round(w));
    c.height = Math.max(2, Math.round(h));
    return c;
  }

  _finish(canvas, repeat) {
    const t = new THREE.CanvasTexture(canvas);
    t.colorSpace = THREE.SRGBColorSpace;
    t.anisotropy = this.anisotropy;
    t.wrapS = THREE.RepeatWrapping;
    t.wrapT = THREE.RepeatWrapping;
    t.needsUpdate = true;
    if (repeat) t.repeat.set(repeat[0], repeat[1]);
    return t;
  }

  _cacheGet(key) {
    const hit = this.cache.get(key);
    if (hit) {
      // refresh LRU order
      this.cache.delete(key);
      this.cache.set(key, hit);
      return hit;
    }
    return null;
  }

  _cachePut(key, tex) {
    this.cache.set(key, tex);
    while (this.cache.size > this.maxCache) {
      const first = this.cache.keys().next().value;
      const old = this.cache.get(first);
      this.cache.delete(first);
      if (old) old.dispose();
    }
    return tex;
  }

  // ---------------------------------------------------------------- ground

  asphalt() {
    const key = 'asphalt';
    const hit = this._cacheGet(key);
    if (hit) return hit;
    const size = 256;
    const c = this._canvas(size, size);
    const g = c.getContext('2d');
    const rng = new Rng(0x51a5f00d);
    g.fillStyle = '#3a3d40';
    g.fillRect(0, 0, size, size);
    for (let i = 0; i < 5200; i++) {
      const v = Math.floor(rng.range(30, 92));
      g.fillStyle = `rgba(${v},${v},${v + 3},${rng.range(0.05, 0.35).toFixed(3)})`;
      const s = rng.range(0.7, 2.6);
      g.fillRect(rng.range(0, size), rng.range(0, size), s, s);
    }
    // patches and cracks
    for (let i = 0; i < 5; i++) {
      g.fillStyle = `rgba(24,25,27,${rng.range(0.15, 0.4).toFixed(2)})`;
      const w = rng.range(20, 90), h = rng.range(16, 70);
      g.beginPath();
      g.ellipse(rng.range(0, size), rng.range(0, size), w * 0.5, h * 0.5, rng.range(0, 3.14), 0, 6.283);
      g.fill();
    }
    g.strokeStyle = 'rgba(20,20,22,0.55)';
    g.lineWidth = 1.2;
    for (let i = 0; i < 6; i++) {
      let x = rng.range(0, size), y = rng.range(0, size);
      g.beginPath();
      g.moveTo(x, y);
      for (let k = 0; k < 6; k++) {
        x += rng.range(-22, 22);
        y += rng.range(-22, 22);
        g.lineTo(x, y);
      }
      g.stroke();
    }
    return this._cachePut(key, this._finish(c, [1, 1]));
  }

  sidewalk() {
    const key = 'sidewalk';
    const hit = this._cacheGet(key);
    if (hit) return hit;
    const size = 256;
    const c = this._canvas(size, size);
    const g = c.getContext('2d');
    const rng = new Rng(0x77c0ffee);
    g.fillStyle = '#9a9891';
    g.fillRect(0, 0, size, size);
    for (let i = 0; i < 2600; i++) {
      const v = Math.floor(rng.range(110, 190));
      g.fillStyle = `rgba(${v},${v - 2},${v - 8},${rng.range(0.05, 0.3).toFixed(3)})`;
      g.fillRect(rng.range(0, size), rng.range(0, size), rng.range(0.8, 2.4), rng.range(0.8, 2.4));
    }
    // 4x4 slabs with joints
    g.strokeStyle = 'rgba(70,68,64,0.65)';
    g.lineWidth = 2;
    const step = size / 4;
    for (let i = 0; i <= 4; i++) {
      g.beginPath();
      g.moveTo(i * step, 0);
      g.lineTo(i * step, size);
      g.stroke();
      g.beginPath();
      g.moveTo(0, i * step);
      g.lineTo(size, i * step);
      g.stroke();
    }
    for (let i = 0; i < 10; i++) {
      g.fillStyle = `rgba(60,58,54,${rng.range(0.06, 0.16).toFixed(2)})`;
      g.fillRect(rng.int(0, 3) * step + 2, rng.int(0, 3) * step + 2, step - 4, step - 4);
    }
    return this._cachePut(key, this._finish(c, [1, 1]));
  }

  grass() {
    const key = 'grass';
    const hit = this._cacheGet(key);
    if (hit) return hit;
    const size = 128;
    const c = this._canvas(size, size);
    const g = c.getContext('2d');
    const rng = new Rng(0x6a55ee33);
    g.fillStyle = '#4d6b3a';
    g.fillRect(0, 0, size, size);
    for (let i = 0; i < 3000; i++) {
      const t = rng.next();
      const col = mixHex(0x3c5a2c, 0x77a04a, t);
      g.fillStyle = `#${col.toString(16).padStart(6, '0')}`;
      g.fillRect(rng.range(0, size), rng.range(0, size), rng.range(0.7, 2.2), rng.range(1.4, 4));
    }
    for (let i = 0; i < 40; i++) {
      g.fillStyle = `rgba(120,100,60,${rng.range(0.05, 0.18).toFixed(2)})`;
      g.beginPath();
      g.ellipse(rng.range(0, size), rng.range(0, size), rng.range(3, 12), rng.range(3, 10), 0, 0, 6.283);
      g.fill();
    }
    return this._cachePut(key, this._finish(c, [1, 1]));
  }

  roof() {
    const key = 'roof';
    const hit = this._cacheGet(key);
    if (hit) return hit;
    const size = 128;
    const c = this._canvas(size, size);
    const g = c.getContext('2d');
    const rng = new Rng(0x40f00123);
    // tar paper base with a bitumen sheet grid
    g.fillStyle = '#6d6862';
    g.fillRect(0, 0, size, size);
    for (let i = 0; i < 3600; i++) {
      const v = Math.floor(rng.range(88, 168));
      g.fillStyle = `rgba(${v},${v - 3},${v - 9},${rng.range(0.05, 0.32).toFixed(3)})`;
      const sz = rng.range(0.8, 2.6);
      g.fillRect(rng.range(0, size), rng.range(0, size), sz, sz);
    }
    // sheet seams
    g.strokeStyle = 'rgba(46,42,38,0.35)';
    g.lineWidth = 1.5;
    for (let k = 0; k <= 2; k++) {
      g.beginPath();
      g.moveTo(0, (size / 2) * k);
      g.lineTo(size, (size / 2) * k);
      g.stroke();
    }
    g.strokeStyle = 'rgba(46,42,38,0.22)';
    g.beginPath();
    g.moveTo(size * 0.5, 0);
    g.lineTo(size * 0.5, size);
    g.stroke();
    // some gravel patches
    for (let i = 0; i < 5; i++) {
      g.fillStyle = `rgba(${rng.int(120, 170)},${rng.int(118, 165)},${rng.int(110, 155)},0.22)`;
      g.beginPath();
      g.ellipse(rng.range(0, size), rng.range(0, size), rng.range(8, 26), rng.range(6, 20), rng.range(0, 3), 0, 6.283);
      g.fill();
    }
    return this._cachePut(key, this._finish(c, [1, 1]));
  }

  // ---------------------------------------------------------------- facade

  /**
   * Seamless facade tile: 2 window bays wide x 1 floor tall.
   * A wall uses it with repeat = (bays / 2, floors), so windows keep their real
   * proportions and the pattern never breaks at a seam. Building variety comes from
   * the style/variant tile, a per-building colour tint, balconies and the roof.
   */
  facadeTile(style, variant = 0) {
    const key = `facadeTile:${style}:${variant}`;
    const hit = this._cacheGet(key);
    if (hit) return hit;

    const S = 384;                       // 2 bays x 1 floor
    const bays = 2;
    const c = this._canvas(S, S);
    const g = c.getContext('2d');
    const rng = new Rng(((style.length * 7919) ^ (variant * 104729) ^ 0x5eed) >>> 0);
    const st = STYLES[style] || STYLES.panel;
    const base = mixHex(st.base, rng.chance(0.5) ? 0xffffff : 0x000000, rng.range(0, 0.06));
    const hex = (v) => `#${v.toString(16).padStart(6, '0')}`;

    // ---- wall base
    g.fillStyle = hex(base);
    g.fillRect(0, 0, S, S);

    if (style === 'brick') {
      const bh = S * 0.036;
      const bw = bh * 2.7;
      for (let y = 0, row = 0; y < S + bh; y += bh, row++) {
        for (let x = -bw; x < S + bw; x += bw) {
          const off = row % 2 === 0 ? 0 : -bw * 0.5;
          const t = rng.range(-0.12, 0.13);
          g.fillStyle = hex(mixHex(base, t > 0 ? 0xffffff : 0x2a1c14, Math.abs(t) + rng.range(0, 0.05)));
          g.fillRect(x + off + 1, y + 1, bw - 2, bh - 1.6);
        }
      }
      g.fillStyle = 'rgba(206,199,186,0.30)';
      for (let y = 0; y < S; y += bh) g.fillRect(0, y, S, 1);
    } else if (style === 'panel') {
      // one concrete panel per bay, with a joint line at the bay borders and the floor edge
      const pw = S / bays;
      for (let b = 0; b < bays; b++) {
        const t = rng.range(-0.05, 0.05);
        g.fillStyle = hex(mixHex(base, t > 0 ? 0xffffff : 0x000000, Math.abs(t) * 2));
        g.fillRect(b * pw + 1.5, 1.5, pw - 3, S - 3);
      }
      g.fillStyle = 'rgba(96,92,84,0.40)';
      for (let b = 0; b <= bays; b++) g.fillRect(b * (S / bays) - 1, 0, 2, S);
      g.fillRect(0, S - 2, S, 2);
      g.fillRect(0, 0, S, 2);
    } else if (style === 'modern') {
      // dark plaster with subtle horizontal strips
      for (let y = 0; y < S; y += Math.max(8, S / 16)) {
        g.fillStyle = `rgba(255,255,255,${rng.range(0.012, 0.05).toFixed(3)})`;
        g.fillRect(0, y, S, 2);
      }
      g.fillStyle = 'rgba(0,0,0,0.10)';
      g.fillRect(0, S - 3, S, 3);
    } else {
      // plaster: soft blotches
      for (let i = 0; i < 90; i++) {
        const t = rng.range(-0.05, 0.06);
        g.fillStyle = hex(mixHex(base, t > 0 ? 0xffffff : 0x000000, Math.abs(t) * 1.6));
        const r = rng.range(S * 0.02, S * 0.09);
        g.beginPath();
        g.arc(((rng.range(0, S / bays) + (i % bays) * (S / bays)) % S), rng.range(0, S), r, 0, 6.283);
        g.fill();
      }
    }

    // floor slab shadow line at the bottom of the tile (hidden for panel/modern, which
    // already draw joints)
    if (style === 'brick' || style === 'plaster') {
      const slab = g.createLinearGradient(0, S * 0.965, 0, S);
      slab.addColorStop(0, 'rgba(40,36,30,0)');
      slab.addColorStop(1, 'rgba(40,36,30,0.28)');
      g.fillStyle = slab;
      g.fillRect(0, S * 0.965, S, S * 0.035);
    }

    // ---- grime noise
    for (let i = 0; i < S * S * 0.02; i++) {
      const v = rng.chance(0.5) ? 255 : 0;
      g.fillStyle = `rgba(${v},${v},${v},${rng.range(0.01, 0.05).toFixed(3)})`;
      g.fillRect(rng.range(0, S), rng.range(0, S), rng.range(1, 3), rng.range(1, 3));
    }

    // ---- windows: two bays, each with its own variant
    const bayW = S / bays;
    const winW = bayW * (style === 'modern' ? 0.60 : 0.44);
    const winH = S * (style === 'modern' ? 0.50 : 0.40);
    const winY = S * 0.31;                    // window top inside the floor band
    const trim = hex(st.trim);
    const lit = rng.range(0.06, 0.24);
    for (let b = 0; b < bays; b++) {
      const cx = bayW * (b + 0.5);
      const x0 = cx - winW / 2;
      const y0 = winY + rng.range(-S * 0.01, S * 0.01);
      // frame
      g.fillStyle = trim;
      g.fillRect(x0 - winW * 0.09, y0 - winH * 0.09, winW * 1.18, winH * 1.18);
      const isLit = rng.chance(lit);
      if (isLit) {
        g.fillStyle = rng.chance(0.5) ? '#ffe3a6' : '#ffd79a';
      } else {
        g.fillStyle = hex(mixHex(st.glass, 0x9db6c8, rng.range(0, 0.5)));
      }
      g.fillRect(x0, y0, winW, winH);
      // glass reflection
      const grad = g.createLinearGradient(x0, y0, x0, y0 + winH);
      grad.addColorStop(0, 'rgba(214,234,255,0.55)');
      grad.addColorStop(0.45, 'rgba(150,180,205,0.10)');
      grad.addColorStop(1, 'rgba(18,24,30,0.38)');
      g.fillStyle = grad;
      g.fillRect(x0, y0, winW, winH);
      // mullions (2 or 3 panes)
      g.strokeStyle = 'rgba(240,238,230,0.9)';
      g.lineWidth = Math.max(1.5, S * 0.004);
      g.beginPath();
      const panes = rng.chance(0.5) ? 2 : 3;
      for (let k = 1; k < panes; k++) {
        const mx = x0 + (winW * k) / panes;
        g.moveTo(mx, y0);
        g.lineTo(mx, y0 + winH);
      }
      g.moveTo(x0, y0 + winH * (rng.chance(0.5) ? 0.35 : 0.6));
      g.lineTo(x0 + winW, y0 + winH * (rng.chance(0.5) ? 0.35 : 0.6));
      g.stroke();
      // curtains in dark windows
      if (!isLit && rng.chance(0.3)) {
        g.fillStyle = `rgba(${rng.int(150, 210)},${rng.int(140, 195)},${rng.int(130, 185)},0.7)`;
        g.fillRect(rng.chance(0.5) ? x0 : x0 + winW * 0.55, y0, winW * 0.45, winH);
      }
      // sill
      g.fillStyle = 'rgba(255,255,255,0.55)';
      g.fillRect(x0 - winW * 0.13, y0 + winH, winW * 1.26, Math.max(2, S * 0.012));
      g.fillStyle = 'rgba(0,0,0,0.18)';
      g.fillRect(x0 - winW * 0.13, y0 + winH + Math.max(2, S * 0.012), winW * 1.26, 2);
      // dirt streaks under the window
      const sg = g.createLinearGradient(0, y0 + winH, 0, y0 + winH + winH * 1.3);
      sg.addColorStop(0, 'rgba(38,34,28,0.32)');
      sg.addColorStop(1, 'rgba(38,34,28,0)');
      g.fillStyle = sg;
      g.fillRect(x0 - winW * 0.05, y0 + winH, winW * 1.1, winH * 1.3);
      // AC unit or flower box on some windows
      if (rng.chance(0.18)) {
        g.fillStyle = 'rgba(210,210,204,0.95)';
        g.fillRect(x0 + winW * 0.1, y0 + winH * 1.12, winW * 0.36, winH * 0.2);
      } else if (rng.chance(0.12)) {
        g.fillStyle = 'rgba(90,120,70,0.85)';
        g.fillRect(x0 - winW * 0.05, y0 + winH * 1.05, winW * 1.1, winH * 0.12);
      }
    }

    // ---- wear: hairline cracks
    g.strokeStyle = 'rgba(35,33,30,0.35)';
    g.lineWidth = 1;
    for (let i = 0; i < 3; i++) {
      let x = rng.range(S * 0.05, S * 0.95), y = rng.range(S * 0.55, S * 0.95);
      g.beginPath();
      g.moveTo(x, y);
      for (let k = 0; k < 4; k++) {
        x += rng.range(-8, 8);
        y += rng.range(4, 14);
        g.lineTo(x, y);
      }
      g.stroke();
    }

    const tex = this._finish(c, [1, 1]);
    tex.wrapS = tex.wrapT = THREE.RepeatWrapping;
    return this._cachePut(key, tex);
  }

  // ---------------------------------------------------------------- interiors

  wallpaper(variant = 0) {
    // variant may be a number, 'a'..'h' or a named style ('stair')
    const NAMED = { stair: 6, kitchen: 5, bath: 4 };
    let vi = 0;
    if (typeof variant === 'number') vi = variant;
    else if (NAMED[variant] !== undefined) vi = NAMED[variant];
    else if (typeof variant === 'string' && variant.length) vi = variant.charCodeAt(0) - 97;
    if (!Number.isFinite(vi) || vi < 0) vi = 0;
    const key = `wallpaper:${vi}`;
    const hit = this._cacheGet(key);
    if (hit) return hit;
    const size = 128;
    const c = this._canvas(size, size);
    const g = c.getContext('2d');
    const rng = new Rng(0x9000 + vi * 977);
    const bases = [0xd9d2c4, 0xc7cfc7, 0xd3cdd9, 0xe0d6c2, 0xc9d4d9, 0xd9c9c4, 0xbfc7b6, 0xdcdcd6];
    const stripes = [0, 1, 0, 1, 0, 1, 1, 0];
    const base = bases[vi % bases.length];
    g.fillStyle = `#${base.toString(16).padStart(6, '0')}`;
    g.fillRect(0, 0, size, size);
    if (stripes[vi % stripes.length]) {
      g.fillStyle = 'rgba(255,255,255,0.22)';
      for (let x = 0; x < size; x += 16) g.fillRect(x, 0, 7, size);
    } else {
      // small floral-ish dots
      g.fillStyle = 'rgba(255,255,255,0.18)';
      for (let y = 0; y < size; y += 16) {
        for (let x = 0; x < size; x += 16) {
          g.beginPath();
          g.arc(x + ((y / 16) % 2) * 8 + 4, y + 8, 2.4, 0, 6.283);
          g.fill();
        }
      }
    }
    for (let i = 0; i < 900; i++) {
      const v = rng.chance(0.5) ? 255 : 0;
      g.fillStyle = `rgba(${v},${v},${v},${rng.range(0.01, 0.05).toFixed(3)})`;
      g.fillRect(rng.range(0, size), rng.range(0, size), 2, 2);
    }
    return this._cachePut(key, this._finish(c, [1, 1]));
  }

  /** kind: 'parquet' | 'laminate' | 'tile' | 'carpet' | 'concrete' */
  floorTex(kind, variant = 0) {
    const key = `floor:${kind}:${variant}`;
    const hit = this._cacheGet(key);
    if (hit) return hit;
    const size = 128;
    const c = this._canvas(size, size);
    const g = c.getContext('2d');
    const rng = new Rng(0x1234 + kind.length * 313 + variant * 97);
    if (kind === 'tile') {
      g.fillStyle = '#d8d9d4';
      g.fillRect(0, 0, size, size);
      const n = 4, step = size / n;
      for (let y = 0; y < n; y++) {
        for (let x = 0; x < n; x++) {
          const t = rng.range(0.9, 1.06);
          g.fillStyle = `rgba(${Math.round(210 * t)},${Math.round(212 * t)},${Math.round(206 * t)},1)`;
          g.fillRect(x * step + 1, y * step + 1, step - 2, step - 2);
        }
      }
      g.strokeStyle = 'rgba(150,152,148,0.9)';
      g.lineWidth = 1;
      for (let i = 0; i <= n; i++) {
        g.beginPath();
        g.moveTo(i * step, 0);
        g.lineTo(i * step, size);
        g.moveTo(0, i * step);
        g.lineTo(size, i * step);
        g.stroke();
      }
    } else if (kind === 'carpet') {
      g.fillStyle = '#7a6f63';
      g.fillRect(0, 0, size, size);
      for (let i = 0; i < 4000; i++) {
        const v = rng.range(0.75, 1.25);
        g.fillStyle = `rgba(${Math.round(122 * v)},${Math.round(111 * v)},${Math.round(99 * v)},0.6)`;
        g.fillRect(rng.range(0, size), rng.range(0, size), 2, 2);
      }
    } else if (kind === 'concrete') {
      g.fillStyle = '#8d8c88';
      g.fillRect(0, 0, size, size);
      for (let i = 0; i < 2400; i++) {
        const v = rng.range(0.7, 1.2);
        g.fillStyle = `rgba(${Math.round(140 * v)},${Math.round(139 * v)},${Math.round(134 * v)},0.7)`;
        g.fillRect(rng.range(0, size), rng.range(0, size), 2, 2);
      }
    } else {
      // wood: parquet (squares) or laminate (long planks)
      const baseCol = kind === 'parquet' ? 0x9a6f45 : 0xb08a5e;
      g.fillStyle = `#${baseCol.toString(16).padStart(6, '0')}`;
      g.fillRect(0, 0, size, size);
      const planks = kind === 'parquet' ? 4 : 8;
      const step = size / planks;
      for (let i = 0; i < planks; i++) {
        for (let j = 0; j < planks; j++) {
          if (kind === 'parquet' && (i + j) % 2 === 1) continue;
          const t = rng.range(0.82, 1.14);
          g.fillStyle = `rgba(${Math.round(154 * t)},${Math.round(111 * t)},${Math.round(69 * t)},1)`;
          const w = kind === 'parquet' ? step : step;
          const h = kind === 'parquet' ? step : step * 0.98;
          g.fillRect(j * step + 0.5, i * step + 0.5, w - 1, h - 1);
          // grain
          g.strokeStyle = `rgba(70,48,28,0.18)`;
          g.lineWidth = 1;
          for (let k = 0; k < 3; k++) {
            const yy = i * step + 2 + k * (step / 3);
            g.beginPath();
            g.moveTo(j * step + 1, yy);
            g.lineTo(j * step + w - 1, yy + rng.range(-1.5, 1.5));
            g.stroke();
          }
        }
      }
    }
    for (let i = 0; i < 700; i++) {
      const v = rng.chance(0.5) ? 255 : 0;
      g.fillStyle = `rgba(${v},${v},${v},${rng.range(0.01, 0.045).toFixed(3)})`;
      g.fillRect(rng.range(0, size), rng.range(0, size), 2, 2);
    }
    return this._cachePut(key, this._finish(c, [1, 1]));
  }

  /** plain wood for furniture */
  wood(tone = 0x9c7248) {
    const key = `wood:${tone}`;
    const hit = this._cacheGet(key);
    if (hit) return hit;
    const size = 64;
    const c = this._canvas(size, size);
    const g = c.getContext('2d');
    const rng = new Rng(tone);
    g.fillStyle = `#${tone.toString(16).padStart(6, '0')}`;
    g.fillRect(0, 0, size, size);
    g.strokeStyle = 'rgba(60,40,24,0.22)';
    for (let i = 0; i < 26; i++) {
      g.beginPath();
      const y = rng.range(0, size);
      g.moveTo(0, y);
      g.bezierCurveTo(size * 0.3, y + rng.range(-3, 3), size * 0.6, y + rng.range(-3, 3), size, y + rng.range(-2, 2));
      g.stroke();
    }
    return this._cachePut(key, this._finish(c, [1, 1]));
  }

  metal(tone = 0x9aa0a6) {
    const key = `metal:${tone}`;
    const hit = this._cacheGet(key);
    if (hit) return hit;
    const size = 32;
    const c = this._canvas(size, size);
    const g = c.getContext('2d');
    const rng = new Rng(tone ^ 0x5a5a);
    g.fillStyle = `#${tone.toString(16).padStart(6, '0')}`;
    g.fillRect(0, 0, size, size);
    for (let i = 0; i < 260; i++) {
      const v = rng.range(0.85, 1.15);
      g.strokeStyle = `rgba(${Math.round(160 * v)},${Math.round(166 * v)},${Math.round(172 * v)},0.5)`;
      const y = rng.range(0, size);
      g.beginPath();
      g.moveTo(0, y);
      g.lineTo(size, y + rng.range(-0.6, 0.6));
      g.stroke();
    }
    return this._cachePut(key, this._finish(c, [1, 1]));
  }

  fabric(tone = 0x8a4a44) {
    const key = `fabric:${tone}`;
    const hit = this._cacheGet(key);
    if (hit) return hit;
    const size = 32;
    const c = this._canvas(size, size);
    const g = c.getContext('2d');
    const rng = new Rng(tone ^ 0x1234);
    g.fillStyle = `#${tone.toString(16).padStart(6, '0')}`;
    g.fillRect(0, 0, size, size);
    for (let i = 0; i < 500; i++) {
      const v = rng.chance(0.5) ? 255 : 0;
      g.fillStyle = `rgba(${v},${v},${v},0.05)`;
      g.fillRect(rng.range(0, size), rng.range(0, size), 1, 2);
    }
    return this._cachePut(key, this._finish(c, [1, 1]));
  }

  doorTex(tone = 0x6a4632) {
    const key = `door:${tone}`;
    const hit = this._cacheGet(key);
    if (hit) return hit;
    const w = 64, h = 128;
    const c = this._canvas(w, h);
    const g = c.getContext('2d');
    const rng = new Rng(tone ^ 0x99);
    g.fillStyle = `#${tone.toString(16).padStart(6, '0')}`;
    g.fillRect(0, 0, w, h);
    // two panels
    g.strokeStyle = 'rgba(0,0,0,0.35)';
    g.lineWidth = 2;
    g.strokeRect(w * 0.16, h * 0.1, w * 0.68, h * 0.34);
    g.strokeRect(w * 0.16, h * 0.52, w * 0.68, h * 0.38);
    g.fillStyle = 'rgba(255,255,255,0.06)';
    g.fillRect(w * 0.18, h * 0.12, w * 0.64, h * 0.3);
    // handle
    g.fillStyle = '#c9c2a6';
    g.beginPath();
    g.arc(w * 0.8, h * 0.52, 2.2, 0, 6.283);
    g.fill();
    for (let i = 0; i < 200; i++) {
      const v = rng.chance(0.5) ? 255 : 0;
      g.fillStyle = `rgba(${v},${v},${v},0.04)`;
      g.fillRect(rng.range(0, w), rng.range(0, h), 2, 2);
    }
    return this._cachePut(key, this._finish(c, [1, 1]));
  }

  /** vertical gradient used by the sky dome */
  sky(sunny = true) {
    const key = `sky:${sunny ? 1 : 0}`;
    const hit = this._cacheGet(key);
    if (hit) return hit;
    const c = this._canvas(16, 256);
    const g = c.getContext('2d');
    const grad = g.createLinearGradient(0, 0, 0, 256);
    if (sunny) {
      grad.addColorStop(0.0, '#4b7fc4');
      grad.addColorStop(0.42, '#8db6e2');
      grad.addColorStop(0.62, '#cfdcec');
      grad.addColorStop(0.78, '#e8dcc8');
      grad.addColorStop(1.0, '#b9b6ab');
    } else {
      grad.addColorStop(0.0, '#5d6b7a');
      grad.addColorStop(0.6, '#9aa6b1');
      grad.addColorStop(1.0, '#c3c4bf');
    }
    g.fillStyle = grad;
    g.fillRect(0, 0, 16, 256);
    const t = this._finish(c, [1, 1]);
    t.wrapS = THREE.ClampToEdgeWrapping;
    t.wrapT = THREE.ClampToEdgeWrapping;
    return this._cachePut(key, t);
  }

  dispose() {
    this.cache.forEach((t) => t.dispose());
    this.cache.clear();
  }
}
