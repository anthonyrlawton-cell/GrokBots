import type { FieldCheck } from "../types";

export const FIELD_CHECKS: FieldCheck[] = [
  {
    id: "tug-test",
    name: "Tug Test",
    summary:
      "White grubs vs. billbugs vs. drought/disease — lift turf like carpet = grubs; individual stems snap easily with sawdust frass = billbugs; firm roots = check foliar disease/drought.",
    steps: [
      "Grasp a handful of affected turf and pull upward with steady force.",
      "If the sod lifts like loose carpet and roots are chewed, suspect white grubs and confirm with a square-foot count.",
      "If individual stems snap easily and hollow bases hold sawdust-like frass, suspect bluegrass billbug.",
      "If roots stay firmly anchored, check foliar disease, drought, or piercing-sucking insects next.",
    ],
    aliases: ["tug test", "carpet lift", "sod lift"],
    sourceIds: ["SRC-08", "SRC-10", "SRC-38", "SRC-40"],
  },
  {
    id: "soap-flush",
    name: "Soap Flush / Flotation Can",
    summary:
      "1–2 tbsp dish soap in 1–2 gal water over 2×2 ft, or open-ended can filled with water for 10 min → brings up hairy chinch bugs & sod webworms.",
    steps: [
      "Work at the green/brown margin, not the fully dead center.",
      "Soap flush: mix 1–2 tbsp liquid dish soap in 1–2 gal water and pour over a 2×2 ft area.",
      "Flotation can: press an open-ended metal can 2 in into soil, fill with water, and keep full for 10 minutes.",
      "Watch for chinch bugs floating or webworm caterpillars wriggling to the surface within 5–10 minutes.",
    ],
    aliases: ["soap flush", "flotation can", "flotation check", "chinch flush"],
    sourceIds: ["SRC-09", "SRC-10", "SRC-26", "SRC-39"],
  },
  {
    id: "grub-check",
    name: "Square-Foot Grub Check",
    summary: "Spade 3-sided 12\"×12\" flap, fold back 2–3\" deep, count C-shaped larvae per sq ft.",
    steps: [
      "Cut three sides of a 12×12 in (1 sq ft) turf flap with a flat spade.",
      "Fold the flap back 2–3 in deep and inspect soil and roots.",
      "Count creamy-white C-shaped larvae with tan heads and 3 pairs of legs.",
      "Sample several spots. Consult UMass/Cornell IPM thresholds rather than guessing a treatment.",
    ],
    aliases: ["grub check", "square foot", "white grub count", "raster"],
    sourceIds: ["SRC-08", "SRC-10", "SRC-38"],
  },
  {
    id: "probe-soil",
    name: "Screwdriver Compaction & Moisture Probe",
    summary:
      "Push 6\" screwdriver into soil: bounces off dry/hard = compaction or hydrophobic dry spot; slides into soupy mud = excess moisture.",
    steps: [
      "Push a 6 in screwdriver into the soil in the affected area and in a healthy comparison spot.",
      "If it bounces off dry, hard, or water-repellent soil, check compaction or hydrophobic dry spot.",
      "If it slides into soupy mud, check excess moisture and drainage.",
      "Note topography, traffic patterns, and recent irrigation.",
    ],
    aliases: ["probe soil", "screwdriver", "compaction probe", "moisture probe"],
    sourceIds: ["SRC-14", "SRC-15", "SRC-53"],
  },
  {
    id: "blade-tip",
    name: "Blade-Tip Shred Check",
    summary:
      "Inspect cut leaf tips: ragged/frayed white-tan tips across whole lawn = dull mower blade, not foliar blight.",
    steps: [
      "Inspect 10 random cut blade tips up close.",
      "Ragged, frayed, bleached tips across the whole mowed area point to a dull blade.",
      "Scalping shows brown exposed stems/crowns on ridges or after cutting more than one-third of height.",
      "Mid-blade lesions or mycelium point away from mower damage.",
    ],
    aliases: ["blade tip", "dull blade", "shred check", "scalping"],
    sourceIds: ["SRC-53", "SRC-57"],
  },
  {
    id: "morning-lesion",
    name: "Morning Mycelium & Lesion Check",
    summary:
      "Inspect at dew/dawn for cobwebby mycelium, smoke ring, hourglass lesions, or coral-red threads.",
    steps: [
      "Walk the site at dew or dawn before the canopy dries.",
      "Look for cobwebby mycelium, a gray-purple smoke ring, hourglass lesions, or coral-red threads.",
      "Inspect individual blades at the patch margin with a hand lens if needed.",
      "Recheck after dew dries — some mycelium vanishes and is easy to miss later.",
    ],
    aliases: ["morning mycelium", "smoke ring", "hourglass", "lesion check", "dew check"],
    sourceIds: ["SRC-01", "SRC-02", "SRC-11", "SRC-29", "SRC-30"],
  },
  {
    id: "collar-stem",
    name: "Collar & Stem Check (Weed/Turf ID)",
    summary:
      "Roll stem between fingers: triangular = sedge; check vernation folded vs. rolled, ligule, auricles, boat-shaped tip.",
    steps: [
      "Roll the stem between fingers: a triangular stem indicates a sedge.",
      "Check vernation (folded vs rolled), ligule, auricles, and leaf tip.",
      "Kentucky bluegrass and annual bluegrass have boat-shaped tips; perennial ryegrass has a glossy underside.",
      "Use the Weeds & Turf atlas to compare lookalikes before any control decision.",
    ],
    aliases: ["collar", "stem check", "triangular stem", "vernation", "ligule", "sedges have edges"],
    sourceIds: ["SRC-17", "SRC-41", "SRC-44"],
  },
];

export const FIELD_CHECK_BY_ID = Object.fromEntries(FIELD_CHECKS.map((c) => [c.id, c]));
