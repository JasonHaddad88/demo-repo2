/* Track geometry: smooth closed spline, nearest-point queries, scenery and drawing. */
(function (root) {
  'use strict';

  const THEMES = {
    day:    { ground: '#4a8c3f', ground2: '#3f7a35', road: '#3b3d42', edge: '#f1f1f1', curbA: '#d62828', curbB: '#f1f1f1', line: 'rgba(255,255,255,0.55)', deco: '#2d5e27', deco2: '#3b7a31' },
    desert: { ground: '#d9a066', ground2: '#c98f55', road: '#4a4038', edge: '#f4e1c1', curbA: '#e76f51', curbB: '#f4e1c1', line: 'rgba(255,240,210,0.5)', deco: '#9c6b3c', deco2: '#7a8b3b' },
    night:  { ground: '#0d1021', ground2: '#121733', road: '#1c1f2e', edge: '#00f5ff', curbA: '#ff2bd6', curbB: '#00f5ff', line: 'rgba(0,245,255,0.35)', deco: '#2b2f55', deco2: '#ff2bd6' }
  };

  function catmullRom(p0, p1, p2, p3, t) {
    const t2 = t * t, t3 = t2 * t;
    return [
      0.5 * ((2 * p1[0]) + (-p0[0] + p2[0]) * t + (2 * p0[0] - 5 * p1[0] + 4 * p2[0] - p3[0]) * t2 + (-p0[0] + 3 * p1[0] - 3 * p2[0] + p3[0]) * t3),
      0.5 * ((2 * p1[1]) + (-p0[1] + p2[1]) * t + (2 * p0[1] - 5 * p1[1] + 4 * p2[1] - p3[1]) * t2 + (-p0[1] + 3 * p1[1] - 3 * p2[1] + p3[1]) * t3)
    ];
  }

  // Tiny deterministic RNG so scenery is identical every load.
  function rng(seed) {
    let s = seed >>> 0;
    return () => { s = (s * 1664525 + 1013904223) >>> 0; return s / 4294967296; };
  }

  class Track {
    constructor(def) {
      this.def = def;
      this.name = def.name;
      this.width = def.width;
      this.theme = THEMES[def.theme] || THEMES.day;
      this.night = def.theme === 'night';
      this.build();
    }

    build() {
      const pts = this.def.points, n = pts.length, SEG = 24;
      const raw = [];
      for (let i = 0; i < n; i++) {
        const p0 = pts[(i - 1 + n) % n], p1 = pts[i], p2 = pts[(i + 1) % n], p3 = pts[(i + 2) % n];
        for (let s = 0; s < SEG; s++) raw.push(catmullRom(p0, p1, p2, p3, s / SEG));
      }
      this.pts = raw;
      this.count = raw.length;
      // Direction at each sample and cumulative length.
      this.dir = []; this.cum = [0];
      let len = 0;
      for (let i = 0; i < this.count; i++) {
        const a = raw[i], b = raw[(i + 1) % this.count];
        const dx = b[0] - a[0], dy = b[1] - a[1], d = Math.hypot(dx, dy) || 1;
        this.dir.push(Math.atan2(dy, dx));
        len += d;
        this.cum.push(len);
      }
      this.length = len;
      // Bounds.
      let minX = Infinity, minY = Infinity, maxX = -Infinity, maxY = -Infinity;
      raw.forEach(([x, y]) => { minX = Math.min(minX, x); minY = Math.min(minY, y); maxX = Math.max(maxX, x); maxY = Math.max(maxY, y); });
      const pad = 600;
      this.bounds = { minX: minX - pad, minY: minY - pad, maxX: maxX + pad, maxY: maxY + pad };
      this.path = null;
      this.buildScenery();
    }

    /** Nearest centreline sample. Pass a hint index to search locally (fast path). */
    nearest(x, y, hint) {
      let best = -1, bestD = Infinity;
      const scan = (from, to) => {
        for (let k = from; k <= to; k++) {
          const i = ((k % this.count) + this.count) % this.count;
          const p = this.pts[i], d = (p[0] - x) * (p[0] - x) + (p[1] - y) * (p[1] - y);
          if (d < bestD) { bestD = d; best = i; }
        }
      };
      if (hint != null && hint >= 0) scan(hint - 25, hint + 25);
      if (hint == null || hint < 0 || Math.sqrt(bestD) > this.width * 2) scan(0, this.count - 1);
      return { index: best, dist: Math.sqrt(bestD) };
    }

    /** Signed curvature (radians of heading change) over the next `ahead` samples. */
    curvature(index, ahead) {
      const a = this.dir[index], b = this.dir[(index + ahead) % this.count];
      let d = b - a;
      while (d > Math.PI) d -= 2 * Math.PI;
      while (d < -Math.PI) d += 2 * Math.PI;
      return d;
    }

    point(i) { return this.pts[((i % this.count) + this.count) % this.count]; }

    /** Grid slot k behind the start line (two columns). */
    gridSlot(k) {
      const back = 70 + Math.floor(k / 2) * 70;
      const i = (this.count - Math.round(back / (this.length / this.count)) + this.count) % this.count;
      const p = this.pts[i], a = this.dir[i];
      const side = (k % 2 === 0 ? -1 : 1) * this.width * 0.22;
      return { x: p[0] - Math.sin(a) * side, y: p[1] + Math.cos(a) * side, angle: a, index: i };
    }

    buildScenery() {
      const r = rng(this.def.id.length * 977 + this.def.points.length * 31);
      const b = this.bounds, items = [];
      let tries = 0;
      while (items.length < 260 && tries < 4000) {
        tries++;
        const x = b.minX + r() * (b.maxX - b.minX), y = b.minY + r() * (b.maxY - b.minY);
        const near = this.nearest(x, y);
        if (near.dist < this.width * 0.9 + 60) continue;
        items.push({ x, y, s: 18 + r() * 26, t: r() });
      }
      this.scenery = items;
    }

    getPath() {
      if (this.path) return this.path;
      const p = new Path2D();
      this.pts.forEach(([x, y], i) => (i ? p.lineTo(x, y) : p.moveTo(x, y)));
      p.closePath();
      this.path = p;
      return p;
    }

    draw(ctx, view) {
      const th = this.theme, b = this.bounds;
      ctx.fillStyle = th.ground;
      ctx.fillRect(b.minX - 2000, b.minY - 2000, b.maxX - b.minX + 4000, b.maxY - b.minY + 4000);
      // Checker ground texture for a sense of speed.
      ctx.fillStyle = th.ground2;
      const T = 200;
      const x0 = Math.floor(view.x0 / T) * T, y0 = Math.floor(view.y0 / T) * T;
      for (let x = x0; x < view.x1; x += T)
        for (let y = y0; y < view.y1; y += T)
          if (((x / T) + (y / T)) % 2 === 0) ctx.fillRect(x, y, T, T);

      const path = this.getPath();
      ctx.lineJoin = 'round'; ctx.lineCap = 'round';
      // Curbs.
      ctx.lineWidth = this.width + 22;
      ctx.strokeStyle = th.curbB; ctx.setLineDash([]); ctx.stroke(path);
      ctx.strokeStyle = th.curbA; ctx.setLineDash([28, 28]); ctx.stroke(path);
      ctx.setLineDash([]);
      // Edge lines, then asphalt inside them.
      if (this.night) { ctx.shadowColor = th.edge; ctx.shadowBlur = 14; }
      ctx.lineWidth = this.width; ctx.strokeStyle = th.edge; ctx.stroke(path);
      ctx.shadowBlur = 0;
      ctx.lineWidth = this.width - 8; ctx.strokeStyle = th.road; ctx.stroke(path);
      // Centre dashes.
      ctx.lineWidth = 4; ctx.strokeStyle = th.line; ctx.setLineDash([40, 50]); ctx.stroke(path); ctx.setLineDash([]);

      // Start / finish line.
      const p = this.pts[0], a = this.dir[0];
      ctx.save();
      ctx.translate(p[0], p[1]); ctx.rotate(a);
      const sq = 12, rows = 2, cols = Math.ceil(this.width / sq);
      for (let rr = 0; rr < rows; rr++)
        for (let c = 0; c < cols; c++) {
          ctx.fillStyle = (rr + c) % 2 ? '#111' : '#fff';
          ctx.fillRect(rr * sq - sq, -this.width / 2 + c * sq, sq, sq);
        }
      ctx.restore();

      // Scenery (only what's on screen).
      this.scenery.forEach(s => {
        if (s.x < view.x0 - 60 || s.x > view.x1 + 60 || s.y < view.y0 - 60 || s.y > view.y1 + 60) return;
        if (this.night) {
          ctx.fillStyle = s.t > 0.85 ? th.deco2 : th.deco;
          ctx.globalAlpha = s.t > 0.85 ? 0.8 : 1;
          ctx.fillRect(s.x - s.s / 2, s.y - s.s / 2, s.s, s.s);
          ctx.globalAlpha = 1;
        } else if (this.def.theme === 'desert') {
          ctx.fillStyle = s.t > 0.6 ? th.deco2 : th.deco;
          ctx.beginPath(); ctx.ellipse(s.x, s.y, s.s, s.s * 0.7, s.t * 3, 0, Math.PI * 2); ctx.fill();
        } else {
          ctx.fillStyle = 'rgba(0,0,0,0.18)';
          ctx.beginPath(); ctx.arc(s.x + 6, s.y + 6, s.s, 0, Math.PI * 2); ctx.fill();
          ctx.fillStyle = s.t > 0.5 ? th.deco : th.deco2;
          ctx.beginPath(); ctx.arc(s.x, s.y, s.s, 0, Math.PI * 2); ctx.fill();
        }
      });
    }

    drawMinimap(ctx, x, y, size, cars) {
      const b = this.bounds, w = b.maxX - b.minX, h = b.maxY - b.minY;
      const k = size / Math.max(w, h);
      ctx.save();
      ctx.translate(x, y);
      ctx.fillStyle = 'rgba(0,0,0,0.45)';
      ctx.fillRect(-6, -6, w * k + 12, h * k + 12);
      ctx.beginPath();
      this.pts.forEach(([px, py], i) => {
        const mx = (px - b.minX) * k, my = (py - b.minY) * k;
        i ? ctx.lineTo(mx, my) : ctx.moveTo(mx, my);
      });
      ctx.closePath();
      ctx.strokeStyle = 'rgba(255,255,255,0.8)'; ctx.lineWidth = 3; ctx.stroke();
      cars.forEach(c => {
        ctx.fillStyle = c.isPlayer ? '#fff' : c.look.paint;
        ctx.beginPath();
        ctx.arc((c.x - b.minX) * k, (c.y - b.minY) * k, c.isPlayer ? 5 : 3.5, 0, Math.PI * 2);
        ctx.fill();
        if (c.isPlayer) { ctx.strokeStyle = '#000'; ctx.lineWidth = 1.5; ctx.stroke(); }
      });
      ctx.restore();
    }
  }

  root.Track = Track;
})(typeof window !== 'undefined' ? window : globalThis);
