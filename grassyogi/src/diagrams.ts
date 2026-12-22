const wrap = (title: string, body: string) => `
<svg class="diagram-svg" viewBox="0 0 320 180" role="img" aria-label="${title} schematic diagram, not a photo" xmlns="http://www.w3.org/2000/svg">
  <rect width="320" height="180" fill="#E7EFE4"/>
  <rect x="8" y="8" width="304" height="164" rx="10" fill="#F4F6F1" stroke="#14532D" stroke-width="2"/>
  ${body}
  <text x="16" y="166" font-size="11" font-family="system-ui,sans-serif" fill="#14532D">${title}</text>
</svg>`;

const DIAGRAMS: Record<string, string> = {
  "IMG-DIS-01": wrap("Brown Patch", `
    <circle cx="110" cy="88" r="52" fill="#C4A574" stroke="#6B4F2A" stroke-width="3"/>
    <circle cx="110" cy="88" r="58" fill="none" stroke="#4C3A5A" stroke-width="6" opacity="0.85"/>
    <text x="78" y="92" font-size="11" fill="#3F2A14">6"+ patch</text>
    <rect x="190" y="36" width="28" height="100" rx="12" fill="#7BA05B"/>
    <path d="M196 70 h16 v28 h-16 z" fill="#D8C08A" stroke="#5A3A1A" stroke-width="2"/>
    <text x="186" y="150" font-size="10" fill="#14532D">tan lesion</text>
    <text x="70" y="40" font-size="10" fill="#4C3A5A">smoke ring</text>`),
  "IMG-DIS-02": wrap("Dollar Spot", `
    <circle cx="70" cy="70" r="16" fill="#E8D9A8" stroke="#8A7040"/>
    <circle cx="108" cy="92" r="14" fill="#E8D9A8" stroke="#8A7040"/>
    <circle cx="86" cy="118" r="15" fill="#E8D9A8" stroke="#8A7040"/>
    <text x="48" y="40" font-size="10" fill="#14532D">1–3" spots</text>
    <rect x="190" y="34" width="26" height="108" rx="12" fill="#7BA05B"/>
    <path d="M190 78 h26 v22 h-26 z" fill="#E8D9A8"/>
    <path d="M190 78 h26 M190 100 h26" stroke="#8B3A2A" stroke-width="3"/>
    <text x="176" y="156" font-size="10" fill="#14532D">hourglass</text>`),
  "IMG-DIS-03": wrap("Red Thread", `
    <ellipse cx="100" cy="90" rx="70" ry="40" fill="#E7D3C4"/>
    <rect x="200" y="40" width="18" height="90" rx="8" fill="#8FBF6A"/>
    <path d="M209 40 v-16 m-8 8 l8-10 8 10 m-10 4 l-6-8 m16 8 l6-8" stroke="#C81E3A" stroke-width="3" fill="none"/>
    <text x="188" y="150" font-size="10" fill="#C81E3A">red needles</text>`),
  "IMG-DIS-04": wrap("Pink Patch", `
    <ellipse cx="100" cy="90" rx="70" ry="40" fill="#E8D0D4"/>
    <rect x="200" y="40" width="18" height="90" rx="8" fill="#8FBF6A"/>
    <ellipse cx="209" cy="48" rx="16" ry="10" fill="#E59AB0" opacity="0.9"/>
    <text x="168" y="150" font-size="10" fill="#9A3412">No red needle threads</text>`),
  "IMG-DIS-05": wrap("Snow Molds", `
    <rect x="24" y="36" width="120" height="100" rx="8" fill="#D9DDE0"/>
    <circle cx="60" cy="80" r="4" fill="#5A3A1A"/><circle cx="84" cy="96" r="4" fill="#5A3A1A"/><circle cx="100" cy="70" r="4" fill="#5A3A1A"/>
    <text x="40" y="128" font-size="10">Gray + sclerotia</text>
    <rect x="176" y="36" width="120" height="100" rx="8" fill="#E8D3B8"/>
    <ellipse cx="236" cy="86" rx="40" ry="24" fill="none" stroke="#D9899A" stroke-width="5"/>
    <text x="196" y="128" font-size="10">Pink, no sclerotia</text>`),
  "IMG-DIS-06": wrap("Rust", `
    <rect x="50" y="30" width="28" height="110" rx="12" fill="#7BA05B"/>
    <ellipse cx="64" cy="60" rx="8" ry="5" fill="#E08A1E"/><ellipse cx="64" cy="84" rx="8" ry="5" fill="#E08A1E"/><ellipse cx="64" cy="108" rx="8" ry="5" fill="#E08A1E"/>
    <ellipse cx="200" cy="110" rx="50" ry="22" fill="#3F3F3F"/>
    <circle cx="180" cy="108" r="5" fill="#E08A1E"/><circle cx="200" cy="114" r="5" fill="#E08A1E"/><circle cx="220" cy="106" r="5" fill="#E08A1E"/>
    <text x="168" y="150" font-size="10">orange dust on shoe</text>`),
  "IMG-DIS-07": wrap("Leaf Spot", `
    <rect x="140" y="24" width="36" height="120" rx="16" fill="#7BA05B"/>
    <ellipse cx="158" cy="60" rx="10" ry="7" fill="#5A2A4A"/><ellipse cx="158" cy="60" rx="5" ry="3" fill="#D8C08A"/>
    <ellipse cx="158" cy="92" rx="10" ry="7" fill="#5A2A4A"/><ellipse cx="158" cy="92" rx="5" ry="3" fill="#D8C08A"/>
    <rect x="146" y="124" width="24" height="16" fill="#3F7A3A"/>
    <text x="70" y="90" font-size="11" fill="#14532D">crown intact</text>`),
  "IMG-DIS-08": wrap("Melting Out", `
    <rect x="40" y="110" width="240" height="28" fill="#6B4F2A"/>
    <path d="M80 110 v-50 M120 110 v-40 M160 110 v-55 M200 110 v-36 M240 110 v-48" stroke="#7BA05B" stroke-width="6"/>
    <ellipse cx="160" cy="118" rx="18" ry="10" fill="#2A1A12"/>
    <text x="70" y="40" font-size="11" fill="#14532D">rotting crown / thinning stand</text>`),
  "IMG-DIS-09": wrap("Summer Patch", `
    <circle cx="100" cy="88" r="50" fill="#C4A574"/>
    <circle cx="100" cy="88" r="18" fill="#4F8A3A"/>
    <text x="70" y="40" font-size="10">frog-eye ring</text>
    <path d="M200 50 v70 M220 50 v70 M240 50 v70" stroke="#2A1A12" stroke-width="5"/>
    <path d="M196 90 h50" stroke="#3A2A1A" stroke-width="2" stroke-dasharray="3 2"/>
    <text x="188" y="140" font-size="10">black roots</text>`),
  "IMG-DIS-10": wrap("Fairy Ring", `
    <circle cx="60" cy="80" r="28" fill="none" stroke="#8A7040" stroke-width="8"/>
    <text x="40" y="130" font-size="9">Type I</text>
    <circle cx="160" cy="80" r="28" fill="none" stroke="#2F6B2A" stroke-width="8"/>
    <text x="140" y="130" font-size="9">Type II</text>
    <circle cx="250" cy="70" r="6" fill="#C4A574"/><rect x="247" y="76" width="6" height="14" fill="#E8D9A8"/>
    <circle cx="270" cy="86" r="6" fill="#C4A574"/><rect x="267" y="92" width="6" height="14" fill="#E8D9A8"/>
    <text x="236" y="130" font-size="9">Type III</text>`),
  "IMG-INS-01": wrap("White Grubs", `
    <path d="M50 90 q20-30 50-10 q20 20 10 36 q-30 16-50-6 q-16-12-10-20" fill="#F4F0E0" stroke="#8A7040" stroke-width="2"/>
    <circle cx="58" cy="86" r="8" fill="#8A5A2A"/>
    <text x="40" y="140" font-size="10">C-shaped larva, 6 legs</text>
    <path d="M180 120 h100 v-20 h-100 z" fill="#6B4F2A"/>
    <path d="M180 100 q50-40 100 0" fill="#7BA05B" stroke="#14532D"/>
    <text x="186" y="70" font-size="10">carpet lift</text>`),
  "IMG-INS-02": wrap("Hairy Chinch Bug", `
    <ellipse cx="70" cy="80" rx="22" ry="12" fill="#1A1A1A"/>
    <path d="M58 74 l24 12 M82 74 l-24 12" stroke="#F4F6F1" stroke-width="3"/>
    <text x="40" y="110" font-size="10">adult X wings</text>
    <ellipse cx="150" cy="80" rx="16" ry="10" fill="#E24B2A"/>
    <rect x="142" y="76" width="16" height="4" fill="#F4F6F1"/>
    <text x="128" y="110" font-size="10">nymph</text>
    <rect x="220" y="50" width="50" height="60" fill="none" stroke="#14532D" stroke-width="3"/>
    <ellipse cx="245" cy="70" rx="10" ry="6" fill="#1A1A1A"/>
    <text x="214" y="130" font-size="10">flotation can</text>`),
  "IMG-INS-03": wrap("Bluegrass Billbug", `
    <ellipse cx="70" cy="80" rx="24" ry="12" fill="#3A3A3A"/>
    <path d="M92 80 h18" stroke="#3A3A3A" stroke-width="4"/>
    <text x="40" y="112" font-size="10">snout weevil</text>
    <rect x="140" y="40" width="16" height="90" rx="6" fill="#7BA05B"/>
    <ellipse cx="148" cy="90" rx="6" ry="14" fill="#F4F0E0"/>
    <text x="124" y="146" font-size="10">legless larva</text>
    <path d="M210 120 h70" stroke="#8A7040" stroke-width="6"/>
    <circle cx="230" cy="112" r="3" fill="#C4A574"/><circle cx="246" cy="116" r="3" fill="#C4A574"/>
    <text x="206" y="146" font-size="10">sawdust frass</text>`),
  "IMG-INS-04": wrap("Sod Webworms", `
    <path d="M40 110 q40-40 90-10" fill="none" stroke="#C4A574" stroke-width="10"/>
    <ellipse cx="90" cy="92" rx="22" ry="8" fill="#8AA05A"/>
    <circle cx="70" cy="120" r="3" fill="#3F7A3A"/><circle cx="82" cy="124" r="3" fill="#3F7A3A"/>
    <path d="M180 50 l10 40 M200 46 l-6 44 M220 54 l8 36" stroke="#7BA05B" stroke-width="5"/>
    <text x="40" y="150" font-size="10">silk tunnel + green pellets</text>
    <text x="176" y="120" font-size="10">chewed blades</text>`),
  "IMG-STR-01": wrap("Drought Stress", `
    <rect x="30" y="40" width="160" height="80" fill="#8AA07A"/>
    <ellipse cx="80" cy="80" rx="16" ry="8" fill="#5A6A4A"/>
    <ellipse cx="120" cy="96" rx="16" ry="8" fill="#5A6A4A"/>
    <text x="40" y="36" font-size="10">footprints remain</text>
    <rect x="210" y="40" width="70" height="90" fill="#C4A574"/>
    <rect x="210" y="40" width="70" height="24" fill="#8AA07A"/>
    <text x="214" y="150" font-size="10">dry profile</text>`),
  "IMG-STR-02": wrap("Heat Stress", `
    <circle cx="250" cy="46" r="18" fill="#E0A020"/>
    <path d="M250 20 v-8 M250 80 v8 M222 46 h-8 M278 46 h8" stroke="#E0A020" stroke-width="3"/>
    <path d="M60 130 v-40 M90 130 v-28 M120 130 v-36 M150 130 v-22" stroke="#8AA07A" stroke-width="6"/>
    <text x="40" y="150" font-size="10">stalled shoots, south/west slope</text>`),
  "IMG-STR-03": wrap("Excess Moisture", `
    <path d="M30 70 q80 40 160 0 q40-16 90 10 v60 H30 z" fill="#4A6A7A"/>
    <ellipse cx="120" cy="78" rx="50" ry="12" fill="#7AA0B0"/>
    <path d="M80 110 v20 M110 114 v18 M140 110 v20" stroke="#D0D8C8" stroke-width="4"/>
    <text x="40" y="40" font-size="10">low wet pocket, shallow roots</text>`),
  "IMG-STR-04": wrap("Soil Compaction", `
    <rect x="30" y="100" width="260" height="30" fill="#6B5A3A"/>
    <path d="M50 100 h40 v-20 h-40 z M120 100 h50 v-16 h-50" fill="#8A8A7A"/>
    <path d="M220 40 v50" stroke="#8A8A8A" stroke-width="6"/>
    <path d="M210 90 h20" stroke="#8A8A8A" stroke-width="6"/>
    <text x="40" y="40" font-size="10">probe bounces; wear path</text>`),
  "IMG-STR-05": wrap("Shade Stress", `
    <circle cx="70" cy="50" r="28" fill="#2F5A2A"/>
    <rect x="64" y="76" width="12" height="40" fill="#5A3A1A"/>
    <rect x="120" y="40" width="80" height="100" fill="#C5D0C0"/>
    <path d="M140 130 v-50 M160 130 v-60 M180 130 v-54" stroke="#8AA07A" stroke-width="4"/>
    <path d="M220 130 v-30 M240 130 v-28 M260 130 v-32" stroke="#3F7A3A" stroke-width="6"/>
    <text x="124" y="36" font-size="10">shade vs sun</text>`),
  "IMG-STR-06": wrap("Nutrient Deficiencies", `
    <rect x="50" y="30" width="28" height="110" rx="12" fill="#C8C86A"/>
    <text x="36" y="156" font-size="10">N: older leaves</text>
    <rect x="200" y="30" width="28" height="110" rx="12" fill="#D8D070"/>
    <path d="M214 40 v90" stroke="#3F7A3A" stroke-width="3"/>
    <text x="176" y="156" font-size="10">Fe: green veins</text>`),
  "IMG-STR-07": wrap("Mower Damage", `
    <rect x="40" y="40" width="20" height="90" rx="8" fill="#7BA05B"/>
    <path d="M40 40 h20 l-4 10 h-12 z" fill="#E8E0C8"/>
    <text x="28" y="150" font-size="10">dull blade tips</text>
    <path d="M180 120 h100" stroke="#6B4F2A" stroke-width="10"/>
    <path d="M200 120 v-20 M230 120 v-16 M260 120 v-22" stroke="#8A7040" stroke-width="5"/>
    <text x="186" y="150" font-size="10">scalped crowns</text>`),
  "IMG-STR-08": wrap("Fertilizer Injury", `
    <rect x="40" y="40" width="18" height="100" fill="#C4A060"/>
    <rect x="80" y="40" width="18" height="100" fill="#C4A060"/>
    <rect x="120" y="40" width="18" height="100" fill="#C4A060"/>
    <rect x="200" y="70" width="70" height="50" fill="#8A4A2A"/>
    <text x="40" y="36" font-size="10">spreader stripes</text>
    <text x="200" y="140" font-size="10">spill spot</text>`),
  "IMG-STR-09": wrap("De-Icing Salt Injury", `
    <rect x="30" y="40" width="40" height="100" fill="#8A8A8A"/>
    <rect x="70" y="40" width="50" height="100" fill="#C4A574"/>
    <rect x="120" y="40" width="160" height="100" fill="#4F8A3A"/>
    <text x="74" y="36" font-size="10">1–3 ft band</text>`),
  "IMG-STR-10": wrap("Pet Urine Spots", `
    <circle cx="160" cy="90" r="28" fill="#C4A574"/>
    <circle cx="160" cy="90" r="48" fill="none" stroke="#2F6B2A" stroke-width="14"/>
    <text x="96" y="156" font-size="10">dead center + lush halo</text>`),
  "IMG-STR-11": wrap("Potential Herbicide Injury", `
    <rect x="30" y="40" width="120" height="100" fill="#4F8A3A"/>
    <rect x="150" y="40" width="140" height="100" fill="#C8C86A"/>
    <path d="M150 40 v100" stroke="#9A3412" stroke-width="4"/>
    <text x="40" y="36" font-size="10">boom / drift boundary</text>`),
  "IMG-WTD-01": wrap("Dandelion", `
    <path d="M80 120 q-20-40 0-70 q20 30 0 70" fill="#3F7A3A"/>
    <path d="M100 120 q-10-50 10-80 q16 34-10 80" fill="#3F7A3A"/>
    <path d="M90 50 v-20" stroke="#3F7A3A" stroke-width="3"/>
    <circle cx="90" cy="24" r="12" fill="#E0C020"/>
    <path d="M90 120 v30" stroke="#C4A574" stroke-width="4"/>
    <text x="130" y="80" font-size="11">taproot + milky stem</text>`),
  "IMG-WTD-02": wrap("White Clover", `
    <path d="M40 120 h180" stroke="#3F7A3A" stroke-width="4"/>
    <circle cx="90" cy="80" r="14" fill="#4F8A3A"/><circle cx="112" cy="70" r="14" fill="#4F8A3A"/><circle cx="104" cy="96" r="14" fill="#4F8A3A"/>
    <path d="M96 78 q8 8 16 0" stroke="#E8F0D8" stroke-width="3" fill="none"/>
    <circle cx="200" cy="70" r="18" fill="#F4F6F1" stroke="#8A8A8A"/>
    <text x="40" y="150" font-size="10">V-watermark + white head</text>`),
  "IMG-WTD-03": wrap("Broadleaf Plantain", `
    <ellipse cx="90" cy="90" rx="40" ry="28" fill="#4F8A3A"/>
    <path d="M60 90 h60 M64 80 h52 M64 100 h52" stroke="#D8E8C8" stroke-width="2"/>
    <path d="M180 130 v-80" stroke="#3F7A3A" stroke-width="3"/>
    <path d="M180 50 v-16" stroke="#8A7040" stroke-width="6"/>
    <text x="150" y="150" font-size="10">rat-tail spike</text>`),
  "IMG-WTD-04": wrap("Buckhorn Plantain", `
    <path d="M70 130 q10-80 20-100 q8 40 4 100" fill="#4F8A3A"/>
    <path d="M100 130 q8-70 16-90 q6 36 2 90" fill="#4F8A3A"/>
    <path d="M180 130 v-70" stroke="#3F7A3A" stroke-width="3"/>
    <ellipse cx="180" cy="50" rx="8" ry="16" fill="#8A7040"/>
    <text x="150" y="150" font-size="10">bullet seedhead</text>`),
  "IMG-WTD-05": wrap("Ground Ivy", `
    <rect x="50" y="70" width="18" height="18" fill="#3F7A3A"/>
    <text x="46" y="60" font-size="10">square stem</text>
    <ellipse cx="140" cy="70" rx="22" ry="16" fill="#4F8A3A"/>
    <ellipse cx="180" cy="70" rx="22" ry="16" fill="#4F8A3A"/>
    <circle cx="230" cy="100" r="10" fill="#6A4A9A"/>
    <text x="40" y="140" font-size="10">scalloped leaves, mint odor</text>`),
  "IMG-WTD-06": wrap("Common Chickweed", `
    <path d="M40 120 q80-40 160 0" stroke="#3F7A3A" stroke-width="4" fill="none"/>
    <ellipse cx="90" cy="90" rx="14" ry="8" fill="#4F8A3A"/>
    <ellipse cx="120" cy="90" rx="14" ry="8" fill="#4F8A3A"/>
    <path d="M150 120 v-40" stroke="#14532D" stroke-width="2" stroke-dasharray="2 3"/>
    <text x="40" y="150" font-size="10">single line of stem hairs</text>`),
  "IMG-WTD-07": wrap("Yellow Woodsorrel", `
    <path d="M80 130 v-50" stroke="#3F7A3A" stroke-width="3"/>
    <path d="M80 80 l-20-16 l8 20 z M80 80 l20-16 l-8 20 z M80 80 l0-24 l10 16 z" fill="#4F8A3A"/>
    <circle cx="180" cy="70" r="12" fill="#E0C020"/>
    <text x="40" y="150" font-size="10">heart leaflets, no watermark</text>`),
  "IMG-WTD-08": wrap("Wild Violet", `
    <path d="M90 70 q-24 10-10 36 q20 16 36-4 q10-24-26-32" fill="#2F6B2A"/>
    <path d="M90 110 v30" stroke="#5A3A1A" stroke-width="6"/>
    <circle cx="200" cy="70" r="16" fill="#6A4A9A"/>
    <text x="40" y="156" font-size="10">waxy heart leaf + rhizome</text>`),
  "IMG-WTD-09": wrap("Crabgrass", `
    <path d="M160 110 l-70-20 M160 110 l70-20 M160 110 l-40 30 M160 110 l40 30 M160 110 v-40" stroke="#7BA05B" stroke-width="6"/>
    <text x="40" y="40" font-size="10">star-like clump, jagged ligule</text>
    <path d="M230 40 l20 8 M230 40 l20-4 M230 40 l16 16" stroke="#8A7040" stroke-width="3"/>`),
  "IMG-WTD-10": wrap("Goosegrass", `
    <ellipse cx="160" cy="90" rx="70" ry="36" fill="#7BA05B"/>
    <ellipse cx="160" cy="90" rx="22" ry="14" fill="#E8E8D8"/>
    <text x="96" y="150" font-size="10">silvery-white center</text>`),
  "IMG-WTD-11": wrap("Annual Bluegrass", `
    <path d="M80 130 v-50 M100 130 v-60 M120 130 v-46" stroke="#A8C878" stroke-width="6"/>
    <path d="M90 70 q10-16 20 0" fill="none" stroke="#A8C878" stroke-width="4"/>
    <path d="M200 130 v-70 M200 60 l-16-10 M200 60 l16-10 M200 70 l-18 4 M200 70 l18 4" stroke="#D8D8C8" stroke-width="3"/>
    <text x="40" y="40" font-size="10">boat tip + seedheads</text>`),
  "IMG-WTD-12": wrap("Quackgrass", `
    <rect x="140" y="40" width="16" height="90" rx="6" fill="#7A8A6A"/>
    <path d="M140 90 q-20 0-24 16 M156 90 q20 0 24 16" stroke="#7A8A6A" stroke-width="5" fill="none"/>
    <path d="M80 140 q40-10 80 0 q40 10 80 0" stroke="#F4F6F1" stroke-width="6"/>
    <text x="40" y="36" font-size="10">clasping auricles</text>`),
  "IMG-WTD-13": wrap("Yellow Nutsedge", `
    <polygon points="150,40 170,50 160,130 140,120" fill="#C8C84A"/>
    <polygon points="160,70 200,50 190,80" fill="#C8C84A"/>
    <polygon points="150,80 110,60 120,90" fill="#C8C84A"/>
    <circle cx="120" cy="140" r="8" fill="#C4A574"/>
    <text x="40" y="36" font-size="10">triangular stem, 3 ranks</text>`),
  "IMG-WTD-14": wrap("Kentucky Bluegrass", `
    <path d="M150 30 q20 20 0 50 q-20-30 0-50" fill="#2F6B2A"/>
    <path d="M150 50 v80" stroke="#2F6B2A" stroke-width="4"/>
    <path d="M146 70 v50 M154 70 v50" stroke="#D8E8C8" stroke-width="2"/>
    <path d="M80 140 q40-10 80 0" stroke="#2F6B2A" stroke-width="5"/>
    <text x="40" y="36" font-size="10">boat tip, railroad tracks</text>`),
  "IMG-WTD-15": wrap("Perennial Ryegrass", `
    <path d="M150 30 l12 90 h-24 z" fill="#2F6B2A"/>
    <path d="M150 40 l8 70" stroke="#D8F0C8" stroke-width="4"/>
    <rect x="140" y="120" width="20" height="16" fill="#A04A5A"/>
    <text x="40" y="36" font-size="10">glossy underside, red base</text>`),
  "IMG-WTD-16": wrap("Tall Fescue", `
    <rect x="130" y="30" width="40" height="100" rx="8" fill="#4F7A3A"/>
    <path d="M138 40 v80 M150 40 v80 M162 40 v80" stroke="#D8E8C8" stroke-width="2"/>
    <text x="40" y="150" font-size="10">rolled vernation, deep ribs</text>`),
  "IMG-WTD-17": wrap("Fine Fescues", `
    <path d="M100 130 v-80 M112 130 v-86 M124 130 v-78 M136 130 v-84" stroke="#4F7A3A" stroke-width="2"/>
    <rect x="96" y="120" width="44" height="16" fill="#8A4A3A"/>
    <text x="40" y="40" font-size="10">needle blades &lt;1.5 mm</text>`),
};

export const DIAGRAM_IDS = Object.keys(DIAGRAMS);

export function renderDiagram(assetId: string): string {
  return DIAGRAMS[assetId] ?? wrap("Missing diagram", `<text x="40" y="90" font-size="12">Diagram unavailable</text>`);
}
