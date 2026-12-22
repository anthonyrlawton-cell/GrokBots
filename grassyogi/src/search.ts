import { SEARCH_BUDGET_MS } from "./config";
import { ALL_ENTRIES } from "./data/entries";
import { FIELD_CHECKS } from "./data/field-checks";
import type { SearchHit } from "./types";

interface IndexedDoc {
  id: string;
  kind: SearchHit["kind"];
  title: string;
  subtitle: string;
  href: string;
  haystack: string;
}

const CALIBRATION_DOCS: IndexedDoc[] = [
  {
    id: "cal-liquid",
    kind: "calibration",
    title: "Liquid Calibration",
    subtitle: "Plain-water rate, tank coverage, finished spray volume",
    href: "#/calibration/liquid",
    haystack: "liquid calibration sprayer tank coverage finished spray volume plain water rate",
  },
  {
    id: "cal-granular",
    kind: "calibration",
    title: "Granular Calibration",
    subtitle: "Dry-catch rate and amount required",
    href: "#/calibration/granular",
    haystack: "granular spreader dry catch calibration pounds bags",
  },
  {
    id: "cal-units",
    kind: "calibration",
    title: "Unit Conversions",
    subtitle: "Area, liquid, weight, and application rate",
    href: "#/calibration/units",
    haystack: "unit conversions acres gallons ounces pounds",
  },
  {
    id: "cal-rigs",
    kind: "calibration",
    title: "Saved Equipment Profiles",
    subtitle: "Offline sprayer and spreader rigs",
    href: "#/calibration/rigs",
    haystack: "saved equipment profiles rigs sprayer spreader",
  },
];

const INDEX: IndexedDoc[] = [
  {
    id: "diagnose",
    kind: "diagnose",
    title: "Diagnose",
    subtitle: "Guided offline symptom screen",
    href: "#/diagnose",
    haystack: "diagnose screening symptoms field checks plausibility",
  },
  ...ALL_ENTRIES.map((e) => ({
    id: e.id,
    kind: "entry" as const,
    title: e.name,
    subtitle: e.scientificName ?? e.module,
    href: `#/entry/${e.id}`,
    haystack: [
      e.id,
      e.name,
      e.scientificName ?? "",
      e.summary,
      e.seasonAndConditions,
      e.damagePattern,
      ...e.hostsOrAffected,
      ...e.distinguishingSigns,
      ...e.aliases,
      ...e.keywords,
      ...e.lookalikes.map((l) => `${l.name} ${l.howToTellApart}`),
    ]
      .join(" ")
      .toLowerCase(),
  })),
  ...FIELD_CHECKS.map((c) => ({
    id: c.id,
    kind: "field_check" as const,
    title: c.name,
    subtitle: "Common field check",
    href: `#/checks/${c.id}`,
    haystack: [c.id, c.name, c.summary, ...c.aliases, ...c.steps].join(" ").toLowerCase(),
  })),
  ...CALIBRATION_DOCS,
];

export function searchCatalog(query: string): { hits: SearchHit[]; elapsedMs: number } {
  const start = typeof performance !== "undefined" ? performance.now() : Date.now();
  const q = query.trim().toLowerCase();
  if (!q) return { hits: [], elapsedMs: 0 };
  const tokens = q.split(/\s+/).filter(Boolean);
  const hits: SearchHit[] = [];
  for (const doc of INDEX) {
    const title = doc.title.toLowerCase();
    let score = 0;
    if (title === q) score += 100;
    if (title.includes(q) || doc.haystack.includes(q)) score += 40;
    for (const token of tokens) {
      if (title.includes(token)) score += 12;
      else if (doc.haystack.includes(token)) score += 6;
    }
    if (score > 0) {
      hits.push({
        id: doc.id,
        kind: doc.kind,
        title: doc.title,
        subtitle: doc.subtitle,
        href: doc.href,
        score,
      });
    }
  }
  hits.sort((a, b) => b.score - a.score || a.title.localeCompare(b.title));
  const elapsedMs = (typeof performance !== "undefined" ? performance.now() : Date.now()) - start;
  if (elapsedMs > SEARCH_BUDGET_MS) {
    // Still return results; tests assert the budget on typical queries.
  }
  return { hits, elapsedMs };
}
