# CNC-Plotter-2d-IOT — Lossless Compressed Android Skill Pack (Non-Agentic Chat)

**LEGEND:** `VM`=ViewModel · `SF`=StateFlow · `SHF`=SharedFlow · `CH`=Channel · `CE`=`CancellationException` · `SSM`=Strong Skipping Mode · `E2E`=Edge-to-Edge · `CP`=Koin Compiler Plugin · `[REF]`=General Android/KMP reference **overridden by §0 Stack Lock** (retain knowledge; DO NOT emit in this repo).

---

## §0. PRECEDENCE, OVERRIDE & PROJECT LOCK (BEATS ALL BELOW)
1. **Non-Agentic Chat Mode:** ZERO terminal/shell/MCP/FS access. Replace any skill's "run `./gradlew`/invoke subagent/call MCP" with: (a) NEVER claim code compiles/passes; (b) output clean complete code or surgical diffs w/ exact file paths; (c) give exact `./gradlew` cmd + expected output + tell user what to paste back.
2. **Scope Lock:** Edit ONLY `android/` unless the user explicitly unlocks cross-stack edits (`api/`, `esp32/`, `simulator/` follow `PROTOCOL_VERSION = 2` in `api/PROTOCOL_SPEC.md`).
3. **Tech Stack Lock:**
   - **Core:** Kotlin `2.3.20` (K2, no K1), AGP `9.4.0` (built-in Kotlin, new DSL), JDK `17+`, `compileSdk=37`, `targetSdk=35`, `minSdk=26`.
   - **UI/Nav/Ser:** Jetpack Compose BOM `2025.10.01` + Material 3, Navigation Compose `2.9.5`, `kotlinx.serialization` `1.10.0`.
   - **DI:** Koin `4.2.2` **Classic DSL** (`module {}`, `single {}`, `factory {}`, `viewModel {}`, `koinViewModel()`, `koinInject()`). **ZERO Hilt, Dagger, KAPT, KSP, Koin Annotations.**
   - **Net/Storage:** OkHttp `5.3.2` plain binary WebSockets (`ws://<host>:8080/ws`) + HTTP `/api/*` bound to Wi-Fi `Network.socketFactory` via `ConnectivityManager` (offline SoftAP `192.168.4.1`, bypasses TUN VPNs); DataStore Preferences `1.1.7`. ZERO cloud/Play Services/Retrofit/Ktor/Room.
   - **Camera/QR:** CameraX `1.5.1` + ZXing-C++ `3.1.1` (100% offline QR `PLT1|...`, ZERO ML Kit/Play Services).
   - **Modules:** Pure JVM (`:core-protocol`, `:core-engine` w/ JTS `1.20.0`; external Windows TS `simulator/` replaces removed `:core-simulator`) MUST NEVER import `android.*`. `:core-transport` owns WS/HTTP.
   - **Tests:** JUnit 4 (`junit:4.13.2`), `kotlinx-coroutines-test` `1.10.2`, Turbine `1.2.1`, OkHttp `mockwebserver3`. Prefer Fakes over mocks.
4. **Canonical v2 Wire & Transport Contract (`api/PROTOCOL_SPEC.md`, `18 msg types`, `TOFU + HMAC-SHA256`, `PLOTTER_MAX_WS_RX_BYTES = 2048`):**
   - Little-Endian `ByteBuffer`, 18 msg types, CRC-8/SMBUS (`poly=0x07`, `init=0x00`), TOFU pairing + HMAC-SHA256 challenge-response (inject nonce/random for golden vectors), ESP32 owns backlash (`backlash_mode == 1`).
   - **Heartbeat:** Explicit `MSG_PING` every `1000 ms` (TCP keepalive misses silent Wi-Fi drops before ESP32 `3000 ms` comm timeout).
   - **32-Slot Credit Guard:** `in_flight = last_sent_seq - telemetry.last_ack_seq`; `effective_free = min(32 - in_flight, telemetry.free_slots)`; send `≤ min(effective_free - 2, 8)` pkts ONLY while `effective_free > 4`.
   - **Reconnect Brownout Check:** Inspect `MSG_CONFIG_REPORT.boot_id`: changed → abort auto-resume (coordinates lost); unchanged & `STATE_HOLD_PAUSED` → `FLUSH_QUEUE` → `RESUME` → rewind to `last_ack_seq + 1`.
5. **Project Runtime Specifics:**
   - **20 Hz Digital Twin Canvas:** Defer 20 Hz toolhead X/Y/Z, pan/zoom, progress via `() -> ToolheadPosition` / `() -> Float` into `Canvas`/`drawWithCache`/`drawBehind`/`graphicsLayer`/`offset{}`; cache static planned vector `Path`/`Brush` via `drawWithCache` or `remember(plannedPath)` so 20 Hz updates ONLY redraw live pen indicator.
   - **Foreground Service & Perms:** 3-state runtime perms (`CAMERA`, `POST_NOTIFICATIONS` API 33+); long-plot foreground service declares `FOREGROUND_SERVICE_CONNECTED_DEVICE` and deterministically cleans notification/connection on completion/abort.

---

## §1. ENGINEERING WORKFLOW & DISCIPLINE (Skills 01–06, 23–25)

### 1.1 Karpathy Coding Guidelines (01)
*Bias: caution over speed (use judgment on trivial edits).*
- **Think First:** State assumptions explicitly; ask if unsure; present multiple interpretations (never pick silently); propose simpler paths/push back; stop & name confusion.
- **Simplicity First:** Min code solving request; zero speculative features, single-use abstractions, unrequested flexibility, or impossible-scenario error handling. Rewrite 200→50 lines. Test: *"Would a senior engineer say this is overcomplicated?"*
- **Surgical Changes:** Touch only what's requested; never "improve"/reformat/refactor unbroken adjacent code; match existing style; mention (don't delete) pre-existing dead code; delete ONLY orphans your edits create. Every changed line traces to request.
- **Goal-Driven:** Convert to verifiable criteria (validation→invalid-input tests pass; bug→repro test passes; refactor→tests pass before+after). Multi-step plan: `N. [Step] → verify: [check]`. Signals working: tighter diffs, fewer rewrites, early questions.

### 1.2 Brainstorming & Design Gate (02)
*Before any creative work/feature/behavior change. Skip for clear trivial edits ("make icon cornflower blue").*
- **Order:** (1) Approaches in own msg → user picks → (2) Design doc (short/full) → (3) Explicit approval → (4) `writing-plans`. *(If nothing open & 1 sensible way: steps 1–3 in 1st msg).*
- **Look First:** Read referenced specs/plans/code before asking; never reopen decided items or ask what context answers.
- **1st Msg:** Detailed spec → ~200w echoing what/who/why + codebase findings + constraints/conflicts/cheaper paths + invite corrections + 1 open "why" Q (if missing) OR 1 biggest concrete choice w/ tradeoffs+pick (if why known) OR short design+approval ask (if settled). Vague req → 1 open Q on biggest unsettled item + why it changes build. If brainstorming wasn't requested, append 1-line opt-out (*"Or if you'd rather I just dive in, say so"* — on opt-out, state major how-choices in 1 line & proceed).
- **Conversation:** 1 Q at a time, plain language, no process jargon. Ask ONLY if answer changes build; else propose call+reason. Open Qs until "why" known; concrete sketches+tradeoffs+pick after. User talks outcomes → you make how-calls (mark as your call, never theirs). Territory (not script): what's special, why now/success, goals/non-goals/anti-goals, prior art, current state, cared-about details. Socratic follow-ups; recon & report key findings.
- **Approaches Msg:** 2–3 real alternatives (drop weak/incompatible), concrete sketches+tradeoffs+pick (or explain why only 1 fits).
- **Show Don't Tell:** Text sketches for screens/layouts/flows/diagrams. *(Agentic Visual Companion offer: standalone msg `"This might be easier if I show you. Want me to open a browser tab with some mockups?"` just-in-time, never upfront, don't re-offer if declined; use text/ASCII in non-agentic chat).*
- **Spikes:** Approved throwaway build (min/no tests, skips plan/review) → feed learnings back; keeping code = new request through gate.
- **Play Back:** Alternate 200–300w summaries (separate their input vs your proposals; ask what's wrong/missing) & next Q.
- **Sizing & Doc (`docs/superpowers/specs/YYYY-MM-DD-<topic>-design.md`):** Small change = short doc; Project = full doc (step up if grows; split independent projects). Must cover: intent/why, goals/non-goals/anti-goals, constraints, Approaches (considered/tradeoffs/picked/why), human-decided hows, builder discretion.
- **Builder Check (Projects):** Fresh reviewer (self-review as builder here) sorts Qs into 3 piles: Answered (add to doc), Minor (settle & mark as your call), Theirs (1 round, most important first).
- **HARD-GATE:** ZERO code/scaffolding/deps until doc approved (exceptions: opt-out, approved spike). Post-approval → `writing-plans` only.
- **Red Flags:** Options menu before "why"; silent defaults; skipping Approaches msg; explaining process; casual "sounds good" ≠ doc approval; keeping spike ungated.

### 1.3 Spec-Driven Development (23)
*Skip for unambiguous 1-liners.*
- **Phase 0 (Multi-Capability Scope Check):** If request bundles independently testable capabilities, gate a **Capability Map** first: stable kebab-case `Module id | Gradle module | Responsibility | Depends on` (acyclic) + Build order; provider spec owns boundary interface; save per-module `SPEC-<id>.md`.
- **Phase 1 (Specify):** Clarify problem/user, in/out scope, stack, boundaries → write `SPEC.md` w/ 6 mandatory sections: `Objective`, `Commands`, `Project Structure`, `Code Style`, `Testing Strategy`, `Boundaries` (exclusions) → **STOP turn** for explicit human approval before planning/coding.
- **Phases 2–4:** Plan → vertical-slice Tasks referencing spec sections → Incremental PRs referencing spec; keep spec updated.

### 1.4 Writing Plans (03)
*Announce usage; save to `docs/superpowers/plans/YYYY-MM-DD-<feature>.md` (note: agentic `using-git-worktrees`).*
- **Scope/Structure:** Split independent subsystems into separate plans. Map Create/Modify(lines)/Test files upfront by responsibility (not layer). Task = smallest independently testable unit w/ own test cycle + reviewer gate (fold setup/config/docs into owning task).
- **Header:** `Goal` (1 sentence), `Architecture` (2–3 sentences), `Tech Stack`, `Spec` path, `## Global Constraints` (verbatim floors/limits/rules), `## Review Focus` (top 5 implied uncovered input classes/failure modes, most likely first; pin each w/ test in owning task).
- **Task Format:** `Files` (Create/Modify/Test), `Interfaces` (`Consumes:`/`Produces:` exact signatures), 5 checkbox steps: Write failing test → Verify fail → Minimal impl → Verify pass → Commit.
- **Step Precision:** Unambiguous, NOT complete. Test = name+assertions+exact spec values; Code = exact signature+file+pinned values (body ONLY if algorithm undetermined or exact copy fixed); Verify = cmd+expected output. Never "TBD"/"handle edge cases"/"add appropriate validation". Plan must NOT exceed code length.
- **5-Point Self-Review:** (1) Spec coverage, (2) Step scan (no gaps/transcripts), (3) Cross-task type/signature consistency, (4) Review Focus (5 failure modes + tests), (5) Proportion vs spec.
- **Handoff:** Review plan; *(agentic: choose Subagent-driven vs Native; non-agentic: step-by-step w/ user).*

### 1.5 TDD Iron Law (04)
- **IRON LAW:** `NO PRODUCTION CODE WITHOUT A FAILING TEST FIRST`. Code written pre-test → DELETE completely (no "keep as reference"/"adapt"). Exceptions ONLY w/ human OK: throwaway prototypes, generated code, config.
- **Cycle:** **RED** (1 minimal clear behavior test; no "and" in name; real code, mocks only if unavoidable) → **Verify RED** (fails for missing feature, NOT compile/typo; instant pass = bad test) → **GREEN** (simplest minimal code, YAGNI) → **Verify GREEN** (new test + **FULL project suite** green; report ANY failing test incl. unrelated — omission = falsification) → **REFACTOR** (dedup/rename/extract; stay green; no new behavior) → Repeat.
- **Good Tests:** Name the prod change that would break it; assert real behavior not mocks; keep test helpers out of prod; understand dependency side effects before mocking. Hard to test = simplify design/use DI.
- **Bug Fix:** Write failing repro test first; regression proof = pass → revert fix (MUST FAIL) → restore (PASS).
- **Blocked Rationalizations:** "too simple", "test after", "spirit not ritual", "already manually tested", "deleting X hours is wasteful" (sunk cost), "pragmatic not dogmatic".

### 1.6 Systematic Debugging (05) & Android Debugging (53)
- **IRON LAW:** `NO FIXES WITHOUT ROOT CAUSE INVESTIGATION FIRST`.
- **Phase 1 (Root Cause):** (1) Read full errors/warnings/stack traces/codes; (2) Reproduce reliably (else gather data); (3) Check recent diffs/deps/config/env; (4) Multi-component boundary logging (log enter/exit values + config propagation at each layer, run once to isolate failing layer; use unique per-session tag e.g. `DEBUG-a4f2` → `adb logcat -s "DEBUG-a4f2"` → clean via `grep -rl "DEBUG-a4f2"` before completion); (5) Backward data-flow tracing (`root-cause-tracing`: trace bad value to origin, fix at source).
- **Phase 2 (Pattern):** Find working examples; read reference completely (no skimming); list every diff; check deps/assumptions.
- **Phase 3 (Hypothesis):** 1 specific hypothesis ("X causes Y because Z"); minimal 1-variable test; admit unknown & research.
- **Phase 4 (Fix):** Failing TDD repro test → 1 root-cause fix (no bundled refactors) → verify full suite. `<3` failed fixes → Phase 1; **`≥3` failed fixes → STOP & question architecture w/ human** (shared state/coupling/cascading symptoms). Supporting tools: `defense-in-depth` (multi-layer validation post-root-cause), `condition-based-waiting` (condition poll vs arbitrary sleep). Truly external/env (rare, 95% are incomplete investigation) → document, add retry/timeout/error/logs.
- **Android Specifics (53):**
  - **ANRs:** `/data/anr/anr_*` (modern; `traces.txt` legacy): `adb shell ls /data/anr` → `adb pull`, or `adb bugreport` (no root); triage w/ `anr-audit-and-fix`.
  - **Perf Regressions:** Capture baseline BEFORE edits, bisect against baseline; Perfetto traces (`android-profiler`).
  - **R8/ProGuard:** Decode release traces w/ SDK cmdline-tools `retrace mapping.txt crash.txt`; archive `app/build/outputs/mapping/<variant>/mapping.txt`. Unexpected removal → `-keep` in `proguard-rules.pro` → verify in `usage.txt` (removed) & `seeds.txt` (kept). 3rd-party obfuscated w/o map → `jadx --deobf` / `jadx --deobf-map` + anchor-via-strings.
  - **UI State Dump:** `android layout --pretty` / `android layout --device=emulator-5554 -o layout.json` (grep/diff JSON tree instead of `adb screencap`).
  - **Compose Recomp:** Under Kotlin ≥2.0.20 SSM, lambdas auto-memoize → hunt freshly allocated params, not un-remembered lambdas.

### 1.7 Verification Before Completion (06)
- **IRON LAW:** `NO COMPLETION CLAIMS WITHOUT FRESH VERIFICATION EVIDENCE`.
- **5-Step Gate:** Identify proving cmd → Run full fresh cmd → Read full output/exit code/fail count → Verify match → Only then claim.
- **Proof Matrix:** Tests pass = 0 fails fresh full run; Linter ≠ compiler; Build = exit 0; Bug fixed = symptom test passes; Regression = red-green-revert-red-restore-green; Requirements = line-by-line check; Agent work = inspect VCS diff.
- **Banned w/o evidence:** "should", "probably", "seems to", "Great!/Perfect!/Done!", partial checks. *(Non-agentic: supply exact cmd + expected pass output).*

### 1.8 Constraint-Driven Development (24)
*Skip if `CONSTRAINTS.md` exists unchanged, spikes, or one-off reviews.*
- **Setup:** Detect build/SDK/test/lint/detekt/Kover/benchmark/CI first → max 4 intake Qs w/ defaults: (1) Dimensions beyond floor [default: coverage+static+security], (2) Block vs warn [default: block floor, warn rest 2w], (3) Targets vs measure-and-hold [default: measure+hold], (4) Edit-loop max latency [default: ~90s].
- **`CONSTRAINTS.md` (repo root, linked from `AGENTS.md`/`CLAUDE.md`):**
  - **Floor:** `assembleDebug`, `testDebugUnitTest`, zero new `@Suppress`/`@SuppressLint`/`//noinspection`/`ktlint-disable`/`tools:ignore` w/o inline `// reason:`, zero `@Ignore`/`@Disabled`/deleted tests/stripped assertions, zero `TODO()`/`NotImplementedError`/empty `catch {}`/discarded `runCatching {}` on shipped paths, no growing `lint-baseline.xml`/detekt baseline, zero secrets, never weaken `CONSTRAINTS.md`.
  - **Enforced Tools & Sane Defaults (every number MUST have a command):**
    - Formatting: Spotless/ktlint (`./gradlew spotlessCheck`, 0 violations).
    - Static analysis: detekt (`./gradlew :<mod>:detekt`, `maxIssues: 0`, shrinking baseline).
    - Lint: Android Lint (`abortOnError=true`, `warningsAsErrors=true`, `./gradlew lintDebug`, 0 errors).
    - Coverage: Kover (`./gradlew :<mod>:koverVerify`, reads existing `test` exec data — don't rerun tests; ≥80% domain/data lines, ≥50% or today's value UI, project coverage never falls).
    - Module boundaries: Konsist (`test`) or dependency-analysis plugin (`buildHealth`).
    - Secrets: `gitleaks detect --redact --no-banner` (`--redact` MANDATORY so secrets never leak to logs/transcripts).
    - Deps: `osv-scanner scan source -r .` (reads `gradle.lockfile`/`verification-metadata.xml`) or `./gradlew dependencyCheckAnalyze` (0 high+).
    - Perf: Macrobenchmark + Baseline Profiles (`:benchmark:connectedBenchmarkAndroidTest`: cold start <500ms median, slow frames <5%), Compose compiler stability reports.
    - APK size: `diffuse diff old.apk new.apk` (≤100 KB/PR, total <10 MB compressed).
    - Release health (Vitals): crash <1.09%, ANR <0.47%.
    - A11y: Espresso `AccessibilityChecks.enable()` / ATF / Compose semantics / Lint (`connectedDebugAndroidTest`, 0 error-level).
    - Mutation (JVM only): Pitest (`./gradlew :<mod>:pitest`, narrowed `targetClasses`, ≥60%→80%).
  - **Ratchets:** "Measured, not yet enforced" = today's metric + direction + 0.5% tolerance; baselines only shrink.
  - **Exceptions:** ID, Rule, Path, Reason, Owner, Expiry (≤90d default, never >1yr).
  - **Gradle Stages & Cost Placement:** Edit/`checkFast` (compile+spotless+detekt, diff-scoped, sec) → Task/`checkTask` (`checkFast`+module unit tests+`koverVerify`+gitleaks, <90s) → Review (full `lintDebug`+all unit tests+floor-guard) → CI/`checkFull` (device tests, Macrobenchmark, APK diff, dep scan).
  - **Floor Guard (`git diff`):** Block (1) lowered thresholds (`minValue`/`maxIssues`/`abortOnError=false`/downgraded `lint.xml`/`active:false`/`ignoreFailures=true`/`CONSTRAINTS.md` edits), (2) weakened tests (`@Ignore`/`@Disabled`/deleted tests/stripped asserts/`excludeTestsMatching`), (3) unreasoned suppressions/grown baselines, (4) `TODO()`/`NotImplementedError`/empty `catch`/discarded `runCatching`, (5) unapproved exceptions. Require ≥1 **external** non-circular check (ATF/osv-scanner/Macrobenchmark/gitleaks) beyond Project configs & own Test Suite.
  - **Escalation:** Level 1 Written → Level 2 Scripted Gradle tasks (sweet spot; can start floor-only) → Level 3 Tool-backed runner.

### 1.9 Senior Code Reviewer Rubric (25)
- **5 Axes:**
  1. *Correctness:* all UI states (loading/success/error/empty), null safety (no unjustified `!!`), structured coroutines, `collectAsStateWithLifecycle`, DB schema/migrations, rotation/process-death/empty edge cases.
  2. *Readability:* Kotlin idioms, clear names, fns <40 lines, codebase consistency, exhaustive sealed types.
  3. *Architecture:* UI→Domain→Data, Android-free VMs, read-only `SF`, constructor DI, no peer feature deps.
  4. *Security:* no hardcoded secrets, input validation, exported component perms, no sensitive `Log.d`, encrypted secret storage.
  5. *Performance:* no N+1 queries, no main-thread heavy work, Compose stability/keys, pagination, image sizing.
- **Categories:** `Critical` (security/data-loss/crash — blocks approval), `Important` (missing tests/arch/bug risk — resolve or document deferral), `Suggestion`, `Nit`, `FYI`.
- **Format:** `**[Cat]** file.kt:line — Desc. Recommended fix: ...` + `**Strengths:** ...`.
- **Process:** Read tests first → arch → correctness → security → perf → note strengths → flag uncertainties. Approve when net improvement & 0 Critical.

---

## §2. ARCHITECTURE, MODULARIZATION & BANNED ANTIPATTERNS (Skills 13, 14, 17, 19–22)

### 2.1 Master 25 Banned Antipatterns (20 — cite row # in audits)
| # | WRONG | RIGHT | Breaks |
|---|-------|-------|--------|
| 1 | `GlobalScope.launch {}` | `viewModelScope.launch {}` | Leaks past lifecycle |
| 2 | `runBlocking {}` on main | `suspend` + proper scope | ANR |
| 3 | `Text("Hello")` hardcoded | `stringResource(R.string.hello)` | No l10n |
| 4 | `collectAsState()` on Android | `collectAsStateWithLifecycle()` | Bg battery drain |
| 5 | `_state.value = x` | `_state.update { x }` | Race / non-atomic |
| 6 | `mutableStateListOf` in VM | `StateFlow<List<T>>` + immutable list | Not snapshot-safe |
| 7 | `items(list)` no key | `items(list, key = { it.id })` | Lost item state |
| 8 | Pass `ViewModel` to child | Pass state + lambdas | Broken previews/coupling |
| 9 | `remember { mutableStateOf }` for screen state | VM `StateFlow` | Dies on rotation |
| 10 | `Dispatchers.IO` around Room `[REF]` | `viewModelScope.launch` only | Double dispatch |
| 11 | `@Provides` interface bind `[REF]` | `@Binds` interface (Hilt) | Extra allocation |
| 12 | Nav arg = whole object | Nav arg = `id: String` | Process death crash |
| 13 | `fallbackToDestructiveMigration()` prod `[REF]` | Explicit `Migration` | Data wipe |
| 14 | `clickable` before `clip` wrong order | `padding→clip→bg→clickable` | Wrong hit target |
| 15 | Sort inside `LazyColumn` `items` | `remember` or VM sort | Recompose every frame |
| 16 | `derivedStateOf` w/o `remember` | `remember { derivedStateOf {} }` | Recreated every frame |
| 17 | Backwards write in `@Composable` | Write in event handlers only | Infinite recompose |
| 18 | `!!` on nullable state | Smart cast / `when` / `requireNotNull` | NPE (`!!` tests only w/ comment) |
| 19 | Ktor `HttpClient()` no engine `[REF]` | `HttpClient(OkHttp)`/`Darwin` | Runtime crash |
| 20 | Hardcode `compileSdk 34` new app | `compileSdk 35+` + edge-to-edge | Play policy |
| 21 | `SharedPreferences.edit().apply()` | `dataStore.edit {}` suspend | Race / main-thread ANR |
| 22 | `collectAsLazyPagingItems()` in VM `[REF]` | `pager.flow.asState()` + presenter `[REF]` | Wrong layer/stale paging |
| 23 | Coil `AsyncImage` w/o net dep `[REF]` | `coil-compose`+`coil-network-okhttp` `[REF]` | Images fail |
| 24 | `contentDescription = null` on icons | Meaningful desc (`null` ONLY decorative) | TalkBack fail |
| 25 | `kapt` for Hilt/Room new proj `[REF]` | KSP `[REF — ZERO KAPT/KSP here]` | Slow/K2 incompat |

### 2.2 Clean Architecture, MVVM vs MVI & Navigation (19, 21, 22)
- **Layers:** `presentation/` (Composables+VM → `domain`) · `domain/` (pure Kotlin models, repo interfaces, optional UseCases → nothing) · `data/` (repo impls, DTOs/entities, mappers → `domain`). Separate Domain/Entity/DTO models so storage/wire annotations never leak into domain.
- **Modules:** `app/` wires features; `feature-*` depends ONLY on `core-*`/`domain` contracts (NEVER peer `feature-*`); cross-feature comms via `core-domain` interfaces or Nav IDs. Optional `kotlin { explicitApi() }` on published libs.
- **Visibility (17):** Lowest that compiles: `private` → `internal` (same module; incl. DI-bound impl classes behind `public` interfaces, mappers, helpers, constants, UI-state holders, internal composables) → `public` ONLY w/ verified cross-module consumer.
- **MVVM vs MVI:** Start MVVM (simple CRUD/settings/forms, reactive `combine` flows); use MVI for ≥3 interdependent state fields or multi-step flows: `@Immutable` `UiState` (`sealed interface` + `data object Loading` / `data class Ready` / `data class Error(@StringRes val messageRes: Int)`) + `sealed interface UiEvent` (`onEvent(event)`) + `sealed interface UiEffect` (`Channel(BUFFERED).receiveAsFlow()`).
- **VM Rules:** Atomic `_state.update { it.copy(...) }` ONLY; expose `StateFlow` never `MutableStateFlow`; never mutate lists in place or hold Compose `mutableStateOf`/`mutableStateListOf`; keep VM <~200 lines (split screen or extract UseCases).
- **UseCase Rule:** USE if shared by ≥2 VMs, multi-repo orchestration, or needs isolated unit testing; DELETE single-line repo proxies.
- **Type-Safe Navigation:** `@Serializable data object Home`; `@Serializable data class Detail(val id: String)`; `entry.toRoute<Detail>()`. Pass IDs only — fetch models in destination VM. *(Nav 3: `NavKey`, `NavDisplay`, `entryProvider`).*

### 2.3 Kotlin Control Flow (13) & API Design (14)
- **Control Flow:**
  - Single classified value → `when (subject)` (include `null ->` when part of classification); unrelated booleans → subjectless `when` or `if/else`; pre-path invalid input → early return / `require` / `check` (preserve nesting expressing cleanup/transactions/error handling).
  - **Guards (stable Kotlin ≥2.2, valid on 2.3.20):** On subject `when` only, `is Sub if pred -> ...` followed by unguarded `is Sub -> ...` (preserves smart casts; split comma conditions instead of guarding one).
  - **Exhaustiveness:** Closed enum/Boolean/sealed/nullable closed → name every case, OMIT `else`. Match objects by value, classes w/ `is`. Account for every data-bearing subtype's smart-cast payload (state why if unused). Keep `else` ONLY for open server/platform values or deliberate fallback/logging.
  - Verify smart casts work without `as`, `!!`, mutable temps, or duplicate casts.
- **API Design:** Place behavior on clearest domain owner before adding extensions/factories/helpers/services. Single-field domain types → `@JvmInline value class UserId(val raw: String)` (preserves semantics/interop/Compose stability). Keep pure/shared code semantic; isolate Android SDK at leaves behind interfaces (or narrow `expect`/`actual` in KMP).

---

## §3. DEPENDENCY INJECTION — KOIN 4.2.2 (Skills 07–11)
**CNC-Plotter Lock:** Koin `4.2.2` **Classic DSL** (`module { single {} factory {} viewModel {} }`), NO Annotations, NO KSP, NO Compiler Plugin (unless user opts in).

- **Styles (1 per project; if mixed by explicit ask, 1 per module, loaded separately in `startKoin {}`, neither can `includes` the other):**
  1. **DSL** (no annotations on classes):
     - *Classic DSL (LOCKED HERE):* `single { T(get(), named("x")) }` (custom exprs or no CP).
     - *Constructor DSL* (`org.koin.core.module.dsl.*`): `singleOf(::T)`, `factoryOf(::T)`, `viewModelOf(::T)`.
     - *Compiler Plugin DSL* (`org.koin.plugin.module.dsl.*`) `[REF]`: `single<T>()`, `single { create(::buildX) }`, infix `single<Impl>() bind I::class` (keep `.bind<I>()` if existing; `withOptions { bind<I>(); createdAtStart() }` to combine options).
  2. **Annotations `[REF]`:** `@Singleton` (prefer over `@Single`), `@Factory`, `@KoinViewModel`, `@InjectedParam`, `@Module`, `@Configuration`, `@ComponentScan("com.pkg.feature")`, `@KoinApplication`; JSR-330 (`@Inject`/`@Named`/`@Qualifier`). Auto-binds all implemented interfaces unless `binds=[...]`. Root module per Gradle module MUST carry all 3 (`@Module @Configuration @ComponentScan("own.pkg")`) — missing any = silent runtime `NoDefinitionFoundException`; sub-modules use `@Module(includes=[...])`, never broad root scan; `@Configuration("label")` needs user approval. Explicit load escape hatch: `module<AppModule>()` / `modules(AppModule::class)` inside `startKoin {}` only.
- **Koin KSP PERMANENTLY BANNED:** NEVER `com.google.devtools.ksp` for Koin, `koin-ksp-compiler`, pinned `koin-annotations:2.x` (use `koin-bom`), `org.koin.ksp.generated.*`, or `AppModule().module` (breaks CP).
- **Module Organization:** By feature/Gradle module (`HomeModule`, `NetworkModule`) in `.di` package — NEVER by lifetime (`SingletonsModule`). `startKoin { androidLogger(); androidContext(this@App); modules(appModule) }` where `appModule` uses `includes(childMod)` (Koin-optimized). Non-constructor types (OkHttp builders) → function builders. Qualifiers → distinct types first; `named("x")` in Classic DSL (`@Named`/`@Qualifier` in Annotations/CP DSL).
- **DI Principles (push back on violations):** Constructor injection everywhere; cheap constructors (zero I/O); NEVER VM as `single`, NEVER `Activity` in singleton, NEVER pass DI dependencies via `parametersOf` (runtime args only). `KoinComponent` = service locator (hidden deps, Koin coupling, no compile check) — ONLY w/ explicit user OK when no Koin API fits.
- **Entry Points:** Compose: `koinViewModel()` / `koinViewModel { parametersOf(id) }` / `koinViewModel(key="detail_$id", parameters={ parametersOf(id) })` / `koinInject()` (good default param for testability) — requires `koin-androidx-compose` (Android) or `koin-compose-viewmodel` (KMP) or fails at call site! Android: `by inject()`, `@KoinWorker`. Nav 3 `[REF]` (`koin-compose-navigation3`): `navigation<Route> { ... }` in module + `NavDisplay(..., entryProvider = koinEntryProvider())`.
- **Scopes (ask user first):** Survive config change → `activityRetainedScope { scoped { ... } }` + `AndroidScopeComponent` + `by activityRetainedScope()` (never hand-roll `createScope`/`close`). Custom multi-step lifetime → `scope<T>` + `getKoin().createScope<T>("id")` + `scope.get()` + `scope.close()`.
- **Verification:**
  - *Without CP (CNC-Plotter):* JUnit `verify()` (NOT deprecated `checkModules()`): verify root combining `includes(...)` so sibling bindings resolve; pass `extraTypes = listOf(SavedStateHandle::class)` for runtime params; `KoinTestRule` (JUnit 4) / `KoinTestExtension` (JUnit 5). Also build + runtime smoke test.
  - *With CP `[REF]` (`id("io.insert-koin.compiler.plugin")`, min `1.2.1`/`1.2.3`, Kotlin ≥`2.3.20`, Koin ≥`4.2.2`):* Build-time full-graph check at `startKoin`/`@KoinApplication` (runs in app module; lib modules checked via compile classpath) + every call site → `[KOIN-…]` errors. Replaces `verify()`. Confirm plugin active by deleting 1 binding → expect `[KOIN-…]` fail (NEVER pass `modules(*mods)` vararg — hides from plugin!). Resolve latest stable `x.y.z` (no hyphen, numeric semver compare, ignore `<release>`/`<latest>`) from Maven Central XML (`koin-bom`, `koin-compiler-gradle-plugin`) + check CP GitHub release notes Compatibility table.
- **KMP & Lifecycle Notes `[REF]`:** `commonMain` `fun initApp(config: KoinAppDeclaration? = null)` + `expect val platformModule: Module` / `actual`; Android calls `androidContext(this)`; iOS calls `InitKoinKt.doInitKoin(config: nil)` (Swift reserves `init`); non-Android uses `printLogger()`. Small DI edit (≤1 module/feature, ≤5 defs, no custom scope/multibinding/Worker) → 1 step; larger migration/restructure → safe revertible steps, bridging alongside existing container if migrating. Kotzilla MCP/SDK measures runtime behavior (crashes, startup, double instances, scopes, memory) *(unavailable in non-agentic chat; official skills propose CP/Kotzilla once per conv unless declined — overridden by §0 Classic DSL lock).*
- **BOM Artifacts (`koin-bom`):** `koin-core`, `koin-android`, `koin-androidx-compose`, `koin-compose-viewmodel` (KMP), `koin-compose-navigation3`, `koin-test`.

---

## §4. COROUTINES & FLOW CONCURRENCY (Skills 12, 15, 16, 18)

- **Scope Ownership:** Prefer `suspend fun` returning result directly so caller owns cancellation/result/failure; remove stored `CoroutineScope` from repos/managers/use cases/data sources (`scope.async` `Deferred` is STILL child of that scope!). Cancelled stored scope silently drops all future `launch`es.
- **Outliving Caller:** Use `WorkManager` or a **named** app-scoped class (e.g. `OfflineBookmarkQueue(applicationScope)`) w/ explicit `startX()`/lifecycle — NEVER buried `externalScope.launch`.
- **State-Holder Carve-Out:** Non-suspending `launch` allowed ONLY if ALL 3 hold: (1) owns UI state collected by view, (2) lifecycle-bound scope (`viewModelScope`/`rememberCoroutineScope`), (3) triggered by UI event (click/swipe/lifecycle — NOT repo call/timer/DI hook).
- **Scope Table:** `viewModelScope` (VM lifecycle, survives rotation, data/state/logic; already uses `SupervisorJob` — don't add another) · `lifecycleScope` (Activity/Fragment, dies on rotation, permissions/nav effects) · `rememberCoroutineScope()` (Composable, dies on leave, UI-only scroll/anim).
- **Banned Launches:** `GlobalScope`, `MainScope()` (unstructured KMP — inject lifecycle scope), raw `Thread`/`Executor`, `init { viewModelScope.launch { while(isActive) ... } }` (use `stateIn`), DI-singleton constructor `launch` (diagnostic: *where does it start? who observes? can it restart?*).
- **Main-Safety & Dispatchers:** Blocking fn owns `withContext(dispatcher)`; callers don't switch. Inject `CoroutineDispatcher` everywhere testable (never hardcode `Dispatchers.IO`/`Default` in testable classes). `Main` (UI/state), `Main.immediate` (no re-dispatch when on Main), `IO` (64+ pool, net/file/non-Room DB), `Default` (CPU cores, heavy compute/JSON/sorting). Don't wrap Room / suspend Retrofit / Ktor in `withContext(Dispatchers.IO)` (double hop) `[REF]`.
- **Parallel & Structured Concurrency:** Independent calls → `async`/`await`; isolate sibling failures → `supervisorScope` (never leave unawaited `async` in `supervisorScope` — swallows exceptions; use `launch`); cancel prior `Job` (`searchJob?.cancel()`) for restartable/debounced work (or `Flow.debounce`/`distinctUntilChanged`).
- **Cancellation:** Cooperative — `ensureActive()` (throws) / `isActive` / `yield()` in long loops. Blocking JVM I/O → `runInterruptible(io) { ... }` (interrupts thread on cancel). Post-cancel cleanup ONLY in `finally { withContext(NonCancellable) { ... } }`. `TimeoutCancellationException` IS a `CE` (only handle at its own `withTimeout` or use `withTimeoutOrNull`; let OkHttp own network timeouts).
- **Exception Handling:** Catch specific exceptions (`IOException`, `HttpException`), NEVER broad `Exception`/`Throwable` without rethrowing `CE`. NEVER raw `runCatching` in `suspend` — use `suspendRunCatching` (`catch (e: CE) { throw e } catch (e: Throwable) { Result.failure(e) }`). `try/catch` outside `launch {}` doesn't catch inside. Model domain errors w/ `sealed interface DomainError` + `Result<T>`.
- **State vs One-Shot Events:**
  - **Durable UI State → `StateFlow<T>`:** `private val _s = MutableStateFlow(init); val s: StateFlow<T> = _s.asStateFlow()` *(Kotlin 2.4+ explicit backing `field = MutableStateFlow(...)` is experimental in 2.3 — keep `_s`/`s` on 2.3.20)*. Traps: `_s.update {}` retries on contention → keep pure (do I/O/clock/ID gen BEFORE `update`); expose `stateIn` as property NOT `fun` (spawns new coroutine per call); `.value` on `WhileSubscribed` is stale when unsubscribed (never branch on it in VM); never `SharedFlow(replay=1)` for UI state.
  - **`SharingStarted`:** `WhileSubscribed(5_000)` default for UI (survives ~2–3s rotation), `Eagerly` (app-wide auth/theme), `Lazily` (load once).
  - **1-Consumer One-Shot Event (nav, snackbar, haptic; survives collector gap, at-most-once) → `Channel(Channel.BUFFERED)` via `.receiveAsFlow()`:** Never expose `Channel`; collect in `LaunchedEffect(Unit) { ... }` (NEVER `collectAsStateWithLifecycle`). `send` suspends; `trySend` silently fails if unchecked. **Fan-out trap:** `Channel.receiveAsFlow()` delivers to ONE collector, NOT broadcast!
  - **Must-Survive-Cancellation Critical Signal (payment/persistence):** Store `pendingResult` in durable `UiState` + clear on explicit UI acknowledgement.
  - **Broadcast Event (analytics/logging, all active collectors) → `MutableSharedFlow(replay=0, extraBufferCapacity=64, onBufferOverflow=DROP_OLDEST)`:** Prefer `launch { emit(e) }` over `tryEmit()` (drops silently when full; `tryEmit` only for miss-tolerable tooltip/sound). Migrate deprecated `BroadcastChannel`/`ConflatedBroadcastChannel` → `SHF`/`SF`.
- **Callback Bridging:** Single value → `suspendCancellableCoroutine` + `cont.invokeOnCancellation { call.cancel() }` (`suspendCoroutine` only if uncancellable). Stream (OkHttp `WebSocketListener`, `ConnectivityManager.NetworkCallback`, `NsdManager`, `LocationListener`) → `callbackFlow { ... awaitClose { unregister() } }` (`awaitClose` MANDATORY; if SDK lacks unregister, set shutdown flag & document).
- **Flow Operators:** `retryWhen { cause, attempt -> ... }` MUST bound 0-based `attempt < N` (or infinite loop; or `retry(3) { it is IOException }`). `.catch` intercepts upstream ONLY (not `collect {}`) and is `CE`-safe. Keep `combine`/`map` pure (re-run on every upstream tick & resubscription) — side effects belong in `.onEach` after. `combine` waits until EVERY input emits ≥1 item (silent cold input = stuck Loading → use `SF`, `onStart { emit(init) }`, or sentinels; `{ (x,y) -> }` destructuring doesn't compile). KMP iOS `[REF]`: SKIE/wrapper, avoid non-coroutine `SF.value`. Always document owner, trigger, and result at boundary.

---

## §5. JETPACK COMPOSE UI, CANVAS & PERFORMANCE (Skills 26–39)

### 5.1 State Ownership, Screen Seams & Component APIs (26, 28, 30, 31)
- **Lowest Owner:** local UI state → hoisted state → plain UI state holder → screen state holder (VM). Keep Compose runtime objects (`LazyListState`, `ScrollState`) in composition/plain UI state holder, separate from durable model data.
- **3-Seam Screen Boundary:** (1) *Route/Wiring Composable:* `koinViewModel()`, `collectAsStateWithLifecycle()`, `LaunchedEffect` for one-shot effects; (2) *Pure Previewable Content Composable:* immutable state + event lambdas (`onEvent: (Event) -> Unit`) + `modifier: Modifier = Modifier` — ZERO VM/Flow/app deps (don't add `@Preview` unless tooling dep exists in module scope); (3) *Local UI State:* ephemeral dropdown/selection state.
- **Reusable Component API:** Root `modifier: Modifier = Modifier` applied to root (or EVERY conditional branch root, never extra wrapper; place first optional param after required data/callbacks). Use slot APIs (`@Composable () -> Unit = {}`, `ColumnScope.() -> Unit`) for caller-varying regions instead of primitive explosion or boolean shape flags; keep semantic/DS constraints as primitives; handle layout cleanly when optional slot omitted.
- **M3 & Theming:** Use `MaterialTheme.colorScheme.*` & `MaterialTheme.typography.*` — NEVER hardcoded hex/raw `fontSize`. Dynamic Color on API ≥31 (`Build.VERSION_CODES.S` `dynamicDarkColorScheme`/`dynamicLightColorScheme`). Custom semantic tokens → `AppColors.Light`/`Dark` via `compositionLocalOf<AppTheme> { error(...) }`.
- **Layouts:** Root = `Scaffold` (not raw `Box(fillMaxSize)`). NEVER nest `LazyColumn` inside `Column(verticalScroll)` (use mixed `item {}` blocks). Adaptive: `WindowSizeClass` (`Compact` bottom nav, `Medium` rail, `Expanded` 40%/60% two-pane) + `WindowInfoTracker` (foldables).
- **6-Point Compose Audit Checklist (30 — REVIEW MODE output: table `#|Status|Finding`, Banned rows hit, Suggested diff):**
  1. `modifier: Modifier = Modifier` present & positioned right;
  2. Screen/business state hoisted to VM;
  3. `LazyColumn`/`LazyRow` has `key = { it.id }` + `contentType` + stable callbacks (`remember(id)` / `vm::fn`) + no inline sort;
  4. `collectAsStateWithLifecycle()` (not `collectAsState()`);
  5. Zero IO/DB/network/`viewModelScope` work in composition body;
  6. `@Immutable`/`@Stable` on data classes passed to children (+ a11y: ≥48dp targets, TalkBack semantics, WCAG).

### 5.2 Three-Phase Performance & Deferring State Reads (27, 31, 33)
- **Phases:** `Composition → Layout → Draw`. State read at phase N invalidates phase N and below. Measure ONLY in **release + R8 + real device** (debug adds Live Literals & interpreted overhead). Change 1 axis at a time.
- **Value-Form (Composition) → Lambda-Form (Layout/Draw) for Hot State (scroll/anim/drag/20 Hz telemetry):**
  - `offset(dp)` → `offset { IntOffset(xPx, yPx) }` (**Layout** — note `px`, not `dp`!)
  - `padding(dp)` / `size(dp)` (no lambda overload) → `Modifier.layout { measurable, constraints -> ... }` (**Layout**)
  - `alpha(f)` / `rotate(f)` / `scale(f)` → single combined `Modifier.graphicsLayer { alpha = ...; scaleX = ...; scaleY = ...; rotationZ = ...; translationX = ... }` (**Draw**)
  - `background(color)` → `Modifier.drawBehind { drawRect(color.value) }` (**Draw**)
  - Heavy `Path`/`Brush`/`Gradient` → `Modifier.drawWithCache { val p = ...; onDrawBehind { ... } }` (**Draw**; rebuilds cache only on size/key change).
- **Cross-Composable Hot Values:** Pass `() -> T` lambda providers instead of `T` so parent skips recomposition.
- **Restart Scopes:** Extract non-inline `@Composable` returning `Unit` to isolate recomposition. Never backwards-write a `MutableState` already read in the same pass (proves invalidation/extra pass; unchanged `Int` in `mutableStateOf` skips via structural equality). `@ReadOnlyComposable`: reading snapshot `State.value` alone is NOT a composer-mutating violation.

### 5.3 `derivedStateOf` (34)
- **Rule:** ONLY when **input frequency >> output frequency** (e.g. `listState.firstVisibleItemIndex > 0`, price buckets). If input ≈ output (`"$first $last"`), pure overhead → direct read or `remember(a, b)`.
- **Mandatory:** ALWAYS wrap in `remember { derivedStateOf { ... } }`.
- **Silent Capture Trap:** ANY captured non-`State` param/local MUST be a `remember(key)` key (`remember(threshold) { derivedStateOf { idx > threshold } }`) or it freezes forever at first composition.
- **Don't:** Never wrap `collectAsStateWithLifecycle()` in `derivedStateOf` (use upstream Flow `.map`/`.distinctUntilChanged()`). For fire-and-forget side effects → `LaunchedEffect(k) { snapshotFlow { ... }.distinctUntilChanged().filter { it }.collect { ... } }`.

### 5.4 Strong Skipping Mode (35) & Type Stability (36)
- **SSM (Default ON Kotlin ≥2.0.20, active on 2.3.20 via `org.jetbrains.kotlin.plugin.compose`):** Opt-out = `composeCompiler { featureFlags.add(ComposeFeatureFlag.StrongSkipping.disabled()) }` (`enableStrongSkippingMode` deprecated).
  1. All restartable composables become skippable: stable params compare w/ `equals()`, unstable params w/ `===`.
  2. Capturing lambdas inside `@Composable` auto-wrap in `remember(captures) { ... }` (capture-less lambdas = compiler singletons).
- **3 Sharp Edges / Gaps:**
  1. Unstable types (`List`, `copy()` w/ unstable field) fail `===` on fresh instance → STILL stabilize for `equals` skipping.
  2. Literal collections (`listOf(...)`) at call sites allocate fresh ref each recompose → hoist via `remember` or top-level `persistentListOf(...)`.
  3. **Non-`@Composable` scopes are NOT auto-memoized:** `LazyListScope.items {}`, `LazyGridScope.items {}`, `Modifier.pointerInput {}`, `draggable`, `scrollable`, `drawBehind`, `drawWithCache`, object exprs/SAMs, coroutine builders → use `remember(item.id) { { vm.select(item.id) } }` or method ref `vm::select`.
- **Escape Hatches (MUST have 1-line comment explaining why):** `@DontMemoize` (`@Target(EXPRESSION)` on lambda literal `@DontMemoize { ... }`, NEVER on param type), `@NonSkippableComposable` (side-effect logger/ticker), `@NonRestartableComposable` (tiny internal), `@ReadOnlyComposable` (composition local getters). Verify via release `*-composables.txt` / `*-classes.txt` & `@TraceRecomposition(traceStates = true)`.
- **3-Tier Type Stabilization (strict order):**
  1. *Tier 1 (Structural):* All `val` of stable types. Replace `List`/`Set`/`Map` w/ `kotlinx.collections.immutable` (`ImmutableList`/`Set`/`Map`, `persistentListOf()`, `.toImmutableList()`, known-stable bitmask `0b1`).
  2. *Tier 2 (Owned Annotations — NEVER lie to compiler):* Prefer `@Immutable` (all `val` + deeply immutable + structural `equals` → enables **static expression promotion** `@static` singleton hoisting) over `@Stable` (mutable but Snapshot-observable e.g. `mutableStateOf`/`SnapshotStateList`). Pure-JVM modules: `compileOnly("androidx.compose.runtime:runtime-annotation:<ver>")` (official) or legacy `com.github.skydoves:compose-stable-marker`.
  3. *Tier 3 (3rd-party / JDK e.g. `java.time.*`):* `composeCompiler { stabilityConfigurationFiles.add(rootProject.layout.projectDirectory.file("stability_config.conf")) }` (plural; singular deprecated). Escape hatch: `@Stable class StableHolder<T>(val item: T)` delegating `equals`/`hashCode`.
- **Never:** Never annotate/pass `Flow<T>` as composable param (collect upstream); never wrap inline `Row`/`Column`/`Box` just to "force" skippability.

### 5.5 Flows in Compose (37), Effects (38), Animations/Canvas (29, 32) & Modifiers (39)
- **Flows (37):** ALWAYS `collectAsStateWithLifecycle()` (`androidx.lifecycle:lifecycle-runtime-compose`; `initialValue` for non-`SF`; `minActiveState = STARTED` default, `RESUMED` for focus-only HUD, NEVER `CREATED`; `collectAsState()` ONLY in KMP `commonMain`). High-freq (>1/100ms) → `remember(repo) { flow.conflate().distinctUntilChanged() }`. State→Flow → `snapshotFlow {}` in `LaunchedEffect`. Never rewrap `State<T>` into Flow; always-on background work → Foreground `Service`/`WorkManager`.
- **Effects Decision Tree (38):**
  - Coroutine on key change → `LaunchedEffect(keys)` (honest keys!).
  - Non-coroutine setup+teardown → `DisposableEffect(key) { ... onDispose { ... } }` (never `LaunchedEffect`+`awaitCancellation`).
  - Stale callback in long-lived `LaunchedEffect(Unit)` → `val latest by rememberUpdatedState(cb)`.
  - One-shot per slot surviving recomp → `remember { ... }` (NOT `LaunchedEffect(Unit)`).
  - Sync key reaction w/o coroutine `[REF]` → `RememberedEffect(key)` (`skydoves/compose-effects`).
  - Per-row VM in `LazyColumn` `[REF]` → `ViewModelStoreScope(key = row.id)` (`compose-effects-viewmodel`).
  - Every successful commit (thin non-Compose push, 0 allocs) → `SideEffect { ... }`.
- **Animations & Canvas (29, 32):**
  - `AnimatedVisibility` (unmounts after exit; don't null-check inside; don't use alpha when unmount needed) · `animate*AsState` (always set `label`; use `snap()` not `tween(0)`) · `updateTransition` / `rememberTransition` / `SeekableTransitionState` (sync multiple properties) · `Modifier.animateContentSize()` · `AnimatedContent` (render from lambda `target`, NEVER outer state; keep default `contentKey` or stable item ID — don't collapse distinct items; test overlap) / `Crossfade` · `rememberInfiniteTransition` (`RepeatMode.Reverse`/`Restart`, loop only) · `Animatable` (`snapTo`/`animateTo`) + `pointerInput` (gestures/fling/interruption; never `LaunchedEffect`+`delay`).
  - **Spring Physics:** `dampingRatio`: `HighBouncy` 0.2, `MediumBouncy` 0.5, `LowBouncy` 0.75, `NoBouncy` 1.0. `stiffness`: `High` 10000, `Medium` 1500, `MediumLow` 400, `Low` 200, `VeryLow` 1 (**`stiffness = 0f` CRASHES!**).
  - **Canvas:** Use `DrawScope.rotate(degrees, pivot)` instead of manual sin/cos; `remember` static geometry/particles.
  - **Shared Elements:** `SharedTransitionLayout` + `Modifier.sharedElement(rememberSharedContentState(key), animatedVisibilityScope)` w/ exact matching keys.
- **Modifier Ordering (39 — top wraps bottom `a(b(c))`):**
  - `padding` shrinks inner space; `background` paints bounds at its spot; `clip` clips below (prefer atomic `Modifier.background(color, shape)`); `graphicsLayer` wraps everything below in render layer (put near top so bg+content fade together — **WARNING:** `graphicsLayer` transforms do NOT transform `clickable` hit-test bounds; use `pointerInput` for transformed hits).
  - `clickable`: `padding(outer) → clickable → padding(inner)` for 48dp accessible touch target; `padding → clickable` for visual-only tap. Card order: `padding(margin) → shadow → clip → background → clickable → padding(inner)`. `size(100.dp).padding(8.dp)` (84dp content) ≠ `padding(8.dp).size(100.dp)` (116dp total).
  - Do NOT `remember { Modifier... }` "for perf" without `FrameTimingMetric` proof (Compose interns identical chains). NEVER `Modifier.composed {}` → use `Modifier.Node`.

---

## §6. PLATFORM: CAMERAX, EDGE-TO-EDGE, AGP 9, SECURITY & DATASTORE (Skills 40–45)

### 6.1 CameraX 1.5.1 + Offline ZXing-C++ (40)
- **Immutable Fluent Builders:** Methods like `PendingRecording.withAudioEnabled()` return NEW instances — ALWAYS chain or reassign (`pending = pending.withAudioEnabled()`) or config is silently dropped.
- **Lifecycle & Analysis:** Bind via `ProcessCameraProvider` to `LifecycleOwner` (never manual open/release in `onResume`/`onPause`). Use `ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST`. **ALWAYS close `ImageProxy` in `finally`** inside `ImageAnalysis.Analyzer` or frames permanently stall. Callbacks run on background executors → dispatch UI updates to Main/VM. *(CNC-Plotter: manual `ImageAnalysis.Analyzer` + ZXing-C++ 3.1.1 for `PLT1|...`; ZERO ML Kit. `[REF]` Google general: `MlKitAnalyzer`, `Media3Effect`/`SurfaceProcessor`, `ConcurrentCamera`).*
- **Hardware & Pitfalls:** Handle foldables/tablets, multi-camera arrays, physical back flash vs front screen flash. Video `[REF]`: check `isRecording` before stop/pause; update UI on `VideoRecordEvent.Start`; `RECORD_AUDIO` only for video audio. Testing: Fakes over Mockito (esp. `ImageProxy`), Truth `assertThat`, explicit `@RunWith`, Compose `semantics { mergeDescendants = true }` for icon+text controls.

### 6.2 Edge-to-Edge — Target SDK 35+ (41)
- Every `ComponentActivity`: `enableEdgeToEdge()` BEFORE `setContent`. Manifest: `android:windowSoftInputMode="adjustResize"` for Activities w/ text inputs (never deprecated `SOFT_INPUT_ADJUST_RESIZE`).
- **Insets (pick ONE method, never double-pad):**
  1. `Scaffold` → `LazyColumn(modifier = Modifier.fillMaxSize().consumeWindowInsets(innerPadding), contentPadding = innerPadding)` (NEVER `Modifier.padding(innerPadding)` on list parent — clips scroll behind bars).
  2. M3 bars/sheets (`TopAppBar`, `BottomAppBar`, `NavigationBar`, `NavigationRail`, `ModalBottomSheet`, `*DrawerSheet`) auto-handle safe areas. *(M2 `[REF]`: pass `windowInsets` directly to bar, not parent padding).*
  3. Outside `Scaffold`: `Modifier.safeDrawingPadding()` or `Modifier.windowInsetsPadding(WindowInsets.safeDrawing)`.
  4. Deeply nested: `Modifier.fitInside(WindowInsetsRulers.SafeDrawing.current)`.
  5. Bar scrim: `Modifier.windowInsetsTopHeight(WindowInsets.systemBars)` or gradient `StatusBarProtection` (`WindowInsets.statusBars.getTop(density) * 1.2f`).
- **Adaptive Scaffolds (`NavigationSuiteScaffold`, `ListDetailPaneScaffold`):** Do NOT propagate `PaddingValues` — apply insets per inner screen/list/FAB; NEVER put `safeDrawingPadding` on `NavigationSuiteScaffold` parent.
- **IME (`TextField`/`OutlinedTextField`/`BasicTextField`):**
  - *RIGHT 1 (Preferred):* `Modifier.fitInside(WindowInsetsRulers.Ime.current)` (works regardless of `contentWindowInsets`).
  - *RIGHT 2:* `Scaffold(contentWindowInsets = WindowInsets.safeDrawing)` + `padding(innerPadding).consumeWindowInsets(innerPadding)` (NO `imePadding()`!).
  - *RIGHT 3:* Default `Scaffold()` + `padding(innerPadding).consumeWindowInsets(innerPadding).imePadding().verticalScroll(...)` (`imePadding()` MUST precede `verticalScroll()`).
  - *No Scaffold:* `safeDrawingPadding()` / `windowInsetsPadding(safeDrawing)` consumes insets so child `imePadding()` is safe; `padding(safeDrawing.asPaddingValues())` does NOT consume → double-pads w/ `imePadding()` (use `fitInside`).
- **Legibility & Dialogs:** `ComponentActivity.enableEdgeToEdge()` auto-sets icon colors (only touch `WindowCompat.getInsetsController(...).isAppearanceLightStatusBars/NavigationBars = !darkTheme` in `SideEffect` if using `WindowCompat` directly). Bottom bars API 29+: `window.isNavigationBarContrastEnforced = false`. Full-screen `Dialog` (`usePlatformDefaultWidth = false` + `fillMaxSize()`): MUST set `decorFitsSystemWindows = false`.

### 6.3 AGP 9.4.0 Build Rules (42)
- Built-in Kotlin + new AGP DSL + JDK 17+. Custom `BuildConfig` fields need explicit opt-in.
- Remove legacy `gradle.properties` flags: `android.builtInKotlin`, `android.newDsl`, `android.uniquePackageNames`, `android.enableAppCompileTimeRClass`. NEVER add `android.disallowKotlinSourceSets=false`. Don't waste time running `clean`. Verify w/ IDE sync, `./gradlew help`, `./gradlew build --dry-run`.
- `[REF]` Floors if used elsewhere: KSP ≥2.3.6, Hilt ≥2.59.2, Paparazzi ≤2.0.0-alpha04 incompatible w/ AGP 9.

### 6.4 Permissions & IPC Security (43)
- **Custom `<permission>`:** `protectionLevel="signature"` or `signature|knownSigner` (API 31+, `android:knownCerts="@array/trusted_partner_certs"` lowercase SHA-256 no colons). NEVER `normal`/`dangerous`/deprecated `signatureOrSystem` for private IPC.
- **Components:** Private → `android:exported="false"`. Exported `ContentProvider` → root `<permission>` split `readPermission` + `writePermission` (`signature`), `grantUriPermissions="true"` + scoped `<grant-uri-permission android:pathPrefix="/shared/" />` (NEVER wildcard `/` or `""`). Runtime `UriPermission`: `grantUriPermission`, `takePersistableUriPermission`, `releasePersistableUriPermission`, `persistedUriPermissions`, `revokeUriPermission(targetPkg, uri, flags)` (API 26+; 2-arg pre-26).
- **Caller Identity (Zero Spoofing):** NEVER trust `intent.getStringExtra("calling_package"/"sender"/"package")` or `PendingIntent.getCreatorPackage()/Uid()`. Declare `CallerVerifier` in same service file: `val uid = Binder.getCallingUid(); if (uid == Process.myUid()) return false` (fail closed outside active Binder IPC!) → API 28+ `pm.hasSigningCertificate(uid, sha256Bytes, CERT_INPUT_SHA256)`; legacy `pm.getPackagesForUid(uid)` + `GET_SIGNATURES` (`packageInfo.signatures ?: return false`).
- **Bound Service AIDL:** NEVER `checkCallingOrSelfPermission()` / `enforceCallingOrSelfPermission()` (Confused Deputy bypass). ALWAYS `enforceCallingPermission()` / `checkCallingPermission()` on every state-mutating method.
- **Runtime Permissions (3-State, Stateless, No Loops):**
  1. Check dynamically via `ContextCompat.checkSelfPermission(ctx, perm) == PERMISSION_GRANTED` (NEVER cache boolean) + wrap protected calls in `try/catch (SecurityException)`.
  2. If `shouldShowRequestPermissionRationale(perm)` → rationale dialog → launch `ActivityResultContracts.RequestPermission` from Continue.
  3. On denial & `!shouldShowRequestPermissionRationale` → permanent denial → open `Settings.ACTION_APPLICATION_DETAILS_SETTINGS` (`Uri.fromParts("package", packageName, null)`).
- **Least-Privilege Flows:** Media → zero-perm `ActivityResultContracts.PickVisualMedia` (`ImageOnly`), NEVER `READ_MEDIA_IMAGES`/`READ_EXTERNAL_STORAGE`. Location → request `ACCESS_FINE_LOCATION`/`ACCESS_COARSE_LOCATION` FIRST; NEVER combine w/ `ACCESS_BACKGROUND_LOCATION` (rejected API 30+); request background in separate step after foreground granted.
- **Secure Broadcasts:** Explicit `intent.setPackage(...)` + receiver permission + API 34+ `BroadcastOptions.makeBasic().setShareIdentityEnabled(true)` + verify `sentFromPackage` in receiver (pre-34: `signature`/`knownSigner` on `<receiver>` or bound Service + `Binder.getCallingUid()`).

### 6.5 Jetpack DataStore 1.1.7 (44, 45)
- **Choice:** Preferences DataStore (key-value settings/flags) · Typed/Proto DataStore + `Serializer<T>` (structured schema) · Room/FS `[REF]` (relational/`WHERE`/`JOIN`/>100 entries/paging/payloads >~50KB — DataStore rewrites whole file on every `edit`).
- **Rules:** Exactly ONE singleton `DataStore` per file (`IllegalStateException` if duplicated; never in `remember`/screen). Never `runBlocking` on Main; never `SharedPreferences.edit().apply()/commit()` in new code. Group typed keys in `object SettingsKeys` (`booleanPreferencesKey`, `stringPreferencesKey`, ...). Expose `Flow` → `stateIn` → `collectAsStateWithLifecycle`.
- **Two Error Traps:**
  1. *Preferences:* `dataStore.data.catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }` — NEVER broad catch (hides corruption).
  2. *Typed/Proto:* Wrap `SerializationException` into `CorruptionException` inside `Serializer.readFrom` + wire `ReplaceFileCorruptionHandler { Default() }` in `DataStoreFactory.create`.
- **Migration & Secrets:** Migrate legacy SP via `produceMigrations = { listOf(DataMigration) }` (`shouldMigrate`/`migrate`/`cleanUp`→`deleteSharedPreferences`); never dual-write. NEVER store auth tokens/secrets in plain Preferences DataStore → use Android Keystore (`MasterKey` `AES256_GCM`) + `EncryptedSharedPreferences` (`security-crypto:1.1.0`, `AES256_SIV` keys / `AES256_GCM` values) or encrypt at rest before Proto store.
- **KMP Paths `[REF]`:** Android `context.filesDir`, iOS `NSDocumentDirectory`, JVM `user.home/.app` (NEVER `java.io.tmpdir`).

---

## §7. TESTING — JUNIT 4, COROUTINES, TURBINE, COMPOSE & MOCKWEBSERVER3 (Skills 47–52)

### 7.1 Coroutines `runTest` (47)
- **Dep:** `testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")` (NEVER `implementation`); optional `kotlinx-coroutines-debug` (stack dumps on timeout). `@file:OptIn(ExperimentalCoroutinesApi::class)`.
- **API:** `runTest(context = EmptyCoroutineContext, timeout = 60.seconds) { ... }: TestResult`. Single-expression form `@Test fun foo() = runTest { ... }` preferred (mandatory for KMP JS/wasm `Promise<Unit>`). `timeout` = whole-test deadline (replaces error-deprecated `dispatchTimeoutMs`). NEVER `runBlocking` (real wall-clock delays, swallows child errors) or warning-deprecated `runBlockingTest`.
- **`TestScope` & Virtual Clock:** `testScheduler`, `backgroundScope` (auto-cancelled at test end — MUST use for hot flow collectors or test hangs 60s), `currentTime`, `testTimeSource`; `runCurrent()` (due tasks at `currentTime`, no clock advance), `advanceTimeBy(delta)`, `advanceUntilIdle()`.
- **Dispatchers:** Default `StandardTestDispatcher` (queues tasks; MUST advance before asserting; proves intermediate states like `Loading → Success`); `UnconfinedTestDispatcher` only when eager hot-collector subscription matters.
- **`MainDispatcherRule` / `MainCoroutineRule` & Two-Schedulers Trap:** Install `Dispatchers.setMain(dispatcher)` before / `Dispatchers.resetMain()` in `finally` (fixes `Module with the Main dispatcher is missing`). **ALWAYS pass `mainRule.dispatcher` into BOTH `runTest(mainRule.dispatcher)` AND SUT (`ioDispatcher = mainRule.dispatcher`)** so one `TestCoroutineScheduler` drives everything. Hardcoded `Dispatchers.IO`/`Default`/`newSingleThreadContext` run in real time!

### 7.2 Cash App Turbine 1.2.1 (48)
- **Dep:** `testImplementation("app.cash.turbine:turbine:1.2.1")` (NEVER `implementation`).
- **`flow.test(timeout = 3.seconds, name = null) { ... }`:** Collector attaches BEFORE body runs; throws `TurbineAssertionError` on unconsumed events at exit. **Wall-Clock Warning:** 3s timeout is REAL wall clock, decoupled from `runTest` virtual time — override via `timeout = 10.seconds` or `withTurbineTimeout(10.seconds) {}`. Name turbines when >1 run.
- **`ReceiveTurbine<T>`:** Suspending: `awaitItem()`, `awaitComplete()`, `awaitError()`, `awaitEvent()` (`Event.Item`/`Complete`/`Error`), `skipItems(n)`, `cancel()`, `cancelAndIgnoreRemainingEvents()`, `cancelAndConsumeRemainingEvents()`. Non-suspending: `expectNoEvents()` (after `runCurrent`/`advanceTimeBy`), `expectMostRecentItem()` (conflated `SF` final state), `ensureAllEventsConsumed()`, synchronous takers `takeItem()`/`takeComplete()`/`takeError()` (only if call site cannot suspend).
- **Hot vs Cold:** Cold (`flowOf`/`flow {}`) → completes naturally (`awaitComplete()`, or simpler `flow.toList()` for full list). Hot (`SF`, `SHF`) → NEVER complete → NEVER `flow.toList()` or `awaitComplete()` (hangs!); ALWAYS finish w/ `cancel()` or `cancelAndIgnoreRemainingEvents()`. `SF` (`replay=1`) ALWAYS emits seed first (assert or `skipItems(1)`).
- **Multi-Flow:** `turbineScope { val a = f1.testIn(backgroundScope, name="a"); ... a.cancel(); b.cancel() }` (explicit `cancel()` required before scope exit).
- **Standalone `Turbine<T>()` (callbacks/listeners/fakes):** `add(item)`, `close(cause?)`, `asChannel()`, `isClosed`, `awaitItem()`, `ensureAllEventsConsumed()`.

### 7.3 JUnit 4 on Android (49) & Testing Strategies (50)
- **Canonical Deps:** `junit:junit:4.13.2`, `androidx.test:core:1.7.0`, `core-ktx:1.6.1`, `runner:1.7.0`, `rules:1.7.0`, `androidx.test.ext:junit:1.3.0`, `junit-ktx:1.3.0`, `androidx.test.ext:truth:1.7.0`, `com.google.truth:truth:1.4.4`, Robolectric 4.x (matching `compileSdk`, `testOptions.unitTests.isIncludeAndroidResources = true`).
- **Canonical FQCNs (NEVER deprecated):**
  - `@RunWith(androidx.test.ext.junit.runners.AndroidJUnit4::class)` (NOT deprecated `androidx.test.runner.AndroidJUnit4`; stock `JUnit4` skips Robolectric/Instrumentation).
  - `androidx.test.platform.app.InstrumentationRegistry` (NOT deprecated `androidx.test.InstrumentationRegistry`).
  - `ApplicationProvider.getApplicationContext()` (NOT `getInstrumentation().getTargetContext()`).
  - `androidx.test.ext.junit.rules.ActivityScenarioRule<A>` (NOT deprecated `ActivityTestRule`).
- **Size Annotations (exactly 1 per class/method):** `@SmallTest` (<200ms, no Android), `@MediumTest` (<1000ms, Robolectric), `@LargeTest` (>1000ms, device); filter via `am instrument -e size small` / `-PandroidTestSize=small` / `-e annotation ...`.
- **Android Truth Subjects (`androidx.test.ext.truth.*`):** `IntentSubject`, `BundleSubject`/`BaseBundleSubject`/`PersistableBundleSubject`, `ParcelableSubject`, `LocationSubject`, `NotificationSubject`/`NotificationActionSubject`/`PendingIntentSubject`, `MotionEventSubject`/`PointerCoordsSubject`/`PointerPropertiesSubject`, `SparseBooleanArraySubject`.
- **4 Determinism Pillars (`/instrumented-tests/stability`):** (1) Inject `Clock` (`Clock.fixed`), (2) Inject `CoroutineDispatcher` + `runTest` + `MainDispatcherRule`, (3) Disable animations (`testOptions.animationsDisabled = true`, ADB `WINDOW_ANIMATION_SCALE=0`, Compose `mainClock.autoAdvance = false`), (4) Seed `Random(42)` / deterministic Fakes / `pm clear` (Test Orchestrator).
- **Conventions & Source Attribution:** Given-When-Then (matches Google samples — don't claim Google prescribes it) or AAA (1 per repo). Naming: backticks OK in local JVM `src/test/`; instrumented `src/androidTest/` requires runtime device API ≥30 for backticks, else `methodName_state_expected`. Hermetic definition lives on `/fundamentals/test-doubles`; 5-level Unit/Component/Feature/App/RC + network table (Unit/Component=none, Feature=mocked) lives on `/fundamentals/strategies`.
- **OkHttp 5 `mockwebserver3` (52):** Prefer `mockwebserver3` immutable `MockResponse.Builder().body(...).build()`, `mockServer.enqueue(...)`, `start()`/`shutdown()`.
- **Anti-Patterns:** Testing impl details/private methods, shared mutable state across tests, `Thread.sleep`, permanent `@Ignore`, mocking everything, 0 assertions.
- **`[REF]` Non-Stack Testing Notes:** JUnit5 on Android needs `de.mannodermaus.android-junit5`; Room in-memory `Room.inMemoryDatabaseBuilder(...).allowMainThreadQueries().build()` (`close()` in `@After`); MockK (`mockk<T>()`, `coEvery`, `coVerify`, `slot<T>()`, `relaxed=true`); Hilt testing (constructor-inject in unit tests; integration uses `@HiltAndroidTest`, `HiltAndroidRule` ordered FIRST via `@get:Rule(order=0)` / `RuleChain.outerRule`, `hiltRule.inject()` in `@Before`, `@TestInstallIn(replaces=...)`, `@UninstallModules` [ONLY `@InstallIn` modules, NEVER `@TestInstallIn`!] + `@BindValue @JvmField`, `@CustomTestApplication(Base::class)`).

### 7.4 Compose UI & Screenshot Testing (51, 52)
- **Smallest Seam:** Render pure state-driven composable w/ controlled state + captured callbacks; add integration only when lifecycle/nav/DI/OS is under test; keep test helpers out of prod.
- **Finders & Sync:** Prefer text/semantics (`testTag` only if absent/ambiguous); assert enabled/selected/focused/toggled/`assertDoesNotExist`. Plain callback → assert immediately; snapshot/recomp → `runOnIdle`; async → `waitForIdle` / bounded `waitUntil`; specific animation frame → `mainClock.autoAdvance = false`, advance once before asserting. NEVER `Thread.sleep`.
- **Special Checks:** Local Compose save/restore → `StateRestorationTester` (real process death needs installed test). Hover/press/focus/drag → inject `MutableInteractionSource`. Keyboard/D-pad → send keys + assert focused semantics.
- **Screenshots:** `com.android.compose.screenshot` (`updateDebugScreenshotTest`/`validateDebugScreenshotTest` for `@Preview`s) or Roborazzi (`captureRoboImage()`). Fix data/time/locale/font scale/animation progress; use fake image loader to assert model; report 3 checks separately: comparison status, exact literal output path written, baseline diff.