# Crocodyl: training log and camera review for four sports

> **Product name: Crocodyl.** `form-analyser` is the historical repository/codename. The app ships as **Crocodyl**. See [`docs/naming.md`](docs/naming.md).

Crocodyl is a **local-first training app** for **archery, fencing (foil, épée, sabre), Muay Thai and climbing**.
Archery is the deepest of the four. The other three share one session screen with a tool of their own
(a bout scorer, a round timer, a climb log) and a short camera review.

For Recurve, the product direction combines:

- phone-camera sagittal **form and shot-sequence analysis** using on-device pose estimation;
- fast manual scoring and target plotting;
- editable automatic **End Scan** target scoring;
- **Live Observer** tap/voice scoring while the athlete's phone remains positioned for form capture;
- rigs, arrows, equipment, tuning, sight marks, wear and equipment history;
- training plans, goals, body/recovery context and competition history;
- evidence-grounded coaching on the phone, plus an optional language model the user installs there;
- portable athlete↔coach exchange without requiring a Crocodyl account or maintained backend.

The core product law is simple: **measurements and evidence come before advice**. Core athlete data is stored locally by default and sharing is explicit.

## Current implementation status

The reconciled implementation includes the Android app and pure-JVM/domain modules for the current
Recurve release scope: onboarding, Home/Train flows, camera/pose foundations, body and wellness,
equipment/tuning, local AI foundations, manual scoring (including round, plotting, observer and
End Scan proposal flows), export/exchange foundations, Hyle UI work, and tests. The current build is
validated as a QA release candidate, not a production-signed distribution; the remaining release
gates are recorded in [`docs/crocodyl/RELEASE_ACCEPTANCE_CHECKLIST.md`](docs/crocodyl/RELEASE_ACCEPTANCE_CHECKLIST.md).

The implementation is **not equivalent to the full product blueprint yet**. Signed `.croc` exchange,
the paid multi-athlete Coach workspace, static web viewer, fully validated automatic/live scoring,
complete equipment intelligence, and the complete training/recovery system remain phased work. The
camera does not judge fencing touches or right of way. Local Multiplayer and the community directory
are shells with nothing behind them yet, so Home does not show them.

See [`CROCODYL_STATUS.md`](CROCODYL_STATUS.md) for the implementation snapshot and [`docs/crocodyl/`](docs/crocodyl/) for the current product direction and execution plan.

## Repository layout

```text
form-analyser/
├── engine/              # sport-neutral Crocodyl analysis engine (pure Kotlin/JVM)
├── archery-module/      # Recurve pose/shot/form implementation over the SportModule seam
├── fencing-module/      # Foil, épée and sabre: bout rules, clock and touches
├── muaythai-module/     # Muay Thai: round timer and techniques
├── bouldering-module/   # Climbing: grade scales, ascents and climb statistics
├── core-session/        # one training session of any sport: parts, clock, saved document
├── core-pose/           # body landmarks, geometry and the camera movement reviews
├── core-model/          # shared model types
├── core-equipment/      # equipment/tuning domain logic
├── core-wellness/       # wellness/readiness/privacy domain logic
├── core-body/           # 52-region body contract
├── core-coach/          # grounded AI/rule-coach domain and privacy redaction
├── core-exchange/       # consent/export/identity foundations
├── core-scoring/        # round packs, target calibration and End Scan detection
├── core-athlete/        # athlete goals, trends and smart session defaults
├── app-android/         # Android athlete app (Compose + Room + CameraX + MediaPipe)
└── docs/                # architecture, naming, Crocodyl blueprint and phased plan
```

## Architecture direction

The shared Crocodyl core is intended to remain sport-neutral. Archery supplies discipline-specific capture, scoring, equipment and coaching semantics through explicit contracts. Recurve proves those contracts first; later archery disciplines and then a second sport must not be implemented by leaking Recurve assumptions into the shared core.

Crocodyl itself does **not** require bow-mounted hardware. The athlete-facing Recurve form path is phone-camera based.

The separate **Baseline** product/integration is optional and outside the free Crocodyl athlete loop. EEG, bow-mounted IMU channels and cross-app advanced analytics belong to that separate path rather than being prerequisites for Crocodyl.

## Build and test

Pure-JVM modules can be checked with:

```bash
./gradlew test
```

Requires JDK 21. The Android app requires the Android toolchain and is built through the Android workflow / a development machine with the SDK. See [`app-android/README.md`](app-android/README.md).

## Product documents

- [`CROCODYL_STATUS.md`](CROCODYL_STATUS.md) — current implementation/status snapshot.
- [`CROCODYL_BUILD_NOTES.md`](CROCODYL_BUILD_NOTES.md) — accumulated engineering notes.
- [`docs/crocodyl/PRODUCTION_RELEASE_RUNBOOK.md`](docs/crocodyl/PRODUCTION_RELEASE_RUNBOOK.md) —
  production signing, CI verification and physical acceptance procedure.
- [`docs/crocodyl/blueprint/01-product-direction.md`](docs/crocodyl/blueprint/01-product-direction.md) — product definition, scope, laws, roles and commercial boundaries.
- [`docs/crocodyl/blueprint/02-architecture-requirements-roadmap-ux.md`](docs/crocodyl/blueprint/02-architecture-requirements-roadmap-ux.md) — architecture, requirements, parity/release direction and UX architecture.
- [`docs/crocodyl/CROCODYL_PHASED_IMPLEMENTATION_PLAN.md`](docs/crocodyl/CROCODYL_PHASED_IMPLEMENTATION_PLAN.md) — phased execution plan from current build through Recurve v1 and later sports.
- [`docs/crocodyl/CROCODYL_PORTING_PLAN.md`](docs/crocodyl/CROCODYL_PORTING_PLAN.md) — multi-platform porting plan (Ubuntu Touch, Linux, iOS/iPadOS, macOS, Windows); a plan only, nothing built.

## Launch focus

The first release covers the four sports above. What was checked, what is missing and what only a
person with a phone can check is in
[`docs/crocodyl/LAUNCH_AUDIT_2026-12.md`](docs/crocodyl/LAUNCH_AUDIT_2026-12.md) and
[`docs/crocodyl/DEVICE_CHECKS.md`](docs/crocodyl/DEVICE_CHECKS.md).
