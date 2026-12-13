// World — scene, streaming, physics and interaction.
//
// Three "places" the player can be in:
//   street    the procedural city (chunks streamed by block, LOD by distance)
//   entrance  the stairwell of one building (pocket dimension at ENTRANCE_ORIGIN)
//   apartment one flat (pocket dimension at APARTMENT_ORIGIN)
//
// Everything the HUD needs is pushed out through callbacks, so main.js only deals with DOM.

import * as THREE from '../vendor/three.module.min.js';
import { SeedManager } from './seed.js';
import { CityGenerator, RoadGenerator, buildProps, GRID, CELL, BLOCK_HALF, WALK } from './city.js';
import { BuildingGenerator } from './building.js';
import { EntranceGenerator, ENTRANCE_ORIGIN, APARTMENT_ORIGIN } from './entrance.js';
import { ApartmentGenerator } from './apartment.js';
import { TextureGenerator } from './textures.js';
import { clamp } from './util.js';

const EYE = 1.62;
const RADIUS = 0.34;
const STEP = 0.42;         // max height the player steps over without jumping
const WALK_SPEED = 3.6;
const RUN_SPEED = 6.4;
const GRAVITY = 20;
const JUMP = 6.2;
const KERB = 0.16;         // sidewalk height

export const QUALITY = {
  low: { px: 11, cache: 40, shadows: false, chunksPerFrame: 3, aa: false, dpr: 1 },
  medium: { px: 16, cache: 64, shadows: true, chunksPerFrame: 2, aa: true, dpr: 1.5 },
  high: { px: 22, cache: 96, shadows: true, chunksPerFrame: 2, aa: true, dpr: 2 },
};

export class World {
  constructor(opts) {
    this.canvas = opts.canvas;
    this.rendererOverride = opts.renderer || null;
    this.qualityName = opts.quality || 'medium';
    this.quality = QUALITY[this.qualityName] || QUALITY.medium;
    this.onProgress = opts.onProgress || (() => {});
    this.onState = opts.onState || (() => {});
    this.onPrompt = opts.onPrompt || (() => {});
    this.onHud = opts.onHud || (() => {});
    this.onLift = opts.onLift || (() => {});
    this.onFade = opts.onFade || ((cb) => cb());
    this.onMessage = opts.onMessage || (() => {});

    this.state = 'street';
    this.chunks = new Map();
    this.streetColliders = [];
    this.extraColliders = [];
    this.interactables = [];
    this.prompt = null;
    this.promptAction = null;
    this.buildQueue = [];
    this.animDoors = [];
    this.frame = 0;
    this.fps = 0;
    this._fpsAcc = 0;
    this._fpsFrames = 0;
    this._hudTimer = 0;

    this.input = { moveX: 0, moveY: 0, lookX: 0, lookY: 0, jump: false, sprint: false };
    this.player = {
      pos: new THREE.Vector3(0, 0, 0),
      vel: new THREE.Vector3(),
      yaw: 0,
      pitch: 0,
      onGround: true,
      floor: 0,
    };
    this.sensitivity = 1;

    this._initScene();
  }

  // ------------------------------------------------------------------ setup

  _initScene() {
    const q = this.quality;
    this.renderer = this.rendererOverride || new THREE.WebGLRenderer({
      canvas: this.canvas,
      antialias: q.aa,
      powerPreference: 'high-performance',
    });
    this.renderer.setPixelRatio(Math.min(window.devicePixelRatio || 1, q.dpr));
    this.renderer.outputColorSpace = THREE.SRGBColorSpace;
    this.renderer.shadowMap.enabled = q.shadows;
    this.renderer.shadowMap.type = THREE.PCFSoftShadowMap;

    this.scene = new THREE.Scene();
    this.skyColor = new THREE.Color(0x9fb6c9);
    this.scene.background = this.skyColor;
    this.scene.fog = new THREE.Fog(0x9fb6c9, 55, 235);

    this.camera = new THREE.PerspectiveCamera(70, 1, 0.1, 900);
    this.camera.rotation.order = 'YXZ';

    // lights: hemisphere for the sky bounce, one shadow-casting sun
    this.hemi = new THREE.HemisphereLight(0xbcd6ef, 0x4b4a42, 1.15);
    this.scene.add(this.hemi);
    this.sun = new THREE.DirectionalLight(0xfff2dc, 1.5);
    this.sun.position.set(60, 120, 40);
    if (q.shadows) {
      this.sun.castShadow = true;
      this.sun.shadow.mapSize.set(1024, 1024);
      const sc = this.sun.shadow.camera;
      sc.left = -55; sc.right = 55; sc.top = 55; sc.bottom = -55;
      sc.near = 1; sc.far = 300;
      this.sun.shadow.bias = -0.0012;
    }
    this.scene.add(this.sun);
    this.scene.add(this.sun.target);
    this.ambient = new THREE.AmbientLight(0xffffff, 0.28);
    this.scene.add(this.ambient);

    // sky dome
    this.skyMesh = null;

    this.resize();
    window.addEventListener('resize', () => this.resize());
  }

  resize() {
    const w = this.canvas.clientWidth || window.innerWidth;
    const h = this.canvas.clientHeight || window.innerHeight;
    this.renderer.setSize(w, h, false);
    // horizontal FOV based projection (same fix as the APK: no fisheye on wide screens)
    const aspect = w / Math.max(1, h);
    const hFov = 78 * Math.PI / 180;
    const vFov = 2 * Math.atan(Math.tan(hFov / 2) / aspect);
    this.camera.fov = clamp((vFov * 180) / Math.PI, 45, 78);
    this.camera.aspect = aspect;
    this.camera.updateProjectionMatrix();
  }

  // ------------------------------------------------------------------ loading

  async start(seedManager) {
    this.seeds = seedManager || SeedManager.fromLocation();
    this.onProgress(0.02, 'Текстуры…');
    await frameGap();
    this.textures = new TextureGenerator(this.seeds, this.qualityName);

    this.onProgress(0.08, 'Генерация города…');
    await frameGap();
    this.cityGen = new CityGenerator(this.seeds);
    this.city = this.cityGen.generate();

    this.roads = new RoadGenerator(this.textures);
    this.buildings = new BuildingGenerator(this.textures, this.qualityName);
    this.entranceGen = new EntranceGenerator(this.textures);
    this.apartmentGen = new ApartmentGenerator(this.textures);

    this.onProgress(0.16, 'Асфальт и разметка…');
    await frameGap();
    this.scene.add(this.roads.buildGround(this.city));
    this.scene.add(this.roads.buildMarkings());

    // sky dome
    const skyTex = this.textures.sky();
    skyTex.mapping = THREE.EquirectangularReflectionMapping;
    this.skyMesh = new THREE.Mesh(
      new THREE.SphereGeometry(600, 20, 14),
      new THREE.MeshBasicMaterial({ map: skyTex, side: THREE.BackSide, fog: false, depthWrite: false })
    );
    this.scene.add(this.skyMesh);

    // spawn on the street in front of a porch
    this.player.pos.set(this.city.spawn.x, 0, this.city.spawn.z);
    this.player.yaw = this.city.spawn.yaw;
    this.player.pitch = 0.02;

    // first ring of chunks, with a progress bar
    const order = this._blocksByDistance(this.player.pos);
    const first = order.filter((b) => this._lodFor(b) === 0).slice(0, 25);
    for (let i = 0; i < first.length; i++) {
      this._buildChunk(first[i], 0);
      this.onProgress(0.18 + 0.8 * ((i + 1) / first.length), `Дома: ${i + 1}/${first.length}`);
      if (i % 2 === 1) await frameGap();
    }
    this.onProgress(1, 'Готово');
    this._refreshColliders();
    this.onState('street');
    return this;
  }

  _blocksByDistance(pos) {
    const list = this.city.blocks.map((b) => ({
      block: b,
      d: Math.hypot(b.cx - pos.x, b.cz - pos.z),
    }));
    list.sort((a, b) => a.d - b.d);
    return list.map((e) => e.block);
  }

  _lodFor(block) {
    const d = Math.hypot(block.cx - this.player.pos.x, block.cz - this.player.pos.z);
    if (d < 105) return 0;
    if (d < 215) return 1;
    return -1;
  }

  // ------------------------------------------------------------------ chunks

  _buildChunk(block, lod) {
    const existing = this.chunks.get(block.id);
    if (existing) {
      if (existing.lod === lod) return;
      this._removeChunk(block.id);
    }
    const group = new THREE.Group();
    group.name = `chunk:${block.id}`;
    const colliders = [];
    const interactables = [];

    // sidewalk + courtyard
    const walk = this.roads.buildSidewalk(block);
    group.add(walk);
    const outer = BLOCK_HALF + WALK;
    colliders.push({
      x0: block.cx - outer, z0: block.cz - outer, x1: block.cx + outer, z1: block.cz + outer,
      y0: 0, y1: KERB, step: true, flatStep: KERB,
    });

    for (const spec of block.buildings) {
      const built = this.buildings.build(spec, lod);
      group.add(built.group);
      colliders.push(...built.colliders);
      if (lod === 0 && built.door) {
        const p = new THREE.Vector3();
        built.door.getWorldPosition(p);
        interactables.push({
          kind: 'enter',
          pos: p,
          spec,
          door: built.door,
          text: `Войти в подъезд · дом ${spec.id + 1}`,
        });
      }
    }
    if (lod === 0) {
      const props = buildProps(block, this.seeds.rng(`props:${block.id}`));
      group.add(props.mesh);
      colliders.push(...props.colliders);
    }

    this.scene.add(group);
    this.chunks.set(block.id, { block, lod, group, colliders, interactables });
    this._chunksDirty = true;
  }

  _removeChunk(id) {
    const c = this.chunks.get(id);
    if (!c) return;
    this.scene.remove(c.group);
    disposeTree(c.group);
    this.chunks.delete(id);
    this._chunksDirty = true;
  }

  _refreshColliders() {
    const list = [];
    for (const c of this.chunks.values()) list.push(...c.colliders);
    this.streetColliders = list;
    this.interactables = this.state === 'street'
      ? [...this.chunks.values()].flatMap((c) => c.interactables)
      : this.interactables;
    this._chunksDirty = false;
  }

  _updateStreaming() {
    if (this.state !== 'street') return;
    const want = new Map();
    for (const block of this.city.blocks) {
      const lod = this._lodFor(block);
      if (lod >= 0) want.set(block.id, lod);
    }
    // drop far chunks
    for (const id of [...this.chunks.keys()]) {
      if (!want.has(id)) this._removeChunk(id);
    }
    // queue missing / wrong LOD
    this.buildQueue = [];
    this.animDoors = [];
    for (const [id, lod] of want) {
      const cur = this.chunks.get(id);
      if (!cur || cur.lod !== lod) this.buildQueue.push([id, lod]);
    }
    this.buildQueue.sort((a, b) => a[1] - b[1]);
    let built = 0;
    for (const [id, lod] of this.buildQueue) {
      if (built >= this.quality.chunksPerFrame) break;
      const block = this.city.blocks.find((b) => b.id === id);
      this._buildChunk(block, lod);
      built++;
    }
    if (built) this._refreshColliders();
    else if (this._chunksDirty) this._refreshColliders();
  }

  // ------------------------------------------------------------------ physics

  get activeColliders() {
    return this.streetColliders.concat(this.extraColliders);
  }

  /** highest walkable surface under (x,z) that is not above maxY */
  supportHeight(x, z, maxY) {
    let best = this.state === 'street' ? 0 : -Infinity;
    const r = RADIUS * 0.9;
    for (const c of this.activeColliders) {
      if (!c.step) continue;
      if (x < c.x0 - r || x > c.x1 + r || z < c.z0 - r || z > c.z1 + r) continue;
      let top;
      if (c.ramp) {
        const t = c.dir > 0 ? (z - c.z0) / (c.z1 - c.z0) : (c.z1 - z) / (c.z1 - c.z0);
        top = c.y0 + clamp(t, 0, 1) * (c.y1 - c.y0);
      } else if (c.flatStep !== undefined) {
        top = c.flatStep;
      } else {
        top = c.y1;
      }
      if (top <= maxY && top > best) best = top;
    }
    return best;
  }

  _resolveXZ() {
    const p = this.player.pos;
    const feet = p.y;
    const head = p.y + 1.75;
    const colliders = this.activeColliders;
    for (let iter = 0; iter < 2; iter++) {
      let moved = false;
      for (const c of colliders) {
        if (c.step) continue;
        if (c.y0 > feet + STEP || c.y1 < feet + 0.05) continue;
        if (head < c.y0) continue;
        const nx = clamp(p.x, c.x0, c.x1);
        const nz = clamp(p.z, c.z0, c.z1);
        const insideX = p.x > c.x0 && p.x < c.x1;
        const insideZ = p.z > c.z0 && p.z < c.z1;
        const dx = p.x - nx;
        const dz = p.z - nz;
        const dist2 = dx * dx + dz * dz;
        if (dist2 >= RADIUS * RADIUS) continue;
        if (insideX && insideZ) {
          // deep inside: push out along the smallest penetration
          const pl = p.x - c.x0, pr = c.x1 - p.x;
          const pb = p.z - c.z0, pt = c.z1 - p.z;
          const m = Math.min(pl, pr, pb, pt);
          if (m === pl) p.x = c.x0 - RADIUS;
          else if (m === pr) p.x = c.x1 + RADIUS;
          else if (m === pb) p.z = c.z0 - RADIUS;
          else p.z = c.z1 + RADIUS;
        } else {
          const d = Math.sqrt(dist2) || 0.0001;
          p.x += (dx / d) * (RADIUS - d);
          p.z += (dz / d) * (RADIUS - d);
        }
        moved = true;
      }
      if (!moved) break;
    }
  }

  _movePlayer(dt) {
    const p = this.player;
    const speed = (this.input.sprint ? RUN_SPEED : WALK_SPEED) * (this.state === 'apartment' ? 0.8 : 1);
    const mx = this.input.moveX;
    const my = this.input.moveY;
    const len = Math.hypot(mx, my);
    const dirX = len > 1 ? mx / len : mx;
    const dirZ = len > 1 ? my / len : my;
    const sin = Math.sin(p.yaw);
    const cos = Math.cos(p.yaw);
    // camera space: forward = (-sin, -cos), right = (cos, -sin)
    const wx = cos * dirX - sin * dirZ;
    const wz = -sin * dirX - cos * dirZ;

    p.pos.x += wx * speed * dt;
    p.pos.z += wz * speed * dt;
    this._resolveXZ();

    // vertical
    const support = this.supportHeight(p.pos.x, p.pos.z, p.pos.y + STEP);
    if (this.input.jump && p.onGround) {
      p.vel.y = JUMP;
      p.onGround = false;
      this.input.jump = false;
    }
    if (!p.onGround) {
      p.vel.y -= GRAVITY * dt;
      p.pos.y += p.vel.y * dt;
      if (support > -Infinity && p.pos.y <= support) {
        p.pos.y = support;
        p.vel.y = 0;
        p.onGround = true;
      }
    } else {
      // follow the ground (stairs, kerbs), allow small drops
      if (support > -Infinity) {
        if (support > p.pos.y + 0.001) p.pos.y = Math.min(support, p.pos.y + STEP + 0.05);
        else p.pos.y = support;
      } else {
        p.onGround = false;
      }
      if (p.pos.y > support + STEP + 0.02 && p.onGround) p.onGround = false;
    }
    // fell out of an interior
    if (this.state !== 'street' && p.pos.y < -3.5) this._respawnInterior();
  }

  // ------------------------------------------------------------------ interaction

  _updatePrompt() {
    let best = null;
    let bestD = 3.0;
    const p = this.player.pos;
    const dir = new THREE.Vector3(0, 0, -1).applyEuler(new THREE.Euler(0, this.player.yaw, 0));
    for (const it of this.interactables) {
      const dx = it.pos.x - p.x;
      const dz = it.pos.z - p.z;
      const dy = it.pos.y - (p.y + 1.2);
      const d = Math.hypot(dx, dz);
      if (d > 2.9 || Math.abs(dy) > 2.4) continue;
      const dot = d < 0.6 ? 1 : (dx * dir.x + dz * dir.z) / d;
      if (dot < 0.15) continue;
      if (d < bestD) {
        bestD = d;
        best = it;
      }
    }
    if (best !== this.prompt) {
      this.prompt = best;
      this.promptAction = best;
      this.onPrompt(best ? { text: best.text, hint: 'E' } : null);
    }
  }

  interact() {
    const it = this.promptAction;
    if (!it) return;
    switch (it.kind) {
      case 'enter':
        // swing the porch door, then step through it
        this._openDoor(it.door, () => this.enterBuilding(it.spec, it.door));
        break;
      case 'apartment':
        this.enterApartment(it.building, it.floor, it.index, it.door);
        break;
      case 'lift':
        this.openLift();
        break;
      case 'exitEntrance':
        this.exitToStreet();
        break;
      case 'exitApartment':
        this.exitApartmentToEntrance();
        break;
      default:
        break;
    }
  }

  _openDoor(obj, onDone) {
    const d = obj && obj.userData && obj.userData.door;
    if (!d) {
      onDone && onDone();
      return;
    }
    d.open = true;
    this.animDoors.push({ obj, t: 0, onDone, slide: d.slide });
  }

  _updateDoors(dt) {
    for (let i = this.animDoors.length - 1; i >= 0; i--) {
      const a = this.animDoors[i];
      a.t = Math.min(1, a.t + dt * 3.2);
      const d = a.obj.userData.door;
      const k = 1 - Math.pow(1 - a.t, 2);
      if (a.slide) {
        d.angle = d.target * k * 0.6;
        a.obj.position.z = (d.z0 || a.obj.position.z);
      } else {
        a.obj.rotation.y = d.closed + (d.target - d.closed) * k;
      }
      if (a.t >= 1) {
        this.animDoors.splice(i, 1);
        if (a.onDone) a.onDone();
      }
    }
  }

  // ------------------------------------------------------------------ places

  enterBuilding(spec, doorObj) {
    this.onFade(() => {
      if (!this.entrance || this.entranceSpec !== spec) {
        if (this.entranceGroup) {
          this.scene.remove(this.entranceGroup);
          disposeTree(this.entranceGroup);
        }
        const built = this.entranceGen.build(spec);
        this.entrance = built;
        this.entranceSpec = spec;
        this.entranceGroup = built.group;
        this.scene.add(built.group);
      }
      const ent = this.entrance;
      this.state = 'entrance';
      this.extraColliders = ent.colliders;
      this.player.pos.set(ent.entryPoint.x, 0, ent.entryPoint.z);
      this.player.yaw = 0;
      this.player.pitch = 0;
      this.player.vel.set(0, 0, 0);
      this.player.floor = 0;
      this._setInteriorInteractables();
      this._setSceneForPlace('entrance');
      this.onState('entrance', { floor: 0, building: spec });
      this.onMessage(`Подъезд дома ${spec.id + 1} · этажей: ${spec.floors}`);
    });
  }

  _setInteriorInteractables() {
    const ent = this.entrance;
    if (!ent) return;
    const list = [];
    for (const leaf of ent.doors) {
      const d = leaf.userData.door;
      const p = new THREE.Vector3();
      leaf.getWorldPosition(p);
      p.x += 0.5;
      list.push({
        kind: 'apartment',
        pos: p,
        door: leaf,
        building: this.entranceSpec,
        floor: d.floor,
        index: d.aptIndex,
        text: `Открыть ${d.apt} · ${d.floor + 1} этаж`,
      });
    }
    const lp = ent.liftPoint.clone();
    lp.y = this.player.pos.y;
    list.push({ kind: 'lift', pos: lp, text: 'Лифт · выбрать этаж' });
    list.push({
      kind: 'exitEntrance',
      pos: new THREE.Vector3(ENTRANCE_ORIGIN.x, 0, ENTRANCE_ORIGIN.z + 0.2),
      text: 'Выйти на улицу',
    });
    this.interactables = list;
    this.prompt = null;
    this.promptAction = null;
    this.onPrompt(null);
  }

  _refreshInteriorFloorHeights() {
    // lift point should follow the player's floor
    for (const it of this.interactables) {
      if (it.kind === 'lift') it.pos.y = this.player.pos.y;
      if (it.kind === 'apartment') it.pos.y = it.door.getWorldPosition(new THREE.Vector3()).y;
    }
  }

  openLift() {
    const ent = this.entrance;
    if (!ent) return;
    const total = ent.floors;
    const cur = this.player.floor;
    this.onLift({
      floors: total,
      current: cur,
      choose: (f) => this.teleportFloor(f),
      close: () => {},
    });
  }

  teleportFloor(floor) {
    const ent = this.entrance;
    if (!ent) return;
    const f = clamp(floor, 0, ent.floors - 1);
    this.onFade(() => {
      const liftLeaves = ent.liftLeaves;
      for (const leaf of liftLeaves) {
        const d = leaf.userData.door;
        d.open = true;
        this.animDoors.push({ obj: leaf, t: 0, slide: true });
      }
      this.player.pos.set(ent.liftPoint.x, f * ent.floorHeight, ent.liftPoint.z + 1.4);
      this.player.vel.set(0, 0, 0);
      this.player.floor = f;
      this.player.yaw = 0;
      this._setInteriorInteractables();
      this.onState('entrance', { floor: f, building: this.entranceSpec });
      this.onMessage(`Этаж ${f + 1}`);
    });
  }

  enterApartment(buildingSpec, floor, index, doorObj) {
    this._openDoor(doorObj, () => {
      this.onFade(() => {
        if (this.apartmentGroup) {
          this.scene.remove(this.apartmentGroup);
          disposeTree(this.apartmentGroup);
          this.apartmentGroup = null;
        }
        const built = this.apartmentGen.build(buildingSpec, floor, index);
        built.group.position.copy(APARTMENT_ORIGIN);
        this.apartment = built;
        this.apartmentGroup = built.group;
        this.scene.add(built.group);
        this.state = 'apartment';
        const colliders = built.colliders.map((c) => ({
          ...c,
          x0: c.x0 + APARTMENT_ORIGIN.x, x1: c.x1 + APARTMENT_ORIGIN.x,
          z0: c.z0 + APARTMENT_ORIGIN.z, z1: c.z1 + APARTMENT_ORIGIN.z,
        }));
        this.extraColliders = colliders;
        this.player.pos.set(
          built.spawn.x + APARTMENT_ORIGIN.x,
          0,
          built.spawn.z + APARTMENT_ORIGIN.z
        );
        this.player.vel.set(0, 0, 0);
        this.player.yaw = -Math.PI / 2; // looking down the corridor
        this.player.pitch = 0;
        const exitPos = new THREE.Vector3(
          APARTMENT_ORIGIN.x + 0.6, 0, APARTMENT_ORIGIN.z + this.apartment.spawn.z
        );
        this.interactables = [
          { kind: 'exitApartment', pos: exitPos, text: 'Выйти в подъезд' },
        ];
        this.prompt = null;
        this.promptAction = null;
        this.onPrompt(null);
        this._setSceneForPlace('apartment');
        this.onState('apartment', {
          floor, index, building: buildingSpec, label: built.label,
          rooms: built.rooms.map((r) => ({ name: r.name, purpose: r.purpose })),
        });
        this.onMessage(`${built.label} · ${built.rooms.filter((r) => r.purpose !== 'hall').length} комнаты`);
      });
    });
  }

  exitApartmentToEntrance() {
    this.onFade(() => {
      if (this.apartmentGroup) {
        this.scene.remove(this.apartmentGroup);
        disposeTree(this.apartmentGroup);
        this.apartmentGroup = null;
      }
      this.apartment = null;
      const ent = this.entrance;
      if (!ent) {
        this.exitToStreet(true);
        return;
      }
      this.state = 'entrance';
      this.extraColliders = ent.colliders;
      this.player.pos.set(ent.entryPoint.x, this.player.floor * ent.floorHeight, ent.entryPoint.z);
      this.player.vel.set(0, 0, 0);
      this.player.yaw = Math.PI;
      this._setInteriorInteractables();
      this._setSceneForPlace('entrance');
      this.onState('entrance', { floor: this.player.floor, building: this.entranceSpec });
    });
  }

  exitToStreet(insideFade = false) {
    const go = () => {
      const spec = this.entranceSpec;
      this.state = 'street';
      this.extraColliders = [];
      if (spec) {
        const off = 3.0;
        const x = spec.doorSide === 1 ? spec.x1 + off
          : spec.doorSide === 3 ? spec.x0 - off : spec.doorCenter;
        const z = spec.doorSide === 2 ? spec.z1 + off
          : spec.doorSide === 0 ? spec.z0 - off : spec.doorCenter;
        this.player.pos.set(x, KERB, z);
        this.player.yaw = spec.doorSide === 0 ? Math.PI
          : spec.doorSide === 1 ? Math.PI / 2
            : spec.doorSide === 2 ? 0 : -Math.PI / 2;
      }
      this.player.vel.set(0, 0, 0);
      this.player.floor = 0;
      this.prompt = null;
      this.promptAction = null;
      this.onPrompt(null);
      this._setSceneForPlace('street');
      this._refreshColliders();
      this.onState('street');
    };
    if (insideFade) go();
    else this.onFade(go);
  }

  _setSceneForPlace(place) {
    const inside = place !== 'street';
    this.scene.fog = inside
      ? new THREE.Fog(0x1b1d20, 12, 60)
      : new THREE.Fog(0x9fb6c9, 55, 235);
    if (this.skyMesh) this.skyMesh.visible = !inside;
    this.scene.background = inside ? new THREE.Color(0x14161a) : this.skyColor;
    this.hemi.intensity = inside ? 0.75 : 1.15;
    this.ambient.intensity = inside ? 0.75 : 0.28;
    this.sun.visible = !inside;
    if (this.quality.shadows) this.sun.castShadow = !inside;
  }

  _respawnInterior() {
    const ent = this.entrance;
    if (this.state === 'entrance' && ent) {
      this.player.pos.set(ent.entryPoint.x, this.player.floor * ent.floorHeight, ent.entryPoint.z);
      this.player.vel.set(0, 0, 0);
    } else if (this.state === 'apartment' && this.apartment) {
      this.player.pos.set(
        this.apartment.spawn.x + APARTMENT_ORIGIN.x, 0.1,
        this.apartment.spawn.z + APARTMENT_ORIGIN.z
      );
      this.player.vel.set(0, 0, 0);
    }
  }

  // ------------------------------------------------------------------ frame

  update(dt) {
    dt = Math.min(dt, 0.05);
    this.frame++;

    // look
    const sens = 0.0028 * this.sensitivity;
    this.player.yaw -= this.input.lookX * sens;
    this.player.pitch = clamp(this.player.pitch - this.input.lookY * sens, -1.15, 1.15);
    this.input.lookX = 0;
    this.input.lookY = 0;

    this._movePlayer(dt);
    this._updateDoors(dt);
    if (this.state === 'entrance') {
      this.player.floor = clamp(Math.round(this.player.pos.y / (this.entrance ? this.entrance.floorHeight : 3.1)),
        0, this.entrance ? this.entrance.floors - 1 : 0);
      this._refreshInteriorFloorHeights();
    }
    this._updatePrompt();

    // camera
    this.camera.position.set(this.player.pos.x, this.player.pos.y + EYE, this.player.pos.z);
    this.camera.rotation.set(this.player.pitch, this.player.yaw, 0);
    if (this.skyMesh) this.skyMesh.position.copy(this.camera.position);

    // sun follows the player so shadows stay in range
    if (this.state === 'street') {
      this.sun.position.set(this.player.pos.x + 60, 120, this.player.pos.z + 40);
      this.sun.target.position.set(this.player.pos.x, 0, this.player.pos.z);
      this.sun.target.updateMatrixWorld();
    }

    if (this.frame % 6 === 0) this._updateStreaming();

    // fps + hud
    this._fpsAcc += dt;
    this._fpsFrames++;
    if (this._fpsAcc >= 0.5) {
      this.fps = Math.round(this._fpsFrames / this._fpsAcc);
      this._fpsAcc = 0;
      this._fpsFrames = 0;
    }
    this._hudTimer += dt;
    if (this._hudTimer > 0.3) {
      this._hudTimer = 0;
      this.onHud(this.hudState());
    }

    this.renderer.render(this.scene, this.camera);
  }

  hudState() {
    const p = this.player.pos;
    const weather = this.frame % 2 === 0; // kept simple: no weather system
    return {
      state: this.state,
      seed: this.seeds ? this.seeds.seed : 0,
      fps: this.fps,
      x: p.x,
      y: p.y,
      z: p.z,
      floor: this.player.floor + 1,
      floors: this.entrance ? this.entrance.floors : 0,
      place: this.state === 'street' ? this.streetPlace(p)
        : this.state === 'entrance' ? `Подъезд · ${this.entranceSpec ? this.entranceSpec.id + 1 : 0}`
          : `Квартира`,
      chunks: this.chunks.size,
    };
  }

  streetPlace(p) {
    for (const b of this.city.blocks) {
      const outer = BLOCK_HALF + WALK;
      if (Math.abs(p.x - b.cx) < outer && Math.abs(p.z - b.cz) < outer) {
        return `Квартал ${b.gx + 1}-${b.gz + 1} · двор`;
      }
    }
    return 'Улица';
  }

  hasSave() {
    return false;
  }
}

// ------------------------------------------------------------------ helpers

function frameGap() {
  return new Promise((res) => {
    if (typeof requestAnimationFrame === 'function') requestAnimationFrame(() => res());
    else setTimeout(res, 0);
  });
}

// Only geometries are owned per chunk: materials and textures are shared through the
// generator caches and must survive a chunk unload.
function disposeTree(root) {
  root.traverse((o) => {
    if (o.geometry) o.geometry.dispose();
  });
}
