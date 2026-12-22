import { DISEASES } from "./diseases";
import { INSECTS } from "./insects";
import { STRESSORS } from "./stress";
import { WEEDS_TURF } from "./weeds";
import type { ReferenceEntry } from "../types";

export const ALL_ENTRIES: ReferenceEntry[] = [...DISEASES, ...INSECTS, ...STRESSORS, ...WEEDS_TURF];

export const ENTRY_BY_ID: Record<string, ReferenceEntry> = Object.fromEntries(
  ALL_ENTRIES.map((e) => [e.id, e]),
);

export { DISEASES, INSECTS, STRESSORS, WEEDS_TURF };
