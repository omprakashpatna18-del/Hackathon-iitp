# Voice OS architecture and standalone migration

## Current boundary

The Android app is a client, not an alternate executor. Compose screens and
ViewModels depend on domain repositories. `DefaultVoiceOsRepository` delegates
health, command, confirm, cancel, and event-stream work to `VoiceOsApiClient`,
which speaks the existing FastAPI contract. The Python backend remains the
authority for command orchestration, device actions, PII triage, and confirmation
policy.

Android owns platform voice capture/output, runtime microphone permission,
local UI state, and the encrypted local vault. Vault data and backend
authentication tokens use separate Android Keystore-backed AES-GCM storage.
Neither is used as command payload data. The optional API token is sent only in
authentication headers; the backend retains query-token support for older
WebSocket clients.

## Migration principles

- Keep the repository/domain interfaces stable while swapping implementations.
- Preserve the current Python API adapter until Kotlin behavior passes parity
  and security tests.
- Make capabilities explicit and user-authorized; Android services must never
  be silently enabled.
- Keep secrets out of source, APK configuration, logs, analytics, and model
  prompts. Prefer a server-side Gemini proxy or short-lived scoped credentials.
- Require explicit confirmation for sensitive actions and fail closed when
  permission, policy, or confirmation state is unclear.
- Do not describe a feature as offline until it has been tested on supported
  physical devices without network access.

## Staged migration

### 1. Stabilize the backend boundary

- Keep the HTTP/WebSocket DTOs versioned and add contract tests for authentication,
  redacted events, errors, confirmation, and cancellation.
- Keep the Android `VoiceOsRepository` as the application boundary.
- Add request IDs and idempotency semantics before moving actions across process
  boundaries; the current API does not provide authoritative confirmation expiry.
- Document which results/events are authoritative and how backend restarts affect
  pending confirmations.

**Exit:** contract tests pass for the server and Android client, and sensitive
actions cannot be repeated by duplicate requests.

### 2. Add a Kotlin-native orchestration implementation

- Introduce a separate Kotlin repository implementation behind the existing
  domain interfaces; do not replace the Python implementation in place.
- Port command parsing, capability selection, validation, PII handling, and
  confirmation policy as independent components with parity fixtures from the
  Python implementation.
- Keep an explicit backend/local execution mode in developer builds and make
  production mode selection deliberate and observable.
- Add cancellation, timeout, replay, and process-death tests before allowing
  local execution to perform device actions.

**Exit:** parity and security tests pass with a fake device adapter; no action is
executed through the real phone during unit tests.

### 3. Evolve on-device voice processing

- Keep Android `SpeechRecognizer` and `TextToSpeech` behind voice interfaces.
- Add optional on-device speech models only when language-pack availability and
  offline behavior are detected and tested on the target device.
- Add Gemini Live behind a provider abstraction. Keep long-lived API keys off
  device; use a trusted backend or narrowly scoped, short-lived credentials.
- Add visible consent and controls for microphone activation, streaming, and
  retention; stop capture on permission revocation or app backgrounding.

**Exit:** tested latency, interruption, privacy, and network-loss behavior for
each advertised locale; no offline claim without an offline test report.

### 4. Integrate Android device capabilities

- Implement Mobilerun Portal accessibility integration as a separately declared
  `AccessibilityService`; explain the required Android settings toggle and
  minimum scopes before the user enables it.
- Implement `NotificationListenerService` only after a clear opt-in flow. Process
  notifications locally where possible, redact before persistence or model
  transfer, and provide per-app controls.
- Keep service callbacks small and forward structured, validated events to the
  domain layer. Do not equate granted permission with user consent for every
  action.
- Retain the current backend event adapter during staged rollout and compare
  redacted results without duplicating sensitive notifications.

**Exit:** permission revocation, service restarts, per-app opt-outs, event
redaction, and duplicate delivery are covered by device/instrumentation tests.

### 5. Move orchestration and storage locally in stages

- Migrate read-only capabilities first, then reversible actions, and only later
  sensitive actions with explicit confirmation and a tested cancel path.
- Define encrypted database schema, key rotation, deletion, retention, and
  backup/export behavior before replacing SharedPreferences-based vault metadata.
- Keep app credentials isolated from command history and model context.
- Add migration versioning and a rollback path; do not delete or invalidate
  existing backend state during client updates.

**Exit:** each capability passes its own threat model, local data migration test,
and release acceptance criteria.

### 6. Remove backend dependency only after acceptance

- Run the local and backend implementations side by side in test/staging with
  deterministic fixtures.
- Require security review, device matrix coverage, battery/performance checks,
  and user-facing behavior parity.
- Remove backend calls only in a separately reviewed release after explicit
  product approval. Keep the current Python backend independently buildable and
  recoverable until then.

## Release checklist

- Configure a real HTTPS backend URL and a release signing key supplied through a
  secure local environment; never commit signing material.
- Run unit tests, Android lint, release build, and device/instrumentation checks.
- Verify backup behavior, cleartext policy, token handling, permission prompts,
  payment acknowledgement, cancellation, and PII display.
- Verify the exact APK signature and provenance before distribution.
- Record device-tested speech locales and network conditions; omit unsupported
  offline claims.
