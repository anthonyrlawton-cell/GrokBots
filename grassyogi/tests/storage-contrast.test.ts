import { describe, expect, it } from "vitest";
import { loadProfiles, loadTheme, saveProfiles } from "../src/storage";

function relLuminance(hex: string): number {
  const n = hex.replace("#", "");
  const rgb = [0, 2, 4].map((i) => parseInt(n.slice(i, i + 2), 16) / 255).map((c) =>
    c <= 0.03928 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4,
  );
  return 0.2126 * rgb[0] + 0.7152 * rgb[1] + 0.0722 * rgb[2];
}

function contrast(a: string, b: string): number {
  const l1 = relLuminance(a);
  const l2 = relLuminance(b);
  const [hi, lo] = l1 > l2 ? [l1, l2] : [l2, l1];
  return (hi + 0.05) / (lo + 0.05);
}

describe("theme contrast and storage recovery", () => {
  it("Light Outdoor and Dark primary text exceed 7:1 on surface", () => {
    expect(contrast("#0E1F14", "#FFFFFF")).toBeGreaterThanOrEqual(7);
    expect(contrast("#F1F6F1", "#18241C")).toBeGreaterThanOrEqual(7);
    expect(contrast("#334A3B", "#FFFFFF")).toBeGreaterThanOrEqual(7);
    expect(contrast("#B7C9BC", "#18241C")).toBeGreaterThanOrEqual(7);
  });

  it("AC-22 corrupt profiles JSON recovers to empty list", () => {
    const store = new Map<string, string>();
    const localStorageMock = {
      getItem: (k: string) => store.get(k) ?? null,
      setItem: (k: string, v: string) => {
        store.set(k, v);
      },
      removeItem: (k: string) => {
        store.delete(k);
      },
    };
    Object.defineProperty(globalThis, "localStorage", { value: localStorageMock, configurable: true });
    store.set("grassyogi_profiles_v1", "{not-json");
    const loaded = loadProfiles();
    expect(loaded.recovered).toBe(true);
    expect(loaded.profiles).toEqual([]);
    saveProfiles([]);
    store.set("grassyogi_theme_v1", "\"neon\"");
    expect(loadTheme().theme).toBe("light");
  });
});
