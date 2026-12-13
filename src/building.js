// BuildingGenerator — a building body plus its details.
//
// A building body is ONE box with six materials: a seamless facade tile (windows, sills,
// grime) repeated bays/2 x floors times on the four sides, a roof texture on top and a
// dark bottom. Everything else — plinth, balconies, AC units, parapet, roof machine room,
// antenna, entrance canopy, steps and the swinging door — is merged into a couple of
// vertex-coloured meshes.
//
// LOD 0 = full detail (used near the player), LOD 1 = body + flat roof only.

import * as THREE from '../vendor/three.module.min.js';
import { MeshBuilder, makePropsMaterial, rgb, shade, clamp, bayLayout } from './util.js';
import { FLOOR_H } from './city.js';

// subtle per-building colour tints multiplied over the facade tile -> cheap variety
const TINTS = [0xffffff, 0xf6f1e8, 0xeeeae2, 0xe8ecec, 0xf2ece2, 0xdfe4e6, 0xefe6d8, 0xe6e9ea];

export class BuildingGenerator {
  constructor(textures, quality = 'medium') {
    this.tex = textures;
    this.quality = quality;
    this.matCache = new Map();
    this.roofMat = null;
    this.propsMat = makePropsMaterial();
  }

  /**
   * Tileable facade material: one canvas tile (2 bays x 1 floor) repeated bays/2 x floors
   * times. Texture clones share the same GPU texture (three dedupes by texture.source),
   * so a whole city needs only 4 styles x 3 variants of canvas work.
   */
  _facadeMat(bays, floors, tint) {
    const variant = this._variant;
    const style = this._style;
    const key = `f:${style}:${variant}:${bays}:${floors}:${tint}`;
    let m = this.matCache.get(key);
    if (m) return m;
    const base = this.tex.facadeTile(style, variant);
    const t = base.clone();
    t.wrapS = t.wrapT = THREE.RepeatWrapping;
    t.repeat.set(bays / 2, floors);
    t.needsUpdate = true;
    m = new THREE.MeshLambertMaterial({ map: t, color: tint });
    this.matCache.set(key, m);
    return m;
  }

  _matFor(texture, tint) {
    const key = `${texture.uuid}|${tint}`;
    let m = this.matCache.get(key);
    if (!m) {
      m = new THREE.MeshLambertMaterial({ map: texture, color: tint || 0xffffff });
      this.matCache.set(key, m);
    }
    return m;
  }

  _roofMaterial() {
    if (!this.roofMat) {
      this.roofMat = new THREE.MeshLambertMaterial({ map: this.tex.roof() });
      this._bottomMat = new THREE.MeshLambertMaterial({ color: 0x2a2a28 });
    }
    return this.roofMat;
  }

  /**
   * @returns {{group: THREE.Group, colliders: Array, door: THREE.Object3D|null}}
   */
  build(spec, lod = 0) {
    const group = new THREE.Group();
    group.name = `building:${spec.id}`;
    group.position.set(0, 0, 0);
    const w = spec.x1 - spec.x0;
    const d = spec.z1 - spec.z0;
    const h = spec.height;
    const cx = (spec.x0 + spec.x1) / 2;
    const cz = (spec.z0 + spec.z1) / 2;

    this._style = spec.style;
    this._variant = spec.variant % 3;
    const tint = TINTS[(spec.seed >>> 3) % TINTS.length];
    const bayW = bayLayout(w);
    const bayD = bayLayout(d);
    const matW = this._facadeMat(bayW.bays, spec.floors, tint);
    const matD = this._facadeMat(bayD.bays, spec.floors, shade(tint, 0.96));
    const matRoof = this._roofMaterial();
    const matBottom = this._bottomMat;

    // material order of BoxGeometry: +x, -x, +y, -y, +z, -z   (+x/-x face the depth)
    const mats = [
      matD,        // +x
      matD,        // -x
      matRoof,     // +y
      matBottom,   // -y
      matW,        // +z
      matW,        // -z
    ];

    const geo = new THREE.BoxGeometry(w, h, d);
    // roof face (group 2) gets metre based UVs so the roof tile keeps its scale
    const uvAttr = geo.attributes.uv;
    const roofNormals = geo.attributes.normal;
    for (let i = 0; i < uvAttr.count; i++) {
      if (roofNormals.getY(i) > 0.5) {
        uvAttr.setXY(i, uvAttr.getX(i) * (w / 4), uvAttr.getY(i) * (d / 4));
      }
    }
    const body = new THREE.Mesh(geo, mats);
    body.position.set(cx, h / 2, cz);
    body.castShadow = lod === 0;
    body.receiveShadow = lod === 0;
    group.add(body);

    const colliders = [{ x0: spec.x0, z0: spec.z0, x1: spec.x1, z1: spec.z1, y0: 0, y1: h }];
    let door = null;

    if (lod === 0) {
      const details = new MeshBuilder();
      this._roofDetails(details, spec, cx, cz, w, d, h);
      this._balconies(details, spec, w, d, h);
      const doorInfo = this._entrance(details, spec, h);
      const detMesh = new THREE.Mesh(details.build(), this.propsMat);
      detMesh.castShadow = true;
      detMesh.receiveShadow = true;
      group.add(detMesh);
      colliders.push(...doorInfo.colliders);
      door = doorInfo.door;
      if (door) group.add(door);
    }

    group.userData.spec = spec;
    return { group, colliders, door };
  }

  _roofDetails(b, spec, cx, cz, w, d, h) {
    const par = 0.42;
    // plinth: darker base ring so the ground floor reads as masonry
    b.box(spec.x0 - 0.08, 0, spec.z0 - 0.08, spec.x1 + 0.08, 0.85, spec.z0 + 0.12, 0x6f6a60);
    b.box(spec.x0 - 0.08, 0, spec.z1 - 0.12, spec.x1 + 0.08, 0.85, spec.z1 + 0.08, 0x6f6a60);
    b.box(spec.x0 - 0.08, 0, spec.z0 + 0.12, spec.x0 + 0.12, 0.85, spec.z1 - 0.12, 0x6a655b);
    b.box(spec.x1 - 0.12, 0, spec.z0 + 0.12, spec.x1 + 0.08, 0.85, spec.z1 - 0.12, 0x6a655b);
    // parapet ring
    b.box(spec.x0, h - 0.1, spec.z0, spec.x0 + par, h + 0.55, spec.z1, 0xa8a49a);
    b.box(spec.x1 - par, h - 0.1, spec.z0, spec.x1, h + 0.55, spec.z1, 0xa8a49a);
    b.box(spec.x0 + par, h - 0.1, spec.z0, spec.x1 - par, h + 0.55, spec.z0 + par, 0xa8a49a);
    b.box(spec.x0 + par, h - 0.1, spec.z1 - par, spec.x1 - par, h + 0.55, spec.z1, 0xa8a49a);
    // machine room / vents
    b.box(cx - 2.4, h, cz - 1.8, cx + 1.2, h + 2.1, cz + 1.6, 0x9c988e);
    b.box(cx + 1.4, h, cz + 0.4, cx + 2.6, h + 1.0, cz + 1.6, 0x8f8b82);
    b.cylinder(cx + 2.0, h, cz - 1.6, 0.28, 1.1, 0x7d7a72, 6, true);
    // antenna
    b.cylinder(cx - 1.1, h + 2.1, cz - 0.6, 0.05, 4.4, 0x53565a, 4, false);
    b.box(cx - 1.5, h + 4.4, cz - 0.65, cx - 0.7, h + 4.5, cz - 0.55, 0x53565a);
    b.box(cx - 1.15, h + 5.3, cz - 0.65, cx - 1.05, h + 6.2, cz - 0.55, 0x53565a);
    // satellite dishes
    for (let i = 0; i < 2; i++) {
      const dx = spec.x0 + 2 + i * 1.4;
      b.box(dx, h, spec.z1 - 1.4, dx + 0.7, h + 0.7, spec.z1 - 0.9, 0xd8d5cc);
    }
    // roof vents
    for (let i = 0; i < 3; i++) {
      const vx = spec.x0 + 1.5 + i * (w - 3) / 2.4;
      b.cylinder(vx, h, spec.z0 + 1.2, 0.22, 0.7, 0x8a8780, 6, true);
    }
  }

  _balconies(b, spec, w, d, h) {
    const rng = this.rngFor(spec);
    const frontIsZ = spec.doorSide === 0 || spec.doorSide === 2;
    const wallLen = frontIsZ ? w : d;
    const bays = Math.max(2, Math.round(wallLen / 3.4));
    const bayW = wallLen / bays;
    const depth = 0.95;
    for (let f = 1; f < spec.floors; f++) {
      for (let k = 0; k < bays; k++) {
        if (!rng.chance(0.28)) continue;
        const along = -wallLen / 2 + bayW * (k + 0.5);
        const y = f * FLOOR_H + 0.05;
        const bw = Math.min(2.0, bayW * 0.8);
        if (frontIsZ) {
          const x0 = (spec.doorSide === 2 ? spec.x1 : spec.x0) + (spec.doorSide === 2 ? 0 : 0);
          const xa = spec.doorCenter + along - bw / 2;
          const zEdge = spec.doorSide === 2 ? spec.z1 : spec.z0;
          const zOut = zEdge + (spec.doorSide === 2 ? depth : -depth);
          b.box(xa, y, Math.min(zEdge, zOut), xa + bw, y + 0.12, Math.max(zEdge, zOut), 0xb8b4aa);
          // railing
          const rz = spec.doorSide === 2 ? Math.max(zEdge, zOut) - 0.07 : Math.min(zEdge, zOut);
          b.box(xa, y + 0.12, rz, xa + bw, y + 1.0, rz + 0.07, 0x8e949a);
          b.box(xa, y + 0.12, Math.min(zEdge, zOut), xa + 0.07, y + 1.0, Math.max(zEdge, zOut), 0x8e949a);
          b.box(xa + bw - 0.07, y + 0.12, Math.min(zEdge, zOut), xa + bw, y + 1.0, Math.max(zEdge, zOut), 0x8e949a);
        } else {
          const za = spec.doorCenter + along - bw / 2;
          const xEdge = spec.doorSide === 1 ? spec.x1 : spec.x0;
          const xOut = xEdge + (spec.doorSide === 1 ? depth : -depth);
          b.box(Math.min(xEdge, xOut), y, za, Math.max(xEdge, xOut), y + 0.12, za + bw, 0xb8b4aa);
          const rx = spec.doorSide === 1 ? Math.max(xEdge, xOut) - 0.07 : Math.min(xEdge, xOut);
          b.box(rx, y + 0.12, za, rx + 0.07, y + 1.0, za + bw, 0x8e949a);
          b.box(Math.min(xEdge, xOut), y + 0.12, za, Math.max(xEdge, xOut), y + 1.0, za + 0.07, 0x8e949a);
          b.box(Math.min(xEdge, xOut), y + 0.12, za + bw - 0.07, Math.max(xEdge, xOut), y + 1.0, za + bw, 0x8e949a);
        }
        // air conditioner under some balconies
        if (rng.chance(0.35)) {
          const ax = frontIsZ ? spec.doorCenter + along + 0.8 : (spec.doorSide === 1 ? spec.x1 - 0.2 : spec.x0 - 0.2);
          const az = frontIsZ ? (spec.doorSide === 2 ? spec.z1 - 0.1 : spec.z0 - 0.1) : spec.doorCenter + along + 0.9;
          if (frontIsZ) {
            b.box(ax, y - 0.9, spec.doorSide === 2 ? az - 0.1 : az + 0.1, ax + 0.85, y - 0.35, spec.doorSide === 2 ? az + 0.25 : az - 0.25, 0xcfcdc6);
          } else {
            b.box(ax, y - 0.9, az, ax + (spec.doorSide === 1 ? -0.35 : 0.35), y - 0.35, az + 0.85, 0xcfcdc6);
          }
        }
      }
    }
  }

  /** canopy, steps, frame and the door leaf that can swing open */
  _entrance(b, spec, h) {
    const grp = new THREE.Group();
    const dw = 1.35;
    const dh = 2.35;
    const along = spec.doorCenter;
    const side = spec.doorSide;
    const colliders = [];
    // outward normal
    let nx = 0, nz = 0;
    if (side === 0) nz = -1;
    if (side === 2) nz = 1;
    if (side === 1) nx = 1;
    if (side === 3) nx = -1;
    const wallX = side === 1 ? spec.x1 : side === 3 ? spec.x0 : along;
    const wallZ = side === 2 ? spec.z1 : side === 0 ? spec.z0 : along;
    const px = wallX + nx * 0.55;
    const pz = wallZ + nz * 0.55;

    // steps (walkable ramp handled as a support surface by main.js)
    if (nx !== 0) {
      b.box(Math.min(wallX, wallX + nx * 1.3), 0, along - 1.9, Math.max(wallX, wallX + nx * 1.3), 0.18, along + 1.9, 0xa9a59c);
      b.box(Math.min(wallX, wallX + nx * 2.0), 0, along - 2.2, Math.max(wallX, wallX + nx * 2.0), 0.09, along + 2.2, 0x9a968e);
      // canopy
      b.box(Math.min(wallX, wallX + nx * 1.9), 2.75, along - 2.0, Math.max(wallX, wallX + nx * 1.9), 2.95, along + 2.0, 0x3f4348);
      // frame
      b.box(Math.min(wallX, wallX + nx * 0.12), 0, along - dw / 2 - 0.14, Math.max(wallX, wallX + nx * 0.12), dh + 0.16, along + dw / 2 + 0.14, 0x6a6f74);
      // lamp under the canopy
      b.box(px + nx * 0.2 - 0.14, 2.62, pz + nz * 0.2 - 0.14, px + nx * 0.2 + 0.14, 2.75, pz + nz * 0.2 + 0.14, 0xfff0c4);
    } else {
      b.box(along - 1.9, 0, Math.min(wallZ, wallZ + nz * 1.3), along + 1.9, 0.18, Math.max(wallZ, wallZ + nz * 1.3), 0xa9a59c);
      b.box(along - 2.2, 0, Math.min(wallZ, wallZ + nz * 2.0), along + 2.2, 0.09, Math.max(wallZ, wallZ + nz * 2.0), 0x9a968e);
      b.box(along - 2.0, 2.75, Math.min(wallZ, wallZ + nz * 1.9), along + 2.0, 2.95, Math.max(wallZ, wallZ + nz * 1.9), 0x3f4348);
      b.box(along - dw / 2 - 0.14, 0, Math.min(wallZ, wallZ + nz * 0.12), along + dw / 2 + 0.14, dh + 0.16, Math.max(wallZ, wallZ + nz * 0.12), 0x6a6f74);
      b.box(px + nx * 0.2 - 0.14, 2.62, pz + nz * 0.2 - 0.14, px + nx * 0.2 + 0.14, 2.75, pz + nz * 0.2 + 0.14, 0xfff0c4);
    }

    // ---- door leaf: hinged group so it can swing open
    const leaf = new THREE.Group();
    const leafW = dw - 0.08;
    const leafH = dh - 0.06;
    const doorMat = new THREE.MeshLambertMaterial({ map: this.tex.doorTex(0x6b4630) });
    const panel = new THREE.Mesh(new THREE.BoxGeometry(leafW, leafH, 0.07), doorMat);
    panel.position.set(leafW / 2, leafH / 2, 0);
    panel.castShadow = true;
    leaf.add(panel);
    // glass upper panel
    const glass = new THREE.Mesh(
      new THREE.BoxGeometry(leafW * 0.62, leafH * 0.3, 0.02),
      new THREE.MeshLambertMaterial({ color: 0x9fbfd0, transparent: true, opacity: 0.75 })
    );
    glass.position.set(leafW / 2, leafH * 0.72, 0.05);
    leaf.add(glass);

    if (nx !== 0) {
      leaf.position.set(wallX + nx * 0.06, 0, along - leafW / 2);
      leaf.rotation.y = nx > 0 ? -Math.PI / 2 : Math.PI / 2;
    } else {
      leaf.position.set(along - leafW / 2, 0, wallZ + nz * 0.06);
      leaf.rotation.y = nz > 0 ? 0 : Math.PI;
    }
    leaf.userData.door = {
      kind: 'entrance',
      building: spec.id,
      open: false,
      angle: 0,
      closed: leaf.rotation.y,
      // swing direction
      target: leaf.rotation.y + (nx > 0 || nz < 0 ? -1 : 1) * (Math.PI / 2.2),
    };
    grp.add(leaf);

    // small sign with the house number
    const plateMat = new THREE.MeshLambertMaterial({ color: 0x1d3f5c });
    const plate = new THREE.Mesh(new THREE.BoxGeometry(0.5, 0.34, 0.03), plateMat);
    if (nx !== 0) {
      plate.position.set(wallX + nx * 0.03, 2.75, along + 1.15);
      plate.rotation.y = nx > 0 ? Math.PI / 2 : -Math.PI / 2;
    } else {
      plate.position.set(along + 1.15, 2.75, wallZ + nz * 0.03);
      plate.rotation.y = nz > 0 ? 0 : Math.PI;
    }
    grp.add(plate);

    // the step is walkable, the door blocks until opened (main.js checks userData.door)
    if (nx !== 0) {
      colliders.push({
        x0: Math.min(wallX, wallX + nx * 2.0), z0: along - 2.2,
        x1: Math.max(wallX, wallX + nx * 2.0), z1: along + 2.2,
        y0: 0, y1: 0.18, step: true,
      });
    } else {
      colliders.push({
        x0: along - 2.2, z0: Math.min(wallZ, wallZ + nz * 2.0),
        x1: along + 2.2, z1: Math.max(wallZ, wallZ + nz * 2.0),
        y0: 0, y1: 0.18, step: true,
      });
    }
    return { door: grp, colliders };
  }

  rngFor(spec) {
    // small local PRNG so building details are stable per building without importing seed.js
    let s = (spec.seed ^ 0x9e3779b9) >>> 0;
    const next = () => {
      s = (s + 0x6d2b79f5) >>> 0;
      let r = Math.imul(s ^ (s >>> 15), 1 | s);
      r = (r + Math.imul(r ^ (r >>> 7), 61 | r)) ^ r;
      return ((r ^ (r >>> 14)) >>> 0) / 4294967296;
    };
    return {
      next,
      chance: (p) => next() < p,
      range: (a, b) => a + (b - a) * next(),
    };
  }
}
