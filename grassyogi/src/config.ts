/**
 * All invented numeric defaults marked (proposal) in grassyogi-spec.md live here
 * so Anthony or an engineer can tune them without rewriting logic.
 */

export const APP_NAME = "GrassYogi";
export const APP_TAGLINE = "Know thy turf.";
export const APP_VERSION = "1.0.0";

/** (proposal) Default theme is Light Outdoor. */
export const DEFAULT_THEME = "light" as const;

/** (proposal) Scoring weights. */
export const SCORE_STRONG = 3;
export const SCORE_MODERATE = 1;
export const SCORE_CONTRADICTION = -3;
export const MAX_STRONG_BONUS_DEFAULT = Number.POSITIVE_INFINITY;

/** (proposal) Plausibility banding & insufficient-evidence thresholds. */
export const MIN_ANSWERED_QUESTIONS = 2;
export const MIN_MAX_SCORE_TO_RANK = 4;
export const MIN_SCORE_TO_DISPLAY = 3;
export const HIGH_PLAUSIBILITY_MIN_SCORE = 7;
export const MODERATE_PLAUSIBILITY_MIN_SCORE = 4;
export const TOP_RESULTS_LIMIT = 5;
export const MULTI_STRESSOR_MIN_SCORE = 5;
export const LAB_TIE_MAX_DELTA = 1;
export const LAB_TIE_MIN_SCORE = 5;

/** (proposal) Question selection caps. */
export const MAX_SYMPTOM_SELECTIONS = 3;
export const MAX_PATTERN_SELECTIONS = 2;
export const MAX_WEATHER_SELECTIONS = 2;
export const MAX_HISTORY_SELECTIONS = 3;

/** (proposal) Search & recents. */
export const MAX_RECENT_SEARCHES = 5;
export const SEARCH_BUDGET_MS = 100;

/** (proposal) Layout, type, and touch. */
export const TOUCH_TARGET_MIN_PX = 48;
export const TOUCH_TARGET_GAP_PX = 8;
export const PHONE_MIN_WIDTH_PX = 360;
export const PHONE_MAX_WIDTH_PX = 430;
export const CONTENT_MAX_WIDTH_PX = 640;
export const MODULE_CARD_MIN_HEIGHT_PX = 88;
export const TYPE_APP_TITLE_PX = 20;
export const TYPE_SECTION_PX = 18;
export const TYPE_CARD_TITLE_PX = 16;
export const TYPE_BODY_PX = 15;
export const TYPE_BODY_LINE_HEIGHT = 1.45;
export const TYPE_BADGE_PX = 13;
export const TYPE_CALC_OUTPUT_PX = 24;
export const MOTION_FEEDBACK_MS = 80;

/** Calibration conversion constants (standard, not proposal). */
export const SQ_FT_PER_ACRE = 43560;
export const SQ_FT_PER_M = 1000;
export const GAL_PER_ACRE_FACTOR = 43.56;
export const FL_OZ_PER_GALLON = 128;
export const FL_OZ_PER_CUP = 8;
export const FL_OZ_PER_PINT = 16;
export const FL_OZ_PER_QUART = 32;
export const ML_PER_GALLON = 3785.411784;
export const OZ_PER_LB = 16;
export const G_PER_LB = 453.59237;

/** Storage keys — versioned per spec. */
export const STORAGE_PROFILES_KEY = "grassyogi_profiles_v1";
export const STORAGE_THEME_KEY = "grassyogi_theme_v1";
export const STORAGE_RECENT_SEARCHES_KEY = "grassyogi_recent_searches_v1";

export const DISCLAIMER_FIELD_SCREENING =
  "Field screening only — never a confirmed diagnosis from symptoms or visuals alone. Verify with field checks or a university diagnostic lab.";

export const CALLOUT_FINISHED_SPRAY =
  "Finished Spray Volume ≠ Pesticide Dosage. This calculator computes total finished spray volume (carrier water + product) and tank coverage. It does NOT calculate pesticide dosage or product label rates. Always read and follow the product label for active product rate per 1,000 sq ft or acre.";

export const LABEL_USABLE_TANK =
  "Measured usable tank volume (gal) feeding the calibrated spray circuit only — do NOT use nominal model capacity and do NOT count independent rinse or spot-spray tanks.";

export const BANNER_PRACTICE_EXAMPLE = "PRACTICE EXAMPLE LOADED — Not live job data";

export const REVIEW_NOTICE =
  "All turfgrass diagnostic rules, biological/agronomic reference content, IPM guidance, and calibration examples require Anthony Lawton's review and sign-off before commercial release.";

export const EMPTY_SEARCH_WIT = "Nothing matches that—even the crabgrass is hiding.";
export const EMPTY_PROFILES_WIT =
  "No rigs saved yet. Add your sprayer or spreader so you don't do mental math on the tailgate.";

export const INSUFFICIENT_EVIDENCE_COPY =
  "Insufficient evidence to rank plausible causes. Answer at least 2–3 observations or run the quick field checks below.";
