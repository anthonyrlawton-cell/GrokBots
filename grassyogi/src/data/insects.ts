import type { ReferenceEntry } from "../types";

const D = "Diagram (not a photo)" as const;

export const INSECTS: ReferenceEntry[] = [
  {
    id: "INS-01",
    module: "insects",
    name: "White Grubs",
    scientificName: "Japanese beetle, Oriental beetle, European chafer, Asiatic garden beetle",
    summary: "Root-feeding C-shaped larvae that let turf lift like loose carpet.",
    hostsOrAffected: ["Most cool-season lawns", "Irrigated and drought-stressed turf"],
    seasonAndConditions:
      "Adults emerge June–July and lay eggs in moist turf; young grubs hatch late July–August and feed aggressively late August through October; brief secondary feeding April–May.",
    distinguishingSigns: [
      "Soft, spongy turf",
      "Turf pulls up cleanly like loose carpet because roots are chewed off",
      "Creamy-white C-shaped larvae with tan/brown heads and 3 pairs of legs in the top 1–3 in of soil",
    ],
    damagePattern: "Irregular wilting, yellowing, and browning in late summer/early fall (or spring) that fails to respond to watering; secondary animal digging.",
    lookalikes: [
      { name: "Drought stress", entryId: "STR-01", howToTellApart: "Roots remain firmly anchored." },
      { name: "Bluegrass billbug", entryId: "INS-03", howToTellApart: "Individual stems snap with sawdust frass; carpet does not roll back." },
      { name: "Chinch bugs", entryId: "INS-02", howToTellApart: "Roots intact; bugs appear in flotation/soap flush." },
    ],
    verificationSteps: [
      "Cut 3 sides of a 12×12 in turf flap, peel back 2–3 in deep, and count grubs per sq ft.",
      "Identify species by anal raster pattern with a 10× hand lens.",
      "Consult UMass/Cornell IPM thresholds rather than guessing.",
    ],
    ipmNextSteps: [
      "Maintain deep, healthy root systems (higher mowing height, proper irrigation, aeration) to raise tolerance.",
      "Allow summer dormancy where practical during adult egg-laying if appropriate.",
      "Overseed damaged areas in early fall.",
      "Consider biologicals (e.g., entomopathogenic nematodes) timed to susceptible stages if warranted; monitor before any intervention.",
    ],
    diagramAssetId: "IMG-INS-01",
    diagramLabel: D,
    sourceIds: ["SRC-08", "SRC-10", "SRC-22", "SRC-26", "SRC-38"],
    aliases: ["white grubs", "grubs", "japanese beetle", "carpet lift"],
    keywords: ["tug test", "c-shaped larvae", "visible grubs"],
  },
  {
    id: "INS-02",
    module: "insects",
    name: "Hairy Chinch Bug",
    scientificName: "Blissus leucopterus hirtus",
    summary: "Piercing-sucking insect of sunny dry turf; frequently co-occurs with drought stress.",
    hostsOrAffected: ["Fine fescue", "Kentucky bluegrass", "Sunny dry lawns"],
    seasonAndConditions:
      "Adults overwinter in thatch/landscape borders; two generations per year in much of southern/central New England (peak feeding late June–July and August–early September).",
    distinguishingSigns: [
      "Tiny bright red-to-orange nymphs with a white band across the back",
      "Adults ~3/16 in black with shiny white folded wings forming an X-pattern",
      "Roots remain intact (fails carpet-lift tug test)",
    ],
    damagePattern: "Irregular yellowing-to-straw-brown patches starting in full sun, hot, dry areas that expand even if watered.",
    lookalikes: [
      { name: "Drought stress", entryId: "STR-01", howToTellApart: "Frequently co-occurs. Drought recovers after deep soaking; chinch bug damage keeps expanding and shows insects in flotation/soap test." },
      { name: "White grubs", entryId: "INS-01", howToTellApart: "Roots chewed off." },
      { name: "Summer patch", entryId: "DIS-09", howToTellApart: "Frog-eye ring, blackened roots." },
    ],
    verificationSteps: [
      "Flotation can: press an open-ended metal can 2 in into soil at the green/brown margin, fill with water, keep full 10 min.",
      "Soap flush: 1–2 tbsp liquid dish soap in 1–2 gal water poured over 2×2 ft margin.",
    ],
    ipmNextSteps: [
      "Reduce excessive thatch (>0.5 in).",
      "Keep turf adequately irrigated during hot, dry spells (moist conditions favor naturally occurring Beauveria fungal pathogens).",
      "Overseed with endophyte-enhanced perennial ryegrass or tall/fine fescues (SRC-10).",
    ],
    diagramAssetId: "IMG-INS-02",
    diagramLabel: D,
    sourceIds: ["SRC-10", "SRC-22", "SRC-26", "SRC-39"],
    aliases: ["chinch", "chinch bug", "hairy chinch bug", "soap flush"],
    keywords: ["flotation can", "sunny dry slopes", "x-pattern wings"],
  },
  {
    id: "INS-03",
    module: "insects",
    name: "Bluegrass Billbug",
    scientificName: "Sphenophorus parvulus",
    summary: "Stem-boring weevil of Kentucky bluegrass; stems snap with sawdust-like frass.",
    hostsOrAffected: ["Kentucky bluegrass"],
    seasonAndConditions:
      "Adult weevils walk across pavement in May–June; legless larvae hollow stems in June–July, then feed on crowns/roots in July–August.",
    distinguishingSigns: [
      "Stem tug test: browned stems break off at the crown",
      "Hollow stem bases packed with fine tan sawdust-like frass",
      "Larvae are plump, white, brown-headed, and legless (unlike 6-legged white grubs)",
    ],
    damagePattern: "Small scattered dead spots coalescing into irregular brown patches in mid-to-late summer, often along sidewalks/driveways.",
    lookalikes: [
      { name: "Drought stress", entryId: "STR-01", howToTellApart: "Stems stay anchored, no sawdust frass." },
      { name: "White grubs", entryId: "INS-01", howToTellApart: "Entire sod rolls up; larvae have 6 legs." },
      { name: "Melting out", entryId: "DIS-08", howToTellApart: "Dark rotted crowns, no sawdust frass or hollowed stems." },
    ],
    verificationSteps: [
      "Grab a small tuft of browned stems and pull straight up.",
      "Inspect hollow stem bases for sawdust-like frass and legless larvae.",
    ],
    ipmNextSteps: [
      "Overseed KBG lawns with endophyte-enhanced perennial ryegrass, tall fescue, or fine fescues.",
      "Maintain healthy turf vigor and moderate irrigation so turf outgrows light feeding.",
      "Scout sidewalks in May–June for walking adult weevils.",
    ],
    diagramAssetId: "IMG-INS-03",
    diagramLabel: D,
    sourceIds: ["SRC-10", "SRC-22", "SRC-26", "SRC-40"],
    aliases: ["billbug", "bluegrass billbug", "sawdust frass"],
    keywords: ["stem sawdust frass", "legless larvae", "snout weevil"],
  },
  {
    id: "INS-04",
    module: "insects",
    name: "Sod Webworms",
    scientificName: "Crambinae — e.g., bluegrass/larger sod webworm",
    summary: "Night-feeding caterpillars that chew blades and leave silk tunnels with green fecal pellets.",
    hostsOrAffected: ["Cool-season lawns", "Sunny dry turf"],
    seasonAndConditions: "1–2 generations/year in New England; peak larval feeding July–September during hot dry periods. Adults fly zigzag at dusk.",
    distinguishingSigns: [
      "Grass blades chewed down unevenly to the crown or notched along edges",
      "Silk-lined tunnels in thatch containing tiny bright-green fecal pellets",
      "Spotted tan/gray-green caterpillars (~3/4 in mature) feeding at night",
    ],
    damagePattern: "Small irregular brown spots that coalesce into ragged brown patches; increased bird pecking.",
    lookalikes: [
      { name: "Drought stress", entryId: "STR-01", howToTellApart: "Blades intact, not chewed." },
      { name: "Hairy chinch bugs", entryId: "INS-02", howToTellApart: "Piercing-sucking injury, no chewed blades or green pellets." },
      { name: "Dollar spot", entryId: "DIS-02", howToTellApart: "Hourglass lesions, no chewing/pellets." },
    ],
    verificationSteps: [
      "Soap flush (1–2 tbsp dish soap in 1–2 gal water over 2×2 ft) at patch margin.",
      "Part thatch to inspect for silk tubes and green pellets.",
    ],
    ipmNextSteps: [
      "Irrigate and maintain steady turf growth so healthy grass outgrows light feeding.",
      "Avoid excessive thatch.",
      "Incorporate endophyte-enhanced perennial ryegrass or fescues.",
      "Encourage natural predators and avoid broad-spectrum sprays that wipe out beneficial insects.",
    ],
    diagramAssetId: "IMG-INS-04",
    diagramLabel: D,
    sourceIds: ["SRC-09", "SRC-10", "SRC-22", "SRC-26"],
    aliases: ["sod webworm", "webworms", "green frass"],
    keywords: ["chewed blades", "silk tunnels", "soap flush"],
  },
];
