export type ThemeName = "light" | "dark";

export type ModuleId = "diseases" | "insects" | "stress" | "weeds_turf";
export type WeedTab = "broadleaf" | "grassy" | "sedge" | "cool_season_turf";
export type CauseCategory = "disease" | "insect" | "stress";
export type PlausibilityBand = "high" | "moderate" | "low";
export type DiagnosticOutcome = "insufficient_evidence" | "ranked";

export type QuestionId =
  | "q_symptom"
  | "q_pattern"
  | "q_species"
  | "q_season"
  | "q_weather"
  | "q_soil"
  | "q_history"
  | "q_signs";

export interface QuestionOption {
  id: string;
  label: string;
}

export interface DiagnosticQuestion {
  id: QuestionId;
  step: number;
  prompt: string;
  mode: "single" | "multi";
  maxSelections?: number;
  options: QuestionOption[];
}

export type AnswerValue = string | string[];
export type DiagnosticAnswers = Partial<Record<QuestionId, AnswerValue>>;

export interface RuleMatch {
  q: QuestionId;
  value: string;
  label: string;
}

export interface DistinguishingCheck {
  id: string;
  label: string;
  fieldCheckId?: string;
}

export interface DiagnosticRule {
  id: string;
  name: string;
  scientificName?: string;
  category: CauseCategory;
  strongSupport: RuleMatch[];
  moderateSupport: RuleMatch[];
  contradictions: RuleMatch[];
  maxStrongBonus: number;
  distinguishingChecks: DistinguishingCheck[];
  labRecommended: boolean;
  atlasEntryId: string;
}

export interface ScoredCause {
  id: string;
  name: string;
  scientificName?: string;
  category: CauseCategory;
  rawScore: number;
  sStrong: number;
  sMod: number;
  cContra: number;
  band: PlausibilityBand;
  supportList: string[];
  contradictionList: string[];
  uncertainList: string[];
  distinguishingChecks: DistinguishingCheck[];
  labRecommended: boolean;
  atlasEntryId: string;
}

export interface DiagnosticResult {
  outcome: DiagnosticOutcome;
  answeredCount: number;
  maxRawScore: number;
  ranked: ScoredCause[];
  displayed: ScoredCause[];
  multiStressorFlag: boolean;
  labEscalation: boolean;
  labEscalationReasons: string[];
  insufficientChecks: DistinguishingCheck[];
}

export interface ReferenceEntry {
  id: string;
  module: ModuleId;
  subCategory?: WeedTab;
  name: string;
  scientificName?: string;
  summary: string;
  hostsOrAffected: string[];
  seasonAndConditions: string;
  distinguishingSigns: string[];
  damagePattern: string;
  lookalikes: { name: string; entryId?: string; howToTellApart: string }[];
  verificationSteps: string[];
  ipmNextSteps: string[];
  labNote?: string;
  diagramAssetId: string;
  diagramLabel: "Diagram (not a photo)";
  sourceIds: string[];
  aliases: string[];
  keywords: string[];
}

export interface SourceRecord {
  id: string;
  institution: string;
  title: string;
  url: string;
  accessDate: string;
  topics: string;
}

export interface FieldCheck {
  id: string;
  name: string;
  summary: string;
  steps: string[];
  aliases: string[];
  sourceIds: string[];
}

export interface EquipmentProfile {
  id: string;
  name: string;
  type: "liquid_sprayer" | "granular_spreader";
  usableTankGal?: number;
  hopperCapacityLb?: number;
  calibratedRatePerM: number;
  swathWidthFt?: number;
  speedAndPressureNote?: string;
  lastCalibratedDate?: string;
  updatedAt: string;
}

export interface SearchHit {
  id: string;
  kind: "entry" | "field_check" | "calibration" | "diagnose";
  title: string;
  subtitle: string;
  href: string;
  score: number;
}

export interface ValidationResult {
  ok: boolean;
  value?: number;
  error?: string;
}
