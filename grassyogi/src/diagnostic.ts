import {
  HIGH_PLAUSIBILITY_MIN_SCORE,
  INSUFFICIENT_EVIDENCE_COPY,
  LAB_TIE_MAX_DELTA,
  LAB_TIE_MIN_SCORE,
  MIN_ANSWERED_QUESTIONS,
  MIN_MAX_SCORE_TO_RANK,
  MIN_SCORE_TO_DISPLAY,
  MODERATE_PLAUSIBILITY_MIN_SCORE,
  MULTI_STRESSOR_MIN_SCORE,
  SCORE_CONTRADICTION,
  SCORE_MODERATE,
  SCORE_STRONG,
  TOP_RESULTS_LIMIT,
} from "./config";
import { DIAGNOSTIC_QUESTIONS, UNKNOWN_VALUES } from "./questions";
import { DIAGNOSTIC_RULES } from "./rules";
import type {
  AnswerValue,
  DiagnosticAnswers,
  DiagnosticResult,
  DistinguishingCheck,
  PlausibilityBand,
  QuestionId,
  RuleMatch,
  ScoredCause,
} from "./types";

const INSUFFICIENT_CHECKS: DistinguishingCheck[] = [
  { id: "tug-test", label: "Tug Test", fieldCheckId: "tug-test" },
  { id: "probe-soil", label: "Screwdriver Moisture/Compaction Probe", fieldCheckId: "probe-soil" },
  { id: "blade-morning", label: "Blade-Tip & Morning Lesion Check", fieldCheckId: "blade-tip" },
];

export function selectedValues(value: AnswerValue | undefined): string[] {
  if (value == null) return [];
  const list = Array.isArray(value) ? value : [value];
  return list.filter((v) => v && !UNKNOWN_VALUES.has(v));
}

export function isQuestionAnswered(value: AnswerValue | undefined): boolean {
  return selectedValues(value).length > 0;
}

export function countAnswered(answers: DiagnosticAnswers): number {
  return DIAGNOSTIC_QUESTIONS.filter((q) => isQuestionAnswered(answers[q.id])).length;
}

function matches(answers: DiagnosticAnswers, rule: RuleMatch): boolean {
  return selectedValues(answers[rule.q]).includes(rule.value);
}

function bandFor(rawScore: number, cContra: number): PlausibilityBand {
  if (rawScore >= HIGH_PLAUSIBILITY_MIN_SCORE && cContra === 0) return "high";
  if (
    (rawScore >= MODERATE_PLAUSIBILITY_MIN_SCORE && rawScore < HIGH_PLAUSIBILITY_MIN_SCORE) ||
    (rawScore >= HIGH_PLAUSIBILITY_MIN_SCORE && cContra >= 1)
  ) {
    return "moderate";
  }
  return "low";
}

function uncertainFor(ruleStrong: RuleMatch[], answers: DiagnosticAnswers): string[] {
  const unansweredQs = new Set<QuestionId>();
  for (const q of DIAGNOSTIC_QUESTIONS) {
    if (!isQuestionAnswered(answers[q.id])) unansweredQs.add(q.id);
  }
  const signsUnchecked =
    !isQuestionAnswered(answers.q_signs) ||
    (Array.isArray(answers.q_signs) && answers.q_signs.includes("none_unchecked")) ||
    answers.q_signs === "none_unchecked";

  const items: string[] = [];
  for (const rule of ruleStrong) {
    if (unansweredQs.has(rule.q) || (rule.q === "q_signs" && signsUnchecked && !matches(answers, rule))) {
      const prefix = rule.q === "q_signs" ? "Unchecked field sign: " : "Unanswered: ";
      items.push(`${prefix}${rule.label}`);
    }
  }
  return items;
}

export function scoreCause(rule: (typeof DIAGNOSTIC_RULES)[number], answers: DiagnosticAnswers): ScoredCause {
  const strongHits = rule.strongSupport.filter((m) => matches(answers, m));
  const cappedStrong = Number.isFinite(rule.maxStrongBonus)
    ? strongHits.slice(0, rule.maxStrongBonus)
    : strongHits;
  const modHits = rule.moderateSupport.filter((m) => matches(answers, m));
  const contraHits = rule.contradictions.filter((m) => matches(answers, m));
  const sStrong = cappedStrong.length;
  const sMod = modHits.length;
  const cContra = contraHits.length;
  const rawScore = SCORE_STRONG * sStrong + SCORE_MODERATE * sMod + SCORE_CONTRADICTION * cContra;
  return {
    id: rule.id,
    name: rule.name,
    scientificName: rule.scientificName,
    category: rule.category,
    rawScore,
    sStrong,
    sMod,
    cContra,
    band: bandFor(rawScore, cContra),
    supportList: [...cappedStrong, ...modHits].map((m) => m.label),
    contradictionList: contraHits.map((m) => m.label),
    uncertainList: uncertainFor(rule.strongSupport, answers),
    distinguishingChecks: rule.distinguishingChecks,
    labRecommended: rule.labRecommended,
    atlasEntryId: rule.atlasEntryId,
  };
}

function sortCauses(a: ScoredCause, b: ScoredCause): number {
  if (b.rawScore !== a.rawScore) return b.rawScore - a.rawScore;
  if (a.cContra !== b.cContra) return a.cContra - b.cContra;
  if (b.sStrong !== a.sStrong) return b.sStrong - a.sStrong;
  return a.id.localeCompare(b.id);
}

function observedAnswers(answers: DiagnosticAnswers): Set<string> {
  const set = new Set<string>();
  for (const q of DIAGNOSTIC_QUESTIONS) {
    for (const v of selectedValues(answers[q.id])) set.add(`${q.id}:${v}`);
  }
  return set;
}

function strongKeys(ruleId: string): Set<string> {
  const rule = DIAGNOSTIC_RULES.find((r) => r.id === ruleId);
  return new Set((rule?.strongSupport ?? []).map((m) => `${m.q}:${m.value}`));
}

export function detectMultiStressor(ranked: ScoredCause[], answers: DiagnosticAnswers): boolean {
  const strong = ranked.filter((c) => c.rawScore >= MULTI_STRESSOR_MIN_SCORE);
  if (strong.length < 2) return false;
  const categories = new Set(strong.map((c) => c.category));
  if (categories.size < 2) return false;
  const top = ranked[0];
  if (!top) return false;
  const topStrong = strongKeys(top.id);
  const observed = observedAnswers(answers);
  return strong.some((c) => {
    if (c.id === top.id) return false;
    if (c.category === top.category) return false;
    const keys = strongKeys(c.id);
    for (const key of keys) {
      if (observed.has(key) && !topStrong.has(key)) return true;
    }
    return false;
  });
}

export function evaluateDiagnostics(answers: DiagnosticAnswers): DiagnosticResult {
  const answeredCount = countAnswered(answers);
  const scored = DIAGNOSTIC_RULES.map((rule) => scoreCause(rule, answers));
  const maxRawScore = scored.reduce((m, c) => Math.max(m, c.rawScore), Number.NEGATIVE_INFINITY);

  if (answeredCount < MIN_ANSWERED_QUESTIONS || maxRawScore < MIN_MAX_SCORE_TO_RANK) {
    return {
      outcome: "insufficient_evidence",
      answeredCount,
      maxRawScore: Number.isFinite(maxRawScore) ? maxRawScore : 0,
      ranked: [],
      displayed: [],
      multiStressorFlag: false,
      labEscalation: false,
      labEscalationReasons: [],
      insufficientChecks: INSUFFICIENT_CHECKS,
    };
  }

  const ranked = scored.filter((c) => c.rawScore >= MIN_SCORE_TO_DISPLAY).sort(sortCauses);
  const atLeastModerate = ranked.filter((c) => c.rawScore >= MODERATE_PLAUSIBILITY_MIN_SCORE);
  const displayed =
    atLeastModerate.length > TOP_RESULTS_LIMIT ? atLeastModerate : ranked.slice(0, TOP_RESULTS_LIMIT);

  const multiStressorFlag = detectMultiStressor(ranked, answers);
  const reasons: string[] = [];
  const top = ranked[0];
  if (top?.labRecommended) {
    reasons.push(`${top.name} is a root/crown or disputed-injury case that benefits from lab review.`);
  }
  const second = ranked[1];
  if (
    top &&
    second &&
    top.category !== second.category &&
    Math.abs(top.rawScore - second.rawScore) <= LAB_TIE_MAX_DELTA &&
    top.rawScore >= LAB_TIE_MIN_SCORE &&
    second.rawScore >= LAB_TIE_MIN_SCORE
  ) {
    reasons.push("Top two candidates from different categories are closely tied.");
  }
  if (top && top.cContra >= 1) {
    reasons.push("The top-ranked cause has contradicting evidence.");
  }
  if (!ranked.some((c) => c.band === "high")) {
    reasons.push("No candidate reached High Plausibility.");
  }

  return {
    outcome: "ranked",
    answeredCount,
    maxRawScore,
    ranked,
    displayed,
    multiStressorFlag,
    labEscalation: reasons.length > 0,
    labEscalationReasons: reasons,
    insufficientChecks: INSUFFICIENT_CHECKS,
  };
}

export function bandLabel(band: PlausibilityBand): string {
  if (band === "high") return "High Plausibility";
  if (band === "moderate") return "Moderate Plausibility";
  return "Low Plausibility";
}

export { INSUFFICIENT_EVIDENCE_COPY };
