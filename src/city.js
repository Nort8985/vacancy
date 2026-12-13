// CityGenerator + RoadGenerator — city plan (data) and ground/prop meshes.
//
// Plan: a square grid of blocks. Every block owns 1..4 buildings plus courtyard props
// (trees, benches, containers, playground) and a parking strip. Roads run between blocks
// with dashed markings and zebra crossings at the intersections.
//
// buildBlockDecor() returns { group, colliders } — a handful of merged meshes so a whole
// block costs ~4 draw calls.

import * as THREE from '../vendor/three.module.min.js';
import { MeshBuilder, makePropsMaterial, rgb, shade, clamp, snapToPier, bayLayout } from './util.js';

export const GRID = 6;          // 6x6 blocks
export const CELL = 68;         // block + sidewalk + road
export const BLOCK_HALF = 17;   // buildable half size
export const WALK = 6;          // sidewalk width
export const FLOOR_H = 3.1;

const STYLE_WEIGHT_CENTER = ['panel', 'brick', 'modern', 'brick', 'modern'];
const STYLE_WEIGHT_EDGE = ['panel', 'panel', 'brick', 'plaster', 'panel'];

export class CityGenerator {
  constructor(seedManager) {
    this.seeds = seedManager;
  }

  generate() {
    const rng = this.seeds.rng('city');
    const blocks = [];
    const buildings = [];
    const half = (GRID / 2) * CELL;
    let id = 0;

    for (let gx = 0; gx < GRID; gx++) {
      for (let gz = 0; gz < GRID; gz++) {
        const cx = (gx - (GRID - 1) / 2) * CELL;
        const cz = (gz - (GRID - 1) / 2) * CELL;
        const brng = this.seeds.rng(`block:${gx}:${gz}`);
        const distCenter = Math.max(Math.abs(gx - (GRID - 1) / 2), Math.abs(gz - (GRID - 1) / 2));
        const stylePool = distCenter <= 1 ? STYLE_WEIGHT_CENTER : STYLE_WEIGHT_EDGE;

        const lots = this._lots(brng, cx, cz);
        const blockBuildings = [];
        for (const lot of lots) {
          const floors = this._floors(brng, distCenter);
          const style = brng.pick(stylePool);
          const spec = {
            id: id++,
            block: `${gx}:${gz}`,
            x0: lot[0], z0: lot[1], x1: lot[2], z1: lot[3],
            floors,
            style,
            seed: (this.seeds.seed ^ (id * 2654435761)) >>> 0,
            doorSide: lot[4],
            doorCenter: lot[5],
            hasShop: brng.chance(0.45),
            roof: brng.chance(0.3) ? 'flat' : brng.chance(0.6) ? 'parapet' : 'slope',
            hasElevator: floors >= 5,
            apartmentsPerFloor: brng.int(2, 4),
            variant: brng.int(0, 2),
          };
          spec.height = spec.floors * FLOOR_H;
          blockBuildings.push(spec);
          buildings.push(spec);
        }

        const block = {
          id: `${gx}:${gz}`,
          gx, gz, cx, cz,
          buildings: blockBuildings,
          props: this._props(brng, cx, cz, blockBuildings),
        };
        blocks.push(block);
      }
    }

    const city = {
      seed: this.seeds.seed,
      grid: GRID,
      cell: CELL,
      half,
      blocks,
      buildings,
      roads: this._roads(),
      spawn: this._spawn(blocks, buildings, rng),
    };
    return city;
  }

  /** 1..4 building lots inside one block, door side facing the closest street */
  _lots(rng, cx, cz) {
    const h = BLOCK_HALF;
    const layouts = [
      // single big house
      () => [[cx - 13, cz - 13, cx + 13, cz + 13]],
      // two houses, split along x
      () => [
        [cx - 13, cz - 14, cx + 13, cz - 0.8],
        [cx - 13, cz + 0.8, cx + 13, cz + 14],
      ],
      // two houses, split along z
      () => [
        [cx - 14, cz - 13, cx - 0.8, cz + 13],
        [cx + 0.8, cz - 13, cx + 14, cz + 13],
      ],
      // four small houses
      () => [
        [cx - 14, cz - 14, cx - 0.8, cz - 0.8],
        [cx + 0.8, cz - 14, cx + 14, cz - 0.8],
        [cx - 14, cz + 0.8, cx - 0.8, cz + 14],
        [cx + 0.8, cz + 0.8, cx + 14, cz + 14],
      ],
    ];
    const pick = rng.chance(0.35) ? 0 : rng.chance(0.5) ? (rng.chance(0.5) ? 1 : 2) : 3;
    const lots = layouts[pick]();
    // jitter a little, then give each lot a street facing door
    return lots.map((lot) => {
      const jx = rng.range(-0.6, 0.6);
      const jz = rng.range(-0.6, 0.6);
      const x0 = lot[0] + jx, x1 = lot[2] + jx;
      const z0 = lot[1] + jz, z1 = lot[3] + jz;
      const lcx = (x0 + x1) / 2, lcz = (z0 + z1) / 2;
      const dx = lcx - cx, dz = lcz - cz;
      let side;
      let center;
      if (Math.abs(dx) > Math.abs(dz)) {
        side = dx > 0 ? 1 : 3;
        center = rng.range(z0 + 2, z1 - 2);
      } else if (Math.abs(dz) > 0.01) {
        side = dz > 0 ? 2 : 0;
        center = rng.range(x0 + 2, x1 - 2);
      } else {
        side = rng.pick([0, 1, 2, 3]);
        center = side === 0 || side === 2 ? lcx : lcz;
      }
      // the door sits on the pier between two window bays, like a real entrance
      if (side === 0 || side === 2) center = snapToPier(x0 + 1.2, (x1 - x0) - 2.4, clamp(center, x0 + 1.8, x1 - 1.8));
      else center = snapToPier(z0 + 1.2, (z1 - z0) - 2.4, clamp(center, z0 + 1.8, z1 - 1.8));
      return [x0, z0, x1, z1, side, center];
    });
  }

  _floors(rng, distCenter) {
    if (distCenter <= 1) return rng.int(6, 12);
    if (distCenter <= 2) return rng.int(4, 9);
    return rng.int(3, 6);
  }

  /** courtyard props: parks, benches, bins, playground, cars, lamps, trees */
  _props(rng, cx, cz, buildings) {
    const props = [];
    const walkOuter = BLOCK_HALF + WALK;
    // lamps at the block corners
    for (const sx of [-1, 1]) {
      for (const sz of [-1, 1]) {
        if (rng.chance(0.75)) {
          props.push({ kind: 'lamp', x: cx + sx * (walkOuter - 1.1), z: cz + sz * (walkOuter - 1.1) });
        }
      }
    }
    // trees: sidewalk ring + courtyard
    const free = this._freeSpots(buildings, cx, cz);
    for (let i = 0; i < rng.int(4, 9); i++) {
      const spot = free.splice(rng.int(0, Math.max(0, free.length - 1)), 1)[0];
      if (!spot) break;
      props.push({ kind: 'tree', x: spot[0], z: spot[1], size: rng.range(0.85, 1.35) });
    }
    // benches + bins in the courtyard
    for (let i = 0; i < rng.int(1, 3); i++) {
      const spot = free.pop();
      if (!spot) break;
      props.push({ kind: 'bench', x: spot[0], z: spot[1], rot: rng.chance(0.5) ? 0 : Math.PI });
    }
    for (let i = 0; i < rng.int(1, 2); i++) {
      const spot = free.pop();
      if (!spot) break;
      props.push({ kind: 'bin', x: spot[0], z: spot[1] });
    }
    // playground for big courtyards
    if (rng.chance(0.45)) {
      const spot = free.pop();
      if (spot) props.push({ kind: 'playground', x: spot[0], z: spot[1] });
    }
    // parking along the +x sidewalk with a few cars
    if (rng.chance(0.7)) {
      const px = cx + BLOCK_HALF + WALK * 0.55;
      const count = rng.int(2, 4);
      for (let i = 0; i < count; i++) {
        const pz = cz - 12 + i * 6.5 + rng.range(-0.4, 0.4);
        props.push({
          kind: 'car', x: px, z: pz, rot: 0, paint: rng.pick([0xb03a3a, 0x2f4f7a, 0xd8d8d4, 0x2c2c2e, 0x4a6b4a, 0xb8a04a]),
        });
      }
      props.push({ kind: 'parking', x: px, z: cz, count, span: 6.6 });
    }
    // bus stop on one random side
    if (rng.chance(0.25)) {
      props.push({ kind: 'stop', x: cx - BLOCK_HALF - WALK * 0.6, z: cz + rng.range(-8, 8) });
    }
    return props;
  }

  /** candidate points inside the block that are not on a building footprint */
  _freeSpots(buildings, cx, cz) {
    const spots = [];
    const h = BLOCK_HALF - 2;
    for (let x = -h; x <= h; x += 5) {
      for (let z = -h; z <= h; z += 5) {
        const px = cx + x, pz = cz + z;
        let blocked = false;
        for (const b of buildings) {
          if (px > b.x0 - 1.6 && px < b.x1 + 1.6 && pz > b.z0 - 1.6 && pz < b.z1 + 1.6) {
            blocked = true;
            break;
          }
        }
        if (!blocked) spots.push([px, pz]);
      }
    }
    return spots;
  }

  _roads() {
    const roads = [];
    const half = (GRID / 2) * CELL;
    for (let i = 0; i <= GRID; i++) {
      const c = (i - GRID / 2) * CELL;
      roads.push({ axis: 'z', coord: c, from: -half - CELL / 2, to: half + CELL / 2 });
      roads.push({ axis: 'x', coord: c, from: -half - CELL / 2, to: half + CELL / 2 });
    }
    return roads;
  }

  /** start in front of the closest building entrance in the central block */
  _spawn(blocks, buildings, rng) {
    let best = null;
    let bestD = Infinity;
    for (const b of buildings) {
      const d = (b.x0 + b.x1) ** 2 + (b.z0 + b.z1) ** 2;
      if (d < bestD) {
        bestD = d;
        best = b;
      }
    }
    if (!best) return { x: 0, z: 0, yaw: 0 };
    const off = 5.2;
    let x = best.doorSide === 1 ? best.x1 + off : best.doorSide === 3 ? best.x0 - off : best.doorCenter;
    let z = best.doorSide === 2 ? best.z1 + off : best.doorSide === 0 ? best.z0 - off : best.doorCenter;
    let yaw = 0;
    if (best.doorSide === 0) yaw = Math.PI;       // door faces -z, look +z at the house
    if (best.doorSide === 2) yaw = 0;
    if (best.doorSide === 1) yaw = Math.PI / 2;
    if (best.doorSide === 3) yaw = -Math.PI / 2;
    return { x, z, yaw, building: best.id };
  }
}

// ------------------------------------------------------------------ road building

export class RoadGenerator {
  constructor(textures) {
    this.tex = textures;
  }

  /** one big asphalt plane + markings; returns { group, colliders: [] } */
  buildGround(city) {
    const group = new THREE.Group();
    group.name = 'ground';
    const size = city.half * 2 + CELL * 2;
    const g = new THREE.PlaneGeometry(size, size, 1, 1);
    g.rotateX(-Math.PI / 2);
    const uv = g.attributes.uv;
    for (let i = 0; i < uv.count; i++) {
      uv.setXY(i, uv.getX(i) * size / 8, uv.getY(i) * size / 8);
    }
    const mat = new THREE.MeshLambertMaterial({ map: this.tex.asphalt() });
    mat.map.repeat.set(1, 1);
    const mesh = new THREE.Mesh(g, mat);
    mesh.position.y = 0;
    mesh.receiveShadow = true;
    group.add(mesh);
    return group;
  }

  /** dashed centre lines and zebra crossings, sharpness independent of the block */
  buildMarkings() {
    const b = new MeshBuilder();
    const white = 0xd8d5c8;
    const half = (GRID / 2) * CELL;
    for (let i = 0; i <= GRID; i++) {
      const c = (i - GRID / 2) * CELL;
      // dashes along z
      for (let z = -half - CELL / 2; z < half + CELL / 2; z += 8) {
        let blocked = false;
        for (let k = 0; k <= GRID; k++) {
          if (Math.abs(z - (k - GRID / 2) * CELL) < 12) blocked = true;
        }
        if (blocked) continue;
        b.floor(c - 0.14, z, c + 0.14, z + 4, 0.02, white, true, 1);
      }
      // dashes along x
      for (let x = -half - CELL / 2; x < half + CELL / 2; x += 8) {
        let blocked = false;
        for (let k = 0; k <= GRID; k++) {
          if (Math.abs(x - (k - GRID / 2) * CELL) < 12) blocked = true;
        }
        if (blocked) continue;
        b.floor(x, c - 0.14, x + 4, c + 0.14, 0.02, white, true, 1);
      }
    }
    // zebra crossings on every intersection, 4 per crossing
    for (let i = 0; i <= GRID; i++) {
      for (let j = 0; j <= GRID; j++) {
        const cx = (i - GRID / 2) * CELL;
        const cz = (j - GRID / 2) * CELL;
        for (let s = 0; s < 4; s++) {
          const along = s < 2 ? 1 : -1;
          const vert = s % 2 === 0;
          for (let k = -5; k <= 5; k += 2) {
            const o = k * 1.05;
            if (vert) {
              b.floor(cx + o - 0.35, cz + along * 8.6, cx + o + 0.35, cz + along * 12.2, 0.022, white, true, 1);
            } else {
              b.floor(cx + along * 8.6, cz + o - 0.35, cx + along * 12.2, cz + o + 0.35, 0.022, white, true, 1);
            }
          }
        }
      }
    }
    const mesh = new THREE.Mesh(b.build(), new THREE.MeshLambertMaterial({ vertexColors: true }));
    mesh.name = 'markings';
    return mesh;
  }

  /** sidewalk slab of one block, textured */
  buildSidewalk(block) {
    const outer = BLOCK_HALF + WALK;
    const b = new MeshBuilder();
    const top = 0.16;
    const col = 0xffffff;
    // four kerb strips so the courtyard inside stays visible
    b.box(block.cx - outer, 0, block.cz - outer, block.cx + outer, top, block.cz - BLOCK_HALF, 0xb5b2aa);
    b.box(block.cx - outer, 0, block.cz + BLOCK_HALF, block.cx + outer, top, block.cz + outer, 0xb5b2aa);
    b.box(block.cx - outer, 0, block.cz - BLOCK_HALF, block.cx - BLOCK_HALF, top, block.cz + BLOCK_HALF, 0xb5b2aa);
    b.box(block.cx + BLOCK_HALF, 0, block.cz - BLOCK_HALF, block.cx + outer, top, block.cz + BLOCK_HALF, 0xb5b2aa);
    // courtyard slab, flush with the kerb (the grass is drawn by buildProps)
    b.box(block.cx - BLOCK_HALF + 0.05, 0, block.cz - BLOCK_HALF + 0.05,
      block.cx + BLOCK_HALF - 0.05, top, block.cz + BLOCK_HALF - 0.05, 0xc8c4ba, 1);
    const mesh = new THREE.Mesh(b.build(), new THREE.MeshLambertMaterial({ vertexColors: true, map: this.tex.sidewalk() }));
    return mesh;
  }
}

// ------------------------------------------------------------------ props

/**
 * Builds all courtyard props of a block into one vertex coloured mesh.
 * Returns { mesh, colliders }.
 */
export function buildProps(block, rng) {
  const b = new MeshBuilder();
  const colliders = [];
  // grass over the courtyard (drawn 5 mm above the kerb slab)
  b.floor(block.cx - BLOCK_HALF + 0.12, block.cz - BLOCK_HALF + 0.12,
    block.cx + BLOCK_HALF - 0.12, block.cz + BLOCK_HALF - 0.12, 0.005, 0x6f8c4e, true, 0.35);
  // courtyard asphalt path so the grass does not look endless
  b.floor(block.cx - 6, block.cz - 3, block.cx + 6, block.cz + 3, 0.012, 0x8f8d86, true, 0.3);

  for (const p of block.props) {
    switch (p.kind) {
      case 'tree': {
        const s = p.size || 1;
        const h = 2.4 * s;
        b.cylinder(p.x, 0.05, p.z, 0.16 * s, h, 0x5b4632, 6, false);
        const tone = rng.chance(0.5) ? 0x3f6b34 : 0x4d7a3a;
        b.box(p.x - 1.25 * s, h - 0.4, p.z - 1.25 * s, p.x + 1.25 * s, h + 1.0 * s, p.z + 1.25 * s, tone);
        b.box(p.x - 0.9 * s, h + 0.9 * s, p.z - 0.9 * s, p.x + 0.9 * s, h + 1.9 * s, p.z + 0.9 * s, shade(tone, 1.12));
        b.box(p.x - 0.5 * s, h + 1.8 * s, p.z - 0.5 * s, p.x + 0.5 * s, h + 2.5 * s, p.z + 0.5 * s, shade(tone, 1.2));
        colliders.push({ x0: p.x - 0.35, z0: p.z - 0.35, x1: p.x + 0.35, z1: p.z + 0.35, y0: 0, y1: 3 });
        break;
      }
      case 'lamp': {
        b.cylinder(p.x, 0.05, p.z, 0.08, 5.6, 0x3c4045, 6, false);
        b.box(p.x - 0.06, 5.4, p.z - 1.5, p.x + 0.06, 5.55, p.z + 0.06, 0x3c4045);
        b.box(p.x - 0.26, 5.28, p.z - 1.8, p.x + 0.26, 5.42, p.z - 1.2, 0xfff0c0);
        colliders.push({ x0: p.x - 0.2, z0: p.z - 0.2, x1: p.x + 0.2, z1: p.z + 0.2, y0: 0, y1: 5 });
        break;
      }
      case 'bench': {
        const rot = p.rot || 0;
        const w = 1.8, d = 0.55;
        const x0 = rot === 0 ? p.x - w / 2 : p.x - d / 2;
        const x1 = rot === 0 ? p.x + w / 2 : p.x + d / 2;
        const z0 = rot === 0 ? p.z - d / 2 : p.z - w / 2;
        const z1 = rot === 0 ? p.z + d / 2 : p.z + w / 2;
        b.box(x0, 0.42, z0, x1, 0.5, z1, 0x7a5a3a);
        if (rot === 0) b.box(x0, 0.5, z0, x1, 0.95, z0 + 0.1, 0x7a5a3a);
        else b.box(x0, 0.5, z0, x0 + 0.1, 0.95, z1, 0x7a5a3a);
        b.box(x0 + 0.12, 0.05, z0 + 0.1, x0 + 0.2, 0.42, z1 - 0.1, 0x474b4f);
        b.box(x1 - 0.2, 0.05, z0 + 0.1, x1 - 0.12, 0.42, z1 - 0.1, 0x474b4f);
        colliders.push({ x0, z0, x1, z1, y0: 0, y1: 0.95 });
        break;
      }
      case 'bin': {
        b.cylinder(p.x, 0.05, p.z, 0.32, 1.0, 0x3e5a44, 8, true);
        b.cylinder(p.x, 1.0, p.z, 0.34, 0.08, 0x2e3f33, 8, true);
        colliders.push({ x0: p.x - 0.35, z0: p.z - 0.35, x1: p.x + 0.35, z1: p.z + 0.35, y0: 0, y1: 1.1 });
        break;
      }
      case 'playground': {
        // sandbox
        b.box(p.x - 2.4, 0.02, p.z - 2.4, p.x + 2.4, 0.32, p.z - 2.1, 0x8a6a44);
        b.box(p.x - 2.4, 0.02, p.z + 2.1, p.x + 2.4, 0.32, p.z + 2.4, 0x8a6a44);
        b.box(p.x - 2.4, 0.02, p.z - 2.1, p.x - 2.1, 0.32, p.z + 2.1, 0x8a6a44);
        b.box(p.x + 2.1, 0.02, p.z - 2.1, p.x + 2.4, 0.32, p.z + 2.1, 0x8a6a44);
        b.floor(p.x - 2.1, p.z - 2.1, p.x + 2.1, p.z + 2.1, 0.06, 0xd9c9a0, true, 0.4);
        // slide
        b.box(p.x + 3.2, 0.02, p.z - 0.9, p.x + 4.2, 1.7, p.z + 0.9, 0x4477aa);
        b.box(p.x + 1.4, 0.02, p.z - 0.5, p.x + 3.2, 0.12, p.z + 0.5, 0xbb5533);
        colliders.push({ x0: p.x - 2.4, z0: p.z - 2.4, x1: p.x + 2.4, z1: p.z + 2.4, y0: 0, y1: 0.4 });
        colliders.push({ x0: p.x + 3.0, z0: p.z - 0.9, x1: p.x + 4.3, z1: p.z + 0.9, y0: 0, y1: 1.7 });
        break;
      }
      case 'car': {
        carMesh(b, p.x, p.z, p.rot, p.paint || 0x8a3a3a);
        colliders.push({ x0: p.x - 1.05, z0: p.z - 2.2, x1: p.x + 1.05, z1: p.z + 2.2, y0: 0, y1: 1.6 });
        break;
      }
      case 'parking': {
        // white stall lines across the parking strip
        for (let i = 0; i <= p.count; i++) {
          const z = p.z - (p.count * p.span) / 2 + i * p.span;
          b.floor(p.x - 2.4, z - 0.06, p.x + 2.4, z + 0.06, 0.021, 0xd8d5c8, true, 1);
        }
        b.floor(p.x - 2.4, p.z - (p.count * p.span) / 2, p.x + 2.4, p.z + (p.count * p.span) / 2, 0.019, 0x4a4d50, true, 0.3);
        break;
      }
      case 'stop': {
        b.box(p.x - 0.15, 0.05, p.z - 3.0, p.x + 0.15, 2.7, p.z + 3.0, 0x6b7075);
        b.box(p.x + 0.1, 2.2, p.z - 3.2, p.x + 1.6, 2.7, p.z + 3.2, 0x8a4a44);
        b.box(p.x + 1.5, 2.35, p.z - 3.2, p.x + 1.55, 2.55, p.z + 3.2, 0xe8e2d2);
        colliders.push({ x0: p.x - 0.2, z0: p.z - 3.0, x1: p.x + 0.2, z1: p.z + 3.0, y0: 0, y1: 2.7 });
        break;
      }
      default:
        break;
    }
  }
  const geometry = b.build();
  // everything above was built at y=0; lift it onto the kerb
  geometry.translate(0, 0.16, 0);
  for (const c of colliders) {
    c.y0 += 0.16;
    c.y1 += 0.16;
  }
  const mesh = new THREE.Mesh(geometry, makePropsMaterial());
  mesh.name = `props:${block.id}`;
  return { mesh, colliders };
}

export function carMesh(b, x, z, rot, paint) {
  const w = 1.9, l = 4.3;
  const x0 = rot ? x - l / 2 : x - w / 2;
  const x1 = rot ? x + l / 2 : x + w / 2;
  const z0 = rot ? z - w / 2 : z - l / 2;
  const z1 = rot ? z + w / 2 : z + l / 2;
  b.box(x0, 0.3, z0, x1, 1.0, z1, paint);
  if (rot) {
    b.box(x0 + 1.1, 1.0, z0 + 0.12, x1 - 1.2, 1.55, z1 - 0.12, shade(paint, 0.82));
    b.box(x0 + 1.25, 1.05, z0 + 0.1, x1 - 1.35, 1.5, z1 - 0.1, 0x2b3a44);
    b.box(x0 + 0.35, 0.28, z0 + 0.05, x0 + 1.05, 0.55, z1 - 0.05, 0x1b1c1e);
    b.box(x1 - 1.05, 0.28, z0 + 0.05, x1 - 0.35, 0.55, z1 - 0.05, 0x1b1c1e);
  } else {
    b.box(x0 + 0.12, 1.0, z0 + 1.1, x1 - 0.12, 1.55, z1 - 1.2, shade(paint, 0.82));
    b.box(x0 + 0.1, 1.05, z0 + 1.25, x1 - 0.1, 1.5, z1 - 1.35, 0x2b3a44);
    b.box(x0 + 0.05, 0.28, z0 + 0.35, x1 - 0.05, 0.55, z0 + 1.05, 0x1b1c1e);
    b.box(x0 + 0.05, 0.28, z1 - 1.05, x1 - 0.05, 0.55, z1 - 0.35, 0x1b1c1e);
  }
  // headlights
  b.box(x0 + 0.15, 0.6, z0 + 0.02, x0 + 0.6, 0.85, z0 + 0.08, 0xfff4d0);
  b.box(x1 - 0.6, 0.6, z0 + 0.02, x1 - 0.15, 0.85, z0 + 0.08, 0xfff4d0);
}
