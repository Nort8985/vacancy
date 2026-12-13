// EntranceGenerator — the stairwell (подъезд).
//
// Interiors live in a pocket dimension far away from the city (ENTRANCE_ORIGIN) so the
// apartment/stair geometry never interferes with the street scene. Per floor:
//   landing (z 0..2.8) | liftshaft (z 3.0..6.4, middle) | two flights + mid landing (z 6.6..9.2)
// The stairs are drawn as real steps but their collider is one ramp per flight, so walking
// up and down is smooth (decision from the brief).

import * as THREE from '../vendor/three.module.min.js';
import { MeshBuilder, makePropsMaterial, rgb, shade } from './util.js';
import { FLOOR_H } from './city.js';

export const ENTRANCE_ORIGIN = new THREE.Vector3(4000, 0, 4000);
export const APARTMENT_ORIGIN = new THREE.Vector3(0, 0, 4000);

export const SW = {
  halfW: 5.4,
  landDepth: 2.8,
  flightZ0: 2.8,
  flightZ1: 6.6,
  midZ0: 6.6,
  midZ1: 9.2,
  liftX0: -1.25,
  liftX1: 1.25,
  liftZ0: 3.0,
  liftZ1: 6.4,
  doorW: 1.02,
  doorH: 2.15,
};

export class EntranceGenerator {
  constructor(textures) {
    this.tex = textures;
    this.propsMat = makePropsMaterial();
    this.wallMat = new THREE.MeshLambertMaterial({ map: textures.wallpaper('stair') });
    this.floorMat = new THREE.MeshLambertMaterial({ map: textures.floorTex('tile') });
    this.doorMat = new THREE.MeshLambertMaterial({ map: textures.doorTex(0x6b4630) });
  }

  /** apartment door positions (x) for a floor, with the ground floor avoiding the entry */
  apartmentDoors(spec, floor) {
    const count = spec.apartmentsPerFloor;
    const rng = mulberryLocal((spec.seed ^ (floor * 7919)) >>> 0);
    const xs = [];
    const lo = -SW.halfW + 1.0;
    const hi = SW.halfW - 1.0;
    const step = (hi - lo) / count;
    for (let i = 0; i < count; i++) {
      let x = lo + step * (i + 0.5) + rng.range(-0.16, 0.16);
      if (floor === 0 && Math.abs(x) < 1.3) x += x < 0 ? -1.4 : 1.4;
      xs.push(x);
    }
    return xs;
  }

  /**
   * @returns {{group, colliders, doors, floors, liftCabin, exitDoor, entryPoint}}
   */
  build(spec) {
    const group = new THREE.Group();
    group.name = `entrance:${spec.id}`;
    group.position.copy(ENTRANCE_ORIGIN);
    const floors = Math.max(1, spec.floors);
    const colliders = [];
    const doors = [];
    const B = new MeshBuilder();       // vertex coloured: stairs, frames, props
    const WALL = new MeshBuilder();    // wall pieces, textured separately below
    const topY = (floors - 1) * FLOOR_H + 2.75;
    const H = SW.halfW;

    // ---- walls (textured wallpaper, one merged mesh)
    const wallCol = 0x9aa08d;
    const thr = 0.16;
    // side walls
    this._box(WALL, -H - thr, 0, 0, -H, topY, SW.midZ1, wallCol);
    this._box(WALL, H, 0, 0, H + thr, topY, SW.midZ1, wallCol);
    // back wall
    this._box(WALL, -H, 0, SW.midZ1, H, topY, SW.midZ1 + thr, wallCol);
    // lift shaft shell (three walls; the fourth is the door side)
    for (let f = 0; f < floors; f++) {
      const y0 = f * FLOOR_H;
      const y1 = y0 + FLOOR_H;
      this._box(B, SW.liftX0 - 0.14, y0, SW.liftZ0, SW.liftX0, y1, SW.liftZ1, 0x8b8f93);
      this._box(B, SW.liftX1, y0, SW.liftZ0, SW.liftX1 + 0.14, y1, SW.liftZ1, 0x8b8f93);
      this._box(B, SW.liftX0, y0, SW.liftZ1, SW.liftX1, y1, SW.liftZ1 + 0.14, 0x8b8f93);
      // landing floor slab + ceiling (leaves the flight zone open)
      this._box(B, -H, y0 - 0.18, 0, H, y0, SW.landDepth, 0x8e8b84);
      this._box(B, -H, y1 - 0.06, 0, H, y1, SW.landDepth, 0xbfc0b8);
      // mid landing + its ceiling
      this._box(B, -4.4, y0 + 1.55 - 0.16, SW.midZ0, 4.4, y0 + 1.55, SW.midZ1, 0x8e8b84);
      this._box(B, -4.4, y1 + 1.55 - 0.06, SW.midZ0, 4.4, y1 + 1.55, SW.midZ1, 0xbfc0b8);
      // flights: steps (visual) — ramp colliders added below
      this._flight(B, 1.6, 4.4, y0, 1);
      this._flight(B, -4.4, -1.6, y0 + 1.55, -1);
      // railings
      this._rail(B, 1.6, y0, y0 + 1.55, 1);
      this._rail(B, -1.6, y0 + 1.55, y0 + 3.1, -1);
      // ramp colliders (one per flight, walkable both ways)
      colliders.push(this._ramp(1.6, 4.4, y0, 1));
      colliders.push(this._ramp(-4.4, -1.6, y0 + 1.55, -1));
      // flat collider for the mid landing
      colliders.push({
        x0: -4.4, z0: SW.midZ0, x1: 4.4, z1: SW.midZ1,
        y0: y0 + 1.55 - 0.2, y1: y0 + 1.55, step: true, flatStep: y0 + 1.55,
      });
      // landing collider
      colliders.push({
        x0: -H, z0: 0, x1: H, z1: SW.landDepth,
        y0: y0 - 0.2, y1: y0, step: true, flatStep: y0,
      });
      // front wall (the plane the apartment doors sit in): solid per floor, interaction
      // happens through the door prompt, so the player never steps into the void
      colliders.push({
        x0: -H, z0: -0.25, x1: H, z1: 0.06, y0, y1: y1,
      });
      // narrow side strips next to the flights: keep them walkable so a player who
      // slips past the railing does not fall into the stairwell void
      for (const sx of [[-H, -4.4], [4.4, H]]) {
        colliders.push({
          x0: sx[0], z0: SW.flightZ0, x1: sx[1], z1: SW.flightZ1,
          y0: y0 - 0.2, y1: y0, step: true, flatStep: y0,
        });
      }
      // window on the left wall of every other floor
      if (f % 2 === 0) {
        this._box(B, -H - 0.02, y0 + 1.4, 0.9, -H + 0.06, y0 + 2.3, 2.1, 0xbfe0f0);
      }
      // light bulb on the ceiling
      this._box(B, -0.3, y1 - 0.3, 1.2, 0.3, y1 - 0.14, 1.8, 0xfff3c8);
      // apartment doors on the front wall
      const xs = this.apartmentDoors(spec, f);
      for (let i = 0; i < xs.length; i++) {
        const x = xs[i];
        const exitSlot = f === 0 && Math.abs(x) < 1.9;
        if (exitSlot) continue;
        // door frame
        this._box(B, x - SW.doorW / 2 - 0.1, y0, -0.06, x + SW.doorW / 2 + 0.1, y0 + SW.doorH + 0.12, 0.1, 0x6a6f74);
        const leaf = this._apartmentLeaf(spec, f, i, x, y0);
        group.add(leaf);
        doors.push(leaf);
        // number plate
        this._box(B, x + SW.doorW / 2 + 0.16, y0 + 1.62, 0.1, x + SW.doorW / 2 + 0.5, y0 + 1.9, 0.13, 0xf0ede4);
        this._box(B, x + SW.doorW / 2 + 0.2, y0 + 1.68, 0.11, x + SW.doorW / 2 + 0.46, y0 + 1.75, 0.14, 0x22303d);
      }
      // front wall pieces around the doors (per floor, to leave real openings)
      const holes = [];
      for (const x of xs) {
        if (f === 0 && Math.abs(x) < 1.9) continue;
        holes.push([x - SW.doorW / 2, x + SW.doorW / 2]);
      }
      if (f === 0) holes.push([-1.0, 1.0]); // street entrance
      this._wallWithHoles(WALL, -H, H, y0, f === 0 ? 2.55 : SW.doorH, -0.16, 0.0, holes, wallCol);
      this._box(WALL, -H, y0 + (f === 0 ? 2.55 : SW.doorH), -0.16, H, y1, 0, wallCol);
    }

    // ---- ground floor extras: mailboxes, bench, rug, graffiti sign, street entrance frame
    const g0y = 0;
    for (let i = 0; i < 5; i++) {
      this._box(B, -4.9 + i * 0.52, 1.15, 0.18, -4.45 + i * 0.52, 1.55, 0.42, 0x8d94a0);
    }
    this._box(B, -4.95, 0.14, 0.2, -2.2, 1.15, 0.3, 0x767c86);
    // bench
    this._box(B, 3.4, 0.45, 1.5, 5.0, 0.53, 1.95, 0x7a5a3a);
    this._box(B, 3.5, 0.06, 1.6, 3.6, 0.45, 1.85, 0x474b4f);
    this._box(B, 4.8, 0.06, 1.6, 4.9, 0.45, 1.85, 0x474b4f);
    // rug at the entrance
    this._box(B, -1.3, 0.0, 0.4, 1.3, 0.02, 1.9, 0x6d4a4a);
    // пандус / pram ramp beside the street door
    this._box(B, 1.15, 0, 0.05, 2.35, 0.06, 1.9, 0x8b8f8c);
    // house number above the entrance
    this._box(B, -0.9, 2.6, -0.2, 0.9, 2.95, -0.14, 0x1d3f5c);
    this._box(B, -0.55, 2.68, -0.21, 0.55, 2.87, -0.13, 0xe6e2d6);

    // street entrance frame + door
    this._box(B, -1.12, 0, -0.2, -1.0, 2.55, 0.06, 0x4f5459);
    this._box(B, 1.0, 0, -0.2, 1.12, 2.55, 0.06, 0x4f5459);
    this._box(B, -1.12, 2.5, -0.2, 1.12, 2.62, 0.06, 0x4f5459);
    const exitLeaf = this._swingLeaf({
      x: -1.0, y: 0, z: 0.02, w: 2.0, h: 2.5, hingeLeft: true,
      mat: new THREE.MeshLambertMaterial({ color: 0x4a3a30 }),
      data: { kind: 'entranceExit', open: false },
    });
    group.add(exitLeaf);

    // ---- lift cabin + call button
    const cabinY = 0;
    const cabin = new THREE.Group();
    cabin.name = 'liftCabin';
    const cB = new MeshBuilder();
    this._box(cB, SW.liftX0 + 0.04, 1.4, SW.liftZ1 - 0.05, SW.liftX1 - 0.04, 2.3, SW.liftZ1 - 0.02, 0xb9c0c6);
    this._box(cB, SW.liftX0 + 0.1, 1.5, SW.liftZ1 - 0.06, SW.liftX1 - 0.1, 2.2, SW.liftZ1 - 0.04, 0x35404a);
    const cMesh = new THREE.Mesh(cB.build(), this.propsMat);
    cabin.add(cMesh);
    group.add(cabin);
    // двери лифта (створки)
    const liftLeaves = [];
    for (const s of [-1, 1]) {
      const leaf = this._swingLeaf({
        x: s < 0 ? SW.liftX0 + 0.05 : SW.liftX1 - 0.05, y: 0, z: SW.liftZ0 + 0.02,
        w: 1.15, h: 2.15, hingeLeft: s < 0,
        mat: new THREE.MeshLambertMaterial({ color: 0x9aa3aa }),
        data: { kind: 'liftDoor', open: false, side: s },
        slide: true,
      });
      group.add(leaf);
      liftLeaves.push(leaf);
    }
    // call button panel next to the lift
    this._box(B, SW.liftX1 + 0.2, 1.3, SW.liftZ0 + 0.1, SW.liftX1 + 0.34, 1.7, SW.liftZ0 + 0.2, 0xcfd3d6);
    this._box(B, SW.liftX1 + 0.24, 1.44, SW.liftZ0 + 0.05, SW.liftX1 + 0.3, 1.56, SW.liftZ0 + 0.1, 0xffcf6a);

    // walls & floor textured meshes
    const wallMesh = new THREE.Mesh(WALL.build(), this.wallMat);
    wallMesh.name = 'entranceWalls';
    // remap wall UVs to metres so the wallpaper tiles
    const uv = wallMesh.geometry.attributes.uv;
    for (let i = 0; i < uv.count; i++) uv.setXY(i, uv.getX(i) * 0.6, uv.getY(i) * 0.6);
    group.add(wallMesh);

    const structure = new THREE.Mesh(B.build(), this.propsMat);
    structure.castShadow = true;
    structure.receiveShadow = true;
    group.add(structure);

    // colliders in world space
    const worldColliders = colliders.map((c) => ({
      x0: c.x0 + ENTRANCE_ORIGIN.x, z0: c.z0 + ENTRANCE_ORIGIN.z,
      x1: c.x1 + ENTRANCE_ORIGIN.x, z1: c.z1 + ENTRANCE_ORIGIN.z,
      y0: c.y0, y1: c.y1, step: c.step, flatStep: c.flatStep, ramp: c.ramp,
      dir: c.dir, slope: c.slope,
    }));
    // side walls as solid colliders
    worldColliders.push({
      x0: -H - 0.4 + ENTRANCE_ORIGIN.x, z0: -1 + ENTRANCE_ORIGIN.z,
      x1: -H + ENTRANCE_ORIGIN.x, z1: SW.midZ1 + 0.4 + ENTRANCE_ORIGIN.z, y0: 0, y1: topY,
    });
    worldColliders.push({
      x0: H + ENTRANCE_ORIGIN.x, z0: -1 + ENTRANCE_ORIGIN.z,
      x1: H + 0.4 + ENTRANCE_ORIGIN.x, z1: SW.midZ1 + 0.4 + ENTRANCE_ORIGIN.z, y0: 0, y1: topY,
    });
    worldColliders.push({
      x0: -H + ENTRANCE_ORIGIN.x, z0: SW.midZ1 + ENTRANCE_ORIGIN.z,
      x1: H + ENTRANCE_ORIGIN.x, z1: SW.midZ1 + 0.4 + ENTRANCE_ORIGIN.z, y0: 0, y1: topY,
    });
    worldColliders.push({
      x0: SW.liftX0 + ENTRANCE_ORIGIN.x, z0: SW.liftZ0 + ENTRANCE_ORIGIN.z,
      x1: SW.liftX1 + ENTRANCE_ORIGIN.x, z1: SW.liftZ1 + ENTRANCE_ORIGIN.z, y0: 0, y1: topY, lift: true,
    });

    return {
      group,
      colliders: worldColliders,
      doors,
      liftLeaves,
      exitDoor: exitLeaf,
      floors,
      entryPoint: new THREE.Vector3(0 + ENTRANCE_ORIGIN.x, 0, 0.9 + ENTRANCE_ORIGIN.z),
      liftPoint: new THREE.Vector3(0 + ENTRANCE_ORIGIN.x, 0, SW.liftZ0 - 0.9 + ENTRANCE_ORIGIN.z),
      floorHeight: FLOOR_H,
      apartmentDoorX: (f) => this.apartmentDoors(spec, f),
    };
  }

  // ---------- helpers

  _box(b, x0, y0, z0, x1, y1, z1, color) {
    b.box(x0, y0, z0, x1, y1, z1, color);
  }

  /** steps of one flight; dir=1 goes +z (up), dir=-1 goes -z (up) */
  _flight(b, x0, x1, y0, dir) {
    const n = 9;
    const run = (SW.flightZ1 - SW.flightZ0) / n;
    const rise = 1.55 / n;
    for (let i = 0; i < n; i++) {
      const zA = dir > 0 ? SW.flightZ0 + i * run : SW.flightZ1 - (i + 1) * run;
      const zB = zA + run;
      const y = y0 + rise * (i + 1);
      b.box(x0, y - 0.16, zA, x1, y, zB, i % 2 === 0 ? 0x9e9a91 : 0x969289);
      b.box(x0, y - 0.02, zA, x1, y + 0.005, zA + 0.06, 0x6f6b63); // нос ступени
    }
    // stringer
    b.box(x0 - 0.12, y0, SW.flightZ0, x0, y0 + 1.55, SW.flightZ1, 0x6d6a63);
    b.box(x1, y0, SW.flightZ0, x1 + 0.12, y0 + 1.55, SW.flightZ1, 0x6d6a63);
  }

  _rail(b, xEdge, y0, y1, side) {
    const x = xEdge + side * 0.06;
    b.box(x - 0.04, y0 + 0.95, SW.flightZ0, x + 0.04, y0 + 1.02, SW.flightZ1, 0x8b9298);
    for (let i = 0; i <= 6; i++) {
      const z = SW.flightZ0 + (SW.flightZ1 - SW.flightZ0) * (i / 6);
      const y = y0 + (y1 - y0) * (i / 6);
      b.box(x - 0.03, y, z, x + 0.03, y + 1.0, z + 0.05, 0x8b9298);
    }
  }

  _ramp(x0, x1, y0, dir) {
    return {
      x0, x1, z0: SW.flightZ0, z1: SW.flightZ1,
      y0, y1: y0 + 1.55, dir,
      ramp: true, step: true,
      slope: 1.55 / (SW.flightZ1 - SW.flightZ0),
    };
  }

  _wallWithHoles(b, x0, x1, y0, y1, z0, z1, holes, color) {
    const sorted = holes.slice().sort((a, c) => a[0] - c[0]);
    let cursor = x0;
    for (const [a, c] of sorted) {
      const aa = Math.max(x0, Math.min(x1, a));
      if (aa > cursor) b.box(cursor, y0, z0, aa, y1, z1, color);
      cursor = Math.max(cursor, Math.min(x1, c));
    }
    if (cursor < x1) b.box(cursor, y0, z0, x1, y1, z1, color);
  }

  _apartmentLeaf(spec, floor, index, x, y0) {
    const g = new THREE.Group();
    const w = SW.doorW - 0.04;
    const h = SW.doorH - 0.04;
    const panel = new THREE.Mesh(new THREE.BoxGeometry(w, h, 0.06), this.doorMat);
    panel.position.set(w / 2, h / 2, 0);
    panel.castShadow = false;
    g.add(panel);
    g.position.set(x - w / 2, y0, 0.02);
    g.userData.door = {
      kind: 'apartment',
      building: spec.id,
      floor,
      apt: `кв. ${floor * 10 + index + 1}`,
      aptIndex: index,
      open: false,
      angle: 0,
      closed: 0,
      target: -Math.PI / 2.1,
    };
    return g;
  }

  _swingLeaf({ x, y, z, w, h, hingeLeft, mat, data, slide = false }) {
    const g = new THREE.Group();
    const panel = new THREE.Mesh(new THREE.BoxGeometry(w, h, 0.06), mat);
    panel.position.set(hingeLeft ? w / 2 : -w / 2, h / 2, 0);
    g.add(panel);
    g.position.set(x, y, z);
    g.userData.door = { open: false, angle: 0, closed: 0, target: (hingeLeft ? 1 : -1) * Math.PI / 2.4, slide, ...data };
    return g;
  }
}

function mulberryLocal(a) {
  let s = a >>> 0;
  const next = () => {
    s = (s + 0x6d2b79f5) >>> 0;
    let r = Math.imul(s ^ (s >>> 15), 1 | s);
    r = (r + Math.imul(r ^ (r >>> 7), 61 | r)) ^ r;
    return ((r ^ (r >>> 14)) >>> 0) / 4294967296;
  };
  return { next, range: (a2, b2) => a2 + (b2 - a2) * next() };
}
