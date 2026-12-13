// main.js — boot, input (touch joystick + look, keyboard) and the Russian HUD.
// The 3D side lives in world.js; this file only talks to the DOM.

import { World, QUALITY } from './world.js';
import { SeedManager } from './seed.js';
import { GRID, CELL, BLOCK_HALF, WALK } from './city.js';

const $ = (id) => document.getElementById(id);
const params = new URLSearchParams(location.search);
const qualityName = ['low', 'medium', 'high'].includes(params.get('q')) ? params.get('q') : 'medium';

const canvas = $('gl');
const fadeEl = $('fade');
const toastEl = $('toast');

let toastTimer = 0;
function toast(text, ms = 2400) {
  toastEl.textContent = text;
  toastEl.classList.add('on');
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => toastEl.classList.remove('on'), ms);
}

function setQuery(name, value) {
  const p = new URLSearchParams(location.search);
  if (value === null) p.delete(name);
  else p.set(name, value);
  location.search = p.toString();
}

// ---------------------------------------------------------------- world

const world = new World({
  canvas,
  quality: qualityName,
  onProgress: (t, text) => {
    $('bar').firstElementChild.style.width = `${Math.round(t * 100)}%`;
    $('loadtext').textContent = text || '';
  },
  onFade: (cb) => {
    fadeEl.classList.add('on');
    setTimeout(() => {
      cb();
      setTimeout(() => fadeEl.classList.remove('on'), 90);
    }, 150);
  },
  onMessage: (text) => toast(text),
  onState: (state, info) => {
    updateTopbar(state, info);
    $('btnAct').textContent = state === 'street' ? 'ВОЙТИ' : state === 'entrance' ? 'ОТКРЫТЬ' : 'ВЫЙТИ';
  },
  onPrompt: (p) => {
    const el = $('prompt');
    const btn = $('btnAct');
    if (p) {
      $('promptText').textContent = p.text;
      el.classList.add('on');
      btn.disabled = false;
      if (/лифт/i.test(p.text)) btn.textContent = 'ЛИФТ';
      else if (/выйти/i.test(p.text)) btn.textContent = 'ВЫЙТИ';
      else btn.textContent = 'ОТКРЫТЬ';
    } else {
      el.classList.remove('on');
      btn.disabled = true;
      btn.textContent = world.state === 'street' ? 'ВОЙТИ' : world.state === 'entrance' ? 'ОТКРЫТЬ' : 'ВЫЙТИ';
    }
  },
  onHud: (h) => {
    $('fps').textContent = h.fps;
    $('seed').textContent = h.seed;
    const place = $('place');
    if (h.state === 'street') place.innerHTML = `${h.place} <span class="dim">· ${h.chunks} кварт.</span>`;
    else if (h.state === 'entrance') place.innerHTML = `${h.place} <span class="dim">· ${h.floor} эт.</span>`;
    else place.innerHTML = `${h.place} <span class="dim">· ${h.floor} эт.</span>`;
    drawMinimap();
  },
  onLift: ({ floors, current, choose }) => {
    const grid = $('floorGrid');
    grid.innerHTML = '';
    for (let f = floors - 1; f >= 0; f--) {
      const b = document.createElement('button');
      b.className = `floorbtn${f === current ? ' cur' : ''}`;
      b.textContent = `${f + 1}`;
      b.addEventListener('click', () => {
        $('lift').classList.remove('on');
        choose(f);
      });
      grid.appendChild(b);
    }
    $('lift').classList.add('on');
  },
});

// ---------------------------------------------------------------- input

const input = world.input;
let sensitivity = Number(localStorage.getItem('pcity.sens') || 1);
world.sensitivity = sensitivity;

const stickEl = $('stick');
const knobEl = $('knob');
const pointers = new Map();
let stickId = null;
let stickOrigin = { x: 0, y: 0 };
let stickVec = { x: 0, y: 0 };

function stickRadius() {
  return stickEl.clientWidth * 0.36;
}

canvas.addEventListener('pointerdown', (e) => {
  if (e.pointerType === 'mouse' && e.button !== 0) return;
  canvas.setPointerCapture(e.pointerId);
  pointers.set(e.pointerId, { x: e.clientX, y: e.clientY, mode: 'look' });
  const isTouch = e.pointerType !== 'mouse';
  const leftSide = e.clientX < window.innerWidth * 0.42;
  if (stickId === null && (isTouch ? leftSide : false)) {
    stickId = e.pointerId;
    pointers.get(e.pointerId).mode = 'stick';
    stickOrigin = { x: e.clientX, y: e.clientY };
    stickEl.classList.add('active');
    positionStick(e.clientX, e.clientY);
    knobEl.style.transform = 'translate(0px, 0px)';
  }
});

function positionStick(x, y) {
  stickEl.style.left = `${x - stickEl.clientWidth / 2}px`;
  stickEl.style.top = `${y - stickEl.clientHeight / 2}px`;
  stickEl.style.bottom = 'auto';
}

function moveStick(dx, dy) {
  const R = stickRadius();
  const len = Math.hypot(dx, dy);
  const cl = len > R ? R / len : 1;
  const kx = dx * cl;
  const ky = dy * cl;
  knobEl.style.transform = `translate(${kx}px, ${ky}px)`;
  stickVec.x = kx / R;
  stickVec.y = ky / R;
  input.moveX = stickVec.x;
  input.moveY = -stickVec.y;
}

canvas.addEventListener('pointermove', (e) => {
  const p = pointers.get(e.pointerId);
  if (!p) return;
  if (p.mode === 'stick') {
    moveStick(e.clientX - stickOrigin.x, e.clientY - stickOrigin.y);
  } else {
    const dx = e.clientX - p.x;
    const dy = e.clientY - p.y;
    // mouse deltas are smaller than finger deltas
    const k = e.pointerType === 'mouse' ? 1.25 : 1.0;
    input.lookX += dx * k;
    input.lookY += dy * k;
    p.x = e.clientX;
    p.y = e.clientY;
  }
});

function endPointer(e) {
  const p = pointers.get(e.pointerId);
  pointers.delete(e.pointerId);
  if (!p) return;
  if (p.mode === 'stick') {
    stickId = null;
    stickVec = { x: 0, y: 0 };
    input.moveX = 0;
    input.moveY = 0;
    knobEl.style.transform = 'translate(0px, 0px)';
    stickEl.classList.remove('active');
    stickEl.style.left = '24px';
    stickEl.style.top = 'auto';
    stickEl.style.bottom = '';
  }
}
canvas.addEventListener('pointerup', endPointer);
canvas.addEventListener('pointercancel', endPointer);
canvas.addEventListener('contextmenu', (e) => e.preventDefault());

// ---------------------------------------------------------------- keyboard

const keys = new Set();
window.addEventListener('keydown', (e) => {
  if (e.repeat) return;
  const k = e.key.toLowerCase();
  keys.add(k);
  if (k === 'e' || k === 'у') world.interact();
  if (k === ' ') {
    input.jump = true;
    e.preventDefault();
  }
  if (k === 'escape') {
    $('menu').classList.remove('on');
    $('lift').classList.remove('on');
  }
  if (k === 'm' || k === 'ь') $('menu').classList.toggle('on');
});
window.addEventListener('keyup', (e) => keys.delete(e.key.toLowerCase()));
window.addEventListener('blur', () => keys.clear());

function applyKeys() {
  if (stickId !== null) return; // touch stick wins
  let x = 0;
  let y = 0;
  if (keys.has('w') || keys.has('ц') || keys.has('arrowup')) y += 1;
  if (keys.has('s') || keys.has('ы') || keys.has('arrowdown')) y -= 1;
  if (keys.has('a') || keys.has('ф') || keys.has('arrowleft')) x -= 1;
  if (keys.has('d') || keys.has('в') || keys.has('arrowright')) x += 1;
  input.moveX = x;
  input.moveY = y;
  input.sprint = keys.has('shift');
}

// ---------------------------------------------------------------- buttons

$('btnAct').addEventListener('click', () => world.interact());
$('btnJump').addEventListener('click', () => { input.jump = true; });

const runBtn = $('btnRun');
let runToggle = false;
const setRun = (on) => {
  runToggle = on;
  runBtn.style.background = on ? 'rgba(99,198,165,0.28)' : '';
};
runBtn.addEventListener('click', () => setRun(!runToggle));

$('menuBtn').addEventListener('click', () => $('menu').classList.toggle('on'));
$('closeMenu').addEventListener('click', () => $('menu').classList.remove('on'));
$('closeLift').addEventListener('click', () => $('lift').classList.remove('on'));
$('newCity').addEventListener('click', () => {
  const s = Math.floor(Math.random() * 0xffffffff) >>> 0;
  setQuery('seed', s);
});

// quality + sensitivity segments
for (const b of document.querySelectorAll('#qualitySeg button')) {
  if (b.dataset.q === qualityName) b.classList.add('on');
  b.addEventListener('click', () => setQuery('q', b.dataset.q));
}
for (const b of document.querySelectorAll('#sensSeg button')) {
  if (Number(b.dataset.s) === sensitivity) b.classList.add('on');
  b.addEventListener('click', () => {
    sensitivity = Number(b.dataset.s);
    world.sensitivity = sensitivity;
    localStorage.setItem('pcity.sens', String(sensitivity));
    for (const o of document.querySelectorAll('#sensSeg button')) o.classList.toggle('on', o === b);
  });
}

// ---------------------------------------------------------------- topbar + minimap

let lastState = 'street';
function updateTopbar(state, info) {
  lastState = state;
  if (state === 'apartment' && info) {
    const rooms = info.rooms.filter((r) => r.purpose !== 'hall').map((r) => r.name);
    $('place').innerHTML = `${info.label} <span class="dim">· ${rooms.join(' · ')}</span>`;
  } else if (state === 'entrance' && info) {
    $('place').innerHTML = `Подъезд дома ${info.building.id + 1} <span class="dim">· ${info.floor + 1} этаж</span>`;
  }
}

const mapCanvas = $('minimap');
const mctx = mapCanvas.getContext('2d');
function drawMinimap() {
  const S = mapCanvas.width;
  const R = S / 2;
  const range = 96;                 // metres shown around the player
  const scale = R / range;
  mctx.clearRect(0, 0, S, S);
  mctx.fillStyle = 'rgba(12,16,21,0.85)';
  mctx.fillRect(0, 0, S, S);

  if (world.state !== 'street' || !world.city) {
    mctx.fillStyle = 'rgba(150,165,180,0.7)';
    mctx.font = '600 26px system-ui, sans-serif';
    mctx.textAlign = 'center';
    mctx.fillText(world.state === 'entrance' ? 'ПОДЪЕЗД' : 'КВАРТИРА', R, R);
    return;
  }
  const p = world.player.pos;
  const toX = (x) => R + (x - p.x) * scale;
  const toY = (z) => R + (z - p.z) * scale;

  // roads
  mctx.strokeStyle = 'rgba(70,80,92,0.55)';
  mctx.lineWidth = 10 * 2.5;
  mctx.beginPath();
  for (const r of world.city.roads) {
    if (r.axis === 'z') {
      mctx.moveTo(toX(r.coord), toY(p.z - range));
      mctx.lineTo(toX(r.coord), toY(p.z + range));
    } else {
      mctx.moveTo(toX(p.x - range), toY(r.coord));
      mctx.lineTo(toX(p.x + range), toY(r.coord));
    }
  }
  mctx.stroke();

  // blocks + buildings
  for (const b of world.city.blocks) {
    const outer = BLOCK_HALF + WALK;
    if (Math.abs(b.cx - p.x) > range + outer || Math.abs(b.cz - p.z) > range + outer) continue;
    mctx.fillStyle = 'rgba(38,48,42,0.9)';
    mctx.fillRect(toX(b.cx - outer), toY(b.cz - outer), outer * 2 * scale, outer * 2 * scale);
    for (const spec of b.buildings) {
      mctx.fillStyle = 'rgba(120,150,160,0.55)';
      mctx.fillRect(toX(spec.x0), toY(spec.z0), (spec.x1 - spec.x0) * scale, (spec.z1 - spec.z0) * scale);
      // porch dot
      const dx = spec.doorSide === 1 ? spec.x1 + 0.4 : spec.doorSide === 3 ? spec.x0 - 0.4 : spec.doorCenter;
      const dz = spec.doorSide === 2 ? spec.z1 + 0.4 : spec.doorSide === 0 ? spec.z0 - 0.4 : spec.doorCenter;
      mctx.fillStyle = '#63c6a5';
      mctx.beginPath();
      mctx.arc(toX(dx), toY(dz), 2.6, 0, 6.283);
      mctx.fill();
    }
  }

  // player arrow
  mctx.save();
  mctx.translate(R, R);
  mctx.rotate(world.player.yaw + Math.PI);
  mctx.fillStyle = '#eef2f6';
  mctx.beginPath();
  mctx.moveTo(0, -9);
  mctx.lineTo(6, 7);
  mctx.lineTo(0, 3.5);
  mctx.lineTo(-6, 7);
  mctx.closePath();
  mctx.fill();
  mctx.restore();

  // north mark
  mctx.fillStyle = 'rgba(200,210,220,0.5)';
  mctx.font = '600 20px system-ui, sans-serif';
  mctx.textAlign = 'center';
  mctx.fillText('С', R, 24);
}

// ---------------------------------------------------------------- loop

let last = performance.now();
function loop(now) {
  const dt = Math.min(0.1, (now - last) / 1000);
  last = now;
  applyKeys();
  input.sprint = keys.has('shift') || runToggle;
  world.update(dt);
  requestAnimationFrame(loop);
}

// ---------------------------------------------------------------- boot

(async () => {
  const seeds = SeedManager.fromLocation();
  document.title = `Процедурный город · seed ${seeds.seed}`;
  try {
    await world.start(seeds);
    $('seedLine').textContent = `Текущий seed: ${seeds.seed}. Ссылка: ${location.origin}${location.pathname}?seed=${seeds.seed}`;
    $('loading').classList.add('hide');
    setTimeout(() => { $('loading').style.display = 'none'; }, 500);
    toast('Идите к зелёной двери подъезда — кнопка ВОЙТИ', 3600);
  } catch (err) {
    $('loadtext').textContent = `Ошибка: ${err.message}`;
    console.error(err);
  }
  last = performance.now();
  requestAnimationFrame(loop);
})();
