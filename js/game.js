/* Simulation: plow, snow, truck, scoring, shift flow. */

const DIRS = {
  up: { dx: 0, dy: -1, left: { dx: -1, dy: 0 }, right: { dx: 1, dy: 0 } },
  right: { dx: 1, dy: 0, left: { dx: 0, dy: -1 }, right: { dx: 0, dy: 1 } },
  down: { dx: 0, dy: 1, left: { dx: 1, dy: 0 }, right: { dx: -1, dy: 0 } },
  left: { dx: -1, dy: 0, left: { dx: 0, dy: 1 }, right: { dx: 0, dy: -1 } },
};

function nearestCardinal(facing) {
  let a = facing % (Math.PI * 2);
  if (a < 0) a += Math.PI * 2;
  const slice = Math.PI / 4;
  if (a < slice || a >= Math.PI * 2 - slice) return "up";
  if (a < Math.PI / 2 + slice) return "right";
  if (a < Math.PI + slice) return "down";
  if (a < Math.PI * 1.5 + slice) return "left";
  return "up";
}

function angNorm(a) {
  while (a > Math.PI) a -= Math.PI * 2;
  while (a < -Math.PI) a += Math.PI * 2;
  return a;
}

function createGame() {
  const bestInfo = loadBest();
  return {
    screen: "title",
    paused: false,
    best: bestInfo.best,
    bestMemoryOnly: bestInfo.memoryOnly,
    newBest: false,
    muted: loadMute(),
    lot: null,
    startSnow: 0,
    plow: null,
    truck: null,
    timeLeft: CONST.SHIFT_SECONDS,
    countdown: 0,
    tally: 0,
    score: emptyScore(),
    liveScore: 0,
    particles: [],
    banner: null,
    bannerTime: 0,
    inputFrozen: false,
    keys: {},
    stick: null,
    touchMode: false,
    resultReady: false,
    pushing: false,
    lastPushMoved: false,
    blockedForward: false,
  };
}

function emptyScore() {
  return {
    fireTiles: 0,
    firePoints: 0,
    entrances: 0,
    entrancePoints: 0,
    zoneUnits: 0,
    zonePoints: 0,
    noCrosswalkBuried: false,
    noCrosswalkPoints: 0,
    anyExitOpen: false,
    exitOpenPoints: 0,
    truckDocked: false,
    truckDockedPoints: 0,
    buriedCrosswalkTiles: 0,
    buriedCrosswalkPoints: 0,
    noExitOpen: false,
    noExitPoints: 0,
    truckNotDocked: false,
    truckNotDockedPoints: 0,
    lotReady: false,
    lotReadyPoints: 0,
    total: 0,
  };
}

function startShift(game) {
  game.lot = buildLot();
  game.startSnow = snowTotal(game.lot.depth);
  game.plow = {
    x: 20 * CONST.TILE,
    y: 15 * CONST.TILE,
    facing: 0,
    pushAccum: 0,
  };
  game.truck = {
    active: false,
    arrived: false,
    parked: false,
    waiting: false,
    honkTimer: 0,
    x: 20 * CONST.TILE,
    y: CONST.ROWS * CONST.TILE + 80,
    facing: 0,
    dir: "up",
    phase: 0,
    occupied: [],
  };
  game.timeLeft = CONST.SHIFT_SECONDS;
  game.countdown = CONST.COUNTDOWN_SECONDS;
  game.tally = 0;
  game.screen = "shift";
  game.paused = false;
  game.inputFrozen = false;
  game.particles = [];
  game.banner = null;
  game.bannerTime = 0;
  game.resultReady = false;
  game.newBest = false;
  game.pushing = false;
  game.blockedForward = false;
  game.score = emptyScore();
  game.liveScore = 0;
  AudioSys.stopScrape();
}

function tileAtPixel(lot, x, y) {
  const c = Math.floor(x / CONST.TILE);
  const r = Math.floor(y / CONST.TILE);
  if (!inGrid(c, r)) return null;
  return lot.tiles[r][c];
}

function depthAtPixel(lot, x, y) {
  const c = Math.floor(x / CONST.TILE);
  const r = Math.floor(y / CONST.TILE);
  if (!inGrid(c, r)) return 99;
  return lot.depth[r][c];
}

function truckRect(truck) {
  const w = CONST.TRUCK_WIDTH_TILES * CONST.TILE;
  const l = CONST.TRUCK_LENGTH_TILES * CONST.TILE;
  const horiz = truck.dir === "left" || truck.dir === "right";
  const hw = (horiz ? l : w) / 2;
  const hh = (horiz ? w : l) / 2;
  return { x: truck.x - hw, y: truck.y - hh, w: hw * 2, h: hh * 2 };
}

function rectTiles(rect) {
  const c0 = Math.floor(rect.x / CONST.TILE);
  const r0 = Math.floor(rect.y / CONST.TILE);
  const c1 = Math.floor((rect.x + rect.w - 0.01) / CONST.TILE);
  const r1 = Math.floor((rect.y + rect.h - 0.01) / CONST.TILE);
  const out = [];
  for (let r = r0; r <= r1; r++) {
    for (let c = c0; c <= c1; c++) {
      if (inGrid(c, r)) out.push({ c: c, r: r });
    }
  }
  return out;
}

function plowCorners(plow) {
  const hw = CONST.PLOW_BODY_W / 2;
  const hl = CONST.PLOW_BODY_L / 2;
  const fx = Math.sin(plow.facing);
  const fy = -Math.cos(plow.facing);
  const rx = Math.cos(plow.facing);
  const ry = Math.sin(plow.facing);
  const pts = [];
  const signs = [
    [1, 1],
    [1, -1],
    [-1, 1],
    [-1, -1],
  ];
  for (let i = 0; i < 4; i++) {
    const f = signs[i][0] * hl;
    const s = signs[i][1] * hw;
    pts.push({ x: plow.x + fx * f + rx * s, y: plow.y + fy * f + ry * s });
  }
  pts.push({ x: plow.x, y: plow.y });
  return pts;
}

function bladeSegment(plow) {
  const dir = nearestCardinal(plow.facing);
  const d = DIRS[dir];
  const cx = plow.x + d.dx * CONST.PLOW_BLADE_AHEAD;
  const cy = plow.y + d.dy * CONST.PLOW_BLADE_AHEAD;
  const half = (CONST.BLADE_WIDTH_TILES * CONST.TILE) / 2;
  if (dir === "up" || dir === "down") {
    return { a: { x: cx - half, y: cy }, b: { x: cx + half, y: cy }, dir: dir };
  }
  return { a: { x: cx, y: cy - half }, b: { x: cx, y: cy + half }, dir: dir };
}

function bladeTiles(plow) {
  const blade = bladeSegment(plow);
  const samples = [];
  for (let i = 0; i <= 8; i++) {
    const t = i / 8;
    samples.push({
      x: blade.a.x + (blade.b.x - blade.a.x) * t,
      y: blade.a.y + (blade.b.y - blade.a.y) * t,
    });
  }
  const seen = {};
  const tiles = [];
  for (let i = 0; i < samples.length; i++) {
    const c = Math.floor(samples[i].x / CONST.TILE);
    const r = Math.floor(samples[i].y / CONST.TILE);
    const key = c + "," + r;
    if (!inGrid(c, r) || seen[key]) continue;
    seen[key] = true;
    tiles.push({ c: c, r: r });
  }
  if (tiles.length > 2) {
    tiles.sort(function (a, b) {
      const ax = (a.c + 0.5) * CONST.TILE;
      const ay = (a.r + 0.5) * CONST.TILE;
      const bx = (b.c + 0.5) * CONST.TILE;
      const by = (b.r + 0.5) * CONST.TILE;
      const mx = (blade.a.x + blade.b.x) / 2;
      const my = (blade.a.y + blade.b.y) / 2;
      const da = (ax - mx) * (ax - mx) + (ay - my) * (ay - my);
      const db = (bx - mx) * (bx - mx) + (by - my) * (by - my);
      return da - db;
    });
    tiles.length = 2;
  }
  return { tiles: tiles, dir: blade.dir };
}

function truckBlocksTile(game, c, r) {
  if (!game.truck.active) return false;
  const occ = game.truck.occupied;
  for (let i = 0; i < occ.length; i++) {
    if (occ[i].c === c && occ[i].r === r) return true;
  }
  return false;
}

function canHoldSnow(game, c, r) {
  if (!inGrid(c, r)) return false;
  const tile = game.lot.tiles[r][c];
  if (!tile.holdsSnow) return false;
  if (game.truck.parked && truckBlocksTile(game, c, r)) return false;
  if (game.lot.depth[r][c] >= tile.cap) return false;
  return true;
}

function tryAddSnow(game, c, r) {
  if (!canHoldSnow(game, c, r)) return false;
  game.lot.depth[r][c] += 1;
  return true;
}

function pushUnit(game, c, r, dirName) {
  const dir = DIRS[dirName];
  const fc = c + dir.dx;
  const fr = r + dir.dy;
  const lc = fc + dir.left.dx;
  const lr = fr + dir.left.dy;
  const rc = fc + dir.right.dx;
  const rr = fr + dir.right.dy;
  if (tryAddSnow(game, fc, fr) || tryAddSnow(game, lc, lr) || tryAddSnow(game, rc, rr)) {
    game.lot.depth[r][c] -= 1;
    return true;
  }
  return false;
}

function doPushStep(game) {
  const info = bladeTiles(game.plow);
  let moved = 0;
  for (let i = 0; i < info.tiles.length; i++) {
    const t = info.tiles[i];
    const tile = game.lot.tiles[t.r][t.c];
    if (!tile.holdsSnow) continue;
    if (game.lot.depth[t.r][t.c] <= 0) continue;
    if (pushUnit(game, t.c, t.r, info.dir)) moved += 1;
  }
  game.lastPushMoved = moved > 0;
  game.pushing = moved > 0;
  if (moved > 0) spawnSpray(game);

  let stop = false;
  for (let i = 0; i < info.tiles.length; i++) {
    const t = info.tiles[i];
    if (!game.lot.tiles[t.r][t.c].holdsSnow) continue;
    if (game.lot.depth[t.r][t.c] >= CONST.DEPTH_BLOCK) stop = true;
  }
  const dir = DIRS[info.dir];
  for (let i = 0; i < info.tiles.length; i++) {
    const fc = info.tiles[i].c + dir.dx;
    const fr = info.tiles[i].r + dir.dy;
    if (!inGrid(fc, fr)) continue;
    if (game.lot.tiles[fr][fc].holdsSnow && game.lot.depth[fr][fc] >= CONST.DEPTH_BLOCK) {
      const stillBlocked = game.lot.depth[fr][fc] >= CONST.DEPTH_BLOCK;
      if (stillBlocked) stop = true;
    }
  }
  game.blockedForward = stop;
  return moved;
}

function spawnSpray(game) {
  const blade = bladeSegment(game.plow);
  for (let i = 0; i < 4; i++) {
    const t = Math.random();
    game.particles.push({
      x: blade.a.x + (blade.b.x - blade.a.x) * t,
      y: blade.a.y + (blade.b.y - blade.a.y) * t,
      vx: (Math.random() - 0.5) * 40,
      vy: (Math.random() - 0.5) * 40,
      life: 0.25 + Math.random() * 0.2,
    });
  }
}

function plowHitsSolid(game, plow) {
  const pts = plowCorners(plow);
  for (let i = 0; i < pts.length; i++) {
    const x = pts[i].x;
    const y = pts[i].y;
    if (x < 0 || y < 0 || x >= CONST.COLS * CONST.TILE || y >= CONST.ROWS * CONST.TILE) return true;
    const c = Math.floor(x / CONST.TILE);
    const r = Math.floor(y / CONST.TILE);
    if (!inGrid(c, r)) return true;
    const tile = game.lot.tiles[r][c];
    if (!tile.drivable) return true;
    if (game.lot.depth[r][c] >= CONST.DEPTH_BLOCK) return true;
    if (truckBlocksTile(game, c, r)) return true;
  }
  return false;
}

function plowOnBerm(game) {
  const pts = plowCorners(game.plow);
  for (let i = 0; i < pts.length; i++) {
    const d = depthAtPixel(game.lot, pts[i].x, pts[i].y);
    if (d >= CONST.DEPTH_SLOW && d < CONST.DEPTH_BLOCK) return true;
  }
  return false;
}

function tryMovePlow(game, nx, ny) {
  const next = { x: nx, y: ny, facing: game.plow.facing };
  if (!plowHitsSolid(game, next)) {
    game.plow.x = nx;
    game.plow.y = ny;
    return true;
  }
  const onlyX = { x: nx, y: game.plow.y, facing: game.plow.facing };
  if (!plowHitsSolid(game, onlyX)) {
    game.plow.x = nx;
    return true;
  }
  const onlyY = { x: game.plow.x, y: ny, facing: game.plow.facing };
  if (!plowHitsSolid(game, onlyY)) {
    game.plow.y = ny;
    return true;
  }
  return false;
}

function updateTruckOccupancy(game) {
  if (!game.truck.active) {
    game.truck.occupied = [];
    return;
  }
  game.truck.occupied = rectTiles(truckRect(game.truck));
}

function truckPathBlocked(game, nextTruck) {
  const tiles = rectTiles(truckRect(nextTruck));
  const plowBox = plowAABB(game.plow);
  const tRect = truckRect(nextTruck);
  if (aabbOverlap(plowBox, tRect)) return true;
  for (let i = 0; i < tiles.length; i++) {
    const c = tiles[i].c;
    const r = tiles[i].r;
    if (!inGrid(c, r)) continue;
    if (game.lot.tiles[r][c].holdsSnow && game.lot.depth[r][c] >= CONST.DEPTH_BURIED) return true;
  }
  return false;
}

function plowAABB(plow) {
  const pts = plowCorners(plow);
  let minX = pts[0].x,
    maxX = pts[0].x,
    minY = pts[0].y,
    maxY = pts[0].y;
  for (let i = 1; i < pts.length; i++) {
    if (pts[i].x < minX) minX = pts[i].x;
    if (pts[i].x > maxX) maxX = pts[i].x;
    if (pts[i].y < minY) minY = pts[i].y;
    if (pts[i].y > maxY) maxY = pts[i].y;
  }
  return { x: minX, y: minY, w: maxX - minX, h: maxY - minY };
}

function aabbOverlap(a, b) {
  return a.x < b.x + b.w && a.x + a.w > b.x && a.y < b.y + b.h && a.y + a.h > b.y;
}

function isTruckRouteTile(c, r) {
  if (inRect(c, r, 18, 21, 16, 19)) return true;
  if (inRect(c, r, 18, 38, 16, 17)) return true;
  if (inRect(c, r, 36, 38, 2, 17)) return true;
  return false;
}

function shoveBeside(game, c, r, side) {
  // Spec: left relative to travel, then right. Keep stepping sideways past
  // remaining route tiles so a depth-2 path is not raised to the truck's
  // depth-3 block. If no off-route tile can take the snow, it stays put.
  let tc = c;
  let tr = r;
  for (let i = 0; i < 6; i++) {
    if (!inGrid(tc, tr)) return false;
    const exitTile = game.lot.tiles[tr][tc].exit;
    if (!isTruckRouteTile(tc, tr) && !exitTile && tryAddSnow(game, tc, tr)) return true;
    tc += side.dx;
    tr += side.dy;
  }
  return false;
}

function shoveTruckSnow(game, prevOccupied) {
  const prev = {};
  for (let i = 0; i < prevOccupied.length; i++) {
    prev[prevOccupied[i].c + "," + prevOccupied[i].r] = true;
  }
  const dir = DIRS[game.truck.dir];
  const occ = game.truck.occupied;
  for (let i = 0; i < occ.length; i++) {
    const c = occ[i].c;
    const r = occ[i].r;
    if (prev[c + "," + r]) continue;
    if (!inGrid(c, r)) continue;
    const tile = game.lot.tiles[r][c];
    if (!tile.holdsSnow) continue;
    const d = game.lot.depth[r][c];
    if (d !== 1 && d !== 2) continue;
    for (let n = 0; n < d; n++) {
      const leftC = c + dir.left.dx;
      const leftR = r + dir.left.dy;
      const rightC = c + dir.right.dx;
      const rightR = r + dir.right.dy;
      let moved = shoveBeside(game, leftC, leftR, dir.left) || shoveBeside(game, rightC, rightR, dir.right);
      if (moved) game.lot.depth[r][c] -= 1;
      else break;
    }
  }
}

function updateTruck(game, dt) {
  if (!game.truck.arrived) return;
  const truck = game.truck;
  if (truck.parked) {
    updateTruckOccupancy(game);
    return;
  }

  const speed = CONST.TRUCK_SPEED * CONST.TILE;
  let nx = truck.x;
  let ny = truck.y;
  let ndir = truck.dir;
  let nfacing = truck.facing;

  // Path: up aisle to y=544, east to x=1200, up to y=112, park.
  const aisleX = 20 * CONST.TILE;
  const corridorY = 17 * CONST.TILE;
  const dockX = 37.5 * CONST.TILE;
  const parkY = 3.5 * CONST.TILE;

  if (truck.phase === 0) {
    ndir = "up";
    nfacing = 0;
    ny = truck.y - speed * dt;
    if (ny <= corridorY) {
      ny = corridorY;
      truck.phase = 1;
    }
  } else if (truck.phase === 1) {
    ndir = "right";
    nfacing = Math.PI / 2;
    nx = truck.x + speed * dt;
    ny = corridorY;
    if (nx >= dockX) {
      nx = dockX;
      truck.phase = 2;
    }
  } else if (truck.phase === 2) {
    ndir = "up";
    nfacing = 0;
    nx = dockX;
    ny = truck.y - speed * dt;
    if (ny <= parkY) {
      ny = parkY;
      truck.phase = 3;
    }
  }

  const next = {
    x: nx,
    y: ny,
    dir: ndir,
    facing: nfacing,
  };
  if (truckPathBlocked(game, next)) {
    truck.waiting = true;
    truck.honkTimer -= dt;
    if (truck.honkTimer <= 0) {
      AudioSys.honk();
      truck.honkTimer = CONST.TRUCK_HONK_INTERVAL;
    }
    updateTruckOccupancy(game);
    return;
  }

  truck.waiting = false;
  const prev = truck.occupied.slice();
  truck.x = nx;
  truck.y = ny;
  truck.dir = ndir;
  truck.facing = nfacing;
  updateTruckOccupancy(game);
  shoveTruckSnow(game, prev);

  if (truck.phase === 3) {
    truck.parked = true;
    truck.waiting = false;
  }
}

function crosswalkBuried(game, id) {
  for (let r = 0; r < CONST.ROWS; r++) {
    for (let c = 0; c < CONST.COLS; c++) {
      if (game.lot.tiles[r][c].crosswalk === id && game.lot.depth[r][c] >= CONST.DEPTH_BURIED) return true;
    }
  }
  return false;
}

function anyCrosswalkBuried(game) {
  return crosswalkBuried(game, "west") || crosswalkBuried(game, "main") || crosswalkBuried(game, "east");
}

function exitBlocked(game, id) {
  for (let r = 0; r < CONST.ROWS; r++) {
    for (let c = 0; c < CONST.COLS; c++) {
      if (game.lot.tiles[r][c].exit === id && game.lot.depth[r][c] >= CONST.DEPTH_BURIED) return true;
    }
  }
  return false;
}

function anyExitOpen(game) {
  return !exitBlocked(game, "west") || !exitBlocked(game, "east") || !exitBlocked(game, "south");
}

function fireLaneClear(game) {
  for (let r = 0; r < CONST.ROWS; r++) {
    for (let c = 0; c < CONST.COLS; c++) {
      if (game.lot.tiles[r][c].fireLane && game.lot.depth[r][c] !== 0) return false;
    }
  }
  return true;
}

function entrancesClear(game) {
  for (let r = 0; r < CONST.ROWS; r++) {
    for (let c = 0; c < CONST.COLS; c++) {
      if (game.lot.tiles[r][c].entrance && game.lot.depth[r][c] !== 0) return false;
    }
  }
  return true;
}

function entranceClear(game, id) {
  for (let r = 0; r < CONST.ROWS; r++) {
    for (let c = 0; c < CONST.COLS; c++) {
      if (game.lot.tiles[r][c].entrance === id && game.lot.depth[r][c] !== 0) return false;
    }
  }
  return true;
}

function computeScore(game, includeReadyBonus) {
  const s = emptyScore();
  if (!game.lot) return s;
  for (let r = 0; r < CONST.ROWS; r++) {
    for (let c = 0; c < CONST.COLS; c++) {
      const tile = game.lot.tiles[r][c];
      const d = game.lot.depth[r][c];
      if (tile.fireLane && d === 0) s.fireTiles += 1;
      if (tile.snowZone) s.zoneUnits += d;
      if (tile.crosswalk && d >= CONST.DEPTH_BURIED) s.buriedCrosswalkTiles += 1;
    }
  }
  s.firePoints = s.fireTiles * CONST.SCORE_FIRE_TILE;
  if (entranceClear(game, "west")) s.entrances += 1;
  if (entranceClear(game, "main")) s.entrances += 1;
  if (entranceClear(game, "east")) s.entrances += 1;
  s.entrancePoints = s.entrances * CONST.SCORE_ENTRANCE;
  s.zonePoints = s.zoneUnits * CONST.SCORE_SNOW_ZONE_UNIT;
  s.noCrosswalkBuried = !anyCrosswalkBuried(game);
  s.noCrosswalkPoints = s.noCrosswalkBuried ? CONST.SCORE_NO_CROSSWALK_BURIED : 0;
  s.anyExitOpen = anyExitOpen(game);
  s.exitOpenPoints = s.anyExitOpen ? CONST.SCORE_EXIT_OPEN : 0;
  s.buriedCrosswalkPoints = s.buriedCrosswalkTiles * CONST.SCORE_BURIED_CROSSWALK_TILE;
  s.noExitOpen = !s.anyExitOpen;
  s.noExitPoints = s.noExitOpen ? CONST.SCORE_NO_EXIT_OPEN : 0;

  const truckCounts = game.truck && game.truck.arrived;
  s.truckDocked = !!(game.truck && game.truck.parked);
  if (truckCounts || includeReadyBonus) {
    s.truckDockedPoints = s.truckDocked ? CONST.SCORE_TRUCK_DOCKED : 0;
    s.truckNotDocked = !s.truckDocked;
    s.truckNotDockedPoints = s.truckNotDocked ? CONST.SCORE_TRUCK_NOT_DOCKED : 0;
  }

  s.lotReady =
    fireLaneClear(game) &&
    entrancesClear(game) &&
    !anyCrosswalkBuried(game) &&
    anyExitOpen(game) &&
    s.truckDocked;
  if (includeReadyBonus && s.lotReady) s.lotReadyPoints = CONST.SCORE_LOT_READY;

  let total =
    s.firePoints +
    s.entrancePoints +
    s.zonePoints +
    s.noCrosswalkPoints +
    s.exitOpenPoints +
    s.truckDockedPoints +
    s.buriedCrosswalkPoints +
    s.noExitPoints +
    s.truckNotDockedPoints +
    s.lotReadyPoints;
  if (total < 0) total = 0;
  s.total = total;
  return s;
}

function objectives(game) {
  if (!game.lot) {
    return { fire: false, entrances: false, crosswalks: false, exits: false, truck: false };
  }
  return {
    fire: fireLaneClear(game),
    entrances: entrancesClear(game),
    crosswalks: !anyCrosswalkBuried(game),
    exits: anyExitOpen(game),
    truck: !!(game.truck && game.truck.parked),
  };
}

function finishShift(game) {
  game.inputFrozen = true;
  game.timeLeft = 0;
  game.screen = "results";
  game.tally = CONST.RESULTS_TALLY_SECONDS;
  game.paused = false;
  AudioSys.stopScrape();
  game.score = computeScore(game, true);
  game.resultReady = game.score.lotReady;
  if (game.score.total > game.best) {
    game.best = game.score.total;
    game.newBest = true;
    if (!saveBest(game.best)) game.bestMemoryOnly = true;
  } else {
    game.newBest = false;
  }
  if (game.resultReady) AudioSys.fanfare();
  else AudioSys.buzzer();
}

function updateParticles(game, dt) {
  const next = [];
  for (let i = 0; i < game.particles.length; i++) {
    const p = game.particles[i];
    p.life -= dt;
    p.x += p.vx * dt;
    p.y += p.vy * dt;
    if (p.life > 0) next.push(p);
  }
  game.particles = next;
}

function driveFromInput(game, dt) {
  if (game.inputFrozen || game.paused || game.countdown > 0) return { forward: 0, turn: 0 };

  let forward = 0;
  let turn = 0;
  let reverse = false;

  if (game.stick && game.stick.active) {
    const dx = game.stick.x - game.stick.ox;
    const dy = game.stick.y - game.stick.oy;
    const mag = Math.sqrt(dx * dx + dy * dy);
    const radius = CONST.STICK_RADIUS;
    const n = Math.min(1, mag / radius);
    if (n >= CONST.TOUCH_DRIVE_THRESHOLD) {
      const stickAng = Math.atan2(dx, -dy);
      const diff = angNorm(stickAng - game.plow.facing);
      if (Math.abs(diff) > CONST.TOUCH_REVERSE_ANGLE) {
        reverse = true;
        forward = -1;
      } else {
        const maxTurn = ((CONST.PLOW_TURN_DEG * Math.PI) / 180) * dt;
        if (diff > maxTurn) game.plow.facing += maxTurn;
        else if (diff < -maxTurn) game.plow.facing -= maxTurn;
        else game.plow.facing += diff;
        let speedFactor = 0;
        if (n >= CONST.TOUCH_FULL_THRESHOLD) speedFactor = 1;
        else speedFactor = (n - CONST.TOUCH_DRIVE_THRESHOLD) / (CONST.TOUCH_FULL_THRESHOLD - CONST.TOUCH_DRIVE_THRESHOLD);
        forward = speedFactor;
      }
    }
  } else {
    const k = game.keys;
    if (k.forward) forward = 1;
    if (k.reverse) {
      reverse = true;
      forward = -1;
    }
    if (k.left) turn -= 1;
    if (k.right) turn += 1;
    if (turn !== 0) {
      game.plow.facing += turn * ((CONST.PLOW_TURN_DEG * Math.PI) / 180) * dt;
    }
  }

  return { forward: forward, reverse: reverse };
}

function updateShift(game, dt) {
  if (game.paused) return;

  if (game.countdown > 0) {
    game.countdown -= dt;
    if (game.countdown < 0) game.countdown = 0;
    updateParticles(game, dt);
    return;
  }

  if (game.timeLeft > 0) {
    game.timeLeft -= dt;
    if (game.timeLeft < 0) game.timeLeft = 0;
  }

  if (game.bannerTime > 0) {
    game.bannerTime -= dt;
    if (game.bannerTime <= 0) {
      game.banner = null;
      game.bannerTime = 0;
    }
  }

  if (!game.truck.arrived && game.timeLeft <= CONST.TRUCK_WARN_REMAINING && game.timeLeft > CONST.TRUCK_ARRIVE_REMAINING) {
    if (!game.truck.warned) {
      game.truck.warned = true;
      game.banner = "DELIVERY TRUCK INCOMING";
      game.bannerTime = CONST.TRUCK_WARN_DURATION;
      AudioSys.horn();
    }
  }

  if (!game.truck.arrived && game.timeLeft <= CONST.TRUCK_ARRIVE_REMAINING) {
    game.truck.arrived = true;
    game.truck.active = true;
    game.truck.x = 20 * CONST.TILE;
    game.truck.y = CONST.ROWS * CONST.TILE + 48;
    game.truck.dir = "up";
    game.truck.facing = 0;
    game.truck.phase = 0;
    game.truck.honkTimer = 0;
    updateTruckOccupancy(game);
    AudioSys.horn();
  }

  const drive = driveFromInput(game, dt);
  game.pushing = false;

  if (drive.forward > 0) {
    const speedTiles = plowOnBerm(game) ? CONST.PLOW_SPEED_BERM : CONST.PLOW_SPEED;
    const dist = speedTiles * CONST.TILE * dt * drive.forward;
    const fx = Math.sin(game.plow.facing);
    const fy = -Math.cos(game.plow.facing);
    if (!game.blockedForward) {
      tryMovePlow(game, game.plow.x + fx * dist, game.plow.y + fy * dist);
      game.plow.pushAccum += dist / CONST.TILE;
      while (game.plow.pushAccum >= CONST.PUSH_STEP_TILES) {
        game.plow.pushAccum -= CONST.PUSH_STEP_TILES;
        doPushStep(game);
        if (game.blockedForward) break;
      }
    } else {
      doPushStep(game);
    }
  } else if (drive.forward < 0) {
    game.blockedForward = false;
    const dist = CONST.PLOW_REVERSE * CONST.TILE * dt;
    const fx = Math.sin(game.plow.facing);
    const fy = -Math.cos(game.plow.facing);
    tryMovePlow(game, game.plow.x - fx * dist, game.plow.y - fy * dist);
  } else {
    game.blockedForward = false;
  }

  if (game.pushing) AudioSys.startScrape();
  else AudioSys.stopScrape();

  updateTruck(game, dt);
  updateParticles(game, dt);
  game.score = computeScore(game, false);
  game.liveScore = game.score.total;

  if (game.timeLeft <= 0) finishShift(game);
}

function updateGame(game, dt) {
  if (game.screen === "shift") updateShift(game, dt);
  else if (game.screen === "results" && game.tally > 0) {
    game.tally -= dt;
    if (game.tally < 0) game.tally = 0;
  }
}

function snapshot(game) {
  return {
    screen: game.screen,
    paused: game.paused,
    countdown: game.countdown,
    timeLeft: game.timeLeft,
    startSnow: game.startSnow,
    snow: game.lot ? snowTotal(game.lot.depth) : 0,
    liveScore: game.liveScore,
    score: game.score,
    best: game.best,
    newBest: game.newBest,
    muted: game.muted,
    plow: game.plow ? { x: game.plow.x, y: game.plow.y, facing: game.plow.facing } : null,
    truck: game.truck
      ? {
          active: game.truck.active,
          arrived: game.truck.arrived,
          parked: game.truck.parked,
          waiting: game.truck.waiting,
          x: game.truck.x,
          y: game.truck.y,
          phase: game.truck.phase,
        }
      : null,
    objectives: game.lot ? objectives(game) : null,
    resultReady: game.resultReady,
    depths: game.lot ? game.lot.depth.map(function (row) { return row.slice(); }) : null,
  };
}
