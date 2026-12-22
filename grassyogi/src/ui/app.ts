import {
  APP_NAME,
  APP_TAGLINE,
  BANNER_PRACTICE_EXAMPLE,
  CALLOUT_FINISHED_SPRAY,
  DISCLAIMER_FIELD_SCREENING,
  EMPTY_PROFILES_WIT,
  EMPTY_SEARCH_WIT,
  INSUFFICIENT_EVIDENCE_COPY,
  LABEL_USABLE_TANK,
  REVIEW_NOTICE,
} from "../config";
import {
  computeTankAndJob,
  convertArea,
  convertLiquid,
  convertRate,
  convertWeight,
  formatGallons,
  formatRate,
  formatSqFt,
  galPerAcreFromRate,
  gallonsFromInput,
  granularJobLb,
  granularRateLbPerM,
  lbPerAcreFromRate,
  liquidRateGalPerM,
  parsePositiveNumber,
  poundsFromInput,
  PRACTICE_EXAMPLES,
  type AreaUnit,
  type LiquidUnit,
  type RateUnit,
  type WeightUnit,
} from "../calibration";
import { DISEASES, ENTRY_BY_ID, INSECTS, STRESSORS, WEEDS_TURF } from "../data/entries";
import { FIELD_CHECK_BY_ID, FIELD_CHECKS } from "../data/field-checks";
import {
  CALIBRATION_GRANULAR_SOURCES,
  CALIBRATION_LIQUID_SOURCES,
  LAB_SOURCES,
  SOURCE_BY_ID,
} from "../data/sources";
import { renderDiagram } from "../diagrams";
import { bandLabel, evaluateDiagnostics } from "../diagnostic";
import { DIAGNOSTIC_QUESTIONS, UNKNOWN_VALUES } from "../questions";
import { searchCatalog } from "../search";
import {
  loadProfiles,
  loadRecentSearches,
  loadTheme,
  pushRecentSearch,
  recoverStorage,
  saveProfiles,
  saveRecentSearches,
  saveTheme,
} from "../storage";
import type {
  DiagnosticAnswers,
  EquipmentProfile,
  QuestionId,
  ReferenceEntry,
  ThemeName,
  WeedTab,
} from "../types";

type Route =
  | { name: "home" }
  | { name: "diagnose" }
  | { name: "results" }
  | { name: "list"; module: "diseases" | "insects" | "stress" | "weeds" }
  | { name: "entry"; id: string }
  | { name: "checks"; id?: string }
  | { name: "calibration"; tab: "liquid" | "granular" | "units" | "rigs" | "checks" }
  | { name: "about" }
  | { name: "search" };

interface LiquidState {
  waterUsed: string;
  waterUnit: "gal" | "fl_oz";
  testArea: string;
  usableTank: string;
  rate: string;
  jobArea: string;
  practice: boolean;
  appliedProfile?: string;
}

interface GranularState {
  collected: string;
  collectedUnit: "lb" | "oz";
  testArea: string;
  jobArea: string;
  rate: string;
  bagWeight: string;
  practice: boolean;
}

const state = {
  theme: "light" as ThemeName,
  answers: {} as DiagnosticAnswers,
  step: 1,
  query: "",
  weedTab: "broadleaf" as WeedTab,
  liquid: blankLiquid(),
  granular: blankGranular(),
  unitValue: "",
  unitKind: "area" as "area" | "liquid" | "weight" | "rate",
  unitFrom: "acre" as string,
  storageNotice: "",
  profileDraft: blankProfileDraft(),
  editingProfileId: "" as string,
  confirmDeleteId: "" as string,
};

function blankLiquid(): LiquidState {
  return { waterUsed: "", waterUnit: "gal", testArea: "", usableTank: "", rate: "", jobArea: "", practice: false };
}
function blankGranular(): GranularState {
  return { collected: "", collectedUnit: "lb", testArea: "", jobArea: "", rate: "", bagWeight: "", practice: false };
}
function blankProfileDraft() {
  return {
    name: "",
    type: "liquid_sprayer" as EquipmentProfile["type"],
    usableTankGal: "",
    hopperCapacityLb: "",
    calibratedRatePerM: "",
    swathWidthFt: "",
    speedAndPressureNote: "",
    lastCalibratedDate: "",
  };
}

function parseRoute(): Route {
  const hash = location.hash.replace(/^#/, "") || "/";
  const parts = hash.split("/").filter(Boolean);
  if (parts[0] === "diagnose") return { name: "diagnose" };
  if (parts[0] === "results") return { name: "results" };
  if (parts[0] === "diseases") return { name: "list", module: "diseases" };
  if (parts[0] === "insects") return { name: "list", module: "insects" };
  if (parts[0] === "stress") return { name: "list", module: "stress" };
  if (parts[0] === "weeds") return { name: "list", module: "weeds" };
  if (parts[0] === "entry" && parts[1]) return { name: "entry", id: parts[1] };
  if (parts[0] === "checks") return { name: "checks", id: parts[1] };
  if (parts[0] === "calibration") {
    const tab = (parts[1] as Route extends { tab: infer T } ? T : never) || "liquid";
    const allowed = ["liquid", "granular", "units", "rigs", "checks"];
    return { name: "calibration", tab: (allowed.includes(String(tab)) ? tab : "liquid") as "liquid" };
  }
  if (parts[0] === "about") return { name: "about" };
  if (parts[0] === "search") return { name: "search" };
  return { name: "home" };
}

function go(href: string): void {
  location.hash = href.replace(/^#/, "");
}

function applyTheme(theme: ThemeName): void {
  state.theme = theme;
  document.documentElement.setAttribute("data-theme", theme);
  saveTheme(theme);
}

function citations(ids: readonly string[]): string {
  return ids
    .map((id) => {
      const s = SOURCE_BY_ID[id];
      if (!s) return `<li>${id}</li>`;
      return `<li class="cite-item"><strong>${s.id}</strong> — ${escapeHtml(s.institution)}: ${escapeHtml(s.title)}<a class="cite-link" href="${escapeHtml(s.url)}">${escapeHtml(s.url)}</a><span class="muted">(Opens online)</span></li>`;
    })
    .join("");
}

function escapeHtml(value: string): string {
  return value
    .replaceAll("&", "&amp;")
    .replaceAll("<", "&lt;")
    .replaceAll(">", "&gt;")
    .replaceAll('"', "&quot;");
}

function footer(): string {
  return `<footer class="footer">
    <p>New England Cool-Season Turf · Verified Extension Sources</p>
    <p>All diagrams labeled “Diagram (not a photo)” · Review required</p>
    <p>${escapeHtml(REVIEW_NOTICE)}</p>
    <p><a class="text-link" href="#/about">About / Reference</a></p>
  </footer>`;
}

function topbar(route: Route): string {
  const home = route.name === "home";
  return `<header class="topbar">
    <div class="brand">
      <svg width="28" height="28" viewBox="0 0 128 128" aria-hidden="true"><path d="M64 108 C64 70 40 58 28 28 C52 40 60 58 64 78 C68 50 86 36 104 24 C86 52 76 72 64 108Z" fill="currentColor"/></svg>
      <div>
        <h1>${APP_NAME}</h1>
        ${home ? `<p class="tagline">${APP_TAGLINE}</p>` : ""}
      </div>
    </div>
    <div class="top-actions">
      ${home ? "" : `<button class="nav-btn" data-go="#/">Home</button>`}
      <button class="icon-btn" data-go="#/search" aria-label="Search">Search</button>
      <button class="nav-btn" data-go="#/checks">Checks</button>
      <button class="theme-toggle" data-theme-toggle>${state.theme === "light" ? "DARK" : "LIGHT"}</button>
    </div>
  </header>`;
}

function searchBox(placeholder = "Search diseases, weeds, grubs, checks..."): string {
  const recents = loadRecentSearches().recents;
  return `<div class="search-wrap">
    <label class="sr-only" for="global-search">Search</label>
    <input id="global-search" type="search" value="${escapeHtml(state.query)}" placeholder="${placeholder}" />
    ${
      recents.length
        ? `<div class="recent-row" style="margin-top:8px">${recents
            .map((q) => `<button class="chip" data-recent="${escapeHtml(q)}">${escapeHtml(q)}</button>`)
            .join("")}<button class="chip" data-clear-recents>Clear</button></div>`
        : ""
    }
  </div>`;
}

function homeView(): string {
  return `${searchBox()}
    <div id="search-results"></div>
    <p class="section-label">FIELD MODULES</p>
    <div class="module-grid">
      <a class="module-card featured card-link" href="#/diagnose"><span class="count">?</span><strong>Diagnose</strong><span class="meta">Guided offline symptom screen</span></a>
      <a class="module-card card-link" href="#/diseases"><span class="count">10</span><strong>Diseases</strong><span class="meta">Brown patch, dollar spot, snow molds</span></a>
      <a class="module-card card-link" href="#/insects"><span class="count">4</span><strong>Insects</strong><span class="meta">Grubs, chinch bugs, billbugs, webworms</span></a>
      <a class="module-card card-link" href="#/stress"><span class="count">11</span><strong>Stress</strong><span class="meta">Drought, salt, pet, mower, compaction</span></a>
      <a class="module-card card-link" href="#/weeds"><span class="count">17</span><strong>Weeds &amp; Turf</strong><span class="meta">Broadleaf, grassy, sedge &amp; NE turf ID</span></a>
      <a class="module-card card-link" href="#/calibration/liquid"><span class="count">CALC</span><strong>Calibration</strong><span class="meta">Liquid, granular, units &amp; saved rigs</span></a>
    </div>
    <p class="section-label">COMMON FIELD CHECKS</p>
    <div class="check-strip">
      ${FIELD_CHECKS.map((c) => `<a class="chip card-link" href="#/checks/${c.id}">${escapeHtml(c.name.split(" / ")[0].split(" (")[0])}</a>`).join("")}
    </div>
    ${footer()}`;
}

function currentQuestion() {
  return DIAGNOSTIC_QUESTIONS[state.step - 1];
}

function selectedFor(qid: QuestionId): string[] {
  const v = state.answers[qid];
  if (!v) return [];
  return Array.isArray(v) ? v : [v];
}

function diagnoseView(): string {
  const q = currentQuestion();
  const selected = selectedFor(q.id);
  return `<div class="subhead"><button class="btn" data-go="#/">Back</button><h2>Diagnose ${q.step}/8</h2><button class="btn primary" data-go="#/results">View Screening Results</button></div>
    <div class="banner disclaimer">${escapeHtml(DISCLAIMER_FIELD_SCREENING)}</div>
    <div class="step-row">${DIAGNOSTIC_QUESTIONS.map((item) => `<button class="step-btn ${item.step === state.step ? "active" : ""}" data-step="${item.step}">${item.step}/8</button>`).join("")}</div>
    <h3>${escapeHtml(q.prompt)}</h3>
    <p class="muted">${q.mode === "multi" ? `Select ${q.maxSelections ? `up to ${q.maxSelections}` : "any that apply"}. Unknown / Skip is always available.` : "Choose one. Unknown / Skip is always available."}</p>
    <div class="chip-row">
      ${q.options
        .map((o) => `<button class="chip ${selected.includes(o.id) ? "selected" : ""}" data-option="${o.id}">${escapeHtml(o.label)}</button>`)
        .join("")}
    </div>
    <div class="action-row" style="margin-top:12px">
      <button class="btn" data-step="${Math.max(1, state.step - 1)}" ${state.step === 1 ? "disabled" : ""}>Previous</button>
      <button class="btn" data-step="${Math.min(8, state.step + 1)}">${state.step === 8 ? "Stay" : "Next"}</button>
      <button class="btn primary" data-go="#/results">View Screening Results</button>
    </div>
    ${footer()}`;
}

function fieldCheckLink(id?: string): string {
  if (!id || !FIELD_CHECK_BY_ID[id]) return "";
  return `<a class="chip card-link" href="#/checks/${id}">${escapeHtml(FIELD_CHECK_BY_ID[id].name)}</a>`;
}

function resultsView(): string {
  const result = evaluateDiagnostics(state.answers);
  const labList = LAB_SOURCES.map((id) => {
    const s = SOURCE_BY_ID[id];
    return `<li><strong>${escapeHtml(s.institution)}</strong> — ${escapeHtml(s.title)} (${s.id})</li>`;
  }).join("");

  let body = "";
  if (result.outcome === "insufficient_evidence") {
    body = `<div class="banner warn"><strong>Insufficient Evidence</strong><p>${escapeHtml(INSUFFICIENT_EVIDENCE_COPY)}</p></div>
      <div class="action-row">${result.insufficientChecks.map((c) => fieldCheckLink(c.fieldCheckId) || `<span class="chip">${escapeHtml(c.label)}</span>`).join("")}</div>`;
  } else {
    body = `${
      result.multiStressorFlag
        ? `<div class="callout warn"><strong>Multiple Simultaneous Stressors Possible</strong><p>Co-occurring causes from different categories are plausible. Treat each as a field-screening lead, not a confirmed diagnosis.</p></div>`
        : ""
    }
    ${result.displayed
      .map((c, i) => {
        const entry = ENTRY_BY_ID[c.atlasEntryId];
        return `<article class="result-card">
          <div class="subhead"><h3>${i + 1}. ${escapeHtml(c.name)}</h3><span class="badge ${c.band}">${bandLabel(c.band)}</span></div>
          <p class="muted">${escapeHtml(c.scientificName ?? c.category)}${result.multiStressorFlag ? " · Co-occurring lookalike" : ""}</p>
          <p><strong>Supporting Evidence (${c.supportList.length})</strong></p>
          <ul class="evidence">${c.supportList.map((s) => `<li>${escapeHtml(s)}</li>`).join("") || "<li>No matched supporting clues yet.</li>"}</ul>
          <p><strong>Contradicting Evidence</strong></p>
          <ul class="evidence">${c.contradictionList.map((s) => `<li>${escapeHtml(s)}</li>`).join("") || "<li>None recorded from current answers.</li>"}</ul>
          ${c.contradictionList.length ? `<p class="muted">Any contradiction caps plausibility at Moderate.</p>` : ""}
          <p><strong>What Remains Uncertain</strong></p>
          <ul class="evidence">${c.uncertainList.map((s) => `<li>${escapeHtml(s)}</li>`).join("") || "<li>Key distinguishing signs were addressed or not required.</li>"}</ul>
          <div class="action-row">
            ${entry ? `<a class="btn card-link" href="#/entry/${entry.id}">Open ${escapeHtml(entry.module.replace("_", " "))} Atlas</a>` : ""}
            ${c.distinguishingChecks.map((ch) => fieldCheckLink(ch.fieldCheckId) || `<span class="chip">${escapeHtml(ch.label)}</span>`).join("")}
          </div>
        </article>`;
      })
      .join("")}`;
  }

  return `<div class="subhead"><button class="btn" data-go="#/diagnose">Back</button><h2>Screening Results</h2><button class="btn" data-go="#/diagnose">Edit</button></div>
    <div class="banner disclaimer">${escapeHtml(DISCLAIMER_FIELD_SCREENING)}</div>
    ${body}
    ${
      result.labEscalation
        ? `<div class="banner warn"><strong>DIAGNOSTIC LAB / SPECIALIST REVIEW</strong><p>Uncertain, contradictory, or root-rot cases? Submit an intact border plug to UMass, UNH, or Cornell Lab.</p><ul>${labList}</ul><p class="muted">${result.labEscalationReasons.map(escapeHtml).join(" ")}</p></div>`
        : ""
    }
    ${footer()}`;
}

function listView(module: "diseases" | "insects" | "stress" | "weeds"): string {
  const titles = { diseases: "Diseases", insects: "Insects", stress: "Stress", weeds: "Weeds & Turf" };
  let entries: ReferenceEntry[] = [];
  if (module === "diseases") entries = DISEASES;
  if (module === "insects") entries = INSECTS;
  if (module === "stress") entries = STRESSORS;
  if (module === "weeds") entries = WEEDS_TURF.filter((e) => e.subCategory === state.weedTab);
  const tabs =
    module === "weeds"
      ? `<div class="tab-row">
          ${[
            ["broadleaf", "Broadleaf (8)"],
            ["grassy", "Grassy (4)"],
            ["sedge", "Sedge (1)"],
            ["cool_season_turf", "Cool-Season Turf (4)"],
          ]
            .map(([id, label]) => `<button class="tab ${state.weedTab === id ? "active" : ""}" data-weed-tab="${id}">${label}</button>`)
            .join("")}
        </div>`
      : "";
  return `<div class="subhead"><button class="btn" data-go="#/">Back</button><h2>${titles[module]}</h2></div>
    ${tabs}
    <div class="list">${entries
      .map(
        (e) => `<a class="list-row card-link" href="#/entry/${e.id}"><strong>${escapeHtml(e.name)}</strong><div class="muted">${escapeHtml(e.scientificName ?? "")}</div></a>`,
      )
      .join("")}</div>
    ${footer()}`;
}

function entryView(id: string): string {
  const e = ENTRY_BY_ID[id];
  if (!e) return `<p>Entry not found.</p>${footer()}`;
  return `<div class="subhead"><button class="btn" data-go="#/${e.module === "weeds_turf" ? "weeds" : e.module}">Back</button><h2>${escapeHtml(e.name)}</h2></div>
    <p class="muted">${escapeHtml(e.scientificName ?? "")}</p>
    <div class="diagram-wrap">${renderDiagram(e.diagramAssetId)}<p><span class="badge diagram">${e.diagramLabel}</span></p></div>
    <div class="card"><p>${escapeHtml(e.summary)}</p>
      <p><strong>Hosts / affected:</strong> ${escapeHtml(e.hostsOrAffected.join(", "))}</p>
      <p><strong>Season &amp; conditions:</strong> ${escapeHtml(e.seasonAndConditions)}</p>
      <p><strong>Distinguishing signs</strong></p><ul>${e.distinguishingSigns.map((s) => `<li>${escapeHtml(s)}</li>`).join("")}</ul>
      <p><strong>Damage pattern:</strong> ${escapeHtml(e.damagePattern)}</p>
      <p><strong>Lookalikes</strong></p><ul class="link-list">${e.lookalikes.map((l) => `<li>${l.entryId ? `<a class="text-link" href="#/entry/${l.entryId}">${escapeHtml(l.name)}</a>` : escapeHtml(l.name)} — ${escapeHtml(l.howToTellApart)}</li>`).join("")}</ul>
      <p><strong>Verification steps</strong></p><ul>${e.verificationSteps.map((s) => `<li>${escapeHtml(s)}</li>`).join("")}</ul>
      <p><strong>IPM / nonchemical next steps</strong></p><ul>${e.ipmNextSteps.map((s) => `<li>${escapeHtml(s)}</li>`).join("")}</ul>
      ${e.labNote ? `<p><strong>Lab note:</strong> ${escapeHtml(e.labNote)}</p>` : ""}
    </div>
    <div class="card"><strong>Citations</strong><ul class="cite-list">${citations(e.sourceIds)}</ul></div>
    ${footer()}`;
}

function checksView(id?: string): string {
  if (id && FIELD_CHECK_BY_ID[id]) {
    const c = FIELD_CHECK_BY_ID[id];
    return `<div class="subhead"><button class="btn" data-go="#/checks">Back</button><h2>${escapeHtml(c.name)}</h2></div>
      <div class="card"><p>${escapeHtml(c.summary)}</p><ol>${c.steps.map((s) => `<li>${escapeHtml(s)}</li>`).join("")}</ol></div>
      <div class="card"><strong>Citations</strong><ul class="cite-list">${citations(c.sourceIds)}</ul></div>${footer()}`;
  }
  return `<div class="subhead"><button class="btn" data-go="#/">Back</button><h2>Common Field Checks</h2></div>
    <div class="list">${FIELD_CHECKS.map((c) => `<a class="list-row card-link" href="#/checks/${c.id}"><strong>${escapeHtml(c.name)}</strong><div class="muted">${escapeHtml(c.summary)}</div></a>`).join("")}</div>
    ${footer()}`;
}

function invalidMessage(raw: string, parsedOk: boolean): string {
  if (raw.trim() === "") return "";
  return parsedOk ? "" : `<div class="error-text">Enter a value greater than 0</div>`;
}

function liquidOutputs(): string {
  const tank = state.liquid.usableTank.trim() === "" ? undefined : parsePositiveNumber(state.liquid.usableTank);
  const rate = state.liquid.rate.trim() === "" ? undefined : parsePositiveNumber(state.liquid.rate);
  const job = state.liquid.jobArea.trim() === "" ? undefined : parsePositiveNumber(state.liquid.jobArea);
  const water = state.liquid.waterUsed.trim() === "" ? undefined : gallonsFromInput(state.liquid.waterUsed, state.liquid.waterUnit);
  const testArea = state.liquid.testArea.trim() === "" ? undefined : parsePositiveNumber(state.liquid.testArea);

  const anyInvalid =
    (tank && !tank.ok) || (rate && !rate.ok) || (job && !job.ok) || (water && !water.ok) || (testArea && !testArea.ok);
  if (anyInvalid) return `<div class="banner error">Fix invalid inputs. Computed outputs are hidden.</div>`;

  const bits: string[] = [];
  if (water?.ok && testArea?.ok && water.value && testArea.value) {
    const r = liquidRateGalPerM(water.value, testArea.value);
    bits.push(`<div class="card"><div class="calc-out mono">${formatRate(r, 3)} gal / 1,000 sq ft</div><p class="muted">${formatRate(galPerAcreFromRate(r), 2)} gal/acre</p><button class="btn" data-use-rate="${r}">Use this rate below</button></div>`);
  }
  if ((tank?.ok && rate?.ok) || (job?.ok && rate?.ok)) {
    const computed = computeTankAndJob({
      usableTankGal: tank?.ok ? tank.value : undefined,
      rateGalPerM: rate?.ok ? rate.value : undefined,
      jobAreaSqFt: job?.ok ? job.value : undefined,
    });
    bits.push(`<div class="card">
      ${computed.verbatim.map((v) => `<p class="calc-out mono">${escapeHtml(v)}</p>`).join("")}
      ${computed.tankCoverageDisplay ? `<p>Tank coverage: <strong class="mono">${escapeHtml(computed.tankCoverageDisplay)}</strong></p><p class="muted">${escapeHtml(computed.tankCoverageExact ?? "")} · ${escapeHtml(computed.tankCoverageAcres ?? "")}</p>` : ""}
      ${computed.jobVolumeDisplay ? `<p>Job finished spray volume: <strong class="mono">${escapeHtml(computed.jobVolumeDisplay)}</strong></p>` : ""}
      ${computed.fitsInOneTank ? `<p>Fits in 1 tank · ${formatGallons(computed.remainingGal ?? 0)} gal remaining usable capacity</p>` : ""}
      ${computed.fitsInOneTank === false ? `<div class="banner warn">Exceeds usable tank capacity by ${formatGallons(computed.overageGal ?? 0)} gal · ${computed.fillsNeeded} fills needed</div>` : ""}
      ${!computed.tankCoverageDisplay && !computed.jobVolumeDisplay ? `<p class="muted">Enter positive values above to calculate. Tank coverage needs usable gallons and rate. Job volume needs area and rate.</p>` : ""}
    </div>`);
  } else {
    bits.push(`<div class="card muted">Enter positive values above to calculate<br>Tank Coverage (sq ft/tank) · Job Volume (gal)<br>Tank Capacity Check &amp; Fills Required</div>`);
  }
  return bits.join("");
}

function calibrationTabs(tab: string): string {
  const profiles = loadProfiles().profiles;
  return `<div class="subhead"><button class="btn" data-go="#/">Home</button><h2>Calibration</h2><a class="btn card-link" href="#/calibration/rigs">Rigs (${profiles.length})</a></div>
    <div class="tab-row">
      <button class="tab ${tab === "liquid" ? "active" : ""}" data-go="#/calibration/liquid">Liquid</button>
      <button class="tab ${tab === "granular" ? "active" : ""}" data-go="#/calibration/granular">Granular</button>
      <button class="tab ${tab === "units" ? "active" : ""}" data-go="#/calibration/units">Units</button>
      <button class="tab ${tab === "rigs" ? "active" : ""}" data-go="#/calibration/rigs">Rigs</button>
      <button class="tab ${tab === "checks" ? "active" : ""}" data-go="#/calibration/checks">Checks</button>
    </div>`;
}

function liquidView(): string {
  const profiles = loadProfiles().profiles.filter((p) => p.type === "liquid_sprayer");
  return `${calibrationTabs("liquid")}
    <div class="banner warn"><strong>Finished Spray Volume ≠ Pesticide Dosage</strong><p>${escapeHtml(CALLOUT_FINISHED_SPRAY)}</p></div>
    ${state.liquid.practice ? `<div class="banner practice">${BANNER_PRACTICE_EXAMPLE} <button class="btn" data-clear-liquid>Clear to Blank</button></div>` : ""}
    ${state.liquid.appliedProfile ? `<p class="chip selected">Applied profile: ${escapeHtml(state.liquid.appliedProfile)}</p>` : ""}
    <div class="action-row">
      <button class="btn" data-load-practice>Load Practice Example</button>
      <button class="btn" data-apply-rig ${profiles.length ? "" : "disabled"}>Apply Saved Rig</button>
    </div>
    <div class="card">
      <p class="section-label">PLAIN-WATER CALIBRATION RATE</p>
      <div class="field"><label for="water-used">Water used</label><input id="water-used" data-liquid="waterUsed" inputmode="decimal" value="${escapeHtml(state.liquid.waterUsed)}" placeholder="Blank on load" />
        <div class="action-row" style="margin-top:8px"><button class="chip ${state.liquid.waterUnit === "gal" ? "selected" : ""}" data-water-unit="gal">gal</button><button class="chip ${state.liquid.waterUnit === "fl_oz" ? "selected" : ""}" data-water-unit="fl_oz">fl oz</button></div>
        ${invalidMessage(state.liquid.waterUsed, gallonsFromInput(state.liquid.waterUsed || "1", state.liquid.waterUnit).ok || state.liquid.waterUsed.trim() === "")}
      </div>
      <div class="field"><label for="test-area">Test area (sq ft)</label><input id="test-area" data-liquid="testArea" inputmode="decimal" value="${escapeHtml(state.liquid.testArea)}" />${invalidMessage(state.liquid.testArea, parsePositiveNumber(state.liquid.testArea || "1").ok || state.liquid.testArea.trim() === "")}</div>
    </div>
    <div class="card">
      <p class="section-label">LIVE JOB INPUTS (START BLANK)</p>
      <div class="field"><label for="usable-tank">Measured Usable Tank Volume (gal)</label>
        <input id="usable-tank" data-liquid="usableTank" inputmode="decimal" value="${escapeHtml(state.liquid.usableTank)}" placeholder="Enter usable gal (blank on load)" />
        <p class="helper">${escapeHtml(LABEL_USABLE_TANK)}</p>
        ${invalidMessage(state.liquid.usableTank, parsePositiveNumber(state.liquid.usableTank || "1").ok || state.liquid.usableTank.trim() === "")}
      </div>
      <div class="field"><label for="cal-rate">Calibrated Rate (gal / 1,000 sq ft)</label>
        <input id="cal-rate" data-liquid="rate" inputmode="decimal" value="${escapeHtml(state.liquid.rate)}" placeholder="Enter calibrated rate (e.g. from water test)" />
        ${invalidMessage(state.liquid.rate, parsePositiveNumber(state.liquid.rate || "1").ok || state.liquid.rate.trim() === "")}
      </div>
      <div class="field"><label for="job-area">Measured Job Area (sq ft)</label>
        <input id="job-area" data-liquid="jobArea" inputmode="decimal" value="${escapeHtml(state.liquid.jobArea)}" placeholder="Enter measured area (rejects 0 / negative)" />
        ${invalidMessage(state.liquid.jobArea, parsePositiveNumber(state.liquid.jobArea || "1").ok || state.liquid.jobArea.trim() === "")}
      </div>
    </div>
    <div id="liquid-outputs">${liquidOutputs()}</div>
    <p class="muted">Need a refresher?</p>
    <p><a class="btn card-link" href="#/calibration/checks">Open Plain-Water Guide</a></p>
    <div class="card"><strong>Citations</strong><ul class="cite-list">${citations(CALIBRATION_LIQUID_SOURCES)}</ul></div>
    ${footer()}`;
}

function granularOutputs(): string {
  const collected = state.granular.collected.trim() === "" ? undefined : poundsFromInput(state.granular.collected, state.granular.collectedUnit);
  const testArea = state.granular.testArea.trim() === "" ? undefined : parsePositiveNumber(state.granular.testArea);
  const job = state.granular.jobArea.trim() === "" ? undefined : parsePositiveNumber(state.granular.jobArea);
  const rate = state.granular.rate.trim() === "" ? undefined : parsePositiveNumber(state.granular.rate);
  const bag = state.granular.bagWeight.trim() === "" ? undefined : parsePositiveNumber(state.granular.bagWeight);
  if ((collected && !collected.ok) || (testArea && !testArea.ok) || (job && !job.ok) || (rate && !rate.ok) || (bag && !bag.ok)) {
    return `<div class="banner error">Fix invalid inputs. Computed outputs are hidden.</div>`;
  }
  const bits: string[] = [];
  if (collected?.ok && testArea?.ok && collected.value && testArea.value) {
    const r = granularRateLbPerM(collected.value, testArea.value);
    bits.push(`<div class="card"><div class="calc-out mono">${formatRate(r, 2)} lb/1,000 sq ft</div><p class="muted">${formatRate(lbPerAcreFromRate(r), 2)} lb/acre</p></div>`);
  }
  if (job?.ok && rate?.ok && job.value && rate.value) {
    const total = granularJobLb(job.value, rate.value);
    let extra = "";
    if (bag?.ok && bag.value) {
      const exact = total / bag.value;
      extra = `<p>${formatRate(exact, 2)} bags exact · <strong>${Math.ceil(exact)}</strong> whole bags to load</p>`;
    }
    bits.push(`<div class="card"><div class="calc-out mono">${formatRate(total, 2)} lb total</div>${extra}</div>`);
  }
  bits.push(`<div class="callout">Always verify product label rate and spreader setting with a dry catch test using the actual product.</div>`);
  return bits.join("");
}

function granularView(): string {
  return `${calibrationTabs("granular")}
    ${state.granular.practice ? `<div class="banner practice">${BANNER_PRACTICE_EXAMPLE} <button class="btn" data-clear-granular>Clear to Blank</button></div>` : ""}
    <div class="action-row"><button class="btn" data-load-granular-practice>Load Practice Example</button></div>
    <div class="card">
      <div class="field"><label for="collected">Material collected</label><input id="collected" data-granular="collected" inputmode="decimal" value="${escapeHtml(state.granular.collected)}" />
        <div class="action-row" style="margin-top:8px"><button class="chip ${state.granular.collectedUnit === "lb" ? "selected" : ""}" data-collected-unit="lb">lb</button><button class="chip ${state.granular.collectedUnit === "oz" ? "selected" : ""}" data-collected-unit="oz">oz</button></div>
      </div>
      <div class="field"><label for="g-test">Test area (sq ft)</label><input id="g-test" data-granular="testArea" inputmode="decimal" value="${escapeHtml(state.granular.testArea)}" /><p class="helper">swathFt × runLengthFt</p></div>
      <div class="field"><label for="g-rate">Granular rate (lb / 1,000 sq ft)</label><input id="g-rate" data-granular="rate" inputmode="decimal" value="${escapeHtml(state.granular.rate)}" /></div>
      <div class="field"><label for="g-job">Job area (sq ft)</label><input id="g-job" data-granular="jobArea" inputmode="decimal" value="${escapeHtml(state.granular.jobArea)}" /></div>
      <div class="field"><label for="g-bag">Bag weight (lb, optional)</label><input id="g-bag" data-granular="bagWeight" inputmode="decimal" value="${escapeHtml(state.granular.bagWeight)}" /></div>
    </div>
    ${granularOutputs()}
    <div class="card"><strong>Citations</strong><ul class="cite-list">${citations(CALIBRATION_GRANULAR_SOURCES)}</ul></div>
    ${footer()}`;
}

function unitsView(): string {
  const parsed = state.unitValue.trim() === "" ? null : parsePositiveNumber(state.unitValue);
  let output = `<p class="muted">Starts blank. Enter a value greater than 0.</p>`;
  if (parsed && !parsed.ok) output = `<div class="banner error">Enter a value greater than 0. No conversion shown.</div>`;
  if (parsed?.ok && parsed.value != null) {
    if (state.unitKind === "area") {
      const c = convertArea(parsed.value, state.unitFrom as AreaUnit);
      output = `<div class="card mono"><p>${formatSqFt(c.sq_ft)} sq ft</p><p>${formatRate(c.acre, 4)} acres</p><p>${formatRate(c.m, 3)} × 1,000 sq ft</p></div>`;
    } else if (state.unitKind === "liquid") {
      const c = convertLiquid(parsed.value, state.unitFrom as LiquidUnit);
      output = `<div class="card mono"><p>${formatRate(c.fl_oz, 3)} fl oz</p><p>${formatRate(c.gal, 4)} gal</p><p>${formatRate(c.ml, 2)} mL</p><p>${formatRate(c.l, 4)} L</p></div>`;
    } else if (state.unitKind === "weight") {
      const c = convertWeight(parsed.value, state.unitFrom as WeightUnit);
      output = `<div class="card mono"><p>${formatRate(c.oz, 3)} oz</p><p>${formatRate(c.lb, 4)} lb</p><p>${formatRate(c.g, 2)} g</p><p>${formatRate(c.kg, 4)} kg</p></div>`;
    } else {
      const c = convertRate(parsed.value, state.unitFrom as RateUnit);
      const galAcre = Number.isFinite(c.gal_per_acre) ? formatRate(c.gal_per_acre, 2) : "—";
      output = `<div class="card mono"><p>${formatRate(c.gal_per_m, 3)} gal/1,000 sq ft</p><p>${galAcre} gal/acre</p><p>${formatRate(c.lb_per_m, 3)} lb/1,000 sq ft</p><p>${Number.isFinite(c.lb_per_acre) ? formatRate(c.lb_per_acre, 2) : "—"} lb/acre</p></div>`;
    }
  }
  const fromOptions: Record<string, string[]> = {
    area: ["sq_ft", "acre", "m"],
    liquid: ["fl_oz", "cup", "pint", "quart", "gal", "ml", "l"],
    weight: ["oz", "lb", "g", "kg"],
    rate: ["gal_per_m", "gal_per_acre", "lb_per_m", "lb_per_acre"],
  };
  return `${calibrationTabs("units")}
    <div class="tab-row">${["area", "liquid", "weight", "rate"].map((k) => `<button class="tab ${state.unitKind === k ? "active" : ""}" data-unit-kind="${k}">${k}</button>`).join("")}</div>
    <div class="field"><label for="unit-value">Value</label><input id="unit-value" data-unit-value inputmode="decimal" value="${escapeHtml(state.unitValue)}" /></div>
    <div class="field"><label for="unit-from">From unit</label><select id="unit-from" data-unit-from>${fromOptions[state.unitKind].map((u) => `<option value="${u}" ${state.unitFrom === u ? "selected" : ""}>${u}</option>`).join("")}</select></div>
    ${output}${footer()}`;
}

function rigsView(): string {
  const { profiles, recovered } = loadProfiles();
  const d = state.profileDraft;
  return `${calibrationTabs("rigs")}
    ${recovered || state.storageNotice ? `<div class="notice">Saved profiles were reset after unreadable storage. The app recovered without crashing.</div>` : ""}
    ${
      profiles.length === 0
        ? `<div class="card"><p>${escapeHtml(EMPTY_PROFILES_WIT)}</p></div>`
        : `<div class="list">${profiles
            .map(
              (p) => `<div class="card"><strong>${escapeHtml(p.name)}</strong><p class="muted">${p.type} · ${p.calibratedRatePerM} per 1,000 sq ft</p>
              <div class="action-row">
                <button class="btn" data-apply-profile="${p.id}">Apply to Calculator</button>
                <button class="btn" data-edit-profile="${p.id}">Edit</button>
                ${state.confirmDeleteId === p.id ? `<button class="btn warn" data-confirm-delete="${p.id}">Confirm Delete</button>` : `<button class="btn" data-delete-profile="${p.id}">Delete</button>`}
              </div></div>`,
            )
            .join("")}</div>`
    }
    <div class="card">
      <h3>${state.editingProfileId ? "Edit profile" : "Save a rig"}</h3>
      <div class="field"><label>Name</label><input data-profile="name" value="${escapeHtml(d.name)}" /></div>
      <div class="field"><label>Type</label><select data-profile="type"><option value="liquid_sprayer" ${d.type === "liquid_sprayer" ? "selected" : ""}>Liquid sprayer</option><option value="granular_spreader" ${d.type === "granular_spreader" ? "selected" : ""}>Granular spreader</option></select></div>
      <div class="field"><label>Measured usable tank volume (gal)</label><input data-profile="usableTankGal" inputmode="decimal" value="${escapeHtml(d.usableTankGal)}" /><p class="helper">${escapeHtml(LABEL_USABLE_TANK)}</p></div>
      <div class="field"><label>Calibrated rate per 1,000 sq ft</label><input data-profile="calibratedRatePerM" inputmode="decimal" value="${escapeHtml(d.calibratedRatePerM)}" /></div>
      <div class="field"><label>Hopper capacity (lb, optional)</label><input data-profile="hopperCapacityLb" inputmode="decimal" value="${escapeHtml(d.hopperCapacityLb)}" /></div>
      <div class="field"><label>Swath width (ft, optional)</label><input data-profile="swathWidthFt" inputmode="decimal" value="${escapeHtml(d.swathWidthFt)}" /></div>
      <div class="field"><label>Speed / pressure note</label><input data-profile="speedAndPressureNote" value="${escapeHtml(d.speedAndPressureNote)}" /></div>
      <div class="field"><label>Last calibrated (YYYY-MM-DD)</label><input data-profile="lastCalibratedDate" value="${escapeHtml(d.lastCalibratedDate)}" /></div>
      <button class="btn primary" data-save-profile>Save Profile</button>
    </div>${footer()}`;
}

function calChecksView(): string {
  return `${calibrationTabs("checks")}
    <div class="card"><h3>Plain-Water Sprayer Calibration</h3><ol>
      <li>Clean nozzles and screens.</li>
      <li>Fill the calibrated spray circuit with plain water to a known mark.</li>
      <li>Measure a flat test area (e.g., 1,000 sq ft).</li>
      <li>Spray at exact working speed, gear, and pressure.</li>
      <li>Measure water needed to refill to the mark (or catch nozzle output in fl oz).</li>
      <li>Enter into Liquid Calibration. Repeat if more than 5% off target.</li>
    </ol></div>
    <div class="card"><h3>Usable Tank Volume Check</h3><p>${escapeHtml(LABEL_USABLE_TANK)}</p><p>Measure actual usable volume pumped from full mark down to pump-starvation/sump pickup on the calibrated spray circuit only. Exclude independent rinse tanks and spot-spray tanks.</p></div>
    <div class="card"><h3>Granular Spreader Dry-Catch Check</h3><ol>
      <li>Measure effective swath width.</li>
      <li>Run the spreader at normal speed over a known test area into catch pans, or weigh the hopper before and after.</li>
      <li>Enter weight into Granular Calibration.</li>
    </ol></div>
    <div class="card"><strong>Citations</strong><ul class="cite-list">${citations([...CALIBRATION_LIQUID_SOURCES, ...CALIBRATION_GRANULAR_SOURCES])}</ul></div>
    ${footer()}`;
}

function aboutView(): string {
  return `<div class="subhead"><button class="btn" data-go="#/">Back</button><h2>About / Reference</h2></div>
    <div class="card"><p><strong>${APP_NAME}</strong> — ${APP_TAGLINE}</p>
    <p>Offline field screening for New England cool-season turf. GrassYogi never fabricates diagnoses, confidence percentages, pesticide product rates, or state regulations.</p>
    <p>${escapeHtml(REVIEW_NOTICE)}</p></div>
    <div class="card"><strong>Diagnostic labs</strong><ul class="cite-list">${citations(LAB_SOURCES)}</ul></div>
    ${footer()}`;
}

function searchView(): string {
  const { hits, elapsedMs } = searchCatalog(state.query);
  return `${searchBox()}
    <p class="muted">${hits.length} result(s) · ${elapsedMs.toFixed(1)} ms offline</p>
    ${
      state.query.trim() && hits.length === 0
        ? `<div class="card">${escapeHtml(EMPTY_SEARCH_WIT)}</div>`
        : `<div class="list">${hits.map((h) => `<a class="list-row card-link" href="${h.href}"><strong>${escapeHtml(h.title)}</strong><div class="muted">${escapeHtml(h.subtitle)}</div></a>`).join("")}</div>`
    }
    ${footer()}`;
}

function render(): void {
  const root = document.getElementById("app");
  if (!root) return;
  const route = parseRoute();
  let main = "";
  if (route.name === "home") main = homeView();
  else if (route.name === "diagnose") main = diagnoseView();
  else if (route.name === "results") main = resultsView();
  else if (route.name === "list") main = listView(route.module);
  else if (route.name === "entry") main = entryView(route.id);
  else if (route.name === "checks") main = checksView(route.id);
  else if (route.name === "calibration") {
    if (route.tab === "liquid") main = liquidView();
    else if (route.tab === "granular") main = granularView();
    else if (route.tab === "units") main = unitsView();
    else if (route.tab === "rigs") main = rigsView();
    else main = calChecksView();
  } else if (route.name === "about") main = aboutView();
  else main = searchView();

  root.innerHTML = `<div class="app-shell">${topbar(route)}${state.storageNotice ? `<div class="notice">${escapeHtml(state.storageNotice)}</div>` : ""}${main}</div>`;
  bind(root, route);
}

function bind(root: HTMLElement, route: Route): void {
  root.querySelectorAll<HTMLElement>("[data-go]").forEach((el) => {
    el.addEventListener("click", () => go(el.dataset.go || "#/"));
  });
  root.querySelector("[data-theme-toggle]")?.addEventListener("click", () => {
    applyTheme(state.theme === "light" ? "dark" : "light");
    render();
  });

  const search = root.querySelector<HTMLInputElement>("#global-search");
  if (search) {
    search.addEventListener("input", () => {
      state.query = search.value;
      if (route.name !== "search" && route.name !== "home") go("#/search");
      else if (route.name === "home") {
        const box = root.querySelector("#search-results");
        if (!box) return;
        const { hits } = searchCatalog(state.query);
        box.innerHTML = state.query.trim()
          ? hits.length
            ? `<div class="list">${hits.slice(0, 8).map((h) => `<a class="list-row card-link" href="${h.href}"><strong>${escapeHtml(h.title)}</strong></a>`).join("")}</div>`
            : `<div class="card">${escapeHtml(EMPTY_SEARCH_WIT)}</div>`
          : "";
      } else render();
    });
    search.addEventListener("change", () => {
      if (state.query.trim()) pushRecentSearch(state.query);
    });
  }
  root.querySelectorAll<HTMLElement>("[data-recent]").forEach((el) => {
    el.addEventListener("click", () => {
      state.query = el.dataset.recent || "";
      go("#/search");
    });
  });
  root.querySelector("[data-clear-recents]")?.addEventListener("click", () => {
    saveRecentSearches([]);
    render();
  });

  root.querySelectorAll<HTMLElement>("[data-step]").forEach((el) => {
    el.addEventListener("click", () => {
      state.step = Number(el.dataset.step);
      render();
    });
  });
  root.querySelectorAll<HTMLElement>("[data-option]").forEach((el) => {
    el.addEventListener("click", () => {
      const q = currentQuestion();
      const id = el.dataset.option || "";
      if (q.mode === "single") {
        state.answers[q.id] = id;
      } else {
        const current = selectedFor(q.id).filter((v) => !UNKNOWN_VALUES.has(v));
        if (UNKNOWN_VALUES.has(id)) {
          state.answers[q.id] = [id];
        } else {
          const next = current.includes(id) ? current.filter((v) => v !== id) : [...current, id];
          if (q.maxSelections && next.length > q.maxSelections) next.shift();
          state.answers[q.id] = next;
        }
      }
      render();
    });
  });

  root.querySelectorAll<HTMLElement>("[data-weed-tab]").forEach((el) => {
    el.addEventListener("click", () => {
      state.weedTab = el.dataset.weedTab as WeedTab;
      render();
    });
  });

  root.querySelectorAll<HTMLInputElement>("[data-liquid]").forEach((el) => {
    el.addEventListener("input", () => {
      const key = el.dataset.liquid as keyof LiquidState;
      (state.liquid as unknown as Record<string, string>)[key] = el.value;
      const outputs = root.querySelector("#liquid-outputs");
      if (outputs) outputs.innerHTML = liquidOutputs();
      const field = el.closest(".field");
      const existing = field?.querySelector(".error-text");
      existing?.remove();
      const parsed = key === "waterUsed" ? gallonsFromInput(el.value || "1", state.liquid.waterUnit) : parsePositiveNumber(el.value || "1");
      if (el.value.trim() !== "" && !parsed.ok) {
        field?.insertAdjacentHTML("beforeend", `<div class="error-text">Enter a value greater than 0</div>`);
      }
    });
  });
  root.querySelectorAll<HTMLElement>("[data-water-unit]").forEach((el) => {
    el.addEventListener("click", () => {
      state.liquid.waterUnit = el.dataset.waterUnit as "gal" | "fl_oz";
      render();
    });
  });
  root.querySelector("[data-load-practice]")?.addEventListener("click", () => {
    const example = PRACTICE_EXAMPLES[0];
    state.liquid = {
      ...blankLiquid(),
      usableTank: example.usableTankGal,
      rate: example.rateGalPerM,
      jobArea: example.jobAreaSqFt,
      practice: true,
    };
    render();
  });
  root.querySelector("[data-clear-liquid]")?.addEventListener("click", () => {
    state.liquid = blankLiquid();
    render();
  });
  root.querySelector("[data-apply-rig]")?.addEventListener("click", () => {
    const profile = loadProfiles().profiles.find((p) => p.type === "liquid_sprayer");
    if (!profile) return;
    state.liquid.usableTank = profile.usableTankGal != null ? String(profile.usableTankGal) : "";
    state.liquid.rate = String(profile.calibratedRatePerM);
    state.liquid.appliedProfile = profile.name;
    state.liquid.practice = false;
    render();
  });
  root.querySelectorAll<HTMLElement>("[data-use-rate]").forEach((el) => {
    el.addEventListener("click", () => {
      state.liquid.rate = el.dataset.useRate || "";
      render();
    });
  });

  root.querySelectorAll<HTMLInputElement>("[data-granular]").forEach((el) => {
    el.addEventListener("input", () => {
      const key = el.dataset.granular as keyof GranularState;
      (state.granular as unknown as Record<string, string>)[key] = el.value;
      render();
      const again = document.querySelector<HTMLInputElement>(`[data-granular="${key}"]`);
      again?.focus();
    });
  });
  root.querySelectorAll<HTMLElement>("[data-collected-unit]").forEach((el) => {
    el.addEventListener("click", () => {
      state.granular.collectedUnit = el.dataset.collectedUnit as "lb" | "oz";
      render();
    });
  });
  root.querySelector("[data-load-granular-practice]")?.addEventListener("click", () => {
    state.granular = { collected: "2.5", collectedUnit: "lb", testArea: "1000", jobArea: "25000", rate: "2.5", bagWeight: "50", practice: true };
    render();
  });
  root.querySelector("[data-clear-granular]")?.addEventListener("click", () => {
    state.granular = blankGranular();
    render();
  });

  root.querySelector("[data-unit-value]")?.addEventListener("input", (ev) => {
    state.unitValue = (ev.target as HTMLInputElement).value;
    render();
    document.querySelector<HTMLInputElement>("[data-unit-value]")?.focus();
  });
  root.querySelector("[data-unit-from]")?.addEventListener("change", (ev) => {
    state.unitFrom = (ev.target as HTMLSelectElement).value;
    render();
  });
  root.querySelectorAll<HTMLElement>("[data-unit-kind]").forEach((el) => {
    el.addEventListener("click", () => {
      state.unitKind = el.dataset.unitKind as typeof state.unitKind;
      const defaults = { area: "acre", liquid: "gal", weight: "lb", rate: "gal_per_m" };
      state.unitFrom = defaults[state.unitKind];
      render();
    });
  });

  root.querySelectorAll<HTMLInputElement | HTMLSelectElement>("[data-profile]").forEach((el) => {
    el.addEventListener("input", () => {
      const key = el.dataset.profile as keyof typeof state.profileDraft;
      (state.profileDraft as Record<string, string>)[key] = el.value;
    });
  });
  root.querySelector("[data-save-profile]")?.addEventListener("click", () => {
    const rate = parsePositiveNumber(state.profileDraft.calibratedRatePerM);
    if (!state.profileDraft.name.trim() || !rate.ok || rate.value == null) return;
    const profiles = loadProfiles().profiles;
    const tank = state.profileDraft.usableTankGal.trim() ? parsePositiveNumber(state.profileDraft.usableTankGal) : null;
    const profile: EquipmentProfile = {
      id: state.editingProfileId || `rig-${Date.now()}`,
      name: state.profileDraft.name.trim(),
      type: state.profileDraft.type,
      usableTankGal: tank?.ok ? tank.value : undefined,
      hopperCapacityLb: state.profileDraft.hopperCapacityLb.trim() ? Number(state.profileDraft.hopperCapacityLb) : undefined,
      calibratedRatePerM: rate.value,
      swathWidthFt: state.profileDraft.swathWidthFt.trim() ? Number(state.profileDraft.swathWidthFt) : undefined,
      speedAndPressureNote: state.profileDraft.speedAndPressureNote || undefined,
      lastCalibratedDate: state.profileDraft.lastCalibratedDate || undefined,
      updatedAt: new Date().toISOString(),
    };
    const next = [...profiles.filter((p) => p.id !== profile.id), profile];
    saveProfiles(next);
    state.profileDraft = blankProfileDraft();
    state.editingProfileId = "";
    render();
  });
  root.querySelectorAll<HTMLElement>("[data-apply-profile]").forEach((el) => {
    el.addEventListener("click", () => {
      const profile = loadProfiles().profiles.find((p) => p.id === el.dataset.applyProfile);
      if (!profile) return;
      if (profile.type === "liquid_sprayer") {
        state.liquid.usableTank = profile.usableTankGal != null ? String(profile.usableTankGal) : "";
        state.liquid.rate = String(profile.calibratedRatePerM);
        state.liquid.appliedProfile = profile.name;
        go("#/calibration/liquid");
      } else {
        state.granular.rate = String(profile.calibratedRatePerM);
        go("#/calibration/granular");
      }
    });
  });
  root.querySelectorAll<HTMLElement>("[data-edit-profile]").forEach((el) => {
    el.addEventListener("click", () => {
      const profile = loadProfiles().profiles.find((p) => p.id === el.dataset.editProfile);
      if (!profile) return;
      state.editingProfileId = profile.id;
      state.profileDraft = {
        name: profile.name,
        type: profile.type,
        usableTankGal: profile.usableTankGal != null ? String(profile.usableTankGal) : "",
        hopperCapacityLb: profile.hopperCapacityLb != null ? String(profile.hopperCapacityLb) : "",
        calibratedRatePerM: String(profile.calibratedRatePerM),
        swathWidthFt: profile.swathWidthFt != null ? String(profile.swathWidthFt) : "",
        speedAndPressureNote: profile.speedAndPressureNote ?? "",
        lastCalibratedDate: profile.lastCalibratedDate ?? "",
      };
      render();
    });
  });
  root.querySelectorAll<HTMLElement>("[data-delete-profile]").forEach((el) => {
    el.addEventListener("click", () => {
      state.confirmDeleteId = el.dataset.deleteProfile || "";
      render();
    });
  });
  root.querySelectorAll<HTMLElement>("[data-confirm-delete]").forEach((el) => {
    el.addEventListener("click", () => {
      saveProfiles(loadProfiles().profiles.filter((p) => p.id !== el.dataset.confirmDelete));
      state.confirmDeleteId = "";
      render();
    });
  });
}

export function mountApp(root: HTMLElement): void {
  const theme = loadTheme();
  applyTheme(theme.theme);
  const notice = recoverStorage();
  if (notice.profilesRecovered) state.storageNotice = "Saved equipment profiles were unreadable and have been reset.";
  else if (notice.themeRecovered || notice.recentsRecovered) state.storageNotice = "Local settings were reset after unreadable storage.";
  if (!location.hash) location.hash = "#/";
  window.addEventListener("hashchange", () => {
    if (parseRoute().name === "calibration" && parseRoute().name === "calibration") {
      /* live inputs stay in memory during the session; fresh launch still starts blank */
    }
    render();
  });
  render();
  root.dataset.ready = "true";
}

export function resetLiveCalibration(): void {
  state.liquid = blankLiquid();
  state.granular = blankGranular();
  state.unitValue = "";
}
