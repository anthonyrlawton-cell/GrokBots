import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { describe, expect, it } from "vitest";
import { ALL_ENTRIES, DISEASES, INSECTS, STRESSORS, WEEDS_TURF } from "../src/data/entries";
import { SOURCE_BY_ID, SOURCES } from "../src/data/sources";
import { DIAGRAM_IDS, renderDiagram } from "../src/diagrams";
import { searchCatalog } from "../src/search";
import { REVIEW_NOTICE } from "../src/config";

const EXPECTED_SOURCES: Record<string, string[]> = {
  "DIS-01": ["SRC-01", "SRC-11", "SRC-20", "SRC-29", "SRC-62"],
  "DIS-02": ["SRC-02", "SRC-11", "SRC-21", "SRC-30", "SRC-62"],
  "DIS-03": ["SRC-03", "SRC-11", "SRC-31", "SRC-62"],
  "DIS-04": ["SRC-03", "SRC-11", "SRC-32", "SRC-62"],
  "DIS-05": ["SRC-04", "SRC-11", "SRC-33", "SRC-34", "SRC-63"],
  "DIS-06": ["SRC-11", "SRC-35", "SRC-62"],
  "DIS-07": ["SRC-05", "SRC-11", "SRC-36", "SRC-62"],
  "DIS-08": ["SRC-05", "SRC-11", "SRC-36", "SRC-62"],
  "DIS-09": ["SRC-06", "SRC-11", "SRC-19", "SRC-37", "SRC-62"],
  "DIS-10": ["SRC-07", "SRC-11", "SRC-62"],
  "INS-01": ["SRC-08", "SRC-10", "SRC-22", "SRC-26", "SRC-38"],
  "INS-02": ["SRC-10", "SRC-22", "SRC-26", "SRC-39"],
  "INS-03": ["SRC-10", "SRC-22", "SRC-26", "SRC-40"],
  "INS-04": ["SRC-09", "SRC-10", "SRC-22", "SRC-26"],
  "STR-01": ["SRC-13", "SRC-14", "SRC-53"],
  "STR-02": ["SRC-13", "SRC-14", "SRC-53"],
  "STR-03": ["SRC-06", "SRC-53", "SRC-56"],
  "STR-04": ["SRC-15", "SRC-53", "SRC-65"],
  "STR-05": ["SRC-16", "SRC-53", "SRC-64"],
  "STR-06": ["SRC-24", "SRC-53", "SRC-12"],
  "STR-07": ["SRC-53", "SRC-57"],
  "STR-08": ["SRC-24", "SRC-53", "SRC-58"],
  "STR-09": ["SRC-27", "SRC-54", "SRC-63"],
  "STR-10": ["SRC-27", "SRC-52"],
  "STR-11": ["SRC-19", "SRC-28", "SRC-59", "SRC-60"],
  "WTD-01": ["SRC-17", "SRC-59"],
  "WTD-02": ["SRC-17", "SRC-46"],
  "WTD-03": ["SRC-17", "SRC-59"],
  "WTD-04": ["SRC-17", "SRC-59"],
  "WTD-05": ["SRC-17", "SRC-45"],
  "WTD-06": ["SRC-17", "SRC-49"],
  "WTD-07": ["SRC-17", "SRC-48"],
  "WTD-08": ["SRC-17", "SRC-47"],
  "WTD-09": ["SRC-17", "SRC-42", "SRC-61"],
  "WTD-10": ["SRC-17", "SRC-43", "SRC-61"],
  "WTD-11": ["SRC-17", "SRC-41"],
  "WTD-12": ["SRC-17", "SRC-41"],
  "WTD-13": ["SRC-17", "SRC-44"],
  "WTD-14": ["SRC-41", "SRC-64"],
  "WTD-15": ["SRC-41", "SRC-64"],
  "WTD-16": ["SRC-41", "SRC-64"],
  "WTD-17": ["SRC-16", "SRC-41", "SRC-64"],
};

describe("data completeness AC-27–AC-29", () => {
  it("AC-27 atlas coverage counts and weed tabs", () => {
    expect(DISEASES).toHaveLength(10);
    expect(INSECTS).toHaveLength(4);
    expect(STRESSORS).toHaveLength(11);
    expect(WEEDS_TURF).toHaveLength(17);
    expect(WEEDS_TURF.filter((e) => e.subCategory === "broadleaf")).toHaveLength(8);
    expect(WEEDS_TURF.filter((e) => e.subCategory === "grassy")).toHaveLength(4);
    expect(WEEDS_TURF.filter((e) => e.subCategory === "sedge")).toHaveLength(1);
    expect(WEEDS_TURF.filter((e) => e.subCategory === "cool_season_turf")).toHaveLength(4);
    expect(ALL_ENTRIES).toHaveLength(42);
  });

  it("AC-28 every entry has a Diagram (not a photo) SVG and matching asset id", () => {
    expect(DIAGRAM_IDS).toHaveLength(42);
    for (const entry of ALL_ENTRIES) {
      expect(entry.diagramLabel).toBe("Diagram (not a photo)");
      expect(DIAGRAM_IDS).toContain(entry.diagramAssetId);
      const svg = renderDiagram(entry.diagramAssetId);
      expect(svg).toContain("<svg");
      expect(svg.toLowerCase()).not.toContain(".jpg");
      expect(svg.toLowerCase()).not.toContain(".png");
    }
  });

  it("AC-29 citations match source inventory and review notice exists", () => {
    expect(SOURCES).toHaveLength(65);
    for (const entry of ALL_ENTRIES) {
      expect(entry.sourceIds).toEqual(EXPECTED_SOURCES[entry.id]);
      for (const id of entry.sourceIds) {
        expect(SOURCE_BY_ID[id]).toBeTruthy();
      }
    }
    expect(REVIEW_NOTICE).toMatch(/Anthony Lawton/);
    const inventory = readFileSync(resolve("docs/source-inventory.md"), "utf8");
    expect(inventory).toContain("SRC-65");
    expect(inventory).toContain("IMG-WTD-17");
    expect(inventory).toContain("Branding / Splash Art");
    expect(inventory).toContain("splash-grasshopper-yogi.png");
  });

  it("splash branding art is separate from the 42 scientific diagrams", () => {
    expect(ALL_ENTRIES.every((e) => e.diagramAssetId.startsWith("IMG-"))).toBe(true);
    expect(ALL_ENTRIES.some((e) => e.diagramAssetId.toLowerCase().includes("splash"))).toBe(false);
  });

  it("does not include fabricated pesticide prescriptions or product rates", () => {
    const blob = JSON.stringify(ALL_ENTRIES).toLowerCase();
    expect(blob).not.toMatch(/\d+(\.\d+)?\s*(oz|fl oz|lb)\s*\/\s*(1,?000|acre)/);
    expect(blob).not.toContain("apply pesticide");
  });
});

describe("search AC-24", () => {
  it.each(["hourglass", "smoke ring", "tug test", "triangular", "nutsedge", "chinch"])(
    "finds %s offline within 100ms",
    (query) => {
      const { hits, elapsedMs } = searchCatalog(query);
      expect(hits.length).toBeGreaterThan(0);
      expect(elapsedMs).toBeLessThan(100);
    },
  );
});
