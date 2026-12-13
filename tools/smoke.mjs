// Headless geometry smoke test: node tools/smoke.mjs
// Builds the whole city plan, every block decor, LOD0/LOD1 buildings, a stairwell and a
// few apartments, then checks the numbers (counts, triangles, NaNs, collider sanity).
// It does NOT render — the DOM/canvas parts of textures.js are stubbed.

import * as THREE from '../vendor/three.module.min.js';
import { SeedManager, Rng } from '../src/seed.js';
import { CityGenerator, RoadGenerator, buildProps, GRID, CELL } from '../src/city.js';
import { BuildingGenerator } from '../src/building.js';
import { EntranceGenerator, ENTRANCE_ORIGIN } from '../src/entrance.js';
import { ApartmentGenerator } from '../src/apartment.js';

const stubTex = () => new THREE.Texture();
const wrapped = {};
const texNames = ['asphalt', 'sidewalk', 'grass', 'roof', 'wallpaper', 'floorTex', 'wood', 'metal', 'fabric', 'doorTex', 'sky'];
for (const n of texNames) {
  wrapped[n] = (...args) => {
    stats.tex++;
    return stubTex();
  };
}
const stats = { tex: 0 };
wrapped.facadeTile = () => {
  stats.tex++;
  return stubTex();
};

const seed = 123456789;
const seeds = new SeedManager(seed);
const t0 = Date.now();
const city = new CityGenerator(seeds).generate();
const t1 = Date.now();
console.log(`city: ${city.blocks.length} blocks, ${city.buildings.length} buildings, ${t1 - t0} ms`);
console.log(`floors range: ${Math.min(...city.buildings.map((b) => b.floors))}..${Math.max(...city.buildings.map((b) => b.floors))}`);
console.log(`styles: ${[...new Set(city.buildings.map((b) => b.style))].join(', ')}`);
console.log(`spawn:`, city.spawn);

// overlapping building footprints?
let overlaps = 0;
for (let i = 0; i < city.buildings.length; i++) {
  for (let j = i + 1; j < city.buildings.length; j++) {
    const a = city.buildings[i], b = city.buildings[j];
    if (a.x0 < b.x1 - 0.01 && b.x0 < a.x1 - 0.01 && a.z0 < b.z1 - 0.01 && b.z0 < a.z1 - 0.01) overlaps++;
  }
}
console.log(`overlapping footprints: ${overlaps}`);

const roads = new RoadGenerator(wrapped);
const ground = roads.buildGround(city);
const markings = roads.buildMarkings();
console.log(`ground children ${ground.children.length}, marking verts ${markings.geometry.attributes.position.count / 3} tris`);

let propTris = 0, sidewalkVerts = 0, propCount = 0;
const t2 = Date.now();
for (const block of city.blocks) {
  const sw = roads.buildSidewalk(block);
  sidewalkVerts += sw.geometry.attributes.position.count;
  const p = buildProps(block, new Rng(block.gx * 131 + block.gz));
  propTris += p.mesh.geometry.attributes.position.count / 3;
  propCount += block.props.length;
}
console.log(`block decor: ${city.blocks.length} blocks, ${propCount} props, ${Math.round(propTris)} prop tris, ${Math.round(sidewalkVerts / 3)} sidewalk tris, ${Date.now() - t2} ms`);

const bgen = new BuildingGenerator(wrapped, 'medium');
const t3 = Date.now();
let lod0Tris = 0, lod1Tris = 0;
for (const spec of city.buildings) {
  const full = bgen.build(spec, 0);
  const lite = bgen.build(spec, 1);
  for (const g of [full.group, lite.group]) {
    g.traverse((o) => {
      if (o.geometry && o.geometry.attributes.position) {
        const verts = o.geometry.attributes.position.count;
        if (g === full.group) lod0Tris += verts / 3; else lod1Tris += verts / 3;
      }
    });
  }
}
console.log(`buildings: lod0 ${Math.round(lod0Tris)} tris, lod1 ${Math.round(lod1Tris)} tris, ${Date.now() - t3} ms`);

const tall = city.buildings.slice().sort((a, b) => b.floors - a.floors)[0];
const egen = new EntranceGenerator(wrapped);
const ent = egen.build(tall);
console.log(`entrance(building ${tall.id}, ${tall.floors} floors): ${ent.doors.length} apartment doors, ${ent.colliders.length} colliders, ${ent.liftLeaves.length} lift leaves`);

const agen = new ApartmentGenerator(wrapped);
const t4 = Date.now();
let rooms = 0, aptColl = 0, nan = 0, aptTris = 0;
for (const spec of city.buildings.slice(0, 12)) {
  for (let f = 0; f < Math.min(3, spec.floors); f++) {
    for (let a = 0; a < spec.apartmentsPerFloor; a++) {
      const ap = agen.build(spec, f, a);
      rooms += ap.rooms.length;
      aptColl += ap.colliders.length;
      ap.group.traverse((o) => {
        if (o.geometry && o.geometry.attributes.position) {
          const arr = o.geometry.attributes.position.array;
          for (let i = 0; i < arr.length; i++) if (!Number.isFinite(arr[i])) nan++;
          aptTris += arr.length / 9;
        }
      });
      // closest spawn inside the flat?
      const s = ap.spawn;
      if (s.x < 0 || s.z < 0 || s.x > ap.size.w || s.z > ap.size.d) console.log('BAD SPAWN', spec.id, f, a, s);
    }
  }
}
console.log(`apartments: ${rooms} rooms total, ${aptColl} colliders, ${Math.round(aptTris)} tris, NaN coords: ${nan}, ${Date.now() - t4} ms`);

// collider sanity: x0<x1, z0<z1, no infinite values
let bad = 0;
const checkColl = (list, label) => {
  for (const c of list) {
    if (![c.x0, c.x1, c.z0, c.z1].every(Number.isFinite) || c.x1 <= c.x0 || c.z1 <= c.z0) {
      if (bad < 5) console.log('bad collider', label, c);
      bad++;
    }
  }
};
for (const block of city.blocks) checkColl(buildProps(block, new Rng(1)).colliders, `block ${block.id}`);
for (const spec of city.buildings) {
  const full = bgen.build(spec, 0);
  checkColl(full.colliders, `building ${spec.id}`);
}
checkColl(ent.colliders, 'entrance');
console.log(`bad colliders: ${bad}`);
console.log(`total textures requested: ${stats.tex}`);
console.log('OK');
