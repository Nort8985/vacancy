// ApartmentGenerator — one flat interior, unique per (building, floor, apartment).
//
// Layout: a corridor (hall) across the middle, rooms on both sides. Purposes are assigned
// by area (living room = biggest, bath = smallest) and every room gets furniture matched
// to its purpose. Walls/floors are textured meshes, all furniture is one merged vertex
// coloured mesh, so a flat costs ~5 draw calls.

import * as THREE from '../vendor/three.module.min.js';
import { MeshBuilder, makePropsMaterial, rgb, shade, clamp } from './util.js';
import { Rng, hashString } from './seed.js';

const CEIL = 2.78;
const WALL_T = 0.16;

export class ApartmentGenerator {
  constructor(textures) {
    this.tex = textures;
    this.propsMat = makePropsMaterial();
    this.matCache = new Map();
  }

  _mat(kind, variant) {
    const key = `${kind}:${variant}`;
    let m = this.matCache.get(key);
    if (!m) {
      const tex = kind === 'wall' ? this.tex.wallpaper(variant) : this.tex.floorTex(kind);
      m = new THREE.MeshLambertMaterial({ map: tex });
      this.matCache.set(key, m);
    }
    return m;
  }

  /**
   * @returns {{group, colliders, spawn, label, rooms}}
   */
  build(spec, floor, index) {
    const seed = (spec.seed ^ hashString(`${floor}:${index}`)) >>> 0;
    const rng = new Rng(seed);
    const layout = this._layout(rng, spec, floor, index);
    const group = new THREE.Group();
    group.name = `apartment:${spec.id}:${floor}:${index}`;

    const colliders = [
      // floor plate: one flat support for the whole flat
      { x0: 0, z0: 0, x1: layout.w, z1: layout.d, y0: -0.2, y1: 0.01, step: true, flatStep: 0.01 },
    ];
    const wallB = new MeshBuilder();
    const floorB = { parquet: new MeshBuilder(), tile: new MeshBuilder(), laminate: new MeshBuilder() };

    // ---------- perimeter + interior walls
    this._buildWalls(wallB, colliders, layout, rng);
    // ---------- floors per material
    for (const r of layout.rooms) {
      const kind = r.floorKind;
      const b = floorB[kind] || floorB.parquet;
      b.floor(r.x0, r.z0, r.x1, r.z1, 0.01, 0xffffff, true, 0.55);
      b.floor(r.x0, r.z0, r.x1, r.z1, CEIL, 0xffffff, false, 0.4); // ceiling
    }
    // ---------- furniture, lights, windows
    const propB = new MeshBuilder();
    const glowB = new MeshBuilder();
    for (const r of layout.rooms) {
      this._furnishRoom(propB, glowB, colliders, r, rng);
      this._ceilingLamp(propB, glowB, r);
      this._windows(glowB, propB, r, rng);
    }

    const wallMesh = new THREE.Mesh(wallB.build(), this._mat('wall', layout.wallVariant));
    wallMesh.receiveShadow = true;
    group.add(wallMesh);

    for (const [kind, b] of Object.entries(floorB)) {
      if (b.empty) continue;
      const m = new THREE.Mesh(b.build(), this._mat(kind === 'tile' ? 'tile' : kind, 0));
      m.receiveShadow = true;
      group.add(m);
    }

    const props = new THREE.Mesh(propB.build(), this.propsMat);
    props.castShadow = true;
    props.receiveShadow = true;
    group.add(props);

    if (!glowB.empty) {
      const glow = new THREE.Mesh(glowB.build(), new THREE.MeshBasicMaterial({ vertexColors: true }));
      group.add(glow);
    }

    // входная дверь (выход обратно в подъезд)
    const exit = new THREE.Group();
    const exitPanel = new THREE.Mesh(
      new THREE.BoxGeometry(0.07, 2.1, 0.92),
      new THREE.MeshLambertMaterial({ color: 0x5a4030 })
    );
    exitPanel.position.set(0, 1.05, 0.46);
    exit.add(exitPanel);
    exit.position.set(0.09, 0, layout.cz - 0.46);
    exit.userData.door = { kind: 'apartmentExit', open: false, angle: 0, closed: 0, target: Math.PI / 2.2 };
    group.add(exit);

    return {
      group,
      colliders,
      exitDoor: exit,
      spawn: new THREE.Vector3(layout.spawn.x, 0.05, layout.spawn.z),
      label: layout.label,
      rooms: layout.rooms,
      size: { w: layout.w, d: layout.d },
    };
  }

  _layout(rng, spec, floor, index) {
    const w = 10.5 + rng.range(-1.2, 2.0);
    const d = 9.0 + rng.range(-0.8, 1.6);
    const cz = d * 0.5;
    const corrHalf = 0.95;
    const southZ0 = 0.0;
    const southZ1 = cz - corrHalf;
    const northZ0 = cz + corrHalf;
    const northZ1 = d;

    const nS = rng.pick([2, 2, 3]);
    const nN = rng.pick([1, 2, 2]);
    const rooms = [];

    const splitRow = (z0, z1, n, prefix) => {
      // random widths with a minimum
      const cuts = [];
      let sum = 0;
      const ws = [];
      for (let i = 0; i < n; i++) {
        const v = rng.range(0.75, 1.35);
        ws.push(v);
        sum += v;
      }
      let acc = 0;
      for (let i = 0; i < n; i++) {
        const ww = (ws[i] / sum) * w;
        cuts.push([acc, acc + ww]);
        acc += ww;
      }
      return cuts.map((c, i) => ({
        x0: c[0], x1: c[1], z0, z1,
        kind: 'room', id: `${prefix}${i}`,
      }));
    };

    const south = splitRow(southZ0, southZ1, nS, 's');
    const north = splitRow(northZ0, northZ1, nN, 'n');

    // purposes: living = biggest room, bath = smallest, kitchen next to living
    const all = [...south, ...north];
    for (const r of all) r.area = (r.x1 - r.x0) * (r.z1 - r.z0);
    const byArea = all.slice().sort((a, b) => b.area - a.area);
    const purposes = [];
    byArea[0].purpose = 'living';
    const rest = byArea.slice(1);
    // smallest becomes the bath
    const small = rest[rest.length - 1];
    if (small) small.purpose = 'bath';
    // kitchen: prefer a south room next to the living room
    const kitchenCandidates = rest.filter((r) => r.purpose !== 'bath');
    if (kitchenCandidates.length) kitchenCandidates[0].purpose = 'kitchen';
    byArea.forEach((r) => {
      if (!r.purpose) r.purpose = rng.pick(['bedroom', 'kids', 'study']);
    });
    if (all.length >= 5 && byArea[2] && !byArea[2].purposeLocked) {
      // guarantee at least one kids room in big flats
      const hasKids = all.some((r) => r.purpose === 'kids');
      if (!hasKids) byArea[2].purpose = 'kids';
    }

    const floorKindFor = (r) => (r.purpose === 'bath' ? 'tile' : r.purpose === 'kitchen' ? 'laminate' : 'parquet');
    for (const r of all) {
      r.floorKind = floorKindFor(r);
      r.purpose = r.purpose || 'bedroom';
      r.name = LABELS[r.purpose] || 'Комната';
    }

    // corridor
    const hall = {
      x0: 0, x1: w, z0: southZ1, z1: northZ0,
      kind: 'hall', purpose: 'hall', floorKind: 'laminate', name: 'Коридор', area: w * corrHalf * 2,
      id: 'hall',
    };
    rooms.push(hall, ...south, ...north);

    // doorways from the corridor into each room
    const doors = [];
    const opening = (r) => {
      const c = (r.x0 + r.x1) / 2;
      const half = Math.min(0.55, (r.x1 - r.x0) / 2 - 0.35);
      return [c - half, c + half];
    };
    for (const r of south) {
      const [f, t] = opening(r);
      doors.push({ kind: 'room', room: r, axis: 'z', at: southZ1, from: f, to: t });
    }
    for (const r of north) {
      const [f, t] = opening(r);
      doors.push({ kind: 'room', room: r, axis: 'z', at: northZ0, from: f, to: t });
    }

    return {
      w, d, cz, corrHalf, rooms, hall, south, north, doors,
      wallVariant: rng.pick(['a', 'b', 'c', 'd']),
      spawn: { x: 0.95, z: cz },
      label: `Кв. ${floor * 10 + index + 1}`,
    };
  }

  // ---------------------------------------------------------------- walls

  _buildWalls(b, colliders, layout, rng) {
    const { w, d, hall, rooms, doors, corrHalf, cz } = layout;
    const addSeg = (axis, at, a0, a1, y0, y1) => {
      if (a1 - a0 < 0.01) return;
      if (axis === 'z') {
        b.box(a0, y0, at - WALL_T / 2, a1, y1, at + WALL_T / 2, 0xffffff, 0.5);
        colliders.push({ x0: a0, z0: at - WALL_T / 2, x1: a1, z1: at + WALL_T / 2, y0, y1 });
      } else {
        b.box(at - WALL_T / 2, y0, a0, at + WALL_T / 2, y1, a1, 0xffffff, 0.5);
        colliders.push({ x0: at - WALL_T / 2, z0: a0, x1: at + WALL_T / 2, z1: a1, y0, y1 });
      }
    };
    // door gaps per wall line
    const gapsOn = (axis, at) => doors.filter((dd) => dd.axis === axis && Math.abs(dd.at - at) < 0.001)
      .map((dd) => [dd.from, dd.to]);

    const segment = (axis, at, a0, a1, gaps, y0 = 0, y1 = CEIL) => {
      let cursor = a0;
      const sorted = gaps.slice().sort((p, q) => p[0] - q[0]);
      for (const g of sorted) {
        if (g[0] > cursor) addSeg(axis, at, cursor, Math.min(g[0], a1), y0, y1);
        cursor = Math.max(cursor, g[1]);
      }
      if (cursor < a1) addSeg(axis, at, cursor, a1, y0, y1);
      // lintel above the door gaps
      const doorTop = 2.08;
      for (const g of sorted) {
        if (g[1] <= a0 || g[0] >= a1) continue;
        addSeg(axis, at, Math.max(g[0], a0), Math.min(g[1], a1), doorTop, CEIL);
      }
    };

    // corridor walls (with doorways)
    segment('z', hall.z0, 0, w, gapsOn('z', hall.z0));
    segment('z', hall.z1, 0, w, gapsOn('z', hall.z1));
    // perimeter
    segment('z', 0, 0, w, []);
    segment('z', d, 0, w, []);
    segment('x', 0, 0, d, []);
    segment('x', w, 0, d, []);
    // walls between rooms of the same row
    for (const row of [layout.south, layout.north]) {
      for (let i = 1; i < row.length; i++) {
        const x = row[i].x0;
        segment('x', x, row[i].z0, row[i].z1, []);
      }
    }
    // door frames
    for (const dd of doors) {
      const cx = (dd.from + dd.to) / 2;
      b.box(dd.from - 0.07, 0, dd.at - 0.1, dd.from, 2.12, dd.at + 0.1, 0x9c8f78, 1);
      b.box(dd.to, 0, dd.at - 0.1, dd.to + 0.07, 2.12, dd.at + 0.1, 0x9c8f78, 1);
      b.box(dd.from, 2.05, dd.at - 0.1, dd.to, 2.12, dd.at + 0.1, 0x9c8f78, 1);
    }
    // plinth along the corridor
    b.box(0.02, 0, hall.z0 + 0.02, w - 0.02, 0.09, hall.z0 + 0.2, 0xdedad0, 1);
    b.box(0.02, 0, hall.z1 - 0.2, w - 0.02, 0.09, hall.z1 - 0.02, 0xdedad0, 1);
  }

  // ---------------------------------------------------------------- furniture

  _furnishRoom(propB, glowB, colliders, room, rng) {
    const b = propB;
    const add = (r) => colliders.push({ x0: r.x0, z0: r.z0, x1: r.x1, z1: r.z1, y0: 0, y1: r.h || 0.5 });

    const rw = room.x1 - room.x0;
    const rd = room.z1 - room.z0;
    if (rw < 1.2 || rd < 1.2) return;

    switch (room.purpose) {
      case 'living': {
        // sofa against the longer wall
        const longZ = rd >= rw;
        const sofaC = rng.pick([0x6a5b7a, 0x4f6a5a, 0x7a5b4f, 0x555f74]);
        if (longZ) {
          const s = against(room, 'S', 0.35, Math.min(2.4, rw * 0.6), 0.95);
          sofa(b, s, 'S', sofaC); add({ ...s, h: 0.85 });
          // TV on the opposite wall
          const tv = against(room, 'N', 0.45, 1.6, 0.42);
          b.box(tv.x0, 0.02, tv.z0, tv.x1, 0.5, tv.z1, 0x4a3b2e);
          b.box(tv.x0 + 0.1, 0.5, tv.z0 + 0.1, tv.x1 - 0.1, 1.4, tv.z1 - 0.2, 0x15181c);
          b.box(tv.x0 + 0.16, 0.56, tv.z1 - 0.22, tv.x1 - 0.16, 1.34, tv.z1 - 0.19, 0x2b3a48);
          // rug + coffee table
          b.floor(room.x0 + 0.6, room.z0 + 1.3, room.x1 - 0.6, room.z1 - 1.3, 0.02, rng.pick([0x8a4f4f, 0x4f6a8a, 0x7a6a4f]), true, 0.8);
          const ct = against(room, 'S', 0.35, 1.2, 0.6);
          const cz0 = Math.min(ct.z1 + 0.7, room.z1 - 1.2);
          b.box(ct.x0, 0.32, cz0, ct.x1, 0.4, cz0 + 0.62, 0x6b4f36);
          b.box(ct.x0 + 0.08, 0.02, cz0 + 0.08, ct.x0 + 0.16, 0.32, cz0 + 0.54, 0x4a3524);
          b.box(ct.x1 - 0.16, 0.02, cz0 + 0.08, ct.x1 - 0.08, 0.32, cz0 + 0.54, 0x4a3524);
        } else {
          const s = against(room, 'W', 0.4, Math.min(2.2, rd * 0.6), 0.95);
          sofa(b, s, 'W', sofaC); add({ ...s, h: 0.85 });
          const tv = against(room, 'E', 0.45, 1.6, 0.42);
          b.box(tv.x0, 0.02, tv.z0, tv.x1, 0.5, tv.z1, 0x4a3b2e);
          b.box(tv.x0 + 0.1, 0.5, tv.z0 + 0.1, tv.x1 - 0.1, 1.4, tv.z1 - 0.2, 0x15181c);
        }
        // shelves + plant
        const sh = against(room, 'N', 0.8, 1.0, 0.34);
        b.box(sh.x0, 0.02, sh.z0, sh.x1, 1.9, sh.z1, 0x8a6a4a);
        for (let i = 0; i < 4; i++) {
          b.box(sh.x0 + 0.08, 0.35 + i * 0.42, sh.z0 + 0.02, sh.x1 - 0.08, 0.37 + i * 0.42, sh.z1 - 0.02, 0x6b503a);
        }
        // books
        const bookCols = [0x9a3a3a, 0x3a5a9a, 0x3a7a4a, 0xa07a3a, 0x6a3a7a];
        for (let i = 0; i < 12; i++) {
          const bx = sh.x0 + 0.1 + (i % 8) * 0.1;
          const by = 0.37 + Math.floor(i / 8) * 0.42;
          b.box(bx, by, sh.z1 - 0.2, bx + 0.07, by + 0.26, sh.z1 - 0.06, rng.pick(bookCols));
        }
        plant(b, room.x1 - 0.55, room.z0 + 0.55);
        break;
      }
      case 'bedroom': {
        const bedC = rng.pick([0x6a4a5a, 0x3f5a6a, 0x5a5a4a]);
        const s = against(room, 'S', 0.5, 1.7, 2.1);
        bed(b, s, 'S', bedC);
        add({ ...s, h: 0.6 });
        // nightstands
        const n1 = against(room, 'S', 0.5 - (1.7 / rw) * 0.5 - 0.32, 0.5, 0.45);
        if (n1.x0 > room.x0 + 0.15) b.box(n1.x0, 0.02, n1.z0, n1.x1, 0.55, n1.z1, 0x7a5a3a);
        const n2 = against(room, 'S', 0.5 + (1.7 / rw) * 0.5 + 0.32, 0.5, 0.45);
        if (n2.x1 < room.x1 - 0.15) b.box(n2.x0, 0.02, n2.z0, n2.x1, 0.55, n2.z1, 0x7a5a3a);
        // wardrobe
        const wr = against(room, 'E', 0.5, 1.6, 0.62);
        b.box(wr.x0, 0.02, wr.z0, wr.x1, 2.2, wr.z1, 0x8f7a62);
        b.box(wr.x0 - 0.02, 0.02, wr.z0 + 0.02, wr.x0, 2.14, wr.z1 - 0.02, 0x7d6a54);
        add({ ...wr, h: 2.2 });
        b.floor(room.x0 + 1.2, room.z0 + 1.4, room.x1 - 0.9, room.z1 - 1.0, 0.02, 0x7a6a5a, true, 0.8);
        break;
      }
      case 'kids': {
        const s = against(room, 'S', 0.45, 1.2, 1.9);
        bed(b, s, 'S', rng.pick([0x4a7aa8, 0x8a5aa8, 0xa8703a]));
        add({ ...s, h: 0.55 });
        // desk + chair
        const dsk = against(room, 'E', 0.55, 1.3, 0.6);
        b.box(dsk.x0, 0.72, dsk.z0, dsk.x1, 0.78, dsk.z1, 0xd9cdb8);
        b.box(dsk.x0 + 0.06, 0.02, dsk.z0 + 0.06, dsk.x0 + 0.14, 0.72, dsk.z1 - 0.06, 0x8f7a62);
        b.box(dsk.x1 - 0.14, 0.02, dsk.z0 + 0.06, dsk.x1 - 0.06, 0.72, dsk.z1 - 0.06, 0x8f7a62);
        add({ ...dsk, h: 0.8 });
        const ch = { x0: dsk.x0 - 0.6, x1: dsk.x0 - 0.15, z0: (dsk.z0 + dsk.z1) / 2 - 0.22, z1: (dsk.z0 + dsk.z1) / 2 + 0.22 };
        b.box(ch.x0, 0.42, ch.z0, ch.x1, 0.48, ch.z1, 0x3a6a9a);
        b.box(ch.x0, 0.42, ch.z0, ch.x0 + 0.08, 0.9, ch.z1, 0x3a6a9a);
        // toy boxes
        for (let i = 0; i < 3; i++) {
          const tx = room.x0 + 0.4 + i * 0.45;
          b.box(tx, 0.02, room.z1 - 0.55, tx + 0.38, 0.32, room.z1 - 0.18, rng.pick([0xd0603a, 0x3a8ad0, 0xd0b03a]));
        }
        b.floor(room.x0 + 0.8, room.z0 + 1.2, room.x1 - 0.8, room.z1 - 1.2, 0.02, 0x5a7a5a, true, 0.9);
        break;
      }
      case 'kitchen': {
        // counter along the north wall
        const len = rw - 0.3;
        const counter = { x0: room.x0 + 0.15, x1: room.x0 + 0.15 + Math.min(len, 3.4), z0: room.z1 - 0.7, z1: room.z1 - 0.05 };
        b.box(counter.x0, 0.02, counter.z0, counter.x1, 0.86, counter.z1, 0xd8d2c4);
        b.box(counter.x0, 0.86, counter.z0 - 0.04, counter.x1, 0.9, counter.z1, 0x8f8a80);
        // upper cabinets
        b.box(counter.x0, 1.55, counter.z1 - 0.36, counter.x1, 2.3, counter.z1 - 0.03, 0xcfc8b8);
        // sink
        b.box(counter.x0 + 0.25, 0.88, counter.z0 + 0.15, counter.x0 + 0.95, 0.92, counter.z1 - 0.12, 0xb9bcc0);
        b.box(counter.x0 + 0.35, 0.7, counter.z0 + 0.25, counter.x0 + 0.85, 0.88, counter.z1 - 0.22, 0x9aa0a6);
        // stove with burners
        b.box(counter.x1 - 1.35, 0.88, counter.z0 + 0.08, counter.x1 - 0.25, 0.92, counter.z1 - 0.1, 0x2b2f33);
        for (let i = 0; i < 4; i++) {
          const bx = counter.x1 - 1.22 + (i % 2) * 0.52;
          const bz = counter.z0 + 0.22 + Math.floor(i / 2) * 0.36;
          b.cylinder(bx, 0.92, bz, 0.14, 0.03, 0x62686e, 8, true);
        }
        add({ ...counter, h: 0.92 });
        // fridge
        const fr = against(room, 'W', 0.45, 0.7, 0.7);
        b.box(fr.x0, 0.02, fr.z0, fr.x1, 1.9, fr.z1, 0xdcdcd8);
        b.box(fr.x1 - 0.04, 1.1, fr.z0 + 0.06, fr.x1, 1.16, fr.z1 - 0.06, 0xb0b0ac);
        add({ ...fr, h: 1.9 });
        // table + 2 chairs in the free corner
        const tx = room.x0 + Math.min(1.6, rw * 0.35);
        const tz = room.z0 + 1.5;
        if (tx + 0.9 < room.x1 - 0.4 && tz + 0.9 < room.z1 - 0.9) {
          b.cylinder(tx + 0.4, 0.02, tz + 0.4, 0.05, 0.72, 0x6b6b6b, 6, false);
          b.cylinder(tx + 0.4, 0.7, tz + 0.4, 0.5, 0.05, 0xe0d8c8, 10, true);
          for (let i = 0; i < 2; i++) {
            const cx2 = tx + (i === 0 ? -0.25 : 0.95);
            b.box(cx2, 0.42, tz + 0.18, cx2 + 0.42, 0.48, tz + 0.6, 0x8a6a4a);
            b.box(cx2, 0.48, tz + (i === 0 ? 0.18 : 0.52), cx2 + 0.42, 0.92, tz + (i === 0 ? 0.26 : 0.6), 0x8a6a4a);
          }
        }
        break;
      }
      case 'bath': {
        // tiles on the walls (lower half) via a thin offset box
        b.box(room.x0 + 0.02, 0.02, room.z0 + 0.02, room.x1 - 0.02, 1.6, room.z0 + 0.05, 0xcfd6d8, 1.2);
        const tub = against(room, 'N', 0.4, 1.7, 0.75);
        b.box(tub.x0, 0.02, tub.z0, tub.x1, 0.55, tub.z1, 0xf0f0ec);
        b.box(tub.x0 + 0.1, 0.3, tub.z0 + 0.1, tub.x1 - 0.1, 0.56, tub.z1 - 0.1, 0xd6e2e6);
        add({ ...tub, h: 0.56 });
        const wc = against(room, 'W', 0.7, 0.42, 0.6);
        b.box(wc.x0, 0.02, wc.z0, wc.x1, 0.42, wc.z1, 0xf4f4f0);
        b.box(wc.x0, 0.42, wc.z0 - 0.06, wc.x1 - 0.1, 1.0, wc.z1, 0xeeeee8);
        const sk = against(room, 'S', 0.35, 0.7, 0.45);
        b.box(sk.x0, 0.72, sk.z0, sk.x1, 0.86, sk.z1, 0xf0f0ec);
        b.box(sk.x0 + 0.12, 0.86, sk.z0 + 0.06, sk.x1 - 0.12, 0.88, sk.z1 - 0.06, 0xc8d4d8);
        // mirror
        glowB.box(sk.x0 + 0.05, 1.15, sk.z0 - 0.03, sk.x1 - 0.05, 1.95, sk.z0, 0xbcccd6);
        // washing machine
        const wm = against(room, 'E', 0.5, 0.62, 0.62);
        b.box(wm.x0, 0.02, wm.z0, wm.x1, 0.86, wm.z1, 0xe8e8e4);
        b.cylinder((wm.x0 + wm.x1) / 2, 0.86, (wm.z0 + wm.z1) / 2, 0.2, 0.02, 0x9aa4aa, 10, true);
        add({ ...wm, h: 0.86 });
        break;
      }
      case 'study': {
        const dsk = against(room, 'N', 0.5, 1.6, 0.65);
        b.box(dsk.x0, 0.72, dsk.z0, dsk.x1, 0.78, dsk.z1, 0x6b4f36);
        b.box(dsk.x0 + 0.06, 0.02, dsk.z0 + 0.2, dsk.x0 + 0.14, 0.72, dsk.z1 - 0.06, 0x4a3524);
        b.box(dsk.x1 - 0.14, 0.02, dsk.z0 + 0.2, dsk.x1 - 0.06, 0.72, dsk.z1 - 0.06, 0x4a3524);
        add({ ...dsk, h: 0.78 });
        // monitor + lamp
        b.box((dsk.x0 + dsk.x1) / 2 - 0.36, 0.78, dsk.z1 - 0.28, (dsk.x0 + dsk.x1) / 2 + 0.36, 1.22, dsk.z1 - 0.24, 0x1b1e22);
        glowB.box((dsk.x0 + dsk.x1) / 2 - 0.32, 0.82, dsk.z1 - 0.29, (dsk.x0 + dsk.x1) / 2 + 0.32, 1.18, dsk.z1 - 0.28, 0x5f7f9f);
        b.box(dsk.x1 - 0.45, 0.78, dsk.z1 - 0.3, dsk.x1 - 0.15, 0.82, dsk.z1 - 0.1, 0x2b2f33);
        b.cylinder(dsk.x1 - 0.3, 0.82, dsk.z1 - 0.2, 0.03, 0.35, 0x2b2f33, 6, false);
        // bookshelf
        const sh = against(room, 'W', 0.5, 0.9, 1.3);
        b.box(sh.x0, 0.02, sh.z0, sh.x1, 2.2, sh.z1, 0x7a5a3a);
        for (let i = 0; i < 5; i++) {
          b.box(sh.x0 + 0.06, 0.4 + i * 0.4, sh.z0 + 0.02, sh.x1 - 0.06, 0.42 + i * 0.4, sh.z1 - 0.02, 0x5f4530);
        }
        add({ ...sh, h: 2.2 });
        break;
      }
      case 'hall':
      default: {
        // corridor extras are added once (see _buildWalls); add a couple of things here
        if (room.purpose === 'hall') {
          const cc = against(room, 'S', 0.12, 0.9, 0.28);
          b.box(cc.x0, 0.02, cc.z0, cc.x1, 1.85, cc.z1, 0x8a7a66);      // coat rack
          b.box(cc.x0 - 0.02, 1.85, cc.z0, cc.x1 + 0.02, 1.95, cc.z1 + 0.05, 0x6f6152);
          const shoe = against(room, 'S', 0.12, 0.7, 0.34);
          b.box(shoe.x0, 0.02, shoe.z0, shoe.x1, 0.42, shoe.z1, 0x9a8a72);
          // mirror (bright quad)
          glowB.box(cc.x1 + 0.1, 1.2, room.z1 - 0.28, cc.x1 + 0.85, 2.1, room.z1 - 0.25, 0xb6c6d2);
          // hoover
          b.cylinder(cc.x1 + 0.6, 0.02, room.z0 + 0.3, 0.2, 0.75, 0x3a4a5a, 8, true);
        }
        break;
      }
    }
  }

  _ceilingLamp(props, glow, room) {
    const cx = (room.x0 + room.x1) / 2;
    const cz = (room.z0 + room.z1) / 2;
    if (room.purpose === 'hall') {
      // two small lamps along the corridor
      glow.box(1.2, CEIL - 0.06, cz - 0.16, 1.9, CEIL - 0.02, cz + 0.16, 0xfff4d6);
      glow.box(room.x1 - 2.0, CEIL - 0.06, cz - 0.16, room.x1 - 1.3, CEIL - 0.02, cz + 0.16, 0xfff4d6);
      return;
    }
    props.cylinder(cx, CEIL - 0.22, cz, 0.02, 0.22, 0x9aa0a4, 4, false);
    const col = room.purpose === 'kids' ? 0xffe9b0 : 0xfff4dc;
    glow.cylinder(cx, CEIL - 0.3, cz, 0.19, 0.1, col, 10, true);
  }

  _windows(glow, props, room, rng) {
    if (room.purpose === 'hall') return;
    // window on the outer wall (z = 0 south, z = d north) — pick the wall further from the corridor
    const ww = Math.min(1.7, (room.x1 - room.x0) * 0.55);
    const cx = (room.x0 + room.x1) / 2;
    const y0 = 0.95;
    const y1 = 2.15;
    if (room.z0 < 1.2) {
      // south facade window
      glow.wallZ(cx - ww / 2, cx + ww / 2, y0, y1, 0.09, 0xcfe4f2, 1, 1);
      props.box(cx - ww / 2 - 0.08, y0 - 0.09, 0.05, cx + ww / 2 + 0.08, y0, 0.16, 0xe8e4d8);
      props.box(cx - 0.03, y0, 0.08, cx + 0.03, y1, 0.12, 0xe8e4d8);
      // curtain rod + curtains
      props.box(cx - ww / 2 - 0.25, y1 + 0.15, 0.02, cx + ww / 2 + 0.25, y1 + 0.2, 0.12, 0x8a7a66);
      const cc = rng.pick([0xa86a5a, 0x5a7aa8, 0x8a8a6a, 0xa8a05a]);
      props.box(cx - ww / 2 - 0.22, y0 - 0.3, 0.02, cx - ww / 2 + 0.1, y1 + 0.15, 0.16, cc);
      props.box(cx + ww / 2 - 0.1, y0 - 0.3, 0.02, cx + ww / 2 + 0.22, y1 + 0.15, 0.16, cc);
    } else {
      const zEdge = room.z1 - 0.06;
      glow.wallZ(cx - ww / 2, cx + ww / 2, y0, y1, zEdge, 0xcfe4f2, -1, 1);
      props.box(cx - ww / 2 - 0.08, y0 - 0.09, zEdge + 0.0, cx + ww / 2 + 0.08, y0, zEdge - 0.12, 0xe8e4d8);
      props.box(cx - 0.03, y0, zEdge - 0.12, cx + 0.03, y1, zEdge - 0.08, 0xe8e4d8);
      const cc = rng.pick([0xa86a5a, 0x5a7aa8, 0x8a8a6a, 0xa8a05a]);
      props.box(cx - ww / 2 - 0.22, y0 - 0.3, zEdge - 0.16, cx - ww / 2 + 0.1, y1 + 0.15, zEdge - 0.02, cc);
      props.box(cx + ww / 2 - 0.1, y0 - 0.3, zEdge - 0.16, cx + ww / 2 + 0.22, y1 + 0.15, zEdge - 0.02, cc);
    }
  }
}

// ------------------------------------------------------------------ furniture primitives

const LABELS = {
  living: 'Гостиная',
  bedroom: 'Спальня',
  kids: 'Детская',
  kitchen: 'Кухня',
  bath: 'Ванная',
  study: 'Кабинет',
  hall: 'Коридор',
};

/** rect of a piece of furniture standing against one wall of a room */
function against(room, wall, t, w, d, gap = 0.04) {
  const horizontal = wall === 'N' || wall === 'S';
  const len = horizontal ? room.x1 - room.x0 : room.z1 - room.z0;
  const start = horizontal ? room.x0 : room.z0;
  const c = start + len * t;
  if (wall === 'S') return { x0: c - w / 2, x1: c + w / 2, z0: room.z0 + gap, z1: room.z0 + gap + d };
  if (wall === 'N') return { x0: c - w / 2, x1: c + w / 2, z0: room.z1 - gap - d, z1: room.z1 - gap };
  if (wall === 'W') return { z0: c - w / 2, z1: c + w / 2, x0: room.x0 + gap, x1: room.x0 + gap + d };
  return { z0: c - w / 2, z1: c + w / 2, x0: room.x1 - gap - d, x1: room.x1 - gap };
}

function sofa(b, r, wall, color) {
  const back = 0.2;
  b.box(r.x0, 0.1, r.z0, r.x1, 0.45, r.z1, shade(color, 1.05));
  // seat cushions
  const n = 3;
  for (let i = 0; i < n; i++) {
    const t0 = r.x0 + 0.06 + ((r.x1 - r.x0 - 0.12) / n) * i;
    const t1 = t0 + (r.x1 - r.x0 - 0.12) / n - 0.04;
    b.box(t0, 0.45, r.z0 + 0.06, t1, 0.56, r.z1 - 0.2, shade(color, 1.12));
  }
  if (wall === 'S') b.box(r.x0, 0.45, r.z0, r.x1, 0.92, r.z0 + back, color);
  else if (wall === 'N') b.box(r.x0, 0.45, r.z1 - back, r.x1, 0.92, r.z1, color);
  else if (wall === 'W') b.box(r.x0, 0.45, r.z0, r.x0 + back, 0.92, r.z1, color);
  else b.box(r.x1 - back, 0.45, r.z0, r.x1, 0.92, r.z1, color);
  // armrests
  if (wall === 'S' || wall === 'N') {
    b.box(r.x0, 0.45, r.z0, r.x0 + 0.16, 0.72, r.z1, shade(color, 0.95));
    b.box(r.x1 - 0.16, 0.45, r.z0, r.x1, 0.72, r.z1, shade(color, 0.95));
  } else {
    b.box(r.x0, 0.45, r.z0, r.x1, 0.72, r.z0 + 0.16, shade(color, 0.95));
    b.box(r.x0, 0.45, r.z1 - 0.16, r.x1, 0.72, r.z1, shade(color, 0.95));
  }
}

function bed(b, r, wall, color) {
  b.box(r.x0, 0.06, r.z0, r.x1, 0.35, r.z1, 0x6b4f36);           // frame
  b.box(r.x0 + 0.05, 0.35, r.z0 + 0.05, r.x1 - 0.05, 0.55, r.z1 - 0.05, 0xf2efe6); // mattress
  const heads = wall === 'S' ? 'z0' : wall === 'N' ? 'z1' : wall === 'W' ? 'x0' : 'x1';
  // duvet
  if (heads === 'z0') {
    b.box(r.x0 + 0.05, 0.55, r.z0 + 0.55, r.x1 - 0.05, 0.62, r.z1 - 0.05, color);
    b.box(r.x0 + 0.15, 0.55, r.z0 + 0.12, r.x1 - 0.15, 0.68, r.z0 + 0.5, 0xffffff);
    b.box(r.x0, 0.02, r.z0 - 0.02, r.x1, 1.0, r.z0 + 0.06, 0x8a6a4a); // headboard
  } else if (heads === 'z1') {
    b.box(r.x0 + 0.05, 0.55, r.z0 + 0.05, r.x1 - 0.05, 0.62, r.z1 - 0.55, color);
    b.box(r.x0 + 0.15, 0.55, r.z1 - 0.5, r.x1 - 0.15, 0.68, r.z1 - 0.12, 0xffffff);
    b.box(r.x0, 0.02, r.z1 - 0.06, r.x1, 1.0, r.z1 + 0.02, 0x8a6a4a);
  } else if (heads === 'x0') {
    b.box(r.x0 + 0.55, 0.55, r.z0 + 0.05, r.x1 - 0.05, 0.62, r.z1 - 0.05, color);
    b.box(r.x0 + 0.12, 0.55, r.z0 + 0.15, r.x0 + 0.5, 0.68, r.z1 - 0.15, 0xffffff);
    b.box(r.x0 - 0.02, 0.02, r.z0, r.x0 + 0.06, 1.0, r.z1, 0x8a6a4a);
  } else {
    b.box(r.x0 + 0.05, 0.55, r.z0 + 0.05, r.x1 - 0.55, 0.62, r.z1 - 0.05, color);
    b.box(r.x1 - 0.5, 0.55, r.z0 + 0.15, r.x1 - 0.12, 0.68, r.z1 - 0.15, 0xffffff);
    b.box(r.x1 - 0.06, 0.02, r.z0, r.x1 + 0.02, 1.0, r.z1, 0x8a6a4a);
  }
}

function plant(b, x, z) {
  b.cylinder(x, 0.02, z, 0.18, 0.32, 0x8a5a44, 8, true);
  b.box(x - 0.22, 0.34, z - 0.22, x + 0.22, 0.7, z + 0.22, 0x3f6b34);
  b.box(x - 0.14, 0.7, z - 0.14, x + 0.14, 1.05, z + 0.14, 0x4d7a3a);
  b.box(x - 0.06, 1.05, z - 0.06, x + 0.06, 1.25, z + 0.06, 0x5b8a44);
}
