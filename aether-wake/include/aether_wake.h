/* AETHER Independent Wake Engine — documented C ABI surface.
 *
 * The reference implementation in this repository is the portable Python
 * package aether_wake_core, which exposes the same callback contract:
 *   on_wake(WakeEvent, preroll_pcm16)
 *   on_rejection(RejectionEvent)
 *   on_diagnostic(DiagnosticFrame)
 *
 * A future C/Rust host (Windows desktop, Android JNI, Wear OS) can bind
 * this header to the same event schema_version "1.0".
 */
#ifndef AETHER_WAKE_H
#define AETHER_WAKE_H

#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

#define AETHER_WAKE_SCHEMA_VERSION "1.0"
#define AETHER_WAKE_SAMPLE_RATE 16000
#define AETHER_WAKE_FRAME_SAMPLES 320

typedef struct AetherWakeEvent {
    const char *schema_version;
    const char *event;
    const char *phrase;
    const char *timestamp_utc;
    int64_t monotonic_ms;
    float score;
    float min_word_score;
    float threshold;
    int detection_latency_ms;
    int preroll_ms;
    int trigger_start_offset_ms;
    float capture_snr_db;
    const char *source;
    const char *recording_type;
} AetherWakeEvent;

typedef void (*aether_on_wake)(const AetherWakeEvent *event, const int16_t *preroll, int preroll_samples, void *user);
typedef void (*aether_on_rejection)(const char *reason_code, const char *candidate_text, const char *detail, void *user);
typedef void (*aether_on_diagnostic)(const char *json_frame, void *user);

#ifdef __cplusplus
}
#endif

#endif /* AETHER_WAKE_H */
