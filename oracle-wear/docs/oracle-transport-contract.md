# OracleTransport Integration Contract (Milestone 1)

This document is the replaceable boundary between the Wear OS thin client and any gateway implementation.

## Role

- UI and `OracleController` depend on `com.oracle.wear.transport.OracleTransport`. Optional Milestone 1 QA controls use `SimulationTransport`; production adapters do not implement it.
- Milestone 1 binds `MockOracleTransport`, an in-process simulated gateway.
- Milestone 2+ may bind a Wear OS Data Layer phone-bridge adapter **after** the pending production contract is verified. This repository does not invent that protocol.

## Interface

See `app/src/main/java/com/oracle/wear/transport/OracleTransport.kt`.

Required behaviors:

1. `pair()` / `unpair()` persist only a non-secret `pairingId` and `bridgeDisplayName`.
2. `connect()` / `disconnect()` publish `TransportConnectionState`.
3. `sendUtterance(requestId, audioPcm16k)` is **single-attempt**. Implementations must not auto-retry or replay.
4. `cancel(requestId)` is best-effort.
5. Events are correlated by `requestId`. Late packets for canceled, failed, or completed IDs are discarded by the client (`stale_response_dropped`).

## Event types

| Event | Meaning |
|---|---|
| `PartialTranscript` | Live or mock partial user text |
| `FinalTranscript` | Final user text for the active request |
| `Thinking` | Gateway accepted the utterance and is working |
| `ResponseReady` | Short text plus optional PCM reply |
| `RequestFailed` | Timeout, disconnect, empty input, gateway error, or cancel |

## Mock Gateway scenarios

| ID | Behavior |
|---|---|
| MOCK-01 | 400 ms thinking, transcript + spoken/text reply |
| MOCK-02 | 1,500 ms thinking |
| MOCK-03 | Holds thinking 4,000 ms so Cancel / Stop Speech can be tested; late packets discarded |
| MOCK-04 | Drops 500 ms after send, reconnects after 1,500 ms, `sendUtterance` count stays 1 |
| MOCK-05 | Never responds; client timeout -> `error` |
| MOCK-06 | Starts unpaired; pair/unpair persist and clear non-secret handle |
| MOCK-07 | Gateway error **or** empty/silent speech rejected locally |

## What this contract does not define

No production URLs, IP addresses, auth headers, laptop payload schemas, or Data Layer path names are specified here. Those items remain on the pending checklist.
