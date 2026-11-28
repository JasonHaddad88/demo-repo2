/*
 * Player profiles and economy rules.
 *
 * Two independent profiles exist: "career" (real money, things must be bought)
 * and "sandbox" (infinite money, everything owned, wider tuning ranges and
 * upgrade levels past the career cap). They are saved under separate keys so
 * playing in sandbox never touches career progress.
 */
(function (root) {
  'use strict';
  const D = root.GameData;

  const STORAGE_PREFIX = 'apexgarage.v1.';

  function defaultLook() {
    return { paint: '#e63946', paint2: '#f1faee', rims: '#d9d9d9', finish: 'gloss',
             livery: 'stripes', spoiler: 'none', glow: 'none', number: 7 };
  }

  function defaultCarConfig() {
    const upgrades = {};
    Object.keys(D.UPGRADES).forEach(k => { upgrades[k] = 0; });
    const tuning = {};
    D.TUNING.forEach(t => { tuning[t.key] = t.def; });
    return { upgrades, tuning, look: defaultLook(), infiniteNitro: false };
  }

  function allItemIds() {
    const ids = [];
    Object.keys(D.ITEMS).forEach(kind => D.ITEMS[kind].forEach(i => ids.push(kind + ':' + i.id)));
    return ids;
  }

  function freeItemIds() {
    const ids = [];
    Object.keys(D.ITEMS).forEach(kind => D.ITEMS[kind].forEach(i => { if (i.price === 0) ids.push(kind + ':' + i.id); }));
    // The starter car ships with racing stripes.
    ids.push('livery:stripes');
    return ids;
  }

  function createProfile(mode) {
    const sandbox = mode === 'sandbox';
    const p = {
      mode: sandbox ? 'sandbox' : 'career',
      money: sandbox ? 0 : D.STARTING_MONEY, // ignored in sandbox; see money()
      ownedCars: sandbox ? D.CARS.map(c => c.id) : ['coupe'],
      currentCar: 'coupe',
      cars: {},
      ownedItems: sandbox ? allItemIds() : freeItemIds(),
      stats: { races: 0, wins: 0, earned: 0 }
    };
    p.ownedCars.forEach(id => { p.cars[id] = defaultCarConfig(); });
    return p;
  }

  const isSandbox = p => p.mode === 'sandbox';
  const money = p => (isSandbox(p) ? Infinity : p.money);
  const moneyLabel = p => (isSandbox(p) ? '∞' : '$' + Math.floor(p.money).toLocaleString('en-US'));
  const canAfford = (p, cost) => isSandbox(p) || p.money >= cost;

  function spend(p, cost) {
    if (isSandbox(p)) return true;
    if (p.money < cost) return false;
    p.money -= cost;
    return true;
  }

  function award(p, amount) {
    if (isSandbox(p)) return;
    p.money += amount;
    p.stats.earned += amount;
  }

  function carConfig(p, carId) {
    const id = carId || p.currentCar;
    if (!p.cars[id]) p.cars[id] = defaultCarConfig();
    return p.cars[id];
  }

  function buyCar(p, carId) {
    if (p.ownedCars.includes(carId)) return { ok: true };
    const car = D.car(carId);
    if (!spend(p, car.price)) return { ok: false, reason: 'Not enough money' };
    p.ownedCars.push(carId);
    carConfig(p, carId);
    return { ok: true };
  }

  function selectCar(p, carId) {
    if (!p.ownedCars.includes(carId)) return false;
    p.currentCar = carId;
    return true;
  }

  const maxLevel = p => (isSandbox(p) ? D.SANDBOX_MAX_LEVEL : D.UPGRADE_LEVELS);

  function upgradePrice(p, key, level) {
    if (isSandbox(p)) return 0;
    const u = D.UPGRADES[key];
    return u.prices[level] != null ? u.prices[level] : Infinity;
  }

  /** Career: buy the next level. Sandbox: set any level from 0 to SANDBOX_MAX_LEVEL for free. */
  function setUpgradeLevel(p, key, level) {
    const cfg = carConfig(p);
    const cur = cfg.upgrades[key] || 0;
    level = Math.round(level);
    if (level < 0 || level > maxLevel(p)) return { ok: false, reason: 'Out of range' };
    if (isSandbox(p)) { cfg.upgrades[key] = level; return { ok: true }; }
    if (level <= cur) return { ok: false, reason: 'Career upgrades cannot be sold back' };
    let cost = 0;
    for (let l = cur; l < level; l++) cost += upgradePrice(p, key, l);
    if (!spend(p, cost)) return { ok: false, reason: 'Not enough money' };
    cfg.upgrades[key] = level;
    return { ok: true, cost };
  }

  function tuningRange(p, t) {
    if (isSandbox(p)) return [t.smin, t.smax];
    if (t.sandboxOnly) return [t.def, t.def];
    return [t.min, t.max];
  }

  function setTuning(p, key, value) {
    const t = D.TUNING.find(x => x.key === key);
    if (!t) return false;
    const [lo, hi] = tuningRange(p, t);
    carConfig(p).tuning[key] = Math.min(hi, Math.max(lo, Number(value)));
    return true;
  }

  const ownsItem = (p, kind, id) => p.ownedItems.includes(kind + ':' + id);

  function buyItem(p, kind, id) {
    if (ownsItem(p, kind, id)) return { ok: true };
    const item = D.item(kind, id);
    if (!item) return { ok: false, reason: 'Unknown item' };
    if (!spend(p, item.price)) return { ok: false, reason: 'Not enough money' };
    p.ownedItems.push(kind + ':' + id);
    return { ok: true };
  }

  /** Equip a cosmetic; buys it first in career if needed. */
  function equipItem(p, kind, id) {
    const r = buyItem(p, kind, id);
    if (!r.ok) return r;
    carConfig(p).look[kind] = id;
    return { ok: true };
  }

  function setLook(p, key, value) {
    // Colors and number are free in both modes; item-backed keys go through equipItem.
    if (D.ITEMS[key]) return equipItem(p, key, value);
    if (key === 'number') value = Math.max(0, Math.min(99, Math.round(Number(value) || 0)));
    carConfig(p).look[key] = value;
    return { ok: true };
  }

  /** Sandbox helper: max every upgrade. */
  function maxEverything(p) {
    if (!isSandbox(p)) return false;
    const cfg = carConfig(p);
    Object.keys(D.UPGRADES).forEach(k => { cfg.upgrades[k] = D.SANDBOX_MAX_LEVEL; });
    return true;
  }

  function resetCar(p) {
    const fresh = defaultCarConfig();
    const cfg = carConfig(p);
    if (isSandbox(p)) { cfg.upgrades = fresh.upgrades; cfg.infiniteNitro = false; }
    cfg.tuning = fresh.tuning;
  }

  /**
   * Turn a car + its config into physics numbers (px, seconds).
   * Also returns normalised 0..1 "bars" for the garage UI.
   */
  function computeStats(carId, cfg) {
    const car = D.car(carId);
    const u = cfg.upgrades, t = cfg.tuning;
    const lvl = k => u[k] || 0;
    const mult = k => 1 + D.UPGRADES[k].per * lvl(k);

    const power = car.base.power * mult('engine') * (t.powerMult || 1);
    const mass = Math.max(0.3, car.base.mass * mult('weight'));
    const gearing = t.gearing;
    const downforce = t.downforce;

    const accel = 300 * power * mult('turbo') * (1.25 - 0.5 * gearing) / mass;
    const topSpeed = 470 * Math.sqrt(power) * (0.8 + 0.4 * gearing) * (1 - 0.06 * downforce);
    const grip = 5.5 * car.base.grip * mult('tires') * (1 + 0.22 * downforce) * (t.gripMult || 1);
    const steer = 2.7 * car.base.handling * mult('suspension') * t.steering;
    const brake = 650 * car.base.brake * mult('brakes');
    const nitroCap = 1.5 + D.UPGRADES.nitro.per * lvl('nitro');
    const nitroPower = t.nitroPower || 1;

    const bar = (v, lo, hi) => Math.max(0, Math.min(1, (v - lo) / (hi - lo)));
    return {
      accel, topSpeed, grip, steer, brake, nitroCap, nitroPower, mass,
      drift: t.drift, scale: t.scale || 1, offroad: car.offroad || 1,
      infiniteNitro: !!cfg.infiniteNitro,
      bars: {
        'Acceleration': bar(accel, 150, 700),
        'Top speed': bar(topSpeed, 350, 800),
        'Grip': bar(grip, 4, 12),
        'Handling': bar(steer, 2, 5),
        'Braking': bar(brake, 500, 1500),
        'Nitro': cfg.infiniteNitro ? 1 : bar(nitroCap, 1, 10)
      }
    };
  }

  // ---- persistence (storage can be unavailable; never throw) ----
  function storage() {
    try { return root.localStorage || null; } catch (e) { return null; }
  }

  function save(p) {
    const s = storage();
    if (!s) return false;
    try { s.setItem(STORAGE_PREFIX + p.mode, JSON.stringify(p)); return true; } catch (e) { return false; }
  }

  function load(mode) {
    const s = storage();
    let p = null;
    if (s) {
      try { p = JSON.parse(s.getItem(STORAGE_PREFIX + mode) || 'null'); } catch (e) { p = null; }
    }
    return normalize(p, mode);
  }

  /** Fill in anything missing from an older or partial save. */
  function normalize(p, mode) {
    const fresh = createProfile(mode);
    if (!p || typeof p !== 'object' || p.mode !== fresh.mode) return fresh;
    const out = Object.assign({}, fresh, p);
    out.stats = Object.assign({}, fresh.stats, p.stats || {});
    out.ownedCars = Array.isArray(p.ownedCars) ? p.ownedCars.filter(id => D.CARS.some(c => c.id === id)) : fresh.ownedCars;
    if (!out.ownedCars.length) out.ownedCars = fresh.ownedCars;
    out.ownedItems = Array.from(new Set([].concat(fresh.ownedItems, Array.isArray(p.ownedItems) ? p.ownedItems : [])));
    if (mode === 'sandbox') out.ownedCars = D.CARS.map(c => c.id);
    if (!out.ownedCars.includes(out.currentCar)) out.currentCar = out.ownedCars[0];
    out.cars = {};
    out.ownedCars.forEach(id => {
      const def = defaultCarConfig();
      const c = (p.cars && p.cars[id]) || {};
      out.cars[id] = {
        upgrades: Object.assign(def.upgrades, c.upgrades || {}),
        tuning: Object.assign(def.tuning, c.tuning || {}),
        look: Object.assign(def.look, c.look || {}),
        infiniteNitro: mode === 'sandbox' && !!c.infiniteNitro
      };
    });
    if (typeof out.money !== 'number' || !isFinite(out.money)) out.money = fresh.money;
    return out;
  }

  function reset(mode) {
    const p = createProfile(mode);
    save(p);
    return p;
  }

  root.Profile = {
    createProfile, defaultCarConfig, isSandbox, money, moneyLabel, canAfford, spend, award,
    carConfig, buyCar, selectCar, maxLevel, upgradePrice, setUpgradeLevel, tuningRange, setTuning,
    ownsItem, buyItem, equipItem, setLook, maxEverything, resetCar, computeStats,
    save, load, normalize, reset
  };
})(typeof window !== 'undefined' ? window : globalThis);
