// SeedManager — deterministic randomness for the whole city.
// A city is fully reproducible from one 32-bit seed: the seed is stored in ?seed= and
// localStorage, and every subsystem asks for its own fork ("city", "building:17", ...).

export function mulberry32(a) {
  let t = a >>> 0;
  return function next() {
    t = (t + 0x6d2b79f5) >>> 0;
    let r = Math.imul(t ^ (t >>> 15), 1 | t);
    r = (r + Math.imul(r ^ (r >>> 7), 61 | r)) ^ r;
    return ((r ^ (r >>> 14)) >>> 0) / 4294967296;
  };
}

export function hashString(str) {
  let h = 2166136261 >>> 0;
  for (let i = 0; i < str.length; i++) {
    h ^= str.charCodeAt(i);
    h = Math.imul(h, 16777619);
  }
  return h >>> 0;
}

export class Rng {
  constructor(seed) {
    this.seed = seed >>> 0;
    this._next = mulberry32(this.seed);
  }

  next() {
    return this._next();
  }

  /** [a, b) floats */
  range(a, b) {
    return a + (b - a) * this._next();
  }

  /** [a, b] integers */
  int(a, b) {
    return a + Math.floor(this._next() * (b - a + 1));
  }

  pick(arr) {
    return arr[Math.floor(this._next() * arr.length) % arr.length];
  }

  chance(p) {
    return this._next() < p;
  }

  sign() {
    return this._next() < 0.5 ? -1 : 1;
  }

  /** fork: independent stream, same parent seed */
  fork(tag) {
    return new Rng((this.seed ^ hashString(String(tag))) >>> 0);
  }
}

export class SeedManager {
  constructor(seed) {
    this.seed = seed >>> 0;
    this._cache = new Map();
  }

  /** seed from ?seed=… or localStorage, otherwise a new one */
  static fromLocation() {
    const params = new URLSearchParams(window.location.search);
    const fromUrl = params.get('seed');
    if (fromUrl !== null) {
      const n = Number(fromUrl);
      if (Number.isFinite(n)) {
        const s = Math.abs(Math.floor(n)) >>> 0;
        SeedManager.store(s);
        return new SeedManager(s);
      }
    }
    const stored = SeedManager.load();
    if (stored !== null) return new SeedManager(stored);
    const fresh = (Math.random() * 0xffffffff) >>> 0;
    SeedManager.store(fresh);
    return new SeedManager(fresh);
  }

  static load() {
    try {
      const v = window.localStorage.getItem('pcity.seed');
      if (!v) return null;
      const n = Number(v);
      return Number.isFinite(n) ? Math.abs(Math.floor(n)) >>> 0 : null;
    } catch (e) {
      return null;
    }
  }

  static store(seed) {
    try {
      window.localStorage.setItem('pcity.seed', String(seed >>> 0));
    } catch (e) {
      /* private mode — ignore */
    }
  }

  /** deterministic stream for a named subsystem, memoised */
  rng(tag) {
    if (!this._cache.has(tag)) {
      this._cache.set(tag, new Rng((this.seed ^ hashString(tag)) >>> 0));
    }
    return this._cache.get(tag);
  }

  number(tag) {
    return this.rng(tag).next();
  }
}
