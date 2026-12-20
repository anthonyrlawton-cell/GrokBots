/* Lot layout from spec section 4. Coordinates are inclusive tile indices. */

function inRect(c, r, c0, c1, r0, r1) {
  return c >= c0 && c <= c1 && r >= r0 && r <= r1;
}

function isPole(c, r) {
  return (
    (c === 10 && r === 7) ||
    (c === 29 && r === 7) ||
    (c === 10 && r === 13) ||
    (c === 29 && r === 13)
  );
}

function isWestEntrance(c, r) {
  return inRect(c, r, 5, 7, 2, 3);
}
function isMainEntrance(c, r) {
  return inRect(c, r, 18, 21, 2, 3);
}
function isEastEntrance(c, r) {
  return inRect(c, r, 32, 34, 2, 3);
}
function isEntrance(c, r) {
  return isWestEntrance(c, r) || isMainEntrance(c, r) || isEastEntrance(c, r);
}
function entranceId(c, r) {
  if (isWestEntrance(c, r)) return "west";
  if (isMainEntrance(c, r)) return "main";
  if (isEastEntrance(c, r)) return "east";
  return null;
}

function isDockOpening(c, r) {
  return inRect(c, r, 36, 38, 2, 3);
}
function isDockPark(c, r) {
  return inRect(c, r, 36, 38, 2, 4);
}

function isFireLane(c, r) {
  return inRect(c, r, 1, 38, 4, 5);
}

function isWestCrosswalk(c, r) {
  return inRect(c, r, 5, 7, 4, 6);
}
function isMainCrosswalk(c, r) {
  return inRect(c, r, 18, 21, 4, 6);
}
function isEastCrosswalk(c, r) {
  return inRect(c, r, 32, 34, 4, 6);
}
function isCrosswalk(c, r) {
  return isWestCrosswalk(c, r) || isMainCrosswalk(c, r) || isEastCrosswalk(c, r);
}
function crosswalkId(c, r) {
  if (isWestCrosswalk(c, r)) return "west";
  if (isMainCrosswalk(c, r)) return "main";
  if (isEastCrosswalk(c, r)) return "east";
  return null;
}

function isZoneA(c, r) {
  return inRect(c, r, 1, 4, 8, 12);
}
function isZoneB(c, r) {
  return inRect(c, r, 30, 33, 8, 11);
}
function isSnowZone(c, r) {
  return isZoneA(c, r) || isZoneB(c, r);
}

function isTruckLane(c, r) {
  return inRect(c, r, 36, 38, 4, 17);
}

function isWestExit(c, r) {
  return inRect(c, r, 0, 1, 16, 19);
}
function isEastExit(c, r) {
  return inRect(c, r, 38, 39, 16, 19);
}
function isSouthExit(c, r) {
  return inRect(c, r, 18, 21, 18, 19);
}
function isExit(c, r) {
  return isWestExit(c, r) || isEastExit(c, r) || isSouthExit(c, r);
}
function exitId(c, r) {
  if (isWestExit(c, r)) return "west";
  if (isEastExit(c, r)) return "east";
  if (isSouthExit(c, r)) return "south";
  return null;
}

function isStreet(c, r) {
  return r >= 18 && r <= 19 && !isExit(c, r);
}

function isSpawn(c, r) {
  return inRect(c, r, 19, 20, 14, 15);
}

function isDrift(c, r) {
  return inRect(c, r, 12, 14, 4, 5) || inRect(c, r, 25, 27, 4, 5);
}

function isCurb(c, r) {
  return (c === 0 || c === 39) && r >= 3 && r <= 15;
}

function isSidewalk(c, r) {
  return r === 2 && !isEntrance(c, r) && !isDockOpening(c, r);
}

function classifyTile(c, r) {
  const tile = {
    c: c,
    r: r,
    kind: "asphalt",
    holdsSnow: true,
    drivable: true,
    sidewalk: false,
    fireLane: isFireLane(c, r),
    entrance: entranceId(c, r),
    crosswalk: crosswalkId(c, r),
    exit: exitId(c, r),
    snowZone: isSnowZone(c, r),
    dock: isDockOpening(c, r) || isDockPark(c, r),
    truckLane: isTruckLane(c, r),
    cap: CONST.DEPTH_CAP_NORMAL,
  };

  if (r <= 1) {
    tile.kind = "mall";
    tile.holdsSnow = false;
    tile.drivable = false;
  } else if (isPole(c, r)) {
    tile.kind = "pole";
    tile.holdsSnow = false;
    tile.drivable = false;
  } else if (isStreet(c, r)) {
    tile.kind = "street";
    tile.holdsSnow = false;
    tile.drivable = false;
  } else if (isCurb(c, r)) {
    tile.kind = "curb";
    tile.holdsSnow = false;
    tile.drivable = false;
  } else if (isSidewalk(c, r)) {
    tile.kind = "sidewalk";
    tile.sidewalk = true;
    tile.drivable = false;
    tile.cap = CONST.DEPTH_CAP_SIDEWALK;
  } else if (isSnowZone(c, r)) {
    tile.kind = "zone";
    tile.cap = CONST.DEPTH_CAP_ZONE;
  } else if (isCrosswalk(c, r)) {
    tile.kind = "crosswalk";
  } else if (isEntrance(c, r)) {
    tile.kind = "entrance";
  } else if (isDockOpening(c, r)) {
    tile.kind = "dock";
  } else if (isFireLane(c, r)) {
    tile.kind = "fire";
  } else if (isExit(c, r)) {
    tile.kind = "exit";
  } else if (isTruckLane(c, r)) {
    tile.kind = "truckLane";
  }

  return tile;
}

function startDepth(tile) {
  if (!tile.holdsSnow) return 0;
  if (tile.snowZone) return CONST.START_DEPTH_ZONE;
  if (tile.sidewalk) return CONST.START_DEPTH_SIDEWALK;
  if (isSpawn(tile.c, tile.r)) return CONST.START_DEPTH_SPAWN;
  if (isDrift(tile.c, tile.r)) return CONST.START_DEPTH_DRIFT;
  return CONST.START_DEPTH_DRIVABLE;
}

function buildLot() {
  const tiles = [];
  const depth = [];
  for (let r = 0; r < CONST.ROWS; r++) {
    tiles[r] = [];
    depth[r] = [];
    for (let c = 0; c < CONST.COLS; c++) {
      const tile = classifyTile(c, r);
      tiles[r][c] = tile;
      depth[r][c] = startDepth(tile);
    }
  }
  return { tiles: tiles, depth: depth };
}

function snowTotal(depth) {
  let n = 0;
  for (let r = 0; r < CONST.ROWS; r++) {
    for (let c = 0; c < CONST.COLS; c++) n += depth[r][c];
  }
  return n;
}

function inGrid(c, r) {
  return c >= 0 && c < CONST.COLS && r >= 0 && r < CONST.ROWS;
}
