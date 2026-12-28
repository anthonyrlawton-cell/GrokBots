"""Competing-grammar builder with lexicon verification and Aether OOV fallback."""
from __future__ import annotations

from dataclasses import dataclass, field
from typing import Iterable

from .constants import AETHER_FALLBACKS, SPEC_ANTI_TARGETS, TARGET_ACE_ONLINE, TARGET_ACE_SEVEN


@dataclass
class GrammarPlan:
    phrases: list[str]
    aether_in_lexicon: bool
    aether_fallback_used: bool
    missing_words: list[str] = field(default_factory=list)
    diagnostic_aether_label: str = "Aether"

    def as_vosk_json_list(self) -> list[str]:
        return list(self.phrases)


def _words_in_phrase(phrase: str) -> list[str]:
    return [tok for tok in phrase.split() if tok and tok != "[unk]"]


def build_grammar(
    find_word,
    enable_ace_online: bool = True,
    enable_ace_seven: bool = True,
) -> GrammarPlan:
    if not enable_ace_online and not enable_ace_seven:
        raise ValueError("At least one activation phrase must remain enabled")

    phrases: list[str] = []
    if enable_ace_online:
        phrases.append(TARGET_ACE_ONLINE)
    if enable_ace_seven:
        phrases.append(TARGET_ACE_SEVEN)

    aether_ok = int(find_word("aether")) >= 0
    fallback_used = False
    missing: list[str] = []

    anti = list(SPEC_ANTI_TARGETS)
    if not aether_ok:
        fallback_used = True
        anti = [p for p in anti if p != "aether"]
        for fb in AETHER_FALLBACKS:
            if int(find_word(fb)) >= 0 and fb not in anti:
                anti.insert(0, fb)
            elif int(find_word(fb)) < 0:
                missing.append(fb)

    for phrase in anti:
        if phrase == "[unk]":
            phrases.append(phrase)
            continue
        absent = [w for w in _words_in_phrase(phrase) if int(find_word(w)) < 0]
        if absent:
            missing.extend(absent)
            continue
        if phrase not in phrases:
            phrases.append(phrase)

    if "[unk]" not in phrases:
        phrases.append("[unk]")

    # Deduplicate while preserving order
    seen = set()
    ordered = []
    for item in phrases:
        if item not in seen:
            seen.add(item)
            ordered.append(item)

    return GrammarPlan(
        phrases=ordered,
        aether_in_lexicon=aether_ok,
        aether_fallback_used=fallback_used,
        missing_words=sorted(set(missing)),
    )


def confusable_labels(plan: GrammarPlan) -> set[str]:
    labels = set()
    for phrase in plan.phrases:
        if phrase in (TARGET_ACE_ONLINE, TARGET_ACE_SEVEN, "[unk]"):
            continue
        labels.add(phrase)
    labels.update({"ether", "either", "aether"})
    return labels


def enabled_targets(enable_ace_online: bool, enable_ace_seven: bool) -> list[str]:
    out = []
    if enable_ace_online:
        out.append(TARGET_ACE_ONLINE)
    if enable_ace_seven:
        out.append(TARGET_ACE_SEVEN)
    return out


def phrase_is_partial_token(text: str) -> bool:
    tokens = text.split()
    return len(tokens) == 1 and tokens[0] in {"ace", "online", "seven"}
