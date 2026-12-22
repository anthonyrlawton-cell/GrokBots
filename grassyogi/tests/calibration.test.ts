import { describe, expect, it } from "vitest";
import {
  computeTankAndJob,
  convertArea,
  convertLiquid,
  convertRate,
  granularJobLb,
  granularRateLbPerM,
  parsePositiveNumber,
  tankCoverageSqFt,
  jobFinishedSprayGal,
} from "../src/calibration";

describe("calibration math AC-09–AC-19", () => {
  it("AC-13 42 gal at 0.33 ≈ 127,273 sq ft per tank", () => {
    expect(Math.round(tankCoverageSqFt(42, 0.33))).toBe(127273);
    const result = computeTankAndJob({ usableTankGal: 42, rateGalPerM: 0.33 });
    expect(result.verbatim).toContain("42 usable gal at 0.33 gal/1,000 sq ft ≈ 127,273 sq ft per tank");
  });

  it("AC-14 30,000 sq ft at 0.33 = 9.9 gal finished spray volume", () => {
    expect(jobFinishedSprayGal(30000, 0.33)).toBeCloseTo(9.9, 10);
    const result = computeTankAndJob({ rateGalPerM: 0.33, jobAreaSqFt: 30000 });
    expect(result.verbatim).toContain("30,000 sq ft at 0.33 gal/1,000 sq ft = 9.9 gal finished spray volume");
  });

  it("AC-15 30 gal at 0.33 ≈ 90,909 sq ft per tank", () => {
    expect(Math.round(tankCoverageSqFt(30, 0.33))).toBe(90909);
    const result = computeTankAndJob({ usableTankGal: 30, rateGalPerM: 0.33 });
    expect(result.verbatim).toContain("30 usable gal at 0.33 gal/1,000 sq ft ≈ 90,909 sq ft per tank");
  });

  it("AC-16 100,000 sq ft at 0.33 = 33 gal, exceeding 30-gal tank by 3 gal", () => {
    const result = computeTankAndJob({ usableTankGal: 30, rateGalPerM: 0.33, jobAreaSqFt: 100000 });
    expect(result.jobVolumeGal).toBe(33);
    expect(result.overageGal).toBe(3);
    expect(result.fillsNeeded).toBe(2);
    expect(result.verbatim).toContain(
      "100,000 sq ft at 0.33 gal/1,000 sq ft = 33 gal, exceeding a 30-gal tank by 3 gal",
    );
  });

  it("AC-17 granular catch and bag math", () => {
    expect(granularRateLbPerM(2.5, 1000)).toBe(2.5);
    expect(granularJobLb(25000, 2.5)).toBe(62.5);
    expect(Math.ceil(62.5 / 50)).toBe(2);
  });

  it("AC-18 unit conversions", () => {
    expect(convertArea(1, "acre").sq_ft).toBe(43560);
    expect(convertLiquid(1, "gal").fl_oz).toBe(128);
    expect(Number(convertRate(0.33, "gal_per_m").gal_per_acre.toFixed(2))).toBe(14.37);
  });

  it("AC-19 rejects empty, zero, negative, and NaN", () => {
    for (const raw of ["", "0", "-5", "NaN", "abc", "  "]) {
      expect(parsePositiveNumber(raw).ok).toBe(false);
    }
    expect(parsePositiveNumber("0.33").ok).toBe(true);
  });
});
