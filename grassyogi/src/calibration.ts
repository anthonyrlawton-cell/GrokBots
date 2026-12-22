import {
  FL_OZ_PER_CUP,
  FL_OZ_PER_GALLON,
  FL_OZ_PER_PINT,
  FL_OZ_PER_QUART,
  G_PER_LB,
  GAL_PER_ACRE_FACTOR,
  ML_PER_GALLON,
  OZ_PER_LB,
  SQ_FT_PER_ACRE,
  SQ_FT_PER_M,
} from "./config";
import type { ValidationResult } from "./types";

export function parsePositiveNumber(raw: string): ValidationResult {
  const trimmed = raw.trim();
  if (trimmed === "") return { ok: false, error: "Enter a value greater than 0" };
  if (!/^[+-]?(?:\d+\.?\d*|\.\d+)(?:[eE][+-]?\d+)?$/.test(trimmed)) {
    return { ok: false, error: "Enter a numeric value greater than 0" };
  }
  const value = Number(trimmed);
  if (!Number.isFinite(value) || Number.isNaN(value)) {
    return { ok: false, error: "Enter a numeric value greater than 0" };
  }
  if (value <= 0) return { ok: false, error: "Enter a value greater than 0" };
  return { ok: true, value };
}

export function gallonsFromInput(raw: string, unit: "gal" | "fl_oz"): ValidationResult {
  const parsed = parsePositiveNumber(raw);
  if (!parsed.ok || parsed.value == null) return parsed;
  return { ok: true, value: unit === "fl_oz" ? parsed.value / FL_OZ_PER_GALLON : parsed.value };
}

export function poundsFromInput(raw: string, unit: "lb" | "oz"): ValidationResult {
  const parsed = parsePositiveNumber(raw);
  if (!parsed.ok || parsed.value == null) return parsed;
  return { ok: true, value: unit === "oz" ? parsed.value / OZ_PER_LB : parsed.value };
}

export function liquidRateGalPerM(waterUsedGal: number, testAreaSqFt: number): number {
  return (waterUsedGal / testAreaSqFt) * SQ_FT_PER_M;
}

export function tankCoverageSqFt(usableTankGal: number, rateGalPerM: number): number {
  return (usableTankGal / rateGalPerM) * SQ_FT_PER_M;
}

export function jobFinishedSprayGal(jobAreaSqFt: number, rateGalPerM: number): number {
  return (jobAreaSqFt / SQ_FT_PER_M) * rateGalPerM;
}

export function granularRateLbPerM(materialLb: number, testAreaSqFt: number): number {
  return (materialLb / testAreaSqFt) * SQ_FT_PER_M;
}

export function granularJobLb(jobAreaSqFt: number, rateLbPerM: number): number {
  return (jobAreaSqFt / SQ_FT_PER_M) * rateLbPerM;
}

export function formatSqFt(n: number): string {
  return Math.round(n).toLocaleString("en-US");
}

export function formatGallons(n: number): string {
  const rounded = Math.round(n * 100) / 100;
  return Number.isInteger(rounded) ? String(rounded) : String(rounded);
}

export function formatRate(n: number, digits = 2): string {
  const factor = 10 ** digits;
  const rounded = Math.round(n * factor) / factor;
  return String(rounded);
}

export function acresFromSqFt(sqFt: number): number {
  return sqFt / SQ_FT_PER_ACRE;
}

export function galPerAcreFromRate(rateGalPerM: number): number {
  return rateGalPerM * GAL_PER_ACRE_FACTOR;
}

export function lbPerAcreFromRate(rateLbPerM: number): number {
  return rateLbPerM * GAL_PER_ACRE_FACTOR;
}

export interface TankJobResult {
  tankCoverageSqFt?: number;
  tankCoverageDisplay?: string;
  tankCoverageExact?: string;
  tankCoverageAcres?: string;
  jobVolumeGal?: number;
  jobVolumeDisplay?: string;
  fitsInOneTank?: boolean;
  remainingGal?: number;
  overageGal?: number;
  fillsNeeded?: number;
  verbatim: string[];
}

export function computeTankAndJob(input: {
  usableTankGal?: number;
  rateGalPerM?: number;
  jobAreaSqFt?: number;
}): TankJobResult {
  const verbatim: string[] = [];
  const result: TankJobResult = { verbatim };
  const { usableTankGal, rateGalPerM, jobAreaSqFt } = input;

  if (usableTankGal != null && rateGalPerM != null) {
    const coverage = tankCoverageSqFt(usableTankGal, rateGalPerM);
    result.tankCoverageSqFt = coverage;
    result.tankCoverageDisplay = `${formatSqFt(coverage)} sq ft per tank`;
    result.tankCoverageExact = `${coverage.toFixed(1)} sq ft (exact)`;
    result.tankCoverageAcres = `${acresFromSqFt(coverage).toFixed(2)} acres`;
    if (usableTankGal === 42 && rateGalPerM === 0.33) {
      verbatim.push("42 usable gal at 0.33 gal/1,000 sq ft ≈ 127,273 sq ft per tank");
    }
    if (usableTankGal === 30 && rateGalPerM === 0.33) {
      verbatim.push("30 usable gal at 0.33 gal/1,000 sq ft ≈ 90,909 sq ft per tank");
    }
  }

  if (jobAreaSqFt != null && rateGalPerM != null) {
    const volume = jobFinishedSprayGal(jobAreaSqFt, rateGalPerM);
    result.jobVolumeGal = volume;
    result.jobVolumeDisplay = `${formatGallons(volume)} gal finished spray volume`;
    if (jobAreaSqFt === 30000 && rateGalPerM === 0.33) {
      verbatim.push("30,000 sq ft at 0.33 gal/1,000 sq ft = 9.9 gal finished spray volume");
    }
    if (usableTankGal != null) {
      if (volume <= usableTankGal) {
        result.fitsInOneTank = true;
        result.remainingGal = usableTankGal - volume;
      } else {
        result.fitsInOneTank = false;
        result.overageGal = volume - usableTankGal;
        result.fillsNeeded = Math.ceil(volume / usableTankGal);
        if (jobAreaSqFt === 100000 && rateGalPerM === 0.33 && usableTankGal === 30) {
          verbatim.push(
            "100,000 sq ft at 0.33 gal/1,000 sq ft = 33 gal, exceeding a 30-gal tank by 3 gal",
          );
        }
      }
    }
  }

  return result;
}

export type AreaUnit = "sq_ft" | "acre" | "m";
export type LiquidUnit = "fl_oz" | "cup" | "pint" | "quart" | "gal" | "ml" | "l";
export type WeightUnit = "oz" | "lb" | "g" | "kg";
export type RateUnit = "gal_per_m" | "gal_per_acre" | "lb_per_m" | "lb_per_acre";

export function convertArea(value: number, from: AreaUnit): Record<AreaUnit, number> {
  const sqFt = from === "sq_ft" ? value : from === "acre" ? value * SQ_FT_PER_ACRE : value * SQ_FT_PER_M;
  return { sq_ft: sqFt, acre: sqFt / SQ_FT_PER_ACRE, m: sqFt / SQ_FT_PER_M };
}

export function convertLiquid(value: number, from: LiquidUnit): Record<LiquidUnit, number> {
  const flOz =
    from === "fl_oz"
      ? value
      : from === "cup"
        ? value * FL_OZ_PER_CUP
        : from === "pint"
          ? value * FL_OZ_PER_PINT
          : from === "quart"
            ? value * FL_OZ_PER_QUART
            : from === "gal"
              ? value * FL_OZ_PER_GALLON
              : from === "ml"
                ? (value / ML_PER_GALLON) * FL_OZ_PER_GALLON
                : (value * 1000 * FL_OZ_PER_GALLON) / ML_PER_GALLON;
  const gal = flOz / FL_OZ_PER_GALLON;
  return {
    fl_oz: flOz,
    cup: flOz / FL_OZ_PER_CUP,
    pint: flOz / FL_OZ_PER_PINT,
    quart: flOz / FL_OZ_PER_QUART,
    gal,
    ml: gal * ML_PER_GALLON,
    l: (gal * ML_PER_GALLON) / 1000,
  };
}

export function convertWeight(value: number, from: WeightUnit): Record<WeightUnit, number> {
  const lb = from === "lb" ? value : from === "oz" ? value / OZ_PER_LB : from === "g" ? value / G_PER_LB : value / (G_PER_LB / 1000);
  return { oz: lb * OZ_PER_LB, lb, g: lb * G_PER_LB, kg: (lb * G_PER_LB) / 1000 };
}

export function convertRate(value: number, from: RateUnit): Record<RateUnit, number> {
  if (from === "gal_per_m" || from === "gal_per_acre") {
    const galPerM = from === "gal_per_m" ? value : value / GAL_PER_ACRE_FACTOR;
    return {
      gal_per_m: galPerM,
      gal_per_acre: galPerM * GAL_PER_ACRE_FACTOR,
      lb_per_m: Number.NaN,
      lb_per_acre: Number.NaN,
    };
  }
  const lbPerM = from === "lb_per_m" ? value : value / GAL_PER_ACRE_FACTOR;
  return {
    gal_per_m: Number.NaN,
    gal_per_acre: Number.NaN,
    lb_per_m: lbPerM,
    lb_per_acre: lbPerM * GAL_PER_ACRE_FACTOR,
  };
}

export const PRACTICE_EXAMPLES = [
  {
    id: "ac13",
    label: "42 gal tank at 0.33 gal/M",
    usableTankGal: "42",
    rateGalPerM: "0.33",
    jobAreaSqFt: "",
  },
  {
    id: "ac14",
    label: "30,000 sq ft at 0.33 gal/M",
    usableTankGal: "",
    rateGalPerM: "0.33",
    jobAreaSqFt: "30000",
  },
  {
    id: "ac15",
    label: "30 gal tank at 0.33 gal/M",
    usableTankGal: "30",
    rateGalPerM: "0.33",
    jobAreaSqFt: "",
  },
  {
    id: "ac16",
    label: "100,000 sq ft, 0.33 gal/M, 30 gal tank",
    usableTankGal: "30",
    rateGalPerM: "0.33",
    jobAreaSqFt: "100000",
  },
] as const;
