// Headless integration test: node tools/walk.mjs
// Runs the real World (scene graph, streaming, physics, interaction) against a stub
// WebGL renderer and a stub 2D canvas, then walks the player through the whole loop:
// street -> porch -> stairwell -> lift -> apartment -> back out.
// Catches NaNs, stuck collisions and broken state transitions without a browser.

const noop = () => {};
const gradient = { addColorStop: noop };
const ctx2d = new Proxy({
  createLinearGradient: () => gradient,
  createRadialGradient: () => gradient,
  measureText: () => ({ width: 10 }),
  getImageData: () => ({ data: new Uint8ClampedArray(4) }),
}, {
  get(target, prop) {
    if (prop in target) return target[prop];
    return noop;
  },
  set() { return true; },
});

globalThis.document = {
  createElement() {
    return {
      width: 2, height: 2,
      clientWidth: 960, clientHeight: 480,
      getContext: () => ctx2d,
      encode: async () => new Uint8Array(),
    };
  },
};
globalThis.window = {
  devicePixelRatio: 1,
  innerWidth: 960,
  innerHeight: 480,
  addEventListener: noop,
  localStorage: { getItem: () => null, setItem: noop },
};
globalThis.requestAnimationFrame = (cb) => setTimeout(() => cb(performance.now()), 0);

const { World } = await import('../src/world.js');
const { SeedManager } = await import('../src/seed.js');

const stubRenderer = {
  setPixelRatio: noop,
  setSize: noop,
  render: noop,
  shadowMap: { enabled: false, type: 0 },
  outputColorSpace: null,
  domElement: document.createElement(),
};

const canvas = Object.assign(document.createElement(), { clientWidth: 960, clientHeight: 480 });

const log = [];
const world = new World({
  canvas,
  renderer: stubRenderer,
  quality: 'low',
  onProgress: (t, text) => { if (t > 0.99 || !text) log.push(`${Math.round(t * 100)}% ${text}`); },
  onState: (s, info) => log.push(`state=${s} ${info ? JSON.stringify({ floor: info.floor, label: info.label }) : ''}`),
  onPrompt: (p) => log.push(`prompt=${p ? p.text : 'null'}`),
  onMessage: (m) => log.push(`toast=${m}`),
  onFade: (cb) => cb(),
  onLift: ({ floors, current, choose }) => {
    log.push(`lift floors=${floors} current=${current}`);
    choose(3);
  },
  onHud: noop,
});

const t0 = Date.now();
await world.start(new SeedManager(777001));
console.log(`start: ${Date.now() - t0} ms, chunks=${world.chunks.size}, colliders=${world.streetColliders.length}`);

function step(frames, dt = 1 / 60) {
  for (let i = 0; i < frames; i++) world.update(dt);
}
function assert(cond, label) {
  if (!cond) {
    console.log(`FAIL: ${label}`);
    process.exitCode = 1;
  } else {
    console.log(`ok: ${label}`);
  }
}
const lookAt = (from, target) => Math.atan2(-(target.x - from.x), -(target.z - from.z));

// --- walk forward on the street for a second
world.input.moveY = 1;
step(60);
world.input.moveY = 0;
assert(Number.isFinite(world.player.pos.x) && Number.isFinite(world.player.pos.y), 'player position finite after walking');
assert(world.player.pos.y >= -0.01 && world.player.pos.y <= 0.2, `player stands on the kerb/road (y=${world.player.pos.y.toFixed(3)})`);

// --- go to the nearest porch
const porches = world.interactables.filter((i) => i.kind === 'enter');
assert(porches.length > 0, `porches found on the street (${porches.length})`);
const porch = porches.sort((a, b) => a.pos.distanceTo(world.player.pos) - b.pos.distanceTo(world.player.pos))[0];
const spec = porch.spec;
world.player.pos.set(porch.pos.x, 0.16, porch.pos.z);
world.player.yaw = lookAt(world.player.pos, porch.pos);
// stand just outside the wall, in front of the door
const nx = spec.doorSide === 1 ? 1 : spec.doorSide === 3 ? -1 : 0;
const nz = spec.doorSide === 2 ? 1 : spec.doorSide === 0 ? -1 : 0;
world.player.pos.set(porch.pos.x + nx * 1.4, 0.16, porch.pos.z + nz * 1.4);
world.player.yaw = lookAt(world.player.pos, porch.pos);
world.player.pitch = 0;
step(4);
assert(world.prompt && world.prompt.kind === 'enter', `porch prompt appears (${world.prompt ? world.prompt.text : 'none'})`);
world.interact();
step(2);
assert(world.state === 'entrance', `entered the stairwell (state=${world.state})`);
assert(Math.abs(world.player.pos.x - 4000) < 6 && Math.abs(world.player.pos.z - 4000) < 6, 'player is inside the stairwell pocket');
assert(Math.abs(world.player.pos.y) < 0.05, `player stands on the ground landing (y=${world.player.pos.y.toFixed(3)})`);

// --- climb one flight of stairs with the stick
const startY = world.player.pos.y;
const OX = world.player.pos.x;    // stairwell pocket origin
const OZ = world.player.pos.z;
world.player.pos.set(OX + 2.9, 0, OZ);
world.player.yaw = Math.PI;       // look towards +z (the flights)
world.input.moveY = 1;
step(200);
world.input.moveY = 0;
assert(world.player.pos.y > startY + 1.2, `stairs raise the player (y ${startY.toFixed(2)} -> ${world.player.pos.y.toFixed(2)})`);

// --- back down and take the lift
world.player.yaw = 0;             // back down towards the landing
world.input.moveY = 1;
step(140);
world.input.moveY = 0;
world.player.vel.set(0, 0, 0);
const liftPoint = world.interactables.find((i) => i.kind === 'lift');
assert(!!liftPoint, 'lift interactable exists');
world.player.pos.set(liftPoint.pos.x, liftPoint.pos.y, liftPoint.pos.z - 1.2);
world.player.yaw = lookAt(world.player.pos, liftPoint.pos);
liftPoint.pos.y = world.player.pos.y;
step(4);
assert(world.prompt && world.prompt.kind === 'lift', `lift prompt (${world.prompt ? world.prompt.text : 'none'})`);
world.interact();                 // onLift stub picks floor 3
step(2);
assert(world.state === 'entrance', 'still in the stairwell after the lift');
assert(Math.abs(world.player.pos.y - 3 * 3.1) < 0.2, `lift moved the player to floor 4 (y=${world.player.pos.y.toFixed(2)})`);

// --- open an apartment on this floor
const apt = world.interactables.filter((i) => i.kind === 'apartment' && i.floor === 3)[0];
assert(!!apt, 'apartment door on the 4th floor');
world.player.pos.set(apt.pos.x, 3 * 3.1, apt.pos.z + 1.3);
apt.pos.y = world.player.pos.y;
world.player.vel.set(0, 0, 0);
world.player.yaw = lookAt(world.player.pos, apt.pos);
step(6);
assert(world.prompt && world.prompt.kind === 'apartment', `apartment prompt (${world.prompt ? world.prompt.text : 'none'})`);
world.interact();
step(40);                          // door animation + fade
assert(world.state === 'apartment', `inside the apartment (state=${world.state})`);
assert(Number.isFinite(world.player.pos.x), 'apartment position finite');

// --- walk around the flat, make sure walls keep the player in
const aptSize = world.apartment.size;
world.input.moveY = 1;
for (let i = 0; i < 240; i++) {
  world.update(1 / 60);
  if (i % 60 === 59) world.player.yaw += 1.6;
}
world.input.moveY = 0;
const OAZ = await (async () => (await import('../src/entrance.js')).APARTMENT_ORIGIN.z)();
const lx = world.player.pos.x, lz = world.player.pos.z - OAZ;
assert(lx > -1 && lx < aptSize.w + 1 && lz > -1 && lz < aptSize.d + 1,
  `player stayed inside the flat (x=${lx.toFixed(2)}, z=${lz.toFixed(2)}, size ${aptSize.w.toFixed(1)}x${aptSize.d.toFixed(1)})`);
assert(world.player.pos.y > -0.5 && world.player.pos.y < 0.5, `player on the flat floor (y=${world.player.pos.y.toFixed(2)})`);

// --- back to the stairwell and to the street
world.exitApartmentToEntrance();
step(2);
assert(world.state === 'entrance', `back in the stairwell (state=${world.state})`);
world.exitToStreet();
step(2);
assert(world.state === 'street', `back on the street (state=${world.state})`);
assert(world.player.pos.x < 500 && world.player.pos.z < 500, 'street coordinates restored');
assert(world.extraColliders.length === 0, 'interior colliders released');

// --- stream the city by teleporting around
for (let i = 0; i < 6; i++) {
  world.player.pos.set(-200 + i * 80, 0.16, 40 - i * 60);
  for (let f = 0; f < 8; f++) world.update(1 / 60);
}
assert(world.chunks.size > 0, `chunks stream while moving (${world.chunks.size} loaded)`);

console.log(`\nfinal: state=${world.state} chunks=${world.chunks.size} pos=${world.player.pos.toArray().map((n) => n.toFixed(1)).join(',')}`);
console.log('--- event log ---');
console.log(log.slice(0, 24).join('\n'));
console.log(process.exitCode ? 'FAILED' : 'ALL OK');
