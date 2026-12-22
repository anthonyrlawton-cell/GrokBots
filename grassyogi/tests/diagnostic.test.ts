import { describe, expect, it } from "vitest";
import { DISCLAIMER_FIELD_SCREENING } from "../src/config";
import { evaluateDiagnostics, scoreCause } from "../src/diagnostic";
import { DIAGNOSTIC_RULES } from "../src/rules";

describe("diagnostic engine AC-01–AC-08", () => {
  it("AC-01 never uses percentage confidence language in engine output", () => {
    const result = evaluateDiagnostics({
      q_symptom: ["irregular_browning", "wilting_footprinting"],
      q_pattern: ["sunny_dry_slopes"],
      q_species: "kbg",
      q_season: "summer_heat",
      q_weather: ["prolonged_drought_heat"],
      q_soil: "bone_dry_hydrophobic",
      q_signs: ["soap_chinch_bugs"],
    });
    const blob = JSON.stringify(result);
    expect(blob).not.toMatch(/\d+\s*%/);
    expect(result.displayed.every((c) => ["high", "moderate", "low"].includes(c.band))).toBe(true);
  });

  it("AC-02 disclaimer copy is the persistent field-screening statement", () => {
    expect(DISCLAIMER_FIELD_SCREENING).toContain("Field screening only");
    expect(DISCLAIMER_FIELD_SCREENING).toContain("never a confirmed diagnosis");
  });

  it("AC-03 insufficient evidence when only irregular_browning is answered", () => {
    const result = evaluateDiagnostics({ q_symptom: ["irregular_browning"] });
    expect(result.outcome).toBe("insufficient_evidence");
    expect(result.displayed).toHaveLength(0);
    expect(result.insufficientChecks.map((c) => c.label).join(" ")).toMatch(/Tug Test/);
  });

  it("AC-04 Brown Patch capped at Moderate with contradiction and lab banner", () => {
    const result = evaluateDiagnostics({
      q_symptom: ["bleached_patches"],
      q_pattern: ["medium_large_patches_6in"],
      q_season: "summer_heat",
      q_weather: ["hot_humid_nights"],
      q_soil: "bone_dry_hydrophobic",
      q_signs: ["smoke_ring"],
    });
    const brown = result.ranked.find((c) => c.id === "DIS-01");
    expect(brown).toBeTruthy();
    expect(brown?.rawScore).toBe(7);
    expect(brown?.cContra).toBe(1);
    expect(brown?.band).toBe("moderate");
    expect(brown?.contradictionList.join(" ")).toMatch(/bone dry/i);
    expect(result.labEscalation).toBe(true);
  });

  it("AC-05 Drought and Hairy Chinch Bug both High; White Grubs not in top results", () => {
    const result = evaluateDiagnostics({
      q_symptom: ["irregular_browning", "wilting_footprinting"],
      q_pattern: ["sunny_dry_slopes"],
      q_species: "kbg",
      q_season: "summer_heat",
      q_weather: ["prolonged_drought_heat"],
      q_soil: "bone_dry_hydrophobic",
      q_signs: ["soap_chinch_bugs"],
    });
    const drought = result.displayed.find((c) => c.id === "STR-01");
    const chinch = result.displayed.find((c) => c.id === "INS-02");
    expect(drought?.band).toBe("high");
    expect(chinch?.band).toBe("high");
    expect(drought?.rawScore).toBe(12);
    expect(chinch?.rawScore).toBe(12);
    expect(result.multiStressorFlag).toBe(true);
    expect(result.displayed.some((c) => c.id === "INS-01")).toBe(false);
  });

  it("AC-06 White Grubs ranks #1 High and Drought lists tug/grub contradictions", () => {
    const answers = {
      q_symptom: ["irregular_browning"],
      q_season: "late_summer_early_fall",
      q_signs: ["tug_carpet_lift", "visible_grubs"],
    };
    const result = evaluateDiagnostics(answers);
    expect(result.ranked[0]?.id).toBe("INS-01");
    expect(result.ranked[0]?.band).toBe("high");
    const droughtRule = DIAGNOSTIC_RULES.find((r) => r.id === "STR-01")!;
    const droughtScore = scoreCause(droughtRule, answers);
    expect(droughtScore.contradictionList.join(" ")).toMatch(/Carpet-lift|Visible grubs/i);
    expect(droughtScore.rawScore).toBeLessThan(3);
  });

  it("AC-07 Summer Patch, Melting Out, or Herbicide as #1 triggers lab banner", () => {
    const summer = evaluateDiagnostics({
      q_symptom: ["frog_eye_ring"],
      q_species: "kbg",
      q_season: "summer_heat",
      q_pattern: ["rings_arcs"],
      q_soil: "compacted_hard",
    });
    expect(summer.ranked[0]?.id).toBe("DIS-09");
    expect(summer.labEscalation).toBe(true);

    const melting = evaluateDiagnostics({
      q_symptom: ["leaf_spots_lesions", "irregular_browning", "thinning_spindly"],
      q_season: "spring",
      q_weather: ["cool_wet"],
      q_species: "kbg",
      q_history: ["dull_or_low_mowing"],
    });
    expect(melting.ranked[0]?.id).toBe("DIS-08");
    expect(melting.labEscalation).toBe(true);

    const herb = evaluateDiagnostics({
      q_history: ["recent_herbicide"],
      q_pattern: ["stripes_streaks"],
      q_symptom: ["bleached_patches", "chlorosis_yellowing"],
    });
    expect(herb.ranked[0]?.id).toBe("STR-11");
    expect(herb.labEscalation).toBe(true);
  });

  it("AC-08 unchecked field signs appear under What Remains Uncertain", () => {
    const result = evaluateDiagnostics({
      q_symptom: ["irregular_browning", "wilting_footprinting"],
      q_pattern: ["sunny_dry_slopes"],
      q_season: "summer_heat",
      q_weather: ["prolonged_drought_heat"],
      q_soil: "bone_dry_hydrophobic",
      q_signs: ["none_unchecked"],
    });
    expect(result.outcome).toBe("ranked");
    expect(result.displayed.some((c) => c.uncertainList.some((u) => /Unchecked field sign/i.test(u)))).toBe(true);
  });
});
