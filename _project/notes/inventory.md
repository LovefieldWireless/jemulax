# Codebase inventory (Phase 0.3 findings)

## Three confirmed real bugs, plus one harness gotcha — found by the golden-master harness

1. **Crash: `MobComp_assignment07.xml` — hardcoded personal path.**
   `layer1_802Phy/JE802MobilitySimTraceParser.java:75`: when a mobile
   station's trace filename doesn't exist, the fallback
   `TraceFiles.getInstance().getRandomTraceFile()` hardcodes
   `"H:/MobilitySim/Ugur_test/Filter_0"` — a directory on a former
   developer's machine. `folder.listFiles()` returns `null` there (directory
   doesn't exist), and `listOfFiles[call++]` NPEs immediately
   (`JE802MobilitySimTraceParser.java:91`). This scenario has never worked
   for anyone except that one original developer. Fix requires a product
   decision (what should the fallback point to — a bundled sample under
   `resources/traces/`? require an explicit filename and `error()`
   otherwise?) — deferred to Phase 2, tracked in PLAN.md, not fixed blindly.

   **STATUS: FIXED in Phase 2.** `JE802MobilitySimTraceParser` now falls back
   to the bundled samples under `resources/traces/`, and
   `MobComp_assignment07.xml` runs cleanly with a real baseline like every
   other scenario. It is no longer in `EXPECTED_TO_FAIL`.
2. **Silent wrong result: unknown `NameOfAlgorithm` degrades to a silent
   no-op instead of failing.** `layer2_80211Mac/JE802_11Mlme.java:96-98`:
   when the reflective algorithm loader gets `ClassNotFoundException`, it
   logs one `warning()` line to stderr and substitutes a no-op `None`
   algorithm — the simulation still runs to completion and produces full,
   plausible-looking result files. Confirmed via `MobComp_assignment08.xml`,
   which references `NameOfAlgorithm="MYALG"`/`"YOURALG"` (only present in
   the separate `Jemula Changes` overlay, not this repo) — it "succeeds"
   silently instead of failing loudly. This is exactly the failure mode
   flagged as the biggest risk of any simulator: a typo'd or missing
   algorithm name doesn't error, it quietly changes what was tested. For a
   course with an algorithm competition assignment, this could silently
   compare two "None" placeholders instead of the intended algorithms.
   **STATUS: FIXED in Phase 2** — the fallback below was applied; the
   `ClassNotFoundException`/`NoClassDefFoundError` handlers now call
   `error()`. `MobComp_assignment08.xml` consequently fails loudly and is
   the single documented entry in `EXPECTED_TO_FAIL`, counted separately
   from real failures.

   Original recommendation (now applied): make this path throw
   `JEmulaFatalException` via `error()` instead of falling back — now that
   `error()` is a catchable/testable exception rather than `System.exit(0)`,
   this is a low-risk change to make loud. Deliberately not applied during
   Phase 0/1 so the golden-master baseline for `assignment08` reflects
   *current* behavior (needed to verify Ant→Gradle migration doesn't
   introduce unrelated regressions); the baseline snapshot for this one
   scenario will need a documented update when this fix lands.
3. **Data corruption on re-run: TCP retransmission logs never truncate.**
   `emulator/JE802TCPRetransmissionEval.java`'s `evaluate()` opens
   `retransmissions_SA<n>_Port<p>_<type>.txt` with `new FileWriter(file,
   true)` (append mode) every evaluation interval, with no "clear this file
   at the start of a run" step anywhere — unlike `JEStatsOutput`, which
   correctly `Files.deleteIfExists()`s before writing. Found because the
   golden-master harness itself hit it: capturing the baseline twice in a
   row without deleting `jemula802/results_*` in between silently doubled
   every row in these files for `antennas.xml` and `tcp.xml` (the two
   scenarios with `isTcpTraffic="true"`), which briefly looked like a false
   regression during Phase 1/2 verification. In real use this means: any
   student or TA who re-runs the same scenario without first manually
   deleting its old results folder gets a corrupted (doubled/tripled/...)
   TCP retransmission time series, silently, while every other stat file
   in the same results folder is correctly clean. **Fixed** (Phase 2, kernel
   module's opportunistic batch — see PLAN.md): track which output files
   this run has already (re)started in a `Set<String>`, truncate on first
   write, append thereafter within the same run. Also fixed the matching
   gap in the golden-master harness itself: it now deletes a scenario's
   results folder before every run (baseline or verify), not just between
   manual invocations, so this class of harness-side false-positive/negative
   can't recur either.
4. **Harness gotcha, not a Jemula bug: two independent GUI toggles, not
   one.** `JE802Control@showGui` (the packet-timeline window) is one switch;
   `JE802Mlme@ShowPlot` (a JFreeChart plot of an algorithm's parameters,
   settable per station, wired up independently) is another. The harness's
   `force_headless()` originally only patched the first. `MobComp_
   assignment07.xml` has `showGui="false"` but one station's
   `ShowPlot="true"` — that alone spawned a Swing/JFreeChart window and kept
   the JVM alive indefinitely (a non-daemon AWT thread), which looked
   exactly like a hang during baseline regeneration and cost real
   debugging time before being traced to this. Fixed in the harness by
   forcing both toggles off for headless runs. Not a production bug — this
   is entirely a golden-master-harness fix — but worth remembering for
   anyone else scripting Jemula runs: `showGui="false"` alone does not
   guarantee a headless run.


Full file-by-file inventory produced by a background Explore agent. Superseded
parts of GUIDE.md §5 are corrected here — this file is the source of truth for
Phase 2 sequencing.

## Correction to GUIDE.md §5: `error()`/`System.exit(0)` is systemic, not local

`JEmula.error()` (now fixed to throw `JEmulaFatalException` — see PLAN.md 0.2) is
called **~90 times across both repos**, in every layer, because every station/MAC/
PHY class in `jemula802` extends `JEEventHandler` → `JEmula` from the kernel.
**The single fix already made in `jemula/src/kernel/JEmula.java` propagates to all
~90 call sites in both repos automatically** — no further edits needed for this
specific issue. Only remaining literal `System.exit()`: `JE802Starter.java:75`
(the CLI entry point's missing-scenario-file guard) — correctly left as-is.

## Correction: 10 XPath/DOM config-parsing sites, not 8

Two more beyond the original eight (`JE802Control`, `JE802_11Mac`,
`JE802_11BackoffEntity`, `JE802Phy`, `JE802_11Phy`, `JEWirelessMedium`,
`JE802TrafficGen`, `JE802Station`):
- `visualization/JE802EarthVisualization.java` — parses `JE802Animation` config.
- `emulator/JE802Starter.java` — the actual DOM root: parses the top-level
  `Document` and hands nodes down through constructors to the other 9 sites.

A central typed `ScenarioConfig` loader should intercept at `JE802Starter`,
where the `Document` is first built.

## Confirmed & quantified duplication

**`layer2_802Algorithms/Bss{1,2,3}{Station,AccessPoint}.java`** (6 files, 217
lines): ~95-100% duplicate. `Bss2AccessPoint`/`Bss3AccessPoint` are byte-for-byte
identical except class name and the `theBSS` constant; `Bss1AccessPoint` carries
~40 lines of dead commented-out code the others don't. Refactor target: one
shared implementation, id passed in — **but the three class names must keep
existing** (reflective `Class.forName("layer2_802Algorithms." + NameOfAlgorithm)`
in `JE802_11Mlme` loads algorithms by exact class name, and scenario XMLs
reference these names directly) — so the fix is thin subclasses delegating to a
shared base, not deleting the classes.

> **Revisited and deliberately NOT done.** Two things this analysis missed.
>
> First, **no scenario in the repository references any `Bss*` class.** The
> only `NameOfAlgorithm` values that appear are `phymode_*` (302 of them),
> `None`, `ShutDown`, `MobComp_Assignment07`, and the student placeholders
> `MYALG`/`YOURALG`. So the golden-master harness cannot execute a single
> line of these six files, and any refactor of them would ship unverified —
> exactly the situation GUIDE.md rule 2 exists to prevent.
>
> Second, and more decisive: **these files are templates, not production
> code.** A student writes their own class name into the scenario XML and
> copies the nearest example as a starting point. The duplication is what
> makes them work for that — a self-contained 34-line class shows you the
> whole shape of a MAC algorithm in one screen. Replacing them with thin
> subclasses of a shared base would leave a student copying a five-line stub
> that demonstrates nothing, in order to remove duplication in code nobody
> executes.
>
> The measurement (95-100% duplicate, 217 lines) was correct. The conclusion
> did not account for what the code is for. Left as-is.

Secondary duplication candidates (not yet quantified): `layer2_80211Mac/
JE802_11Mpdu.java` vs `layer2_802Mac/JE802_Mpdu.java` (150 lines each,
structurally similar); the 6 `visualization/JE802KmlGenerator*.java` subclasses
sharing a common base (worth a pairwise diff before Phase 2 touches that
package); the 5 `emulator/*Eval.java` statistics classes (worth confirming they
already share a base cleanly).

> **All three checked. Nothing to do — closing this item.**
>
> - **The two `Mpdu` classes are already a hierarchy**, not duplication:
>   `JE802_11Mpdu extends JE802_Mpdu`, and they share no private fields at
>   all. "Structurally similar" was the base class showing through.
> - **The KML generators are already a hierarchy too**, and a two-level one:
>   `JE802KmlGenerator` is abstract, five classes extend it, and
>   `JE802KmlGeneratorTrafficBlocks` extends `JE802KmlGeneratorStation`.
> - **The four standalone `*Eval` classes should NOT share a base.**
>   `JE802PacketCountEval`, `JE802PhyModeEval`, `JE802PowerEval` and
>   `JE802RouteEval` share a naming convention (`record*` / `evaluate` /
>   `endOfEmulation`) and nothing else: different data structures, different
>   aggregation, different output formats. They are also called explicitly
>   from `JE802StatEval` rather than polymorphically, so an extracted
>   interface would have no call site that uses it. Abstracting over four
>   classes because their methods are named alike is how you get a base
>   class that every subclass has to work around.

## Scenario coverage matrix (19 scenario XMLs in the base repo)

Full per-scenario table (stations/GUI/GoogleEarth/duration/algorithm) captured
by the agent — feeds the golden-master harness (0.1) so every scenario is
snapshotted. Headline gaps:
- `MobComp_assignment08.xml` references `NameOfAlgorithm="MYALG"`/`"YOURALG"` —
  neither class exists in the base repo (only in the separate `Jemula Changes`
  overlay as `WNMC_MYALG.java`). This scenario will fail with
  `ClassNotFoundException` → our new `JEmulaFatalException` until that overlay
  is folded in. Golden-master harness should treat this as an
  expected-to-fail case for now, not a broken baseline.
- No example scenario exercises `random.java`, `throughput.java`, `None.java`
  (outside `MobComp_assignment07.xml`), `TxPower.java`, `Phymode.java`, or
  `TutorialVerbose.java` by name — check `Jemula Changes/scenarios/**` too
  before assuming these are dead code.
- `random.java` and `throughput.java` break the project's PascalCase naming
  convention (only lowercase-named classes in the codebase). Renaming is
  possible but touches the reflective loader contract — must grep *all*
  scenario sources (including `Jemula Changes/scenarios`) for
  `NameOfAlgorithm="random"` / `"throughput"` first, and update in lockstep if
  found.

## Package-by-package risk map (Phase 2 sequencing input, largest/riskiest first)

1. **`layer2_80211Mac/`** (2,553 LOC, 8 files) — highest priority.
   `JE802_11BackoffEntity.java` (1,177 lines — the single largest file in
   either repo) is a God class: event dispatch, frame generation, retry/backoff
   arithmetic, tx-time calc, and its own XPath parsing all in one file, with a
   54-line method, 3-4 levels of nesting, and several dead commented-out blocks.
   `JE802_11Mac.java`'s `event_handler` is 254 lines — the largest single
   method in the codebase, a string-keyed if/else chain on event names.
   `JE802_11Mlme.java` hosts the reflective algorithm-plugin loader — do not
   change its public contract.
2. **`layer3_network/`** (2,672 LOC, 15 files) — AODV routing stack.
   `JE802HybridChannelManager.java` (712 lines) mixes two channel-management
   strategies that should be polymorphic siblings. `JE802RouteManager.java`
   (651 lines, 119-line `event_handler`) plus its AODV table/packet cluster (6-7
   files) forms a natural sub-module boundary. Lower urgency than #1 since it's
   less central to the graded assignments (routing is disabled by default in
   all current scenarios: `routingEnabled="false"`).
3. **`visualization/`** (2,436 LOC, 9 files) — KML/Google Earth generation.
   Likely-duplicated template-method family of 6 generator subclasses over one
   base; needs a pairwise diff pass before deciding how much to consolidate.
4. **`layer4_transport/`** (1,213 LOC, 5 files) — TCP stack. Classic
   congestion-control state machine; `JE802TCPSender.receiveAck` is 100 lines —
   candidate to extract a `CongestionControlPolicy` object.
5. **`gui/`** (1,159 LOC, 9 files) — Swing visualization.
   `JE802GuiTimePanel.redraw()` is a 92-line God-method mixing layout, color,
   and iteration. Explicitly lower priority per GUIDE.md (UI is Phase 5,
   additive-only) but the *cleanup* of this file (not new features) can happen
   in Phase 2 alongside everything else — only new UI features wait for Phase 5.
6. **`emulator/`** (1,542 LOC, 8 files) — top-level orchestration.
   `JE802Control` is the natural home for the future central config loader.
7. **`layer1_802Phy/`** (1,102 LOC, 9 files), **`layer1_80211Phy/`** (435 LOC,
   2 files), **`layer5_application/`** (626 LOC, 1 file — `JE802TrafficGen`,
   itself a small God class: traffic gen + stats + its own XML parsing),
   **`layer0_medium/`** (696 LOC, 1 file — `JEWirelessMedium`, genuinely
   hot-path, handle with care per the performance notes),
   **`station/`** (472 LOC, 2 files), **`layer2_802Algorithms/`** (525 LOC, 14
   files — the Bss* duplication above), **`layer2_802Mac/`** (244 LOC, 2
   files), **`util/`** (204 LOC, 1 file — `Vector3d`, low risk, likely fine
   as-is).
8. Kernel repo (`jemula/`): `kernel/` (1,313 LOC, 7 files, already has restored
   test coverage — see PLAN.md 0.2), `statistics/` (919 LOC, 5 files),
   `plot/` (765 LOC, 4 files — `JEmulaPlotDemo.java` looks like a manual-test
   harness misplaced under `src/`, candidate to relocate).

## Cross-cutting patterns (apply project-wide in Phase 2, not per-file)

- **String-based event dispatch** (`if (anEventName.equals("...")) ... else if
  (...)`) recurs in nearly every `event_handler` across
  `layer2_80211Mac`/`layer3_network`/`layer4_transport`/`emulator` — this,
  not genuine complexity, is the actual root cause of most of the ">80-line
  method" findings above. A shared `JEEventType` enum + `Map<String, Handler>`
  (or enum-keyed) dispatch would mechanically shrink most of these flagged
  methods by half or more, in one consistent pattern applied everywhere. High
  value, moderate effort, very testable via the golden master.
- Long-line smell (>150 chars) is essentially absent from `.java` files (it's
  confined to scenario XML attribute lists and build scripts, which is fine)
  — not a real cleanup target, drop it from the checklist.
- Javadoc is sparse/inconsistent; a few files have abandoned `/** @param */`
  stubs with no descriptions (`JEmula.java`, `JE802Starter.java`).
