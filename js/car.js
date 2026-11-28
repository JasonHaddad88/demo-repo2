/* Car physics, AI driver and car rendering (shared by races and the garage preview). */
(function (root) {
  'use strict';
  const D = root.GameData, P = root.Profile;

  const clamp = (v, a, b) => Math.max(a, Math.min(b, v));
  const wrapAngle = a => { while (a > Math.PI) a -= 2 * Math.PI; while (a < -Math.PI) a += 2 * Math.PI; return a; };

  function shade(hex, amt) {
    let h = String(hex || '#888888').replace('#', '');
    if (h.length === 3) h = h.split('').map(c => c + c).join('');
    const n = parseInt(h, 16) || 0;
    const f = v => clamp(Math.round(amt >= 0 ? v + (255 - v) * amt : v * (1 + amt)), 0, 255);
    const r = f((n >> 16) & 255), g = f((n >> 8) & 255), b = f(n & 255);
    return '#' + ((1 << 24) | (r << 16) | (g << 8) | b).toString(16).slice(1);
  }

  function rrect(ctx, x, y, w, h, r) {
    r = Math.min(r, w / 2, h / 2);
    ctx.beginPath();
    ctx.moveTo(x + r, y);
    ctx.arcTo(x + w, y, x + w, y + h, r);
    ctx.arcTo(x + w, y + h, x, y + h, r);
    ctx.arcTo(x, y + h, x, y, r);
    ctx.arcTo(x, y, x + w, y, r);
    ctx.closePath();
  }

  function bodyPath(ctx, shape, L, W) {
    const x = -L / 2, y = -W / 2;
    switch (shape) {
      case 'muscle': rrect(ctx, x, y, L, W, 5); break;
      case 'buggy': rrect(ctx, x + L * 0.08, y + W * 0.12, L * 0.84, W * 0.76, 8); break;
      case 'proto':
        ctx.beginPath();
        ctx.moveTo(L / 2, -W * 0.18);
        ctx.quadraticCurveTo(L / 2 + 2, 0, L / 2, W * 0.18);
        ctx.lineTo(L * 0.2, W / 2);
        ctx.lineTo(-L / 2 + 3, W / 2);
        ctx.lineTo(-L / 2, W / 2 - 3);
        ctx.lineTo(-L / 2, -W / 2 + 3);
        ctx.lineTo(-L / 2 + 3, -W / 2);
        ctx.lineTo(L * 0.2, -W / 2);
        ctx.closePath();
        break;
      default: rrect(ctx, x, y, L, W, 8);
    }
  }

  function paintFill(ctx, look, L, W) {
    const c = look.paint;
    switch (look.finish) {
      case 'matte': return shade(c, -0.12);
      case 'metallic': {
        const g = ctx.createLinearGradient(0, -W / 2, 0, W / 2);
        g.addColorStop(0, shade(c, 0.35)); g.addColorStop(0.45, c); g.addColorStop(1, shade(c, -0.35));
        return g;
      }
      case 'chrome': {
        const g = ctx.createLinearGradient(-L / 2, -W / 2, L / 2, W / 2);
        g.addColorStop(0, '#ffffff'); g.addColorStop(0.25, shade(c, 0.5)); g.addColorStop(0.5, shade(c, -0.45));
        g.addColorStop(0.7, shade(c, 0.6)); g.addColorStop(1, '#f5f5f5');
        return g;
      }
      default: return c;
    }
  }

  function drawLivery(ctx, look, shape, L, W) {
    const c2 = look.paint2;
    ctx.fillStyle = c2;
    switch (look.livery) {
      case 'stripes': ctx.fillRect(-L / 2, -W * 0.2, L, W * 0.13); ctx.fillRect(-L / 2, W * 0.07, L, W * 0.13); break;
      case 'side': ctx.fillRect(-L / 2, -W / 2 + 2, L, W * 0.12); ctx.fillRect(-L / 2, W / 2 - 2 - W * 0.12, L, W * 0.12); break;
      case 'split': ctx.fillRect(-L / 2, -W / 2, L * 0.45, W); break;
      case 'checker': {
        const s = W / 6;
        for (let i = 0; i < 4; i++) for (let j = 0; j < 6; j++)
          if ((i + j) % 2 === 0) ctx.fillRect(-L / 2 + i * s, -W / 2 + j * s, s, s);
        break;
      }
      case 'flames': {
        const tongue = (y0, dir) => {
          ctx.beginPath();
          ctx.moveTo(L / 2, y0);
          for (let k = 0; k < 4; k++) {
            const x = L / 2 - (k + 1) * L * 0.14;
            ctx.quadraticCurveTo(x + L * 0.07, y0 + dir * W * 0.32, x, y0 + dir * (k % 2 ? W * 0.12 : W * 0.24));
          }
          ctx.lineTo(L / 2 - L * 0.6, y0);
          ctx.closePath();
          ctx.fill();
        };
        ctx.fillStyle = '#ff9f1c'; tongue(-W / 2, 1); tongue(W / 2, -1);
        ctx.fillStyle = c2; ctx.save(); ctx.scale(0.8, 0.75); tongue(-W / 2 / 0.75, 1); tongue(W / 2 / 0.75, -1); ctx.restore();
        break;
      }
    }
  }

  /**
   * Draw a car centred on the origin facing +x.
   * opts: { steer, braking, nitro, time }
   */
  function drawCar(ctx, spec, look, opts) {
    opts = opts || {};
    const L = spec.len, W = spec.wid, shape = spec.shape;
    const t = opts.time || 0;

    // Underglow.
    if (look.glow && look.glow !== 'none') {
      const g = ctx.createRadialGradient(0, 0, W * 0.2, 0, 0, L * 0.9);
      const pulse = 0.55 + 0.15 * Math.sin(t * 4);
      g.addColorStop(0, look.glow); g.addColorStop(1, 'rgba(0,0,0,0)');
      ctx.globalAlpha = pulse; ctx.fillStyle = g;
      ctx.beginPath(); ctx.ellipse(0, 0, L * 0.9, W * 1.1, 0, 0, Math.PI * 2); ctx.fill();
      ctx.globalAlpha = 1;
    }
    // Shadow.
    ctx.fillStyle = 'rgba(0,0,0,0.35)';
    ctx.beginPath(); ctx.ellipse(3, 4, L * 0.55, W * 0.6, 0, 0, Math.PI * 2); ctx.fill();

    // Nitro flame.
    if (opts.nitro) {
      const fl = L * (0.35 + 0.15 * Math.sin(t * 50));
      const g = ctx.createLinearGradient(-L / 2, 0, -L / 2 - fl, 0);
      g.addColorStop(0, '#ffffff'); g.addColorStop(0.3, '#3ad1ff'); g.addColorStop(1, 'rgba(80,80,255,0)');
      ctx.fillStyle = g;
      ctx.beginPath(); ctx.moveTo(-L / 2, -W * 0.2); ctx.lineTo(-L / 2 - fl, 0); ctx.lineTo(-L / 2, W * 0.2); ctx.fill();
    }

    // Wheels.
    const wheelOut = shape === 'buggy' ? W * 0.16 : 0;
    const wl = L * 0.22, ww = W * 0.22;
    const wheels = [[L * 0.3, -1], [L * 0.3, 1], [-L * 0.3, -1], [-L * 0.3, 1]];
    wheels.forEach(([wx, side], i) => {
      ctx.save();
      ctx.translate(wx, side * (W / 2 - ww * 0.35 + wheelOut));
      if (i < 2 && opts.steer) ctx.rotate(opts.steer * 0.45);
      ctx.fillStyle = '#111';
      rrect(ctx, -wl / 2, -ww / 2, wl, ww, 2); ctx.fill();
      ctx.fillStyle = look.rims;
      ctx.fillRect(-wl * 0.22, -ww * 0.3, wl * 0.44, ww * 0.6);
      ctx.restore();
    });

    // Body.
    ctx.save();
    bodyPath(ctx, shape, L, W);
    ctx.fillStyle = paintFill(ctx, look, L, W);
    ctx.fill();
    ctx.clip();
    drawLivery(ctx, look, shape, L, W);
    if (look.finish === 'gloss' || look.finish === 'metallic') {
      ctx.fillStyle = 'rgba(255,255,255,0.22)';
      ctx.fillRect(-L / 2, -W / 2, L, W * 0.22);
    }
    ctx.restore();
    ctx.strokeStyle = 'rgba(0,0,0,0.55)'; ctx.lineWidth = 1.2;
    bodyPath(ctx, shape, L, W); ctx.stroke();

    // Shape details.
    if (shape === 'muscle') {
      ctx.fillStyle = 'rgba(0,0,0,0.5)';
      rrect(ctx, L * 0.2, -W * 0.12, L * 0.16, W * 0.24, 2); ctx.fill();
    }

    // Cabin.
    const cabX = shape === 'proto' ? -L * 0.05 : -L * 0.18;
    const cabL = shape === 'proto' ? L * 0.3 : L * 0.42;
    const cabW = shape === 'proto' ? W * 0.5 : W * 0.72;
    ctx.fillStyle = '#142030';
    rrect(ctx, cabX, -cabW / 2, cabL, cabW, 5); ctx.fill();
    ctx.fillStyle = 'rgba(160,210,255,0.35)';
    rrect(ctx, cabX + cabL * 0.62, -cabW / 2 + 2, cabL * 0.3, cabW - 4, 3); ctx.fill();
    if (shape === 'buggy') {
      ctx.strokeStyle = '#2b2b2b'; ctx.lineWidth = 2;
      ctx.strokeRect(cabX - 2, -cabW / 2 - 1, cabL + 4, cabW + 2);
    }

    // Number roundel on the hood.
    if (look.number != null && L >= 36) {
      const nx = L * 0.3, r = W * 0.2;
      ctx.fillStyle = '#fff';
      ctx.beginPath(); ctx.arc(nx, 0, r, 0, Math.PI * 2); ctx.fill();
      ctx.fillStyle = '#111';
      ctx.font = 'bold ' + Math.round(r * 1.25) + 'px system-ui, sans-serif';
      ctx.textAlign = 'center'; ctx.textBaseline = 'middle';
      ctx.save(); ctx.translate(nx, 0); ctx.rotate(Math.PI / 2);
      ctx.fillText(String(look.number), 0, 0.5);
      ctx.restore();
    }

    // Lights.
    ctx.fillStyle = '#fff6c8';
    ctx.fillRect(L / 2 - 3, -W / 2 + 2, 3, W * 0.18);
    ctx.fillRect(L / 2 - 3, W / 2 - 2 - W * 0.18, 3, W * 0.18);
    ctx.fillStyle = opts.braking ? '#ff2020' : '#8a1010';
    if (opts.braking) { ctx.shadowColor = '#ff2020'; ctx.shadowBlur = 10; }
    ctx.fillRect(-L / 2, -W / 2 + 2, 3, W * 0.18);
    ctx.fillRect(-L / 2, W / 2 - 2 - W * 0.18, 3, W * 0.18);
    ctx.shadowBlur = 0;

    // Spoiler.
    const sp = look.spoiler;
    if (sp === 'lip') {
      ctx.fillStyle = shade(look.paint, -0.4);
      ctx.fillRect(-L / 2 + 1, -W / 2 + 2, 3, W - 4);
    } else if (sp === 'ducktail') {
      ctx.fillStyle = shade(look.paint, -0.25);
      ctx.beginPath();
      ctx.moveTo(-L / 2 + 8, -W / 2 + 2); ctx.lineTo(-L / 2 - 2, -W / 2 + 4);
      ctx.lineTo(-L / 2 - 2, W / 2 - 4); ctx.lineTo(-L / 2 + 8, W / 2 - 2); ctx.closePath(); ctx.fill();
    } else if (sp === 'gt') {
      ctx.fillStyle = '#222';
      ctx.fillRect(-L / 2 + 4, -W * 0.3, 3, 2); ctx.fillRect(-L / 2 + 4, W * 0.3 - 2, 3, 2);
      ctx.fillStyle = look.paint2;
      rrect(ctx, -L / 2 - 4, -W / 2 - 3, 7, W + 6, 2); ctx.fill();
      ctx.strokeStyle = '#111'; ctx.lineWidth = 1; ctx.stroke();
    }
  }

  // ------------------------------------------------------------------ Car

  let nextId = 1;

  class Car {
    constructor(o) {
      this.id = nextId++;
      this.carId = o.carId;
      this.spec = D.car(o.carId);
      this.cfg = o.cfg;
      this.look = o.cfg.look;
      this.name = o.name || this.spec.name;
      this.isPlayer = !!o.isPlayer;
      this.stats = P.computeStats(o.carId, o.cfg);
      this.len = this.spec.len * this.stats.scale;
      this.wid = this.spec.wid * this.stats.scale;
      this.radius = this.len * 0.42;
      this.x = o.slot.x; this.y = o.slot.y; this.angle = o.slot.angle;
      this.vx = 0; this.vy = 0;
      this.trackIdx = o.slot.index; this.lastIdx = o.slot.index;
      this.lap = 0; this.passedHalf = true; this.finished = false; this.finishTime = 0;
      this.lapStart = 0; this.lapTimes = []; this.bestLap = Infinity;
      this.nitro = this.stats.nitroCap; this.nitroOn = false;
      this.steerSm = 0; this.braking = false; this.offroad = false; this.slip = 0;
      // AI
      this.skill = o.skill || 1;
      this.aiOffset = o.aiOffset || 0;
      this.stuckT = 0; this.reverseT = 0;
    }

    get speed() { return Math.cos(this.angle) * this.vx + Math.sin(this.angle) * this.vy; }
    get kmh() { return Math.abs(this.speed) * 0.5; }

    progress(count) { return this.lap * count + this.trackIdx; }

    update(dt, input, track, now) {
      const s = this.stats;
      const fx = Math.cos(this.angle), fy = Math.sin(this.angle);
      let vF = this.vx * fx + this.vy * fy;
      let vR = -this.vx * fy + this.vy * fx;

      const near = track.nearest(this.x, this.y, this.trackIdx);
      this.lastIdx = this.trackIdx;
      this.trackIdx = near.index;
      this.offroad = near.dist > track.width / 2 + 4;
      const offK = this.offroad ? Math.min(1, 0.5 * s.offroad) : 1;

      // Nitro.
      const wantsNitro = input.nitro && input.throttle > 0;
      this.nitroOn = wantsNitro && (s.infiniteNitro || this.nitro > 0);
      if (this.nitroOn && !s.infiniteNitro) this.nitro = Math.max(0, this.nitro - dt);
      if (!wantsNitro) this.nitro = Math.min(s.nitroCap, this.nitro + dt * 0.08);
      const np = s.nitroPower;
      const top = s.topSpeed * offK * (this.nitroOn ? 1 + 0.25 * np : 1);
      const acc = s.accel * (this.nitroOn ? 1 + 0.6 * np : 1) * (this.offroad ? 0.7 : 1);

      if (input.throttle > 0) vF += acc * input.throttle * dt * (vF < 0 ? 2 : 1);
      this.braking = false;
      if (input.brake > 0) {
        if (vF > 8) { vF = Math.max(0, vF - s.brake * input.brake * dt); this.braking = true; }
        else vF = Math.max(-top * 0.3, vF - s.accel * 0.6 * input.brake * dt);
      }
      if (vF > top) vF -= (vF - top) * Math.min(1, 2.5 * dt);
      vF -= vF * 0.22 * dt;
      if (!input.throttle && !input.brake) vF -= vF * 0.45 * dt;
      if (input.handbrake) vF -= vF * 0.9 * dt;

      const gripRate = s.grip * (1 - 0.6 * s.drift) * (input.handbrake ? 0.12 : 1) * (this.offroad ? 0.65 : 1);
      vR *= Math.exp(-gripRate * dt);
      this.slip = Math.abs(vR);

      this.vx = fx * vF - fy * vR;
      this.vy = fy * vF + fx * vR;

      // Steering (applied after, so slip builds up naturally next frame).
      this.steerSm += (input.steer - this.steerSm) * Math.min(1, dt * 12);
      const speedK = clamp(vF / 140, -1, 1);
      const highK = 1 / (1 + Math.abs(vF) / 1100);
      this.angle = wrapAngle(this.angle + this.steerSm * s.steer * speedK * highK * dt * (input.handbrake ? 1.35 : 1));

      this.x += this.vx * dt;
      this.y += this.vy * dt;
      const b = track.bounds;
      if (this.x < b.minX) { this.x = b.minX; this.vx = Math.abs(this.vx) * 0.3; }
      if (this.x > b.maxX) { this.x = b.maxX; this.vx = -Math.abs(this.vx) * 0.3; }
      if (this.y < b.minY) { this.y = b.minY; this.vy = Math.abs(this.vy) * 0.3; }
      if (this.y > b.maxY) { this.y = b.maxY; this.vy = -Math.abs(this.vy) * 0.3; }

      this.updateLaps(track, now);
    }

    updateLaps(track, now) {
      const n = track.count, prev = this.lastIdx, cur = this.trackIdx;
      if (cur > n * 0.4 && cur < n * 0.6) this.passedHalf = true;
      if (prev > n * 0.75 && cur < n * 0.25 && this.passedHalf) {
        this.passedHalf = false;
        if (this.lap > 0) {
          const lt = now - this.lapStart;
          this.lapTimes.push(lt);
          this.bestLap = Math.min(this.bestLap, lt);
        }
        this.lap++;
        this.lapStart = now;
        this.justCrossed = true;
      } else if (prev < n * 0.25 && cur > n * 0.75 && this.lap > 0) {
        // Reversed back over the line: undo so you can't farm laps.
        this.lap--;
        this.passedHalf = true;
      }
    }

    /** Simple racing-line follower. */
    aiInput(track, dt) {
      const sp = this.speed;
      const look = 7 + Math.floor(Math.abs(sp) / 28);
      const ti = (this.trackIdx + look) % track.count;
      const p = track.point(ti), a = track.dir[ti];
      const off = this.aiOffset * track.width * 0.28;
      const tx = p[0] - Math.sin(a) * off, ty = p[1] + Math.cos(a) * off;
      const diff = wrapAngle(Math.atan2(ty - this.y, tx - this.x) - this.angle);
      const curv = Math.abs(track.curvature((this.trackIdx + 4) % track.count, 16 + Math.floor(Math.abs(sp) / 22)));
      const maxSpeed = this.stats.topSpeed * clamp(1.12 - curv * 0.95, 0.38, 1) * (0.82 + 0.18 * this.skill);

      const input = { throttle: 0, brake: 0, steer: clamp(diff * 2.6, -1, 1), handbrake: false, nitro: false };
      if (sp < maxSpeed) input.throttle = 1;
      else if (sp > maxSpeed + 35) input.brake = 1;
      input.nitro = curv < 0.12 && this.skill > 0.7 && this.nitro > this.stats.nitroCap * 0.3;

      // Unstick: if crawling for a while, reverse out.
      if (this.reverseT > 0) {
        this.reverseT -= dt;
        return { throttle: 0, brake: 1, steer: -input.steer, handbrake: false, nitro: false };
      }
      if (Math.abs(sp) < 25) this.stuckT += dt; else this.stuckT = 0;
      if (this.stuckT > 1.4) { this.stuckT = 0; this.reverseT = 0.9; }
      return input;
    }

    draw(ctx, now) {
      ctx.save();
      ctx.translate(this.x, this.y);
      ctx.rotate(this.angle);
      const s = this.stats.scale;
      if (s !== 1) ctx.scale(s, s);
      drawCar(ctx, this.spec, this.look, { steer: this.steerSm, braking: this.braking, nitro: this.nitroOn, time: now });
      ctx.restore();
    }
  }

  root.CarKit = { Car, drawCar, shade, clamp, wrapAngle };
})(typeof window !== 'undefined' ? window : globalThis);
