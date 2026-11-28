/* Static game data: cars, upgrades, cosmetics, tuning ranges, tracks, career events. */
(function (root) {
  'use strict';

  const CARS = [
    { id: 'coupe',  name: 'Vela Coupe',   price: 0,     len: 44, wid: 22, shape: 'coupe',
      base: { power: 1.0,  grip: 1.0,  handling: 1.0,  brake: 1.0, mass: 1.0 },
      blurb: 'Balanced starter. Forgiving and easy to tune.' },
    { id: 'buggy',  name: 'Dune Hopper',  price: 9000,  len: 38, wid: 24, shape: 'buggy',
      base: { power: 0.9,  grip: 1.15, handling: 1.25, brake: 1.1, mass: 0.8 },
      blurb: 'Light and nimble. Shrugs off grass better than anything.' , offroad: 1.5 },
    { id: 'muscle', name: 'Brute V8',     price: 14000, len: 48, wid: 24, shape: 'muscle',
      base: { power: 1.3,  grip: 0.9,  handling: 0.85, brake: 0.9, mass: 1.25 },
      blurb: 'Huge straight-line speed. Loves to drift.' },
    { id: 'proto',  name: 'Strato LMP',   price: 32000, len: 50, wid: 22, shape: 'proto',
      base: { power: 1.35, grip: 1.25, handling: 1.1,  brake: 1.25, mass: 0.9 },
      blurb: 'Endurance prototype. The fastest thing you can buy.' }
  ];

  // Each upgrade has 5 career levels. Sandbox allows levels up to SANDBOX_MAX_LEVEL.
  const UPGRADE_LEVELS = 5;
  const SANDBOX_MAX_LEVEL = 10;
  const UPGRADES = {
    engine:     { name: 'Engine',      desc: 'More power and top speed',  stat: 'power',    per: 0.10, prices: [2000, 4000, 7000, 11000, 16000] },
    turbo:      { name: 'Turbo',       desc: 'Boosts acceleration',       stat: 'accel',    per: 0.09, prices: [2500, 5000, 8000, 12000, 18000] },
    tires:      { name: 'Tires',       desc: 'More grip in corners',      stat: 'grip',     per: 0.08, prices: [1500, 3000, 5000, 8000, 12000] },
    suspension: { name: 'Suspension',  desc: 'Sharper steering response', stat: 'handling', per: 0.07, prices: [1500, 3000, 5000, 8000, 12000] },
    brakes:     { name: 'Brakes',      desc: 'Stop later, corner faster', stat: 'brake',    per: 0.12, prices: [1000, 2000, 3500, 5500, 8000] },
    weight:     { name: 'Weight cut',  desc: 'Lighter car, better accel', stat: 'mass',     per: -0.04, prices: [2000, 4000, 6500, 9500, 14000] },
    nitro:      { name: 'Nitro tank',  desc: 'Longer nitro boost',        stat: 'nitro',    per: 0.8,  prices: [3000, 5000, 8000, 12000, 17000] }
  };

  // Tuning sliders. Career uses [min,max]; sandbox uses the wider [smin,smax].
  // sandboxOnly sliders are hidden (and fixed at default) in career.
  const TUNING = [
    { key: 'gearing',   name: 'Gearing',          min: 0,   max: 1,   smin: -0.5, smax: 2,   step: 0.05, def: 0.5,
      lo: 'Acceleration', hi: 'Top speed' },
    { key: 'downforce', name: 'Downforce',        min: 0,   max: 1,   smin: 0,    smax: 3,   step: 0.05, def: 0.3,
      lo: 'Less drag', hi: 'More grip' },
    { key: 'steering',  name: 'Steering lock',    min: 0.7, max: 1.3, smin: 0.3,  smax: 3,   step: 0.05, def: 1,
      lo: 'Stable', hi: 'Twitchy' },
    { key: 'drift',     name: 'Rear grip bias',   min: 0,   max: 1,   smin: 0,    smax: 1,   step: 0.05, def: 0.2,
      lo: 'Planted', hi: 'Drifty' },
    { key: 'powerMult', name: 'Engine overclock', sandboxOnly: true, smin: 0.25, smax: 6, step: 0.05, def: 1, lo: '0.25x', hi: '6x' },
    { key: 'gripMult',  name: 'Grip multiplier',  sandboxOnly: true, smin: 0.2,  smax: 4, step: 0.05, def: 1, lo: 'Ice', hi: 'Glue' },
    { key: 'scale',     name: 'Car size',         sandboxOnly: true, smin: 0.5,  smax: 2.5, step: 0.05, def: 1, lo: 'Tiny', hi: 'Huge' },
    { key: 'nitroPower',name: 'Nitro strength',   sandboxOnly: true, smin: 1,    smax: 4, step: 0.05, def: 1, lo: 'Stock', hi: 'Rocket' }
  ];

  const PAINT_SWATCHES = [
    '#e63946', '#ff7b00', '#ffd60a', '#80ed99', '#2a9d8f', '#00b4d8', '#3a86ff', '#5e60ce',
    '#9d4edd', '#ff4d9d', '#f1faee', '#adb5bd', '#495057', '#1b1b1e', '#8d5524', '#c9a227'
  ];

  // Cosmetic items. Career buys them once; sandbox owns everything.
  const ITEMS = {
    finish: [
      { id: 'gloss',    name: 'Gloss',    price: 0 },
      { id: 'matte',    name: 'Matte',    price: 1500 },
      { id: 'metallic', name: 'Metallic', price: 2500 },
      { id: 'chrome',   name: 'Chrome',   price: 8000 }
    ],
    livery: [
      { id: 'none',    name: 'Plain',          price: 0 },
      { id: 'stripes', name: 'Racing stripes', price: 1000 },
      { id: 'side',    name: 'Side stripe',    price: 1200 },
      { id: 'split',   name: 'Two-tone',       price: 1500 },
      { id: 'checker', name: 'Checkered',      price: 2000 },
      { id: 'flames',  name: 'Flames',         price: 3500 }
    ],
    spoiler: [
      { id: 'none',     name: 'None',     price: 0 },
      { id: 'lip',      name: 'Lip',      price: 1200 },
      { id: 'ducktail', name: 'Ducktail', price: 2000 },
      { id: 'gt',       name: 'GT wing',  price: 4000 }
    ],
    glow: [
      { id: 'none',    name: 'None',    price: 0 },
      { id: '#00f5ff', name: 'Cyan',    price: 2500 },
      { id: '#ff2bd6', name: 'Magenta', price: 2500 },
      { id: '#9dff00', name: 'Lime',    price: 2500 },
      { id: '#ffae00', name: 'Amber',   price: 2500 }
    ]
  };

  const TRACKS = [
    { id: 'harbor', name: 'Harbor Loop', width: 150, theme: 'day',
      points: [[500,500],[1800,400],[3000,500],[3500,1000],[3400,1700],[2800,1900],[2300,1600],
               [1800,1900],[1200,2400],[600,2300],[300,1600],[350,900]] },
    { id: 'canyon', name: 'Canyon Snake', width: 135, theme: 'desert',
      points: [[400,400],[1200,300],[1600,700],[1300,1100],[1700,1400],[2400,1100],[2600,500],[3300,400],
               [3700,900],[3500,1600],[3700,2300],[3000,2700],[2300,2400],[1700,2700],[900,2600],
               [500,2100],[800,1600],[300,1100]] },
    { id: 'neon', name: 'Neon Circuit', width: 140, theme: 'night',
      points: [[600,600],[2600,600],[3000,900],[2700,1250],[1600,1250],[1400,1500],[1700,1750],
               [3000,1750],[3300,2100],[3000,2500],[800,2500],[450,2100],[500,1000]] }
  ];

  const EVENTS = [
    { id: 'rookie',  name: 'Rookie Cup',         track: 'harbor', laps: 2, ai: 3, difficulty: 0.55, prizes: [3000, 1800, 1000, 400] },
    { id: 'canyon',  name: 'Canyon Challenge',   track: 'canyon', laps: 2, ai: 4, difficulty: 0.75, prizes: [6000, 3500, 2000, 800, 300] },
    { id: 'neon',    name: 'Neon Nights',        track: 'neon',   laps: 3, ai: 5, difficulty: 0.9,  prizes: [10000, 6000, 3500, 1500, 600, 200] },
    { id: 'harbor2', name: 'Harbor Grand Prix',  track: 'harbor', laps: 4, ai: 6, difficulty: 1.05, prizes: [16000, 9000, 5000, 2500, 1000, 500, 200] },
    { id: 'apex',    name: 'Apex Championship',  track: 'canyon', laps: 4, ai: 7, difficulty: 1.2,  prizes: [30000, 16000, 9000, 4000, 2000, 1000, 500, 250] }
  ];

  const STARTING_MONEY = 5000;

  root.GameData = {
    CARS, UPGRADES, UPGRADE_LEVELS, SANDBOX_MAX_LEVEL, TUNING, PAINT_SWATCHES, ITEMS,
    TRACKS, EVENTS, STARTING_MONEY,
    car(id) { return CARS.find(c => c.id === id) || CARS[0]; },
    track(id) { return TRACKS.find(t => t.id === id) || TRACKS[0]; },
    item(kind, id) { return (ITEMS[kind] || []).find(i => i.id === id); }
  };
})(typeof window !== 'undefined' ? window : globalThis);
