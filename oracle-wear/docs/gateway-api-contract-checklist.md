# Pending Project ORACLE Gateway API Contract Checklist

**STOP BEFORE LIVE INTEGRATION.** Milestone 1 does not invent endpoints, headers, auth schemes, or laptop payloads.

Request and verify these items from Project ORACLE coordination before implementing `PhoneBridgeOracleTransport`:

1. **Watch <-> Android Phone Bridge Channel**  
   Exact Wear OS Data Layer capability name, `MessageClient` paths, and `ChannelClient` stream identifiers owned by the existing Android companion.

2. **Phone <-> Windows Laptop Private Gateway Protocol**  
   Exact local transport protocol, message envelope schema, and `requestId` correlation rules.

3. **Audio Format & Codec**  
   Exact upload format and neural voice playback format / sample rate returned by the laptop.

4. **Trust & Auth Handshake (Zero Secrets on Watch)**  
   Confirmation that the Android phone bridge holds all laptop credentials and validates watch requests via paired Wear OS node trust plus an ephemeral non-secret session handle.

5. **Limits & Timeouts**  
   Max utterance duration, max response text length, streaming vs buffered playback, and authoritative server-side timeout bounds.

Until those items are verified, the watch talks only to `MockOracleTransport`.
