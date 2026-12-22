function lotY(y) {
  return y + CONST.HUD_H;
}

function drawGame(ctx, game, now) {
  ctx.clearRect(0, 0, CONST.CANVAS_W, CONST.CANVAS_H);
  ctx.fillStyle = "#12151a";
  ctx.fillRect(0, 0, CONST.CANVAS_W, CONST.CANVAS_H);

  if (game.screen === "title") {
    drawTitle(ctx, game);
    return;
  }

  drawLot(ctx, game, now);
  drawHud(ctx, game, now);

  if (game.screen === "shift") {
    if (game.countdown > 0) drawCountdown(ctx, game);
    if (game.banner) drawBanner(ctx, game.banner);
    if (game.paused) drawPause(ctx, game);
    if (game.stick && game.stick.active) drawStick(ctx, game.stick);
    drawPauseButton(ctx);
  }

  if (game.screen === "results") drawResults(ctx, game);
}

function drawTitle(ctx, game) {
  ctx.fillStyle = "#1a2220";
  ctx.fillRect(0, 0, CONST.CANVAS_W, CONST.CANVAS_H);
  drawLogo(ctx, CONST.CANVAS_W / 2, 150, 1.4);
  ctx.fillStyle = CONST.COLOR_UI;
  ctx.textAlign = "center";
  ctx.font = "bold 48px Trebuchet MS, sans-serif";
  ctx.fillText("Salty Mall Rats: Night Shift", CONST.CANVAS_W / 2, 280);
  ctx.font = "28px Trebuchet MS, sans-serif";
  ctx.fillText("Best: " + game.best, CONST.CANVAS_W / 2, 330);

  const btn = titleStartRect();
  roundRect(ctx, btn.x, btn.y, btn.w, btn.h, 8);
  ctx.fillStyle = CONST.COLOR_PLOW;
  ctx.fill();
  ctx.fillStyle = CONST.COLOR_UI;
  ctx.font = "bold 28px Trebuchet MS, sans-serif";
  ctx.fillText("Start", CONST.CANVAS_W / 2, btn.y + 40);

  ctx.font = "18px Trebuchet MS, sans-serif";
  ctx.fillStyle = "#d5d0c6";
  const hint = game.touchMode
    ? "Left stick drives  ·  Pause button  ·  Clear the lot before opening"
    : "WASD / arrows drive  ·  P pause  ·  M mute  ·  Enter starts";
  ctx.fillText(hint, CONST.CANVAS_W / 2, 520);
  ctx.font = "16px Trebuchet MS, sans-serif";
  ctx.fillText("Clear the fire lane and entrances. Pile snow in the yellow zones.", CONST.CANVAS_W / 2, 556);
}

function titleStartRect() {
  return { x: CONST.CANVAS_W / 2 - 90, y: 380, w: 180, h: 56 };
}

function drawLogo(ctx, x, y, scale) {
  ctx.save();
  ctx.translate(x, y);
  ctx.scale(scale, scale);
  ctx.fillStyle = "#d9dee4";
  ctx.strokeStyle = "#2a3036";
  ctx.lineWidth = 3;
  roundRect(ctx, -28, -36, 56, 70, 10);
  ctx.fill();
  ctx.stroke();
  ctx.fillStyle = "#c5ced6";
  ctx.fillRect(-16, -48, 32, 14);
  ctx.fillStyle = "#8AA0B2";
  ctx.beginPath();
  ctx.arc(-8, -42, 2, 0, Math.PI * 2);
  ctx.arc(0, -42, 2, 0, Math.PI * 2);
  ctx.arc(8, -42, 2, 0, Math.PI * 2);
  ctx.fill();
  drawRat(ctx, -10, 4, 1);
  drawRat(ctx, 12, 8, -1);
  ctx.restore();
}

function drawRat(ctx, x, y, dir) {
  ctx.save();
  ctx.translate(x, y);
  ctx.scale(dir, 1);
  ctx.fillStyle = "#6b5344";
  ctx.beginPath();
  ctx.ellipse(0, 0, 10, 7, 0, 0, Math.PI * 2);
  ctx.fill();
  ctx.beginPath();
  ctx.arc(8, -3, 5, 0, Math.PI * 2);
  ctx.fill();
  ctx.fillStyle = "#c9a08a";
  ctx.beginPath();
  ctx.arc(6, -8, 3, 0, Math.PI * 2);
  ctx.fill();
  ctx.strokeStyle = "#6b5344";
  ctx.beginPath();
  ctx.moveTo(-10, 2);
  ctx.quadraticCurveTo(-18, 8, -14, 14);
  ctx.stroke();
  ctx.restore();
}

function drawLot(ctx, game, now) {
  const lot = game.lot;
  ctx.save();
  ctx.translate(0, CONST.HUD_H);

  for (let r = 0; r < CONST.ROWS; r++) {
    for (let c = 0; c < CONST.COLS; c++) {
      drawTile(ctx, lot, c, r, now);
    }
  }

  drawParkingLines(ctx);
  drawZoneBorders(ctx);
  drawLamps(ctx);
  drawExitSigns(ctx, game);
  drawMallSign(ctx);

  if (game.truck && game.truck.active) drawTruck(ctx, game.truck);
  if (game.plow) drawPlow(ctx, game.plow);

  for (let i = 0; i < game.particles.length; i++) {
    const p = game.particles[i];
    ctx.fillStyle = "rgba(232,241,247," + Math.max(0, p.life * 3) + ")";
    ctx.fillRect(p.x - 2, p.y - 2, 4, 4);
  }

  ctx.restore();
}

function drawTile(ctx, lot, c, r, now) {
  const tile = lot.tiles[r][c];
  const d = lot.depth[r][c];
  const x = c * CONST.TILE;
  const y = r * CONST.TILE;

  if (tile.kind === "mall") {
    ctx.fillStyle = CONST.COLOR_MALL;
    ctx.fillRect(x, y, CONST.TILE, CONST.TILE);
    if (r === 1 && c % 2 === 0) {
      ctx.fillStyle = CONST.COLOR_WINDOW;
      ctx.fillRect(x + 8, y + 8, 16, 14);
    }
    return;
  }
  if (tile.kind === "street") {
    ctx.fillStyle = "#1c2128";
    ctx.fillRect(x, y, CONST.TILE, CONST.TILE);
    ctx.fillStyle = "#3a414a";
    ctx.fillRect(x, y + 14, CONST.TILE, 3);
    return;
  }
  if (tile.kind === "curb") {
    ctx.fillStyle = "#3a4148";
    ctx.fillRect(x, y, CONST.TILE, CONST.TILE);
    return;
  }
  if (tile.kind === "pole") {
    ctx.fillStyle = CONST.COLOR_ASPHALT;
    ctx.fillRect(x, y, CONST.TILE, CONST.TILE);
    ctx.fillStyle = "#6a7178";
    ctx.beginPath();
    ctx.arc(x + 16, y + 16, 6, 0, Math.PI * 2);
    ctx.fill();
    ctx.fillStyle = CONST.COLOR_LAMP;
    ctx.beginPath();
    ctx.arc(x + 16, y + 16, 3, 0, Math.PI * 2);
    ctx.fill();
    return;
  }

  ctx.fillStyle = CONST.COLOR_ASPHALT;
  ctx.fillRect(x, y, CONST.TILE, CONST.TILE);

  if (tile.fireLane && d < 2) {
    ctx.fillStyle = "rgba(194,59,59,0.55)";
    ctx.fillRect(x, y, CONST.TILE, CONST.TILE);
  }
  if (tile.kind === "entrance" || tile.kind === "dock") {
    ctx.fillStyle = tile.kind === "dock" ? "rgba(180,140,90,0.25)" : "rgba(120,190,190,0.22)";
    ctx.fillRect(x, y, CONST.TILE, CONST.TILE);
  }
  if (tile.sidewalk) {
    ctx.fillStyle = "#4a5248";
    ctx.fillRect(x, y, CONST.TILE, CONST.TILE);
  }
  if (tile.truckLane) {
    ctx.strokeStyle = "rgba(224,180,58,0.45)";
    ctx.setLineDash([4, 4]);
    ctx.strokeRect(x + 2, y + 2, CONST.TILE - 4, CONST.TILE - 4);
    ctx.setLineDash([]);
  }

  drawSnow(ctx, x, y, d, tile);

  if (tile.crosswalk) {
    const buried = d >= CONST.DEPTH_BURIED;
    if (!buried) {
      ctx.fillStyle = "#dfe6ea";
      for (let i = 0; i < 3; i++) {
        ctx.fillRect(x + 6, y + 5 + i * 9, CONST.TILE - 12, 4);
      }
    } else {
      const pulse = 0.45 + 0.4 * Math.sin(now / 180);
      ctx.strokeStyle = "rgba(220,50,50," + pulse + ")";
      ctx.lineWidth = 3;
      ctx.strokeRect(x + 2, y + 2, CONST.TILE - 4, CONST.TILE - 4);
    }
  }
}

function drawSnow(ctx, x, y, d, tile) {
  if (d <= 0) return;
  if (d === 1) {
    ctx.fillStyle = "rgba(232,241,247,0.45)";
    ctx.fillRect(x, y, CONST.TILE, CONST.TILE);
    ctx.strokeStyle = "rgba(80,90,100,0.45)";
    ctx.beginPath();
    ctx.moveTo(x + 8, y + 6);
    ctx.lineTo(x + 8, y + 26);
    ctx.moveTo(x + 22, y + 6);
    ctx.lineTo(x + 22, y + 26);
    ctx.stroke();
    return;
  }
  if (d === 2) {
    ctx.fillStyle = CONST.COLOR_SNOW;
    ctx.fillRect(x, y, CONST.TILE, CONST.TILE);
    return;
  }
  if (d === 3) {
    ctx.fillStyle = CONST.COLOR_SNOW;
    ctx.fillRect(x + 2, y + 1, CONST.TILE - 4, CONST.TILE - 3);
    ctx.fillStyle = CONST.COLOR_BERM_EDGE;
    ctx.fillRect(x + 2, y + CONST.TILE - 7, CONST.TILE - 4, 5);
    ctx.strokeStyle = "#6f8798";
    ctx.lineWidth = 2;
    ctx.strokeRect(x + 2, y + 1, CONST.TILE - 4, CONST.TILE - 3);
    return;
  }
  ctx.fillStyle = d >= 5 ? "#f7fbfe" : "#eef5fa";
  ctx.fillRect(x + 1, y + 1, CONST.TILE - 2, CONST.TILE - 2);
  ctx.strokeStyle = d >= 4 ? "#5d7384" : CONST.COLOR_BERM_EDGE;
  ctx.lineWidth = d >= 5 ? 4 : 3;
  ctx.strokeRect(x + 2, y + 2, CONST.TILE - 4, CONST.TILE - 4);
  ctx.fillStyle = "#ffffff";
  ctx.fillRect(x + 8, y + 7, CONST.TILE - 16, 8);
  if (d >= 5) {
    ctx.fillStyle = CONST.COLOR_ZONE;
    ctx.fillRect(x + 12, y + 18, 8, 6);
  }
}

function drawParkingLines(ctx) {
  // Diagram stall lines: 2×2 tile stalls. West cols 6–15, east cols 24–33, rows 8–11.
  // Cols 16–23 stay clear as the center aisle. Decoration only.
  const t = CONST.TILE;
  ctx.strokeStyle = "rgba(210,214,218,0.28)";
  ctx.lineWidth = 1;
  ctx.beginPath();
  const horizontals = [
    [6, 16, 8],
    [6, 16, 10],
    [6, 16, 12],
    [24, 34, 8],
    [24, 34, 10],
    [24, 34, 12],
  ];
  for (let i = 0; i < horizontals.length; i++) {
    const x0 = horizontals[i][0];
    const x1 = horizontals[i][1];
    const y = horizontals[i][2];
    ctx.moveTo(x0 * t, y * t);
    ctx.lineTo(x1 * t, y * t);
  }
  for (let x = 6; x <= 16; x += 2) {
    ctx.moveTo(x * t, 8 * t);
    ctx.lineTo(x * t, 12 * t);
  }
  for (let x = 24; x <= 34; x += 2) {
    ctx.moveTo(x * t, 8 * t);
    ctx.lineTo(x * t, 12 * t);
  }
  ctx.stroke();
}

function drawZoneBorders(ctx) {
  ctx.strokeStyle = CONST.COLOR_ZONE;
  ctx.lineWidth = 3;
  ctx.setLineDash([8, 6]);
  ctx.strokeRect(1 * CONST.TILE + 2, 8 * CONST.TILE + 2, 4 * CONST.TILE - 4, 5 * CONST.TILE - 4);
  ctx.strokeRect(30 * CONST.TILE + 2, 8 * CONST.TILE + 2, 4 * CONST.TILE - 4, 4 * CONST.TILE - 4);
  ctx.setLineDash([]);
  ctx.fillStyle = CONST.COLOR_ZONE;
  ctx.font = "bold 12px Trebuchet MS, sans-serif";
  ctx.textAlign = "center";
  ctx.fillText("SNOW ZONE A", 3 * CONST.TILE, 10.6 * CONST.TILE);
  ctx.fillText("SNOW ZONE B", 32 * CONST.TILE, 10.1 * CONST.TILE);
}

function drawLamps(ctx) {
  const poles = [
    [10, 7],
    [29, 7],
    [10, 13],
    [29, 13],
  ];
  for (let i = 0; i < poles.length; i++) {
    const x = poles[i][0] * CONST.TILE + 16;
    const y = poles[i][1] * CONST.TILE + 16;
    const g = ctx.createRadialGradient(x, y, 4, x, y, 70);
    g.addColorStop(0, "rgba(240,180,90,0.20)");
    g.addColorStop(1, "rgba(240,180,90,0)");
    ctx.fillStyle = g;
    ctx.beginPath();
    ctx.arc(x, y, 70, 0, Math.PI * 2);
    ctx.fill();
  }
}

function drawExitSigns(ctx, game) {
  function sign(x, y, open, label) {
    ctx.fillStyle = open ? "#2f9e57" : "#c23b3b";
    ctx.fillRect(x, y, 52, 16);
    ctx.fillStyle = "#fff";
    ctx.font = "bold 10px Trebuchet MS, sans-serif";
    ctx.textAlign = "center";
    ctx.fillText(label, x + 26, y + 12);
  }
  sign(4, 16 * CONST.TILE + 4, !exitBlocked(game, "west"), "WEST");
  sign(37 * CONST.TILE - 20, 16 * CONST.TILE + 4, !exitBlocked(game, "east"), "EAST");
  sign(18 * CONST.TILE + 38, 18 * CONST.TILE - 18, !exitBlocked(game, "south"), "SOUTH");
}

function drawMallSign(ctx) {
  ctx.fillStyle = CONST.COLOR_UI;
  ctx.font = "bold 22px Trebuchet MS, sans-serif";
  ctx.textAlign = "center";
  ctx.fillText("SALTY MALL", CONST.CANVAS_W / 2, 28);
}

function drawPlow(ctx, plow) {
  ctx.save();
  ctx.translate(plow.x, plow.y);
  ctx.rotate(plow.facing);
  ctx.fillStyle = CONST.COLOR_PLOW;
  ctx.strokeStyle = "#2a1a10";
  ctx.lineWidth = 2;
  roundRect(ctx, -CONST.PLOW_BODY_W / 2, -CONST.PLOW_BODY_L / 2, CONST.PLOW_BODY_W, CONST.PLOW_BODY_L, 4);
  ctx.fill();
  ctx.stroke();
  ctx.fillStyle = "#2a3036";
  ctx.fillRect(-8, -6, 16, 12);
  drawLogo(ctx, 0, 6, 0.22);
  ctx.fillStyle = CONST.COLOR_BLADE;
  ctx.fillRect(-CONST.BLADE_WIDTH_TILES * CONST.TILE * 0.5, -CONST.PLOW_BODY_L / 2 - 8, CONST.BLADE_WIDTH_TILES * CONST.TILE, 8);
  ctx.restore();
}

function drawTruck(ctx, truck) {
  const rect = truckRect(truck);
  ctx.save();
  ctx.translate(truck.x, truck.y);
  ctx.rotate(truck.facing);
  const w = CONST.TRUCK_WIDTH_TILES * CONST.TILE - 6;
  const l = CONST.TRUCK_LENGTH_TILES * CONST.TILE - 6;
  ctx.fillStyle = CONST.COLOR_TRUCK_BOX;
  ctx.strokeStyle = "#2a3036";
  ctx.lineWidth = 2;
  ctx.fillRect(-w / 2, -l / 2 + 18, w, l - 28);
  ctx.strokeRect(-w / 2, -l / 2 + 18, w, l - 28);
  ctx.fillStyle = CONST.COLOR_TRUCK_CAB;
  ctx.fillRect(-w / 2, -l / 2, w, 22);
  ctx.fillStyle = "#f3d48a";
  ctx.fillRect(-w / 2 + 6, -l / 2 + 4, 10, 6);
  ctx.fillRect(w / 2 - 16, -l / 2 + 4, 10, 6);
  if (truck.waiting) {
    ctx.fillStyle = "#c23b3b";
    ctx.font = "bold 22px Trebuchet MS, sans-serif";
    ctx.textAlign = "center";
    ctx.fillText("!", 0, -l / 2 - 8);
  }
  ctx.restore();

  if (!truck.parked) {
    ctx.fillStyle = "rgba(243,212,138,0.18)";
    ctx.beginPath();
    ctx.moveTo(rect.x, rect.y);
    ctx.lineTo(rect.x + rect.w, rect.y);
    ctx.lineTo(truck.x, truck.y - 70);
    ctx.fill();
  }
}

function drawHud(ctx, game, now) {
  ctx.fillStyle = "#171b20";
  ctx.fillRect(0, 0, CONST.CANVAS_W, CONST.HUD_H);
  ctx.fillStyle = CONST.COLOR_UI;
  ctx.textAlign = "left";
  ctx.font = "bold 22px Trebuchet MS, sans-serif";

  let timerColor = CONST.COLOR_UI;
  if (game.timeLeft < CONST.TIMER_PULSE) {
    const pulse = 0.55 + 0.45 * Math.sin(now / 120);
    timerColor = "rgba(240,180,90," + pulse + ")";
  } else if (game.timeLeft < CONST.TIMER_AMBER) {
    timerColor = "#E0B43A";
  }
  ctx.fillStyle = timerColor;
  ctx.fillText(formatTime(game.countdown > 0 ? CONST.SHIFT_SECONDS : game.timeLeft), 16, 32);

  ctx.fillStyle = CONST.COLOR_UI;
  ctx.textAlign = "center";
  ctx.fillText("Score " + game.liveScore, CONST.CANVAS_W / 2, 32);

  const obj = objectives(game);
  const items = [
    ["Fire lane", obj.fire],
    ["Entrances", obj.entrances],
    ["Crosswalks", obj.crosswalks],
    ["Exits", obj.exits],
    ["Truck", obj.truck],
  ];
  ctx.font = "13px Trebuchet MS, sans-serif";
  ctx.textAlign = "left";
  let x = 760;
  for (let i = 0; i < items.length; i++) {
    ctx.fillStyle = items[i][1] ? "#7dcea0" : "#e07a7a";
    ctx.fillText((items[i][1] ? "✓ " : "✗ ") + items[i][0], x, 30);
    x += 100;
  }
}

function formatTime(sec) {
  const s = Math.max(0, Math.ceil(sec - 1e-6));
  const m = Math.floor(s / 60);
  const r = s % 60;
  return m + ":" + (r < 10 ? "0" : "") + r;
}

function drawCountdown(ctx, game) {
  ctx.fillStyle = "rgba(10,12,16,0.35)";
  ctx.fillRect(0, CONST.HUD_H, CONST.CANVAS_W, CONST.CANVAS_H - CONST.HUD_H);
  ctx.fillStyle = CONST.COLOR_UI;
  ctx.textAlign = "center";
  ctx.font = "bold 72px Trebuchet MS, sans-serif";
  const t = game.countdown;
  let label = "PLOW!";
  if (t > 2.25) label = "3";
  else if (t > 1.5) label = "2";
  else if (t > 0.75) label = "1";
  ctx.fillText(label, CONST.CANVAS_W / 2, CONST.CANVAS_H / 2);
}

function drawBanner(ctx, text) {
  ctx.fillStyle = "rgba(194,59,59,0.9)";
  ctx.fillRect(340, 70, 600, 40);
  ctx.fillStyle = "#fff";
  ctx.font = "bold 22px Trebuchet MS, sans-serif";
  ctx.textAlign = "center";
  ctx.fillText(text, CONST.CANVAS_W / 2, 98);
}

function drawPause(ctx, game) {
  ctx.fillStyle = "rgba(8,10,14,0.72)";
  ctx.fillRect(0, 0, CONST.CANVAS_W, CONST.CANVAS_H);
  ctx.fillStyle = CONST.COLOR_UI;
  ctx.textAlign = "center";
  ctx.font = "bold 40px Trebuchet MS, sans-serif";
  ctx.fillText("Paused", CONST.CANVAS_W / 2, 200);
  const buttons = pauseButtons();
  for (let i = 0; i < buttons.length; i++) {
    const b = buttons[i];
    roundRect(ctx, b.x, b.y, b.w, b.h, 8);
    ctx.fillStyle = CONST.COLOR_PLOW;
    ctx.fill();
    ctx.fillStyle = CONST.COLOR_UI;
    ctx.font = "bold 22px Trebuchet MS, sans-serif";
    ctx.fillText(b.label === "Mute" ? (game.muted ? "Unmute" : "Mute") : b.label, b.x + b.w / 2, b.y + 32);
  }
}

function pauseButtons() {
  const w = 180;
  const h = 48;
  const x = CONST.CANVAS_W / 2 - w / 2;
  return [
    { id: "resume", label: "Resume", x: x, y: 240, w: w, h: h },
    { id: "retry", label: "Retry", x: x, y: 304, w: w, h: h },
    { id: "title", label: "Title", x: x, y: 368, w: w, h: h },
    { id: "mute", label: "Mute", x: x, y: 432, w: w, h: h },
  ];
}

function drawPauseButton(ctx) {
  const s = CONST.PAUSE_BTN;
  const x = CONST.CANVAS_W - s - 8;
  const y = CONST.HUD_H + 8;
  ctx.fillStyle = "rgba(40,46,54,0.9)";
  ctx.fillRect(x, y, s, s);
  ctx.fillStyle = CONST.COLOR_UI;
  ctx.fillRect(x + 14, y + 12, 6, 20);
  ctx.fillRect(x + 24, y + 12, 6, 20);
}

function pauseButtonRect() {
  const s = CONST.PAUSE_BTN;
  return { x: CONST.CANVAS_W - s - 8, y: CONST.HUD_H + 8, w: s, h: s };
}

function drawStick(ctx, stick) {
  ctx.strokeStyle = "rgba(244,241,234,0.45)";
  ctx.lineWidth = 3;
  ctx.beginPath();
  ctx.arc(stick.ox, stick.oy, CONST.STICK_RADIUS, 0, Math.PI * 2);
  ctx.stroke();
  ctx.fillStyle = "rgba(227,106,44,0.85)";
  ctx.beginPath();
  ctx.arc(stick.x, stick.y, 22, 0, Math.PI * 2);
  ctx.fill();
}

function drawResults(ctx, game) {
  ctx.fillStyle = "rgba(8,10,14,0.78)";
  ctx.fillRect(0, 0, CONST.CANVAS_W, CONST.CANVAS_H);
  ctx.textAlign = "center";
  ctx.fillStyle = game.resultReady ? "#7dcea0" : "#e07a7a";
  ctx.font = "bold 44px Trebuchet MS, sans-serif";
  ctx.fillText(game.resultReady ? "LOT READY" : "LOT NOT READY", CONST.CANVAS_W / 2, 70);

  const s = game.score;
  const lines = [
    ["Fire lane tiles cleared (" + s.fireTiles + ")", s.firePoints],
    ["Entrances cleared (" + s.entrances + ")", s.entrancePoints],
    ["Snow in zones (" + s.zoneUnits + ")", s.zonePoints],
    ["No crosswalk buried", s.noCrosswalkPoints],
    ["At least one exit open", s.exitOpenPoints],
    ["Truck parked at dock", s.truckDockedPoints],
    ["Buried crosswalk tiles (" + s.buriedCrosswalkTiles + ")", s.buriedCrosswalkPoints],
    ["No exit open", s.noExitPoints],
    ["Truck not docked", s.truckNotDockedPoints],
    ["Lot Ready bonus", s.lotReadyPoints],
  ];
  ctx.font = "18px Trebuchet MS, sans-serif";
  ctx.textAlign = "left";
  let y = 110;
  const shown = game.tally > 0 ? Math.floor(((CONST.RESULTS_TALLY_SECONDS - game.tally) / CONST.RESULTS_TALLY_SECONDS) * lines.length) : lines.length;
  for (let i = 0; i < lines.length; i++) {
    if (i > shown) break;
    ctx.fillStyle = CONST.COLOR_UI;
    ctx.fillText(lines[i][0], 360, y);
    ctx.textAlign = "right";
    ctx.fillText(String(lines[i][1]), 920, y);
    ctx.textAlign = "left";
    y += 26;
  }

  ctx.textAlign = "center";
  ctx.font = "bold 28px Trebuchet MS, sans-serif";
  ctx.fillStyle = CONST.COLOR_UI;
  ctx.fillText("Score: " + s.total, CONST.CANVAS_W / 2, 400);
  ctx.font = "20px Trebuchet MS, sans-serif";
  ctx.fillText("Best: " + game.best, CONST.CANVAS_W / 2, 430);
  if (game.newBest) {
    ctx.fillStyle = CONST.COLOR_ZONE;
    ctx.font = "bold 22px Trebuchet MS, sans-serif";
    ctx.fillText("NEW BEST!", CONST.CANVAS_W / 2, 458);
  }

  if (game.tally <= 0) {
    const buttons = resultButtons();
    for (let i = 0; i < buttons.length; i++) {
      const b = buttons[i];
      roundRect(ctx, b.x, b.y, b.w, b.h, 8);
      ctx.fillStyle = CONST.COLOR_PLOW;
      ctx.fill();
      ctx.fillStyle = CONST.COLOR_UI;
      ctx.font = "bold 22px Trebuchet MS, sans-serif";
      ctx.fillText(b.label, b.x + b.w / 2, b.y + 32);
    }
  }
}

function resultButtons() {
  return [
    { id: "retry", label: "Retry", x: 470, y: 500, w: 150, h: 48 },
    { id: "title", label: "Title", x: 660, y: 500, w: 150, h: 48 },
  ];
}

function roundRect(ctx, x, y, w, h, r) {
  ctx.beginPath();
  ctx.moveTo(x + r, y);
  ctx.arcTo(x + w, y, x + w, y + h, r);
  ctx.arcTo(x + w, y + h, x, y + h, r);
  ctx.arcTo(x, y + h, x, y, r);
  ctx.arcTo(x, y, x + w, y, r);
  ctx.closePath();
}

function hitRect(p, r) {
  return p.x >= r.x && p.x <= r.x + r.w && p.y >= r.y && p.y <= r.y + r.h;
}
