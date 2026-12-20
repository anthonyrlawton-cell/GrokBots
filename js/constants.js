/* Named tuning values. Numbers marked (proposal) in the spec live here. */
const CONST = {
  COLS: 40,
  ROWS: 20,
  TILE: 32,
  HUD_H: 48,
  CANVAS_W: 1280,
  CANVAS_H: 688,

  SHIFT_SECONDS: 180,
  COUNTDOWN_SECONDS: 3, // (proposal)
  RESULTS_TALLY_SECONDS: 2, // (proposal)

  TRUCK_WARN_REMAINING: 95, // 1:35 (proposal)
  TRUCK_ARRIVE_REMAINING: 90, // 1:30
  TRUCK_WARN_DURATION: 3, // (proposal)
  TRUCK_SPEED: 3, // tiles/s (proposal)
  TRUCK_HONK_INTERVAL: 3, // (proposal)
  TRUCK_WIDTH_TILES: 2,
  TRUCK_LENGTH_TILES: 3,

  DEPTH_CAP_NORMAL: 4, // (proposal)
  DEPTH_CAP_ZONE: 6, // (proposal)
  DEPTH_CAP_SIDEWALK: 4, // (proposal)
  DEPTH_SLOW: 3,
  DEPTH_BLOCK: 4,
  DEPTH_BURIED: 3,

  START_DEPTH_DRIVABLE: 2, // (proposal)
  START_DEPTH_ZONE: 1, // (proposal)
  START_DEPTH_SIDEWALK: 1, // (proposal)
  START_DEPTH_DRIFT: 3, // (proposal)
  START_DEPTH_SPAWN: 0,

  PLOW_SPEED: 4, // tiles/s on depth 0-2 (proposal)
  PLOW_SPEED_BERM: 2, // tiles/s on depth 3 (proposal)
  PLOW_REVERSE: 2.5, // tiles/s (proposal)
  PLOW_TURN_DEG: 200, // deg/s (proposal)
  PUSH_STEP_TILES: 0.5, // (proposal)
  BLADE_WIDTH_TILES: 1.5,
  PLOW_BODY_W: 26,
  PLOW_BODY_L: 40,
  PLOW_BLADE_AHEAD: 22,

  TOUCH_DRIVE_THRESHOLD: 0.2, // (proposal)
  TOUCH_FULL_THRESHOLD: 0.8, // (proposal)
  STICK_RADIUS: 56,
  TOUCH_REVERSE_ANGLE: 2.094, // 120 deg; pull opposite facing to reverse
  PAUSE_BTN: 44,

  TIMER_AMBER: 30, // (proposal)
  TIMER_PULSE: 10, // (proposal)

  SCORE_FIRE_TILE: 10,
  SCORE_ENTRANCE: 50,
  SCORE_SNOW_ZONE_UNIT: 5,
  SCORE_NO_CROSSWALK_BURIED: 100,
  SCORE_EXIT_OPEN: 100,
  SCORE_TRUCK_DOCKED: 150,
  SCORE_BURIED_CROSSWALK_TILE: -25,
  SCORE_NO_EXIT_OPEN: -150,
  SCORE_TRUCK_NOT_DOCKED: -100,
  SCORE_LOT_READY: 250,

  BEST_KEY: "smr_night_shift_best_v1",
  MUTE_KEY: "smr_night_shift_muted_v1",

  COLOR_ASPHALT: "#2B3138",
  COLOR_SNOW: "#E8F1F7",
  COLOR_SNOW_SHADOW: "#B7C9D6",
  COLOR_BERM_EDGE: "#8AA0B2",
  COLOR_FIRE: "#C23B3B",
  COLOR_ZONE: "#E0B43A",
  COLOR_LAMP: "#F0B45A",
  COLOR_MALL: "#3E4A3A",
  COLOR_WINDOW: "#F3D48A",
  COLOR_PLOW: "#E36A2C",
  COLOR_BLADE: "#C5CED6",
  COLOR_TRUCK_BOX: "#E7E0D2",
  COLOR_TRUCK_CAB: "#2F4A3C",
  COLOR_UI: "#F4F1EA",
};
