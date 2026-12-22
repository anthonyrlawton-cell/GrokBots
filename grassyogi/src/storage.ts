import {
  DEFAULT_THEME,
  MAX_RECENT_SEARCHES,
  STORAGE_PROFILES_KEY,
  STORAGE_RECENT_SEARCHES_KEY,
  STORAGE_THEME_KEY,
} from "./config";
import type { EquipmentProfile, ThemeName } from "./types";

export interface StorageNotice {
  profilesRecovered: boolean;
  themeRecovered: boolean;
  recentsRecovered: boolean;
}

function safeGet(key: string): string | null {
  try {
    return localStorage.getItem(key);
  } catch {
    return null;
  }
}

function safeSet(key: string, value: string): void {
  try {
    localStorage.setItem(key, value);
  } catch {
    /* storage unavailable — fail closed without crashing */
  }
}

function parseJson<T>(raw: string | null): { ok: true; value: T } | { ok: false } {
  if (raw == null || raw === "") return { ok: false };
  try {
    return { ok: true, value: JSON.parse(raw) as T };
  } catch {
    return { ok: false };
  }
}

export function loadTheme(): { theme: ThemeName; recovered: boolean } {
  const raw = safeGet(STORAGE_THEME_KEY);
  if (raw == null) return { theme: DEFAULT_THEME, recovered: false };
  const parsed = parseJson<unknown>(raw);
  const value = parsed.ok ? parsed.value : raw.replace(/^"|"$/g, "");
  if (value === "light" || value === "dark") return { theme: value, recovered: false };
  safeSet(STORAGE_THEME_KEY, JSON.stringify(DEFAULT_THEME));
  return { theme: DEFAULT_THEME, recovered: true };
}

export function saveTheme(theme: ThemeName): void {
  safeSet(STORAGE_THEME_KEY, JSON.stringify(theme));
}

function isProfile(value: unknown): value is EquipmentProfile {
  if (!value || typeof value !== "object") return false;
  const p = value as EquipmentProfile;
  return (
    typeof p.id === "string" &&
    typeof p.name === "string" &&
    (p.type === "liquid_sprayer" || p.type === "granular_spreader") &&
    typeof p.calibratedRatePerM === "number" &&
    Number.isFinite(p.calibratedRatePerM) &&
    typeof p.updatedAt === "string"
  );
}

export function loadProfiles(): { profiles: EquipmentProfile[]; recovered: boolean } {
  const raw = safeGet(STORAGE_PROFILES_KEY);
  if (raw == null) return { profiles: [], recovered: false };
  const parsed = parseJson<unknown>(raw);
  if (!parsed.ok || !Array.isArray(parsed.value) || !parsed.value.every(isProfile)) {
    safeSet(STORAGE_PROFILES_KEY, JSON.stringify([]));
    return { profiles: [], recovered: true };
  }
  return { profiles: parsed.value, recovered: false };
}

export function saveProfiles(profiles: EquipmentProfile[]): void {
  safeSet(STORAGE_PROFILES_KEY, JSON.stringify(profiles));
}

export function loadRecentSearches(): { recents: string[]; recovered: boolean } {
  const raw = safeGet(STORAGE_RECENT_SEARCHES_KEY);
  if (raw == null) return { recents: [], recovered: false };
  const parsed = parseJson<unknown>(raw);
  if (!parsed.ok || !Array.isArray(parsed.value) || !parsed.value.every((x) => typeof x === "string")) {
    safeSet(STORAGE_RECENT_SEARCHES_KEY, JSON.stringify([]));
    return { recents: [], recovered: true };
  }
  return { recents: parsed.value.slice(0, MAX_RECENT_SEARCHES), recovered: false };
}

export function saveRecentSearches(recents: string[]): void {
  safeSet(STORAGE_RECENT_SEARCHES_KEY, JSON.stringify(recents.slice(0, MAX_RECENT_SEARCHES)));
}

export function pushRecentSearch(query: string): string[] {
  const trimmed = query.trim();
  const { recents } = loadRecentSearches();
  if (!trimmed) return recents;
  const next = [trimmed, ...recents.filter((q) => q.toLowerCase() !== trimmed.toLowerCase())].slice(
    0,
    MAX_RECENT_SEARCHES,
  );
  saveRecentSearches(next);
  return next;
}

export function recoverStorage(): StorageNotice {
  return {
    profilesRecovered: loadProfiles().recovered,
    themeRecovered: loadTheme().recovered,
    recentsRecovered: loadRecentSearches().recovered,
  };
}
