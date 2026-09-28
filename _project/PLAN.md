# Jemula Modernization — Plan

> Read `GUIDE.md` first — it does not change. This file does. Only the current
> topic is expanded; finished topics are one line. See GUIDE.md §2 for the rules
> this file follows.

## Where this stands

A snapshot, so nobody has to read forty-odd phases to find out. Counts are
from 2026-09-15 and will drift; the shape of the thing will not.

**Verification.** Two layers, and they catch different things.
`./gradlew test` runs 505 unit tests across 38 test classes - zero failures,
zero skipped, zero disabled. `python _project/golden_master/run_harness.py verify`
reruns all 20 scenarios and diffs every output file against
`_project/golden_master/baseline/`, byte for byte. One scenario
(`MobComp_assignment08`) is expected to fail and is listed as such. A second
harness run is refused by a PID lock rather than corrupting the first.

**Invariants currently true, and worth keeping true.** Zero
`printStackTrace` *calls* in either source tree - the four remaining textual
mentions are comments explaining why it was removed, which is worth knowing
before a grep convinces you otherwise. Zero compiler warnings under
`-Xlint:all`, which the build now enables. 100% class-level Javadoc
(104/104 public types across 106 files - the two numbers differ because two
files hold no public top-level type, and both dropped by two in Phase 38 when
`JE802FixedChannelManager` and `JE802TxtTraceParser` were deleted). Every `equals`
paired with a `hashCode`; two classes carry a `hashCode` without an `equals`,
which is the harmless direction and is documented at each. Every file handle
in a try-with-resources. No explicit type arguments where the diamond operator
applies. Every event name constructed has a handler that dispatches on it,
enforced by `architecture/JEEventNameConsistencyTest` since Phase 39.

**Simulation output is reproducible by construction.** It used to depend on
`HashMap` iteration order for `Integer` keys - an unspecified detail that a
JDK upgrade could have shifted silently, because iteration order decides
which random number reaches which station. Every collection whose order
reaches behaviour or output is now explicitly ordered. See Phases 22 and 29.

**The correctness backlog is closed.** All fourteen items in
`notes/correctness-defects-and-fixes.md` are resolved, along with roughly ten
more found while fixing them. That file is now a changelog of what moved and
why, not a queue - read it before comparing results produced before and after
2026-09-13, because the numbers legitimately differ. A second, much narrower
re-baseline followed on 2026-09-15 (Phase 35): one scenario,
`HelloWorld_FourStations_routing`, for the cross-channel interference scale.

**What the model does not include.** Six MIB attributes are `#REQUIRED` by the
DTD, set by every scenario, parsed, and read by no logic: most importantly
`dot11FragmentationThreshold` - there is no fragmentation anywhere, though
every scenario pairs a 512-byte threshold with 1500-byte frames - plus
`dot11EDCATXOPLimit`, `dot11EDCAMSDULifetime`, `dot11MaxTransmitMSDULifetime`
and `dot11MaxReceiveLifetime`. Multi-channel operation is a sketch rather than
a feature, and its input formats are rejected by the schema. The README
carries both as tables; Phases 35, 38 and 39 have the detail. Every visible
sign says these controls work, which is exactly why they are listed somewhere
a reader will look.

**What is deliberately still open.** Each has its reason recorded and none is
forgotten. Carried from earlier sessions: whether a station should appear in
its own receiver set; the GUI index map's memory growth; consolidating
`Bss1/2/3`, declined because the class name *is* the API; and Docker,
deprioritised by the user.

Added 2026-09-15, all of them decisions rather than defects - each would
either move every published number or trade away a validation check, so none
was taken unilaterally:

- **Basic rates for control frames.** Measured at -2.45% on a 54Mb/s scenario
  and exactly 0.00% where the data rate is already the lowest basic rate.
  Reachable and tested; default left off, because sending ACKs at the data
  rate is a simplification rather than a defect.
- **Per-component RNG streams.** One `Random` serves the whole simulation, so
  changing a parameter that alters how many numbers are drawn re-phases every
  other component. The CWmin assignment cannot see its own effect as a result;
  `resources/sweep_seeds.py` is the answer that needs no behaviour change.
- **Implementing fragmentation, TXOP or the MSDU lifetimes.** Real modelling
  work with no specification in the repository to build against.
- **Making mesh routes usable.** Needs a `MeshRoute` declaration *and*
  relaxing `DA` from `NMTOKEN` to `CDATA`, which weakens validation on an
  attribute every scenario sets.
- **Finishing multi-channel** rather than leaving it marked experimental.
- **Scenario-level coverage tooling**, which needs a JaCoCo download.

## Contents

Phases are numbered in the order they happened. They were not, for a
while: two Phase 9s, two Phase 10s and a Phase 11 that duplicated Phase
9's subject had accumulated across sessions, and the AODV discovery was
written up twice in full. Renumbered and de-duplicated; the numbers below
are now unique and in file order.

- [Phase 0 — Safety net & baseline — done](#phase-0-safety-net-baseline-done-collapsed-detail-in-the-log-at-bottom)
- [Phase 1 — Ant → Gradle multi-module — done](#phase-1-ant-gradle-multi-module-done-collapsed-detail-in-the-log-at-bottom)
- [Phase 2 — Full code cleanup & correctness pass — done](#phase-2-full-code-cleanup-correctness-pass-done-all-7-modules-complete-and-adversarially-reviewed-collapsed-full-detail-in-the-log-at-bottom)
- [Phase 3 — Performance optimization pass — done](#phase-3-performance-optimization-pass-done-collapsed-full-detail-in-the-log-at-bottom)
- [Phase 4 — Docker + Dev Container packaging](#phase-4-docker-dev-container-packaging-on-hold-deprioritized-2026-09-08-by-the-user) — on hold
- [Phase 5 — UI modernization (additive only)](#phase-5-ui-modernization-additive-only-in-progress-items-1-and-2-first-pass-done-item-3-not-started) — in progress
- [Phase 2.5 — Javadoc/naming polish (first pass) — done](#phase-25-javadocnaming-polish-first-pass-done-collapsed-full-detail-in-the-log-at-bottom)
- [Ant build.xml retirement — done](#ant-buildxml-retirement-done)
- [Visualization DOM-boilerplate consolidation — done](#visualization-dom-boilerplate-consolidation-done)
- [Phase 6 — Final full-repo adversarial pass](#phase-6-final-full-repo-adversarial-pass-in-progress-first-pass-done-findings-below) — in progress
- [Harness robustness — scenario files could be corrupted by an interrupted run — done](#harness-robustness-scenario-files-could-be-corrupted-by-an-interrupted-run-done)
- [Phase 7 — Real test coverage for `jemula802`](#phase-7-real-test-coverage-for-jemula802-in-progress) — in progress
- [Phase 8 — Defects hiding behind the harness's blind spots — fixed](#phase-8-defects-hiding-behind-the-harnesss-blind-spots-done-collapsed-full-detail-in-the-log-at-bottom)
- [Phase 9 — AODV routing was dead code, and it was broken — fixed](#phase-9-aodv-routing-was-dead-code-and-it-was-broken-done-collapsed-full-detail-in-the-log-at-bottom)
- [Phase 10 — Measured performance pass — done](#phase-10-measured-performance-pass-done-collapsed-full-detail-in-the-log-at-bottom)
- [Phase 11 — Test-suite hardening (mutation-checked) — done](#phase-11-test-suite-hardening-mutation-checked-done)
- [Phase 12 — Documentation pass — done](#phase-12-documentation-pass-done-100-class-level-javadoc-both-repos)
- [Phase 13 — GUI rendering: tests, a visual harness, and three real defects](#phase-13-gui-rendering-tests-a-visual-harness-and-three-real-defects-done-collapsed-full-detail-in-the-log-at-bottom)
- [Phase 14 — 802.11 formulas made testable, and the print-and-continue sweep finished](#phase-14-80211-formulas-made-testable-and-the-print-and-continue-sweep-finished-done-collapsed-full-detail-in-the-log-at-bottom)
- [Phase 15 — the long-method audit](#phase-15-the-long-method-audit-done-collapsed-full-detail-in-the-log-at-bottom)
- [Phase 16 — the plan itself](#phase-16-the-plan-itself-done-collapsed-full-detail-in-the-log-at-bottom)
- [Phase 17 — chasing the author's own TODO](#phase-17-chasing-the-authors-own-todo)
- [Phase 18 — the gate was not locked](#phase-18-the-gate-was-not-locked)
- [Phase 19 — the first two slices of a god class](#phase-19-the-first-two-slices-of-a-god-class)
- [Phase 20 — the fairness property nobody had tested](#phase-20-the-fairness-property-nobody-had-tested)
- [Phase 21 — the routing layer, and eight mutations that each found exactly one test](#phase-21-the-routing-layer-and-eight-mutations-that-each-found-exactly-one-test)
- [Phase 22 — the parked defects, fixed, and the baseline moved once](#phase-22-the-parked-defects-fixed-and-the-baseline-moved-once)
- [Phase 23 — the diamond operator, proved by bytecode rather than by argument](#phase-23-the-diamond-operator-proved-by-bytecode-rather-than-by-argument)
- [Phase 24 — a sweep for tests that cannot fail](#phase-24-a-sweep-for-tests-that-cannot-fail)
- [Phase 25 — two exit codes and a diagnostic](#phase-25-two-exit-codes-and-a-diagnostic)
- [Phase 26 — labels stopped being painted over](#phase-26-labels-stopped-being-painted-over)
- [Phase 27 — the two defects that were filed as "not worth fixing"](#phase-27-the-two-defects-that-were-filed-as-not-worth-fixing)
- [Phase 28 — documentation that points at nothing, and one confusing loop](#phase-28-documentation-that-points-at-nothing-and-one-confusing-loop)
- [Phase 29 — determinism without paying 9.7% for it](#phase-29-determinism-without-paying-97-for-it)
- [Phase 30 — the verify caught me claiming something was unreachable](#phase-30-the-verify-caught-me-claiming-something-was-unreachable)
- [Phase 31 — the last long method, and an Infinity found by trying to test it](#phase-31-the-last-long-method-and-an-infinity-found-by-trying-to-test-it)
- [Phase 32 — compiler warnings, and one more division by zero](#phase-32-compiler-warnings-and-one-more-division-by-zero)
- [Phase 33 — the .kmz that was built and deleted, and a false pass in the harness](#phase-33-the-kmz-that-was-built-and-deleted-and-a-false-pass-in-the-harness)
- [Phase 34 — the harness can now check itself](#phase-34-the-harness-can-now-check-itself)
- [Phase 35 — four controls the scenario schema requires and nothing reads](#phase-35-four-controls-the-scenario-schema-requires-and-nothing-reads)
- [Phase 36 — the NAV convention, written down where it is defined](#phase-36-the-nav-convention-written-down-where-it-is-defined)
- [Phase 37 — the first error a student ever sees](#phase-37-the-first-error-a-student-ever-sees)
- [Phase 38 — what 20 scenarios actually execute](#phase-38-what-20-scenarios-actually-execute)
- [Phase 39 — the event bus is a configuration surface too](#phase-39-the-event-bus-is-a-configuration-surface-too)
- [Phase 40 — looking at the pictures](#phase-40-looking-at-the-pictures)
- [Phase 41 — two sweeps that came back clean, and both were worth running](#phase-41-two-sweeps-that-came-back-clean-and-both-were-worth-running)
- [Phase 42 — the six open decisions, taken](#phase-42-the-six-open-decisions-taken)
- [Phase 43 — dot11EDCAMSDULifetime, built](#phase-43-dot11edcamsdulifetime-built)
- [Log of collapsed / completed topics](#log-of-collapsed-completed-topics) — full detail for everything collapsed above

**Status as of this writing: Phase 0 done. Phase 1 done (verified clean).
Phase 2 modules 1 (kernel + statistics), 2 (layer2_80211Mac), 3
(cross-module dead-code sweep), 4 (layer3_network/AODV routing), 5
(visualization/KML), 6 (transport/PHY/application/medium/station/util), and
7 (gui/emulator) done — completing the original Phase 2 module list. 9 real
production bugs found and fixed total (including a live GUI NPE bug in the
packet-visualization popup's text/frame-width features), perf items
applied, golden master clean throughout; module 2 also produced
a new GUIDE.md rule (§1.6) on when structural splits are and aren't safe
given this project's test coverage. The `layer2_802Algorithms` Bss1/2/3
duplication was looked at and deliberately deferred — pedagogical template
files, not production duplication. The 6 `JE802KmlGenerator*` subclasses
were investigated and found NOT to be a duplication cluster after all (each
is a distinct always-active visual layer) — correcting an earlier inventory
hypothesis. Phase 3 (performance pass) done — items 1/4/5 were folded into
Phase 2 module 1 earlier; items 2 (Vector→List for event parameters) and 6
(memoize crossChannelInterference) was done and later REVERTED once profiling
showed the memo table was slower than the formula it replaced (see Phase 8), item 6
along the way surfacing and fixing a real initialization-order bug of its
own (see Phase 3 log below); item 7 explicitly left alone as inherent
physics cost, item 3's unsafe half explicitly a documented "don't." Every
module from 4 through 7 has gone through the GUIDE.md §1.10 adversarial-
review step, and every single review has found at least one real,
worth-fixing miss (an unfixed no-op event in module 4, an inconsistently-
applied dead-parameter fix in module 5, an undocumented "flagged" bug and
two small leftover dead-code spots in module 6, a fully-dead
`addLine`/`JE802Line` call chain missed in module 7's own dead-code sweep)
— all fixed or explicitly logged, never glossed over. Every review finding
something real is itself a signal to keep running this step every time,
not skip it once confidence builds.
A first Javadoc/naming polish pass (Phase 2.5) is also done — ~20 of the
highest-value gaps documented across the kernel event system, the MLME
reflective loader, the backoff/CW state machine, and `JEWirelessMedium`,
golden master clean. The old Ant `build.xml` files (kept as a fallback
reference since Phase 1) have also been deleted now that Gradle is fully
proven — confirmed nothing referenced them and the build still works clean.
The `visualization` DOM-boilerplate duplication (near-identical
`<Model>`-building code across `JE802KmlGeneratorAntenna`/`TrafficBlocks`/
`StationKml`, a real cluster unlike the false-positive 6-subclass one) is
now consolidated into 6 shared helper methods on `JE802KmlGenerator`,
golden master clean including `Montana.xml`'s KML output byte-for-byte.
Remaining Phase 2 work: further Javadoc polish is still open across most of
`jemula802` (this was a first high-value pass, not exhaustive by design);
`layer3_network`'s deep structural coupling
(`JE802RouteManager`/`JE802HybridChannelManager`) deliberately left as
cleanup-only per §1.6, same reasoning as the MAC layer; the
`layer2_802Algorithms` Bss1/2/3 duplication remains deliberately left alone
(pedagogical example code, not production duplication); a discarded-map bug in
`JEWirelessMedium.updateAttenuations` (**since PROVEN a non-bug - see Phase 8**) and two suspect boolean conditions in
`JE802TCPSender`/`JE802TCPReceiver` are flagged (documented in code and in
Module 6's log) but deliberately not fixed — same no-test-coverage
reasoning, needs a deliberate re-baselining decision, not silent cleanup.
The original Phase 2 module list is now fully covered. Phase 6 (whole-repo
adversarial pass) is now IN PROGRESS — its first round found and this
session fixed: `run_harness.py` never rebuilding before verifying (a real
silent false-negative trap, now fixed with an automatic rebuild step and
verified end-to-end); a `.gitignore` gap leaving a stray untracked
`Results/` directory; more genuine (not already-documented-as-deliberate)
Vector leftovers than Phase 3's scoped claim covered, found in
`JE802TCPManager`, `emulator/JE802StatEval`, and — across the repo
boundary — `jemula/src/statistics/JEStatEval`'s public
`Vector`-returning getters (a real cross-repo API surface), all converted;
2 more resource leaks in `JE802EarthVisualization.java` (Module 5's own
file, predating the try-with-resources pattern); and 3 stale/misleading
README notes, all fixed. Confirmed via `git status` inside each of
`jemula`/`jemula802` (separate git repos, cloned from Bitbucket) that
nothing from this entire session has been committed yet — that's expected
per "only commit when the user asks," not a gap, but worth noting since a
huge amount of verified work is currently sitting uncommitted. Phase 4
(Docker) ON HOLD, deprioritized by the user (2026-09-08) — this machine's
Docker Desktop has a broken WSL2 backend needing admin-level fixes; revisit
later, not blocking. Phase 5 (UI) is well past started: mouse navigation,
visible toggles, live property display, a light/dark theme and several
rounds of real user feedback are all done - see the Phase 5 section and the
visual-modernization passes below.**

---

## Phase 0 — Safety net & baseline — DONE. [collapsed; detail in the Log at bottom]

---

## Phase 1 — Ant → Gradle multi-module — DONE. [collapsed; detail in the Log at bottom]
`jemula/build.xml` / `jemula802/build.xml` (the old Ant builds) have now
been deleted — Phase 2 is fully done and every module has been rebuilt and
golden-master-verified via Gradle many times over, so the "keep as fallback
reference" condition from Phase 1 is long satisfied. Confirmed via grep
that nothing outside this project's own planning docs referenced these
files, and `./gradlew :kernel:test :engine:installDist` still builds clean
with them gone.

---

## Phase 2 — Full code cleanup & correctness pass — DONE, all 7 modules complete and adversarially reviewed. [collapsed; full detail in the Log at bottom]

A first real Javadoc/naming polish pass (deferred by every module above)
is also done — see "Javadoc pass" in the Log at the bottom for the ~20
highest-value spots documented across the kernel event system, the MLME
reflective loader, the backoff/CW state machine, and `JEWirelessMedium`.
Not exhaustive by design (see GUIDE.md rule on avoiding noise). The
`visualization` DOM-boilerplate duplication cluster is also now
consolidated (see "Visualization DOM-boilerplate consolidation" in the
Log) — unlike the `layer2_802Algorithms` Bss1/2/3 files, this one wasn't
pedagogical example code, so there was no reason to leave it duplicated.
Remaining open items, all deliberately deferred (not silently dropped —
see the Log for each module's reasoning): the `layer2_802Algorithms`
Bss1/2/3 duplication (pedagogical, left alone on purpose);
`JE802RouteManager`/`JE802HybridChannelManager`/`JE802GuiTimePanel`/
`JEWirelessMedium`'s structural coupling (cleanup-only per §1.6); the
`JEWirelessMedium` discarded-map bug and `JE802TCPSender`/
`JE802TCPReceiver` suspect boolean conditions (flagged in code, not fixed —
no test coverage to safely change them); the `JE802Gui.addLine`/
`JE802Line` dead-but-symmetric API (flagged, not removed — needs the
user's call per GUIDE.md §1.5); a possible units bug in
`JE802_11BackoffEntity.calcTxTime`'s WEP overhead constant (flagged, not
fixed — unreachable by any current scenario). Phase 6's whole-repo
adversarial pass is the next place to revisit this list.

Module 1 is done (three production bugs fixed, a harness gotcha fixed, perf
items applied, general cleanup, golden master clean) — full detail collapsed
into the Log at the bottom under "Phase 2, Module 1". `_project/notes/
inventory.md` also has the bug write-ups in full.

Module-by-module rewrite-in-place per GUIDE.md §1.6 and §4 (definition of
done). Order, from `_project/notes/inventory.md`'s risk map (smallest/best-
tested first, then highest-value/highest-risk `jemula802` packages, lowest-
risk last):

1. `jemula/src/kernel/` + `jemula/src/statistics/` — already has restored
   test coverage (Phase 0.2); fold in perf items 1/4/5 here (log-string
   gating, array-indexed handler dispatch) since they live in this module.
2. `jemula802/src/layer2_80211Mac/` — highest priority: split
   `JE802_11BackoffEntity.java` (1,177 lines) into focused collaborators
   (backoff-timer logic, frame generation, retry policy); shrink
   `JE802_11Mac`'s 254-line `event_handler` via the enum/map dispatch pattern;
   leave `JE802_11Mlme`'s reflective plugin-loader contract untouched.
3. `jemula802/src/layer2_802Algorithms/` — consolidate the Bss1/2/3
   Station+AccessPoint duplication behind thin subclasses over one shared
   base (class names must survive — the reflective loader and scenario XMLs
   depend on them); fix the `random.java`/`throughput.java` naming
   inconsistency *only after* grepping every scenario source (including
   `Jemula Changes/scenarios`) for `NameOfAlgorithm="random"`/`"throughput"`.
4. `jemula802/src/layer3_network/` (AODV routing) — DONE (Module 4 above).
   Lower urgency confirmed (routing disabled by default); found 3 real bugs
   anyway. String-dispatch/God-class restructuring turned out not to be
   safe here either (same §1.6 reasoning as layer2_80211Mac) — did
   cleanup-only, as recorded in Module 4's log entry.
5. `jemula802/src/visualization/` — next up. Diff the 6
   `JE802KmlGenerator*` subclasses pairwise before deciding how much to
   consolidate.
6. `jemula802/src/layer4_transport/` (TCP), `layer1_802Phy/`,
   `layer1_80211Phy/`, `layer5_application/`, `layer0_medium/` (hot-path —
   handle with care), `station/`, `layer2_802Mac/`, `util/` — DONE (Module 6
   above). `station`/`layer2_802Mac`/`util` were surveyed and found already
   clean (no changes needed). `layer0_medium` deliberately got the lightest
   touch of all (hot-path, hand back to a human before any real restructure).
7. `jemula802/src/gui/` and `jemula802/src/emulator/` — DONE (Module 7
   above). `JE802GuiTimePanel.redraw()`'s ~88-line method confirmed still
   real, deliberately left structurally alone per §1.6 (same coherent-
   state-machine reasoning as elsewhere) — dead-code removal only.

Cross-cutting fix applied everywhere in this phase: replace string-keyed
`if/else-if` event dispatch with a `JEEventType` enum + map, per the
inventory note that this is the root cause of most oversized methods.

### Module 1: `jemula/src/kernel/` + `jemula/src/statistics/` — DONE. [collapsed; full detail in the Log at bottom]
Perf items 1/4/5 and the safe half of item 3 applied, both confirmed
production bugs fixed (mobility trace fallback, silent algorithm fallback),
general cleanup done, golden master clean (18/19 match, 1 confirmed
expected-failure, reproducible). Added a `--quick` harness flag along the way
to speed up every module after this one.

### Module 2: `jemula802/src/layer2_80211Mac/` — DONE. [collapsed; full detail in the Log at bottom]
Plan revised after reading the code (cross-checked with an independent
review agent): the original "split BackoffEntity into collaborators" plan
was wrong given zero unit coverage of this module's branches — did safe
mechanical cleanup instead (dead code, empty branches, a real copy-paste
bug, a missing hashCode()) plus one verified-safe extract-method pass on
`JE802_11Mac`'s 254-line dispatch method. Bss1/2/3 duplication looked at and
deliberately deferred (pedagogical template files, not production
duplication). Golden master clean throughout (18/19 match, 1 confirmed
expected-failure). This module's experience produced a new GUIDE.md rule
(§1.6) governing every future structural-split decision in this project.

### Module 3: cross-module dead-code sweep — DONE. [collapsed; full detail in the Log at bottom]
Grepped every package in `jemula802/src` (and `jemula/src/plot`) for
commented-out debug calls, tautological conditions, and empty branches,
using the same signal that found real hits in Modules 1-2. Found and removed
genuine dead code in 8 more files across `layer2_802Mac`, `layer1_80211Phy`,
`layer5_application`, `layer4_transport`, `emulator` (including one call to
a method, `setRealtime`, that doesn't exist anywhere in the codebase — dead
reference to a never-finished feature), `layer3_network` (routing, disabled
by default), and `gui`. Confirmed `JE802_Mpdu`/`JE802_11Mpdu` is a normal
abstract-base relationship, not the duplication `inventory.md` flagged it as
possibly being — closing that open question. Deliberately left alone:
`MobComp_Assignment07.java`'s two commented example lines — same
pedagogical-template reasoning as the Bss1/2/3 decision in Module 2 (this
file doubles as a working example *and* is actually exercised by
`MobComp_assignment07.xml`, unlike the untouched Bss files). Checked and
found already clean: `layer0_medium` (the hot-path medium class — read-only
check, no changes attempted given GUIDE.md's care-with-hot-paths note),
`station`, `visualization`, `layer1_802Phy`. Golden master clean (18/19
match, 1 confirmed expected-failure) after this batch.

### Module 4: `jemula802/src/layer3_network/` (AODV routing) — DONE. [collapsed; full detail in the Log at bottom]
Routing is disabled by default in every current scenario XML, so none of
this is exercised by the golden master — verification for this module is
compile + read-carefully, not behavioral, and documented as such. Three
real bugs fixed: an off-by-index bug in `JE802AODVRoutingTable
.invalidateRoutes(RERR)` (always read index 0 of the sequence-number list
instead of the loop index `i`), a missing `hashCode()` on
`JE802HybridChannelManager.JE802QueueEntry` (had `equals()` without it), and
a `JE802RoutingStatistics.addPacketReport()` loop that recomputed from the
same stale value every iteration instead of compounding, making the
`retries` count irrelevant beyond triggering the branch once. Also deduped
a `copyPacket` instanceof-chain that existed identically in three places
(kept the one static method on `JE802IPPacket`) and removed dead/commented
code in `JE802RouteManager`, `JE802HybridChannelManager`, and
`JE802RoutingConstants`. Per §1.6, `JE802RouteManager` and
`JE802HybridChannelManager` have the same kind of deep mutable-state
coupling as `JE802_11BackoffEntity` did — left structurally alone,
cleanup-only. One design smell (`JE802PacketQueue`'s fixed-cap-then-
drop-everything policy, with the original author's own `TODO`) deliberately
left as-is — changing queue-eviction behavior with zero test coverage isn't
mechanical cleanup, it's a design decision nobody's asked for yet.

### Module 5: `jemula802/src/visualization/` (KML/Google Earth output) — DONE. [collapsed; full detail in the Log at bottom]
The original inventory's suspicion that the 6 `JE802KmlGenerator*`
subclasses were a duplication cluster was investigated first (background
survey agent) and found to be a false positive — each is a distinct,
always-instantiated visual layer with real, non-overlapping logic, so no
consolidation was attempted there. Did mechanical cleanup instead: removed
dead code/methods/comments, deduped one small (real) instanceof-chain
duplication, fixed a wildcard import, and removed three now-fully-unused
constructor/method parameters (one across two related classes plus its call
site) — this last item wasn't caught completely on the first pass; the
GUIDE.md §1.10 adversarial review found the twin case, which was then fixed
and re-verified. Golden master clean throughout (17/18 match in `--quick`
mode, 1 confirmed expected-failure). One real bug found and deliberately
NOT fixed (`JE802KmlGeneratorHeatMap.calculatePowerColor`'s dead `alphaValue`
parameter that gets silently overwritten) — fixing it would change actual
pixel output the golden master currently locks in, which needs a deliberate
re-baselining decision, not a silent "cleanup." A real duplication cluster
(DOM-building boilerplate across 3 of the 6 classes) was found and flagged
for a future pass, distinct from the false-positive one originally
suspected.

### Module 6: `layer4_transport`, `layer1_802Phy`, `layer1_80211Phy`, `layer5_application`, `layer0_medium`, `station`, `layer2_802Mac`, `util` — DONE. [collapsed; full detail in the Log at bottom]
Two parallel background surveys covered all 8 packages (29 files). Fixed one
real, previously-unknown bug (`JE802Phy`'s constructor NPEs referencing
`theMac` before it's set, when a scenario omits the `JEAntenna` XML tag —
unreachable by any of the 19 current scenarios, so zero regression risk to
fix), two resource leaks (unclosed `BufferedReader`s in the two trace-file
parsers), and did mechanical cleanup (dead code, a pointless
clear()-then-reassign pattern, a debug-counter rename) across
`layer1_802Phy`/`layer1_80211Phy`/`layer4_transport`/`layer5_application`.
`station`, `layer2_802Mac`, and `util` were surveyed and found already
clean. `layer0_medium` (the hot-path interference/SINR class) got the
lightest touch of all — confirmed already Javadoc'd from this session's
earlier memoization work, no further changes attempted. Two real bugs found
and deliberately left undocumented-fix, flagged instead (same
no-test-coverage reasoning as elsewhere): a discarded-map bug in
`JEWirelessMedium.updateAttenuations` (**since PROVEN a non-bug - see Phase 8**) (a freshly built reverse-attenuation
map is created but never stored — likely dead-in-practice since by the time
this fires the other station's map almost always already exists, but not
provably so) and two `TCPSender`/`TCPReceiver` boolean conditions that look
close to always-true/always-false at the edges of their ranges. Golden
master clean (full 19-scenario run, not `--quick`, since this batch touched
PHY construction): 18/19 match, 1 confirmed expected-failure, 0 surprises.

### Module 7: `gui`, `emulator` — DONE. [collapsed; full detail in the Log at bottom]
One real, live bug fixed with real user-facing impact: `JE802Gui.addText()`
and `.changeFrameWidth()` referenced a never-initialized field
(`jTimePanel`) instead of the actual, always-initialized panel
(`timePanel`) — both would NPE the instant they were called, meaning the
packet-visualization popup's text-label and frame-width-change features
were silently broken for anyone who used them. This package runs with
`showGui=false` in all 19 golden-master scenarios, so this bug (and the
fix) has **zero automated test coverage either way** — flagged explicitly,
not glossed over. Also fixed one more dead-in-practice logic bug
(`JE802RouteEval.hasHop()` never advanced its loop variable, so it could
only ever compare the very first hop against every later one instead of
consecutive pairs — same zero-coverage caveat as the `layer3_network`
fixes, since routing is off by default). Did mechanical cleanup elsewhere:
2 more resource leaks (unclosed `Stream<Path>` in `JE802Starter.copyDir`,
unclosed `FileWriter`s in `JE802PowerEval`), one more `if(true){...}
else{unreachable}` dead branch removed (`JE802PacketCountEval`, same
pattern as Module 1), one wildcard import, dead comments in
`JE802Frame`/`JE802GuiTimePanel`, a `|`→`||` fix, and one string-dispatch
converted to a map lookup (`JE802Line`'s color-name chain).

## Phase 3 — Performance optimization pass — DONE. [collapsed; full detail in the Log at bottom]

Items 1/4/5 were folded into Phase 2 module 1. Items 2 (Vector→ArrayList for
event parameters, across ~15 files) and 6 (memoize `crossChannelInterference`)
are now also done, both golden-master verified clean (18/19 match, 1
confirmed expected-failure). Item 6 surfaced and fixed a real bug of its own
along the way — see the Log. Item 3's unsafe half (swapping in
`java.util.PriorityQueue`) remains a documented "don't," not a task. Item 7
(the medium's O(n) interference summation) is inherent physics cost,
deliberately untouched.

## Phase 4 — Docker + Dev Container packaging [ON HOLD — deprioritized 2026-09-08 by the user]

This machine's Docker Desktop has a broken WSL2 backend
(`HCS/ERROR_FILE_NOT_FOUND` on `wsl.exe --import`) that needs admin-level
Windows fixes (the user tried `wsl --update` etc. is still pending) — not
something fixable from here. User said skip it for now, keep going on
everything else. `Dockerfile`/`devcontainer.json` below are written and
believed correct but UNVERIFIED — revisit when Docker Desktop works again.

[collapsed old detail below — still accurate, just not being worked on right now]

Started early since it only needed Phase 1's Gradle build to exist, not the
full cleanup. `Dockerfile` at repo root: `eclipse-temurin:18-jdk-jammy` +
Python3/pip + JupyterLab, copies the Gradle wrapper/build files first (layer
caching), then source, runs `./gradlew :engine:installDist` at image-build
time so the image ships pre-built. `.devcontainer/devcontainer.json` points
at it, forwards port 8888, adds Java+Python+Jupyter VS Code extensions,
works identically via Docker Desktop locally or free via GitHub Codespaces
(same file, no extra work) per GUIDE.md rule 4.
Documented directly in the Dockerfile: `showGui="true"` needs a display this
headless container doesn't have (scenarios still run and produce identical
results with it off); Google Earth Pro doesn't get bundled (proprietary,
doesn't containerize) — point students at Google Earth Web
(earth.google.com, drag-and-drop the `.kml`, no install) instead, per
GUIDE.md rule 4.
Course notebooks (`WirelessNotebooks-main`, a separate repo/location) are
deliberately NOT baked into the image — out of this project's scope; they'd
be mounted at runtime by whoever uses this image.

- [ ] Actually run `docker build .` end to end — **blocked on this machine**,
      not on anything in this project. `docker info` never comes up even
      several minutes after launching Docker Desktop; `wsl -l -v --all`
      shows no `docker-desktop`/`docker-desktop-data` WSL2 utility VMs
      registered at all, which means Docker Desktop's own backend was never
      (or is no longer) fully set up on this machine — that's normally a
      one-time interactive first-run step (accept terms, pick the WSL2
      backend, sometimes a restart) that needs a human at the GUI, not
      something fixable from a shell. **Action needed from the user**: open
      Docker Desktop once, complete its setup, then `docker build -t
      jemula-dev .` from this directory. The `Dockerfile` and
      `.devcontainer/devcontainer.json` are written and believed correct
      (standard, minimal image) but are UNVERIFIED until that build actually
      runs — do not treat Phase 4 as done until it has.
- [ ] Once buildable: verify a scenario runs correctly *inside* the container
      and produces the same golden-master-clean output as running natively.
- [ ] Decide/document the `docker run` invocation (port mapping, volume mount
      for scenario/result files so they survive a container restart).

## Phase 5 — UI modernization (additive only) [IN PROGRESS — items 1 and 2 first pass done, item 3 not started]

Only "add and modernize" per GUIDE.md §1.5 — nothing below removes an
existing control or view. Two concrete targets, named by the user
(2026-09-08), both in `jemula802/src/gui/` (Swing/AWT,
`JE802Gui`/`JE802GuiTimePanel`/`JE802Frame` etc.):

### Item 1: mouse navigation + visible toggles — DONE (first pass)
Found on inspection that some mouse navigation already existed
(Ctrl+wheel zoom-at-cursor, plain wheel horizontal pan, Alt+wheel channel
cycle, left/right-click zoom-and-recenter) — not previously documented in
PLAN.md, discovered by reading the file before changing it (per GUIDE.md
§1.6). Added what was actually missing:
- **Click-and-drag panning** (`JE802GuiTimePanel`): `mousePressed` snapshots
  the click position and current `thePanel_min_ms`; `mouseDragged` computes
  the pixel delta from that fixed origin (not accumulated per-event, which
  would drift) and pans proportionally; a `DRAG_THRESHOLD_PX` (3px)
  distinguishes an actual drag from a plain click so the existing
  click-to-zoom behavior in `mouseReleased` still fires unchanged for a
  real click.
- **Visible on-screen toggle buttons** for B/N/F/C (`JE802Gui`): a new
  toolbar row (`createToolbar()`) with a `JToggleButton` each for
  Backoff/NAV and `JButton`s that cycle Frame-drawing-state/Channel,
  labeled with their current state. Every button calls the *exact same*
  `JE802GuiTimePanel` method the corresponding keystroke does — the four
  keyboard handlers in `keyTyped` were refactored into public
  `toggleBackoffsWanted()`/`toggleNavsWanted()`/`cycleFrameDrawingState()`/
  `cycleChannel()` methods first, so keyboard and mouse share one
  implementation, not two that could drift apart. Buttons are explicitly
  `setFocusable(false)` — clicking one must not steal keyboard focus from
  the timeline, or every existing keyboard shortcut would silently break
  the moment a user's mouse touches the toolbar. A `Runnable
  onStateChanged` callback keeps the buttons' selected/label state in sync
  regardless of whether a change came from a key press or a click.
- Every existing keyboard shortcut (`<`/`Y` scroll, `I`/`O`/`+`/`-` zoom,
  `F`/`B`/`N`/`C` toggles) verified untouched — `keyTyped` still handles
  every one, just delegates B/N/F/C to the new shared methods instead of
  inlining the logic.

### Item 2: live property visibility — DONE (first pass)
Wired the *existing* `addText`/`JE802Text` timeline-annotation mechanism
(previously plumbed end-to-end but never actually called by anything) to
the two concrete property-change points named by the user:
`JE802Phy.setCurrentTransmitPower_dBm()`/`_mW()` and
`JE802_11Phy.setCurrentPhyMode()`. Both now call a new
`protected reportPropertyChangeToGui(String)` helper (on `JE802Phy`) that
posts a text annotation to the live timeline at the station's row, current
sim time, and current channel — but only when the value actually changes
(not on every call, even ones that set the same value) and only when a GUI
exists (`showGui=true`). Contention-window changes are already visible via
the pre-existing `addBackoff` visualization, so no new hook was needed
there. Since `theUniqueGui` is `null` for every headless run (confirmed by
reading `JE802Control.createGui()` — `showGui=false`, the default and the
only mode any of the 19 golden-master scenarios or the harness itself
ever runs), this is a provable no-op for every automated test: the new
code path cannot execute at all when there's no GUI, so this change
carries zero risk to anything the golden master covers.

### Adversarial review (per §1.10) of items 1 and 2
Checked constructor field-initialization ordering, the drag/click
distinction's edge cases (mouse released outside the component, stale
`wasDragged` state), the toolbar layout math, and `reportPropertyChangeToGui`'s
null-guards — all held up with no bugs found. One substantive, correctly-
flagged concern: `reportPropertyChangeToGui()` calls `theUniqueGui.addText()`
from the simulation thread, but `JE802GuiTimePanel`'s `drawableList`/
`indexMap` are read concurrently by `paintComponent()` on the AWT Event
Dispatch Thread with no synchronization anywhere. Confirmed by reading the
codebase that this is a **pre-existing** gap already present in every other
`theUniqueGui.addXxx(...)` call site (`addFrame`/`addBackoff`/`addNav`, all
called from simulation-thread event handlers) — not something this session
introduced. Real nonetheless, and this session's new call site measurably
increases exposure (property changes can fire far more often than frame
transmissions). Fixed for the new code specifically: `reportPropertyChangeToGui`
now captures the needed simulation state (time/address/channel) into `final`
locals *before* handing off, then posts the actual `addText()` call via
`SwingUtilities.invokeLater(...)` so it executes on the EDT instead of the
simulation thread. Deliberately did **not** retrofit this onto the
pre-existing `addFrame`/`addBackoff`/`addNav` call sites in the same pass —
`addFrame` in particular returns an index that callers use synchronously
(`changeFrameWidth(index, ...)` later), and making it EDT-async would break
that contract without a real redesign; that's a separate, larger, zero-test-
coverage structural change flagged for its own future pass, not bundled
into this one. Re-verified after the fix: GUI smoke-test still runs to
completion with zero exceptions; full golden-master run clean, 18 ok,
1 confirmed expected-failure, 0 surprises.

### Verification approach (GUI has no automated coverage)

> **Superseded — see Phase 11.** True when written; not any more. The `gui`
> package now has three rendering test classes that paint onto an offscreen
> image and assert on pixels, and the verification gap this section ends by
> flagging ("nobody has *looked* at it") is closed by
> `./gradlew :engine:renderPreview`, which produces reviewable PNGs with no
> display and no window. Left unedited below as the record of what was
> actually done at the time.

Golden master (full 19-scenario run): 18 ok, 1 confirmed expected-failure,
0 surprises — expected and unsurprising, since the null-guard above makes
every new code path provably inert in headless mode; this only confirms no
*other* regression. To actually exercise the new code, launched the real
GUI directly (`HelloWorld_TwoStations.xml`, which has `showGui="true"` in
its own XML — the harness normally force-headlesses this, so this was a
manual, non-harness run) for 20 real-world seconds before being killed by
`timeout`: the simulation ran to completion ("All done"), constructing the
real `JE802Gui` with the new toolbar, mouse-motion listener, and live
property-reporting code live, with zero exceptions anywhere in the output.
This machine has a real (non-headless) display available
(`GraphicsEnvironment.isHeadless()` = false), confirmed before attempting
this. No screenshot/visual confirmation was possible in this session
(no computer-use/screen-capture tool available) — this is a real
verification gap for a purely visual feature, flagged explicitly rather
than glossed over: the code runs without crashing, but nobody has *looked*
at the toolbar or the drag-panning to confirm it looks and feels right.

### Item 3: wiki/notebook schema-doc duplication — NOT STARTED
`Jemula802_ScenarioFile.ipynb` (the schema-doc notebook) was not found
anywhere in either repo when checked this session — it must live in the
separate `WirelessNotebooks-main` location mentioned in GUIDE.md §5,
outside this project's file scope. Nothing to act on from inside this
repo; would need that other repo checked out to actually fold the two
docs together. Left as the one remaining open Phase 5 item.

### Real user feedback round — DONE
The user actually launched and looked at the live GUI (the first real visual
inspection of any of this session's UI work) and reported 5 concrete
issues, all fixed:
1. **Zoom direction was backwards** — a genuine, previously-existing bug:
   `mouseWheelMoved`'s Ctrl+wheel handler treated wheel-down/toward-the-user
   (positive `getWheelRotation()`) as "zoom in," backwards from the
   near-universal convention (Google Maps, Chrome: scroll up/away = zoom
   in). Flipped the polarity, documented why in a comment referencing the
   `MouseWheelEvent.getWheelRotation()` sign convention explicitly so it
   isn't "fixed" backwards again later.
2. **NAV markers not visible** — investigated end to end rather than
   guessing: traced `JE802_11BackoffEntity.event_MPDUReceive_ind()`'s NAV-
   start condition and confirmed NAV is virtual-carrier-sensing for a
   station *not* involved in a frame exchange - with the demo scenario's
   only 2 stations talking directly to each other, there is no third
   station to ever protect, so genuinely zero NAV events fire in that
   specific scenario (confirmed via the RTS threshold config too - not a
   bug, just the wrong scenario to see this feature). Independently, still
   made NAV rendering itself better regardless (`JE802Nav.java`): brighter,
   more saturated color and a 2px stroke instead of 1px dark-green lines
   that would have been hard to see even when present.
3. **Text (ms/Mbit/DA/Data labels) only readable zoomed in a lot** — found
   the actual cause: `thePixel_per_ms_LABELS` (the zoom threshold past
   which per-frame text labels draw at all) was set to 1500 against a
   default zoom of 10 - about 150x zoom needed before any label appeared,
   which is what "only readable zoomed in a lot" actually was. Lowered to
   100 (~10x, reachable in a few wheel-zoom steps) and bumped the base
   panel font from 14pt to 16pt for general legibility.
4. **Scrolling before 0ms** — added a `clampPanelMinTime()` helper and
   wired it into every one of the 9 call sites that mutate
   `thePanel_min_ms`/`thePanel_max_ms` (keyboard scroll/zoom, all 3
   mouse-wheel branches, click-to-zoom, drag-panning, and the scrollbar's
   own adjustment listener in `JE802Gui`) so the view can never pan to
   negative simulated time from any input path, while preserving whatever
   zoom width was in effect.
5. **"Old school" styling** — the toolbar previously relied on the native
   Windows Look&Feel's default `JToggleButton` selected-state rendering,
   which is subtle enough to be genuinely hard to read (confirmed via
   screenshot: NAV/Backoff buttons looked nearly identical selected vs.
   not). Replaced with an explicit dark toolbar background, bold
   Segoe UI button font, and clear on/off background colors
   (blue-accent when a toggle/mode is active, neutral slate when not) set
   directly in `refreshToolbar()` rather than left to L&F defaults.

**Verification:** compiled clean; actually launched the live GUI via
computer-use (screen access, requested and granted for this session) and
visually confirmed the fix — toolbar buttons now show a clear blue/dark
distinction, time labels are legible without zooming, before/after
screenshots compared directly. Full golden-master verify afterward: clean,
18 ok, 1 confirmed expected-failure, 0 surprises (expected, since none of
this touches anything that runs with `showGui=false`). This is the first
and only UI work this session that got real visual verification rather
than "compiles and doesn't crash" — a meaningfully stronger bar than every
earlier UI change, and worth naming as a gap the earlier Phase 5 log
entries should have been more explicit about (they were verified not to
crash, but nobody had actually looked at them until now).

### Visual modernization pass — DONE
The user looked again after the first round of fixes and said the whole UI
still "reads as old-school" — the blocks, coloring, font, placement, lines,
scrollbar, and no info on zoom/position — and asked for a real pass, not
just the toolbar. Did one:
- **Status bar** (new): a bar below the timeline showing the current visible
  time range, zoom level, and a one-line interaction hint ("Drag to pan ·
  Ctrl+wheel or click to zoom · Alt+wheel to switch channel"), refreshed on
  a 150ms Swing `Timer` rather than wired into every individual pan/zoom
  call site (there are 9+ of them across keyboard/wheel/click/drag/
  scrollbar) — simpler and can't miss one that forgets to notify it.
  Directly answers "no info on zoom, placement."
- **Frame blocks** (`JE802Frame.java`): replaced `fill3DRect`/`draw3DRect`
  (the dated Java-Swing-default beveled look) with flat, rounded
  (`RoundRectangle2D`) rendering. Along the way found and fixed a real,
  independent bug: the label-drawing code changed the font to "Verdana"
  and never restored the original *family* (only patched the *size* back
  via arithmetic) — meaning after the first labeled frame drew in any
  repaint, every subsequent element's default font silently became
  Verdana for the rest of that repaint. Fixed by saving/restoring the
  actual `Font` object instead of reconstructing the size by arithmetic.
- **Channel color palette** (`JE802GuiTimePanel.channel2color`): replaced a
  linear yellow-to-blue RGB interpolation (fully saturated at both ends,
  muddy grey-green in the middle) with an HSB hue-cycle at moderate
  saturation/brightness — a more contemporary "flat UI" palette.
- **Station labels**: replaced plain white-fill/black-border boxes with
  dark rounded "chip" labels matching the toolbar/status bar styling.
- **Grid lines and fonts**: softened `Color.lightGray`/`Color.black` grid
  lines and labels to a muted slate palette; replaced "Roboto" (not
  actually installed on Windows, silently falling back to some default
  font - a real, if minor, existing inconsistency) with "Segoe UI"
  throughout the timeline for visual consistency with the toolbar.

**A second real bug found while testing this pass, more significant than
any cosmetic change above:** `mouseReleased()`'s left/right-click-to-zoom
logic compared `evt.getModifiersEx()` against the literal values `16` and
`4`. Those are `BUTTON1_MASK`/`BUTTON3_MASK` from Java's **legacy**,
non-extended `getModifiers()` API - meaningless for `getModifiersEx()`,
whose button bits live at entirely different positions
(`BUTTON1_DOWN_MASK = 1024`, `BUTTON3_DOWN_MASK = 4096`). Neither branch
could ever have fired, and the "recenter" logic below them is a
mathematical no-op when the zoom level doesn't change — meaning
**click-to-zoom has done precisely nothing for as long as this code has
existed**, not something introduced this session. Found by methodically
instrumenting the exact code path with temporary debug prints after
click-to-zoom appeared not to respond during interactive testing, tracing
through Java's actual `InputEvent` bit-mask constants by hand rather than
guessing. Fixed with the correct, version-independent
`SwingUtilities.isLeftMouseButton(evt)`/`isRightMouseButton(evt)` helpers;
debug prints removed before shipping.

**Verification:** compiled clean; full golden-master verify clean (18 ok, 1
confirmed expected-failure, 0 surprises) after both the visual pass and the
click-to-zoom fix, run separately after a self-inflicted false failure was
caught and explained (a `Stop-Process -Force` used to relaunch the demo
window killed the harness's own long-scenario subprocess mid-run by
accident - re-ran clean immediately after, see the log's timestamps for
the full trace). Interactively confirmed via computer-use: drag-to-pan,
the 0ms clamp (repeated drags past 0 correctly hold at "View: 0 ms"), and
the live-updating status bar all work correctly. Left **click-to-zoom
specifically unconfirmed by automation** - a Windows environment quirk
(`TextInputHost`, a system input-method process, persistently claimed
foreground-for-input status in a way that blocked every synthetic click
this session tried, while screenshots worked fine) blocked interactive
verification of that one specific fix, and the user declined granting
access to the blocking process (reasonably - it's a system component).
Asked the user to confirm click-to-zoom directly with their own mouse
instead of guessing at a result. The fix itself is verified correct by
direct reference to Java's documented `InputEvent` bit-mask constants, not
by trial and error.

**Second adversarial review of this whole batch (6 files touched) found 3
more real issues, all now fixed:**
1. `channel2color()`'s first HSB attempt hashed the channel number into hue
   via `(aChannel % 80) / 80.0f` — real-world 802.11 channel numbers (1, 6,
   11, ...) all land within a narrow ~45° hue wedge, so the "distinct
   colors per channel" goal wasn't actually met for the values that occur
   in practice. Replaced with golden-ratio-conjugate hue stepping
   (`hue = (aChannel * 0.618034f) % 1.0f`), a standard technique for
   spreading a small, arbitrary set of integers evenly around the hue
   circle regardless of which specific values occur.
2. `drawGrid()` had the exact same font-leak bug category just fixed in
   `JE802Frame.java`, undiscovered in the first pass: it shrank the shared
   `Graphics` font by `-2` unconditionally, then (at the highest zoom
   levels) shrank it a further `-4`/`+4` around one label draw — but the
   "+4" restore was computed from the *already-shrunk* current font size,
   not the original, so the baseline itself silently drifted 2pt smaller
   forever after every repaint. Fixed by saving the actual original `Font`
   once at the top of the method and deriving every intermediate size from
   that saved baseline, restoring the original object exactly at the end -
   same pattern as `JE802Frame.java`.
3. The new status-bar polling `Timer(150, ...)` was started and never
   stopped, including when the window closes. Gave it a field
   (`statusBarTimer`) and a `WindowAdapter.windowClosing` hook that calls
   `.stop()`.

Not fixed, left as documented/low-priority: `componentResized()`'s layout
arithmetic has no defensive floor against negative heights if
`setMinimumSize` were ever loosened elsewhere — brittle, not currently
broken (the window has a real minimum size today), not worth the added
complexity unless that assumption changes.

**Verification:** full golden-master verify clean again after these three
fixes (18 ok, 1 confirmed expected-failure, 0 surprises,
`verify_drawgrid_timer_fix.log`) — comment/rendering-only changes, byte-
identical CSV/.m/.kml output as expected. Click-to-zoom remains
unconfirmed by automation for the same `TextInputHost` reason as above;
still needs the user's own mouse to confirm.

**Third adversarial review, scoped to a fresh read of the current state of
all 6 files (not just the diff), found 5 more real issues, all now
fixed, plus one re-confirmed non-issue:**
1. `redraw()`'s new station-label "chip" code set the font to Segoe UI
   Bold 11 for the label loop and never restored it — the exact same
   unrestored-shared-`Graphics`-state bug class just fixed twice over
   (`JE802Frame.java`, `drawGrid()`), missed the first time because the
   earlier reviews focused on the two already-known instances rather than
   auditing every `setFont`/`setColor`/`setStroke` call in the batch.
   Fixed the same way: save the original `Font` before the loop, restore
   it after.
2. The 0ms-floor clamp (`clampPanelMinTime()`) corrected
   `guiContext.thePanel_min_ms/max_ms` when panning went negative, but
   every caller that also moves the `JScrollBar` (keyboard `<`, wheel-pan)
   sets the scrollbar's value from the *pre-clamp* number first and never
   revisits it — so hitting the left edge could leave the scrollbar thumb
   sitting somewhere that no longer matched the visible time window. Fixed
   by having `clampPanelMinTime()` itself reset the scrollbar to 0
   (temporarily detaching/reattaching its listener, matching the existing
   pattern elsewhere in the file) whenever it actually clamps.
3. A vestigial `private Graphics graphics` field was set once in
   `redraw()` and read once three lines later for no reason — the `g`
   parameter was already in scope the whole time. Removed the field
   entirely; the two read/write sites now just use `g` directly.
4. The toolbar/status-bar layout got named height constants
   (`TOOLBAR_HEIGHT`, `STATUS_BAR_HEIGHT`) as part of this modernization,
   but the scrollbar's own height stayed a bare `16` repeated three times
   in the same resize handler. Added `SCROLLBAR_HEIGHT = 16` for
   consistency with the constants right next to it.
5. The softened grid-line color (`Color(210,212,220)`) landed too close to
   the timeline's own background (`Color(236,236,244)`) - roughly a 1.1:1
   contrast ratio, i.e. barely visible, which undercuts the whole point of
   having grid lines. Darkened to `Color(165,168,182)`, still a muted
   slate tone consistent with the rest of the palette but now actually
   readable against the light background.

Also flagged but deliberately left alone: the toolbar/status bar/station
chips use a coordinated dark palette while the timeline canvas and native
window chrome stay light - a legitimate "mixed light/dark, not one unified
theme" observation, but fixing it properly means either dark-theming the
whole window (a much bigger, separate decision affecting every drawable's
color choices) or lightening the toolbar back down (undoing deliberate,
already-approved contrast work from the first pass). Not something to
change opportunistically as a drive-by fix.

**Verification:** full golden-master verify clean again after all five
fixes (18 ok, 1 confirmed expected-failure, 0 surprises,
`verify_review3_fixes.log`).

**Fourth adversarial review, again a fresh full read of all 6 files (not
assuming the prior summaries were complete), found exactly one real bug:**
`mouseWheelMoved()`'s Ctrl+wheel zoom-to-cursor logic computed the time
under the cursor via `this.getMousePosition().x`, while the very next
calculation in the *same* method used `evt.getX()` for the identical
purpose - two different coordinate sources mixed in one computation.
`Component.getMousePosition()` returns `null` whenever the pointer isn't
currently over that component's own bounds (e.g. blank `JScrollPane`
viewport area not yet filled by content), so this was a real, reachable
`NullPointerException` on Ctrl+wheel zoom, not just a style nit - the same
"looked fine, never actually worked/would crash" class of bug as the
click-to-zoom modifier-mask issue found in the first pass. Fixed by using
`evt.getX()` here too, consistent with the rest of the method and the rest
of the file.

Also reviewed and re-confirmed still correct/still-deliberately-scoped:
all font/stroke save-restore pairs, the golden-ratio channel hue-stepping,
the scrollbar-desync clamp fix, EDT dispatch in `JE802Phy`, and the
dark-toolbar/light-canvas theme split (still deliberately not unified, see
above). No unused imports/fields remained in any of the 6 files.

**Verification:** full golden-master verify clean again (18 ok, 1
confirmed expected-failure, 0 surprises, `verify_review4_fix.log`).

## Phase 2.5 — Javadoc/naming polish (first pass) — DONE. [collapsed; full detail in the Log at bottom]
A background survey identified ~25 of the highest-value gaps across the
kernel and jemula802 (not an exhaustive per-method sweep — that would be
noise per GUIDE.md's own "don't document everything" instinct). Documented
~20 of them: class-level Javadoc for `JEEventHandler`, `JEEvent`,
`JE802_11Mlme`, `JE802_11MacAlgorithm`, `JEWirelessMedium`, `JE802Phy`,
`JE802_11Mac`; method-level notes on `JEEventHandler`'s three `send()`
overloads and `JEEventScheduler.schedule()` (the actual sim main loop);
protocol-meaning comments on `JE802_11BackoffEntity`'s EDCA CW-update
formula, its SIFS/AIFS priority chain, and a flagged (not "corrected")
possible units bug in its WEP-overhead constant; a flagged deviation from
the textbook 802.11 backoff range in `JE802_11TimerBackoff` (**since
RETRACTED - that flag was itself wrong, see Phase 10 below**); physical-model
notes on `JEWirelessMedium`'s Friis path-loss formula and its linear (not
spectral-mask) cross-channel interference model; and one debuglevel-scale
explanation on `JEmula` itself. Golden master clean (full 19-scenario run,
comment-only changes as expected): 18/19 match, 1 confirmed
expected-failure, 0 surprises.

## Ant build.xml retirement — DONE. [collapsed; full detail in the Log at bottom]

The Ant build was removed once Gradle was proven equivalent.

## Visualization DOM-boilerplate consolidation — DONE. [collapsed; full detail in the Log at bottom]

Repeated KML DOM-construction boilerplate pulled into shared helpers on `JE802KmlGenerator`.

## Phase 6 — Final full-repo adversarial pass [IN PROGRESS — first pass done, findings below]

A whole-repo review (deliberately told to skip anything PLAN.md already
documents as a deliberate deferral, to surface only genuinely new
cross-module findings) found and this session then fixed:

1. **`run_harness.py` never rebuilt before verifying — a real silent
   false-negative trap.** The harness's classpath points at Gradle's build
   output, but the script itself never invoked `./gradlew :engine:installDist`
   — every verify run this whole session only stayed accurate because a
   manual rebuild was run first, every time, by hand. Fixed: the harness
   now runs the rebuild itself by default (`rebuild()` in
   `run_harness.py`, opt out via `--no-rebuild`), and `CLASSPATH` is now
   computed lazily after that rebuild instead of frozen at import time
   (which would have missed a first-ever/from-empty build). Verified the
   fix works end-to-end (self-tested twice, second time clean with no
   concurrent process): 17/18 match (`--quick`), 1 confirmed
   expected-failure.
2. **`jemula802/.gitignore` didn't match `Results/`** (git's pattern
   matching is case-sensitive; the existing `results_*` pattern doesn't
   cover the capitalized, differently-structured `Results/MYALG_YOURALG/`
   that `MobComp_assignment08.xml` writes to) — left a real untracked
   stray directory with generated `.csv`/`.m` files. Fixed: added
   `Results/` to `.gitignore`.
3. **More Vector leftovers than the Phase 3 "zero remaining `Vector<Object>`"
   claim covered** — that claim was correctly scoped to event-parameter
   Vectors, but a broader repo scan found genuine, previously-unnoticed
   Vector usage in `JE802TCPManager.acTrafficGens` (using `Vector`-only
   `setSize()`/`capacity()`), `emulator/JE802StatEval`'s three per-AC
   result lists (same `setSize()`/`setElementAt()` pattern), and — across
   the repo boundary — `jemula/src/statistics/JEStatEval`'s 8
   `theEvalList*` fields plus their **public getters** (returning
   `Vector<Number>`, a real cross-repo API surface consumed by
   `jemula802/src/visualization`), and `JEStatEvalDelay.theBins`. All
   converted to `List`/`ArrayList`, replacing `setSize()` with an
   equivalent null-padding loop and `.lastElement()` with a small
   `lastElement(List<Number>)` helper — confirmed no caller anywhere in
   either repo relied on any other Vector-specific method first. Kernel
   tests still 165/165 green throughout.
4. **Resource leaks in `JE802EarthVisualization.java`** (Module 5's own
   file, from before the try-with-resources pattern was recognized in
   Modules 6/7) — `writeDOMtoFile()`'s `FileOutputStream` and
   `createKMZArchive()`'s `FileOutputStream`/`ZipOutputStream`/
   `FileInputStream` all leaked on exception. Converted to
   try-with-resources, same as every other leak fixed this session.

All of the above verified together in one full 19-scenario run: 18 ok, 1
confirmed expected-failure, 0 surprises.

**Doc fixes also made, since they were quick and low-risk (no
code/verification involved):** the root `README.md`'s Docker quick-start
now notes the Phase 4 hold status and points to `PLAN.md` instead of
implying a proven, working path; `jemula/README.md` and
`jemula802/README.md` (the original upstream READMEs) each got a short
note at the top pointing to the new unified root README, since they
previously read as if a separate `jemula802`-needs-`jemula`-cloned-
separately setup was still the way to go — the rest of each file's
original upstream content was left untouched.

**Follow-up on the `isLoggable()` scope question — actually investigated,
not just left as a note.** The "~65 call sites" figure from the whole-repo
review turned out to mostly be one-time construction/config-parsing
messages (harmless to leave ungated) once actually filtered down to the
real per-event hot paths (`layer0_medium`, `layer1_802Phy`,
`layer1_80211Phy`, `layer2_80211Mac`, `layer2_802Mac`): only 8 concatenation-
building `message()` calls exist there at all, and of those, 4 were genuine
per-event hot-path misses — `JE802_11Mac.event_handler()` (the single
hottest one: fires for every event any MAC receives, concatenating 3 parts
including a method call), `JE802_11Vch.event_handler()`,
`JE802_11Mlme.event_handler()` — gated with the same `isLoggable(10)`
pattern as the two already-fixed sites. The other 4 (in `JEWirelessChannel`,
`JE802PhyMode`, `JE802MobilitySimTraceParser`, one more in
`JE802_11Mlme`'s constructor) are genuinely one-time, construction-time-only
messages — correctly left ungated, confirmed by reading each call site's
context rather than assuming from the string pattern alone. This closes the
open scope question from Phase 0.4/Module 1 rather than leaving it as a
permanent "maybe more to do" footnote.

**Also found while re-checking the deliberately-deferred
`layer2_802Algorithms` Bss1/2/3 duplication:** `Bss1AccessPoint.java`'s
~40-line commented-out example sketch (the "extra content" Module 2 already
noted and correctly left alone as pedagogical scaffolding) called
`setCurrentTransmitPowerLevel_dBm`/`getCurrentTransmitPowerLevel_dBm` —
methods that don't exist anywhere in the actual API and never have, per
this session's git history of the class (the real, current names are
`setCurrentTransmitPower_dBm`/`getCurrentTransmitPower_dBm`, no "Level").
Confirmed by cross-checking `MobComp_Assignment07.java` (a live, actually-
exercised example using the correct current names) and grepping the whole
repo for the wrong name. This is a real bug in exactly the file students
are pointed to as a template — uncommenting this example to learn from it
would have produced code that doesn't compile. Fixed by correcting just the
stale method names via `sed` (comment-only change, verified no other Bss
file has the same stale reference); the pedagogical content and intent are
otherwise completely untouched, consistent with Module 2's original
decision not to consolidate or delete these files.

**A second broad "find anything genuinely new" sweep** (deliberately told
to skip everything PLAN.md already documents) found and this session fixed
5 more real, small items that earlier per-module passes missed —
consistent with the pattern that every review finds something:
1. `JE802Station.wiredAddresses` — a field never assigned anywhere, backing
   a public `getWiredAddresses()` that unconditionally returned `null`,
   with zero callers anywhere in either repo. Removed both.
2. `JE802Sme.event_handler()`'s `"start_req"` branch was
   `this.parameterlist.clear();` and nothing else — the same "pointless
   clear() with no consequence" pattern already fixed in `JE802_11Phy`
   earlier this session, just missed here since it's a single line with no
   adjacent reassignment to pattern-match against visually. Replaced with a
   documented no-op comment, same treatment as the `JE802_11Mlme`
   `decrease_phy_mode_request` no-op branch from Module 2.
3. `JE802_Mac.setMACAddress(int)` — not just an inconsistently-capitalized
   sibling of `getMacAddress()`, but **fully dead**: the one concrete
   subclass (`JE802_11Mac`) sets the protected `theMacAddress` field
   directly at construction and never calls this setter, confirmed by
   grepping both repos (only the setter's own declaration and compiled
   `.class` artifacts matched). Removed entirely rather than just renamed,
   since — unlike `JE802Gui.addLine` — this isn't a symmetric peer of an
   actively-used sibling API, it's redundant with direct field access.
4. `Vector3d.clone()` shadowed `Object.clone()`'s name without implementing
   `Cloneable` or calling `super.clone()` — functionally fine (a hand-
   rolled value copy) but a real naming foot-gun for anyone assuming
   standard clone semantics. Renamed to `copy()` (only 3 internal call
   sites, all within `Vector3d.java` itself, confirmed via repo-wide grep
   before renaming) with a one-line Javadoc explaining the naming choice.
5. **Investigated and correctly did NOT act on**: the review suggested
   `JETimerTest.getRemainingInterval()` was missing an edge case (advancing
   time before asserting). Reading `JETimer.getRemainingInterval()` itself
   first showed this would have been a wasted/incorrect fix: the method's
   own runtime warning says outright that it "does ***not*** return time
   until firing" — it just returns a field set once at `start()` and never
   decremented (`getExpiryTime()` is the real live-countdown query). The
   existing test already covers everything this method actually promises;
   there is no decrementing logic to have an edge case in. A concrete
   example of verifying a suggested fix against the actual code before
   applying it, per GUIDE.md's own "read the whole file first" discipline.

Also flagged, not fixed (documented, not silently dropped): `JE802TCPSender
.packetTimeout()` has its own author-written `// TODO: there is a nasty
bug...` comment (distinct from the two TCPSender/TCPReceiver boolean-
condition findings already on record from Module 6) — it reads
`sequenceNo` from `this.parameterlist` in both branches of an if/else that
branches on `anEvent`'s parameter list size, which looks like it should be
reading from `anEvent`'s own list. Real, but exactly the kind of change
GUIDE.md §1.1 reserves for a proven bug with test coverage, not a
suspicious-looking pattern in an already-self-documented "ugly workaround."

**Adversarial review (per §1.10) of this whole batch caught one more real
miss and one worth tightening:**
1. `jemula/test/kernel/JEEventTest.java` still declared
   `Vector<Object> parameterList_empty`/`parameterList_not_empty` — a
   genuinely missed, undocumented instance directly contradicting Phase 3's
   "zero remaining `Vector<Object>` anywhere in either repo" claim (that
   claim was accurate for production code, this was test code the earlier
   grep passes hadn't re-checked). Converted to `List`/`ArrayList`; all 14
   `JEEventTest` tests still pass.
2. `run_harness.py`'s `refresh_classpath()` only *warned* on an empty
   classpath (e.g. `--no-rebuild` on a never-built machine) and let
   execution continue into a confusing per-scenario `ClassNotFoundException`
   storm instead of failing fast like `rebuild()` itself does. Tightened to
   `sys.exit(2)` immediately, consistent with the rest of the script's
   fail-fast philosophy.

The review also flagged an unexplained "FAILED TO RUN" in one of the
harness self-test logs from earlier in this same work session
(`verify_harness_selftest.log`) as looking like an unaddressed flake. It
wasn't a flake: that log is from a self-test run that was deliberately
killed mid-run (via `kill`) a few minutes into this same session, after
noticing it had been started concurrently with a live verify run and could
have collided on shared `results_*` directories — confirmed at the time
that no actual directory collision occurred (the two runs were on
different scenarios when the kill happened) before letting the real run
finish. The killed process's own log naturally shows a truncated,
mid-scenario "FAILED TO RUN" as a direct result of being terminated, not a
harness bug — documented here since the review couldn't have known that
without this session's own already-narrated context, and it's the kind of
loose end worth closing explicitly rather than leaving ambiguous.

Full 19-scenario verify after both real fixes: 18 ok, 1 confirmed
expected-failure, 0 surprises. Everything else the review checked (the
`growTo`/`lastElement()` conversions' index-exact correctness, the
`theBins` insert-semantics hand-trace, no other Vector-specific method
calls anywhere on the converted getters' results, log timestamps
consistent with the verify run covering all the claimed changes) held up.

---

## Harness robustness — scenario files could be corrupted by an interrupted run — DONE. [collapsed; full detail in the Log at bottom]

The harness wrote its headless-patched copy over the tracked scenario; it now uses a temp dir and sweeps leftovers at startup.

## Phase 7 — Real test coverage for `jemula802` [IN PROGRESS]

**Why this is now the top priority, ahead of any further polish.** The
engine (`jemula802`, ~16.6k LOC) has **zero** automated tests. Its only
safety net is the golden master: whole-simulation output diffing across 19
scenarios. That is excellent at catching "you changed the numbers" and
useless at everything else — it cannot tell you *which* branch broke, it
can't cover a single line of the GUI (every scenario runs `showGui=false`),
and it can't cover any code path those 19 scenarios don't happen to
exercise. The kernel (`jemula`, ~2.9k LOC) meanwhile already has 9 JUnit 5
test classes under `jemula/test/`, with JUnit 5 + Mockito wired up in
`jemula/build.gradle.kts`. The asymmetry is the single largest quality gap
left in the project.

It is also the **explicitly named prerequisite** for work that has been
deferred repeatedly. GUIDE.md §1.6 says structural decomposition of the
large stateful MAC/PHY/algorithm classes "should wait until
characterization tests exist for its key branches — that's a prerequisite,
not a 'nice to have'." Every time that deferral has been recorded
(`layer3_network` coupling, the MAC-layer split, the flagged-but-unfixed
`JEWirelessMedium.updateAttenuations` discarded-map bug, the suspect
`JE802TCPSender`/`JE802TCPReceiver` booleans), the stated blocker was the
same missing thing. Building it unblocks all of them at once.

**Plan:**
1. Mirror the kernel's setup for the engine: a `test/` source set and the
   JUnit 5 + Mockito dependencies in `jemula802/build.gradle.kts`, so
   `./gradlew test` covers both modules (GUIDE.md rule 3's bar).
2. Write characterization tests for the genuinely isolatable pure logic
   first — vector math, PHY-mode/antenna gain lookups, the medium's Friis
   path-loss and cross-channel-interference table, the EDCA
   contention-window update, the GUI's static color/contrast helpers and
   viewport clamping math. "Characterization" is the operative word: these
   pin down what the code *currently does*, which is exactly what GUIDE.md
   rule 1 requires before any behavior-preserving refactor.
3. Only then revisit the deferred items above, each with a test that proves
   the fix rather than an argument that it should be fine.

**Infrastructure — DONE.** `jemula802/build.gradle.kts` gained a `test/`
source set and a `testImplementation(project(":kernel"))` (engine tests
construct `JEEventScheduler`/`JETime` directly). The JUnit 5 + Mockito
declarations were *moved out* of `jemula/build.gradle.kts` and into the root
build's `subprojects` block, so both modules share one set of versions
instead of two copies that can drift; the root `Test` task also now sets
`java.awt.headless=true`, which is what makes the GUI helpers safe to test
anywhere. `./gradlew test` covers both modules.

**Tests written so far (the engine went from 0 test classes to 8;
17 test classes and 305 tests pass across both modules as of this
writing - treat any exact count in this file as indicative, since it goes
stale the moment anyone adds a test):**
- `layer1_802Phy/JE802PhyModeTest` — the packet-error model, which decides
  whether each individual frame is corrupted and so feeds directly into
  every throughput/delay figure. All four branches were uncovered.
- `layer2_80211Mac/JE802_11BackoffEntityFormulaTest` — the EDCA
  contention-window growth rule and the OFDM symbol count. These were
  private inside a ~1000-line state machine that cannot be constructed
  without a Mac, a Vch, a Gui and a MIB XML element; they were extracted as
  static helpers (expressions unchanged), which is the first concrete
  instalment of the GUIDE.md §1.6 prerequisite for eventually decomposing
  that class.
- `kernel/JEEventListTest` (extended) — bucket lifecycle, pinning the
  invariant that an emptied timestamp bucket is dropped. If it were left
  behind, `isEmpty()` would lie and the scheduler would spin forever.
- `util/Vector3dTest` — the vector/geo math, including the degenerate cases
  (`normalize()` on a zero vector returns `this` rather than a copy — the
  one place the class's value-style contract is broken; `getAngleTo` a zero
  vector silently returns pi/2 rather than NaN).
- `gui/JE802GuiPaletteTest` — **the project's first automated GUI coverage
  of any kind**, since the harness forces `showGui=false` and therefore
  cannot execute one line of the `gui` package.
- `gui/JE802GuiContextViewportTest` — the pan/zoom arithmetic (see the
  viewport consolidation below).
- `layer0_medium/JEWirelessMediumFormulaTest` — path loss and cross-channel
  interference.
- `layer1_802Phy/JEAntennaTest` — the directional gain model.

### Real defects the tests found (the point of the exercise)

1. **Channel colors were still clustered — including in code written to fix
   exactly that.** Golden-ratio hue stepping spreads *consecutive integers*
   optimally, but real Wi-Fi channel plans step by 5 (2.4GHz 1/6/11) or 4
   (5GHz 36/40/44/48), and `frac(5 x 0.618034) = 0.090` — so 1/6/11 sat
   32 degrees apart, barely better than the scheme it replaced. Measured,
   not eyeballed. Replaced the generated hues (and the magic `HUE_OFFSET`
   tuned so one demo scenario came out yellow — itself a smell) with a
   curated 9-color palette. Length 9 is chosen to be coprime to both 4 and
   5 so neither channel plan collides. Minimum separation went 32 -> 41
   degrees, and 55+ for the common 2.4GHz trio.
2. **Zoom was dead below 3 px/ms.** `Math.round(zoom / 1.2)` means that from
   the default of 10, zooming out walks 10-8-7-6-5-4-3 and then stops
   forever, because `round(3 / 1.2) == 3`. Zoom-in was stuck at the same
   point for the mirrored reason. The configured floor
   (`thePixel_per_ms_MIN = 1e-8`) was unreachable by eight orders of
   magnitude. **The user's own screenshot showed "Zoom: 3.0 px/ms"** — they
   had hit this exact wall and reported the symptom without either of us
   identifying the cause. Click-to-zoom had a worse variant: it truncated
   via `intValue()`, so a step below 1 px/ms collapsed the zoom to 0 and
   divided by zero.
3. **A pi-squared precedence bug in the 1m path loss.** `JE802ChannelEntry`
   computes `lambda / 4 * Math.PI`, i.e. `(lambda/4)*pi`, where Friis — and
   the sibling expression a few lines above in the same file — needs
   `lambda/(4*pi)`. That is a ~9.9dB error. **Flagged, deliberately not
   fixed**: it changes numeric output, which GUIDE.md rule 1 allows only as
   a documented re-baselining decision. Its blast radius is small and it
   explains its own survival — `thePathlossAt1m_dB` is only consulted for
   station separations under 1m, which no golden-master scenario has, so
   the whole-output diff structurally cannot see it. Characterized in a test
   that asserts the *size of the discrepancy*, so it stays green whichever
   way the eventual decision goes.
4. **`attenuationCoeff` is the path-loss exponent, not a fudge factor.**
   The implementation uses `10*log10` where textbook Friis uses `20*log10`,
   so the coefficient carries the factor of two: 2 gives the physically
   correct 20dB/decade, 1 would give 10dB/decade. Every scenario in the repo
   sets `AttenuationCoeff="2"` (checked: 20 occurrences, no other value).
   Anyone reading 1.0 as "the neutral default" would silently halve every
   path loss. Now documented on the method and pinned by a test.
5. **The plain-wheel pan pushed the scrollbar a whole extra step** beyond
   where the view actually moved, leaving the thumb permanently one notch
   ahead of the timeline.

### Viewport consolidation (the structural half) — DONE

The pan/zoom arithmetic had been hand-written at six-plus call sites
(keyboard `y`/`<`/`+`/`-`, Ctrl+wheel, plain wheel, click-to-zoom,
drag-to-pan) and the copies had drifted — which is the actual root cause
behind essentially every navigation bug reported against this GUI this
session: the wheel zooming backwards, only some paths clamping at 0ms, only
some resyncing the scrollbar, and the stuck-zoom above.

Consolidated into named operations on `JE802GuiContext`
(`zoomIn`/`zoomOut`/`zoomBy`/`zoomInAboutCentre`/`panByPixels`/`panTo`/
`clampToStartOfTime`/`pixelToTime_ms`/`timeToPixel`). That class has no
Swing dependencies, so the maths is finally unit-testable — 787 lines left
in `JE802GuiTimePanel`, down from 853, with the scrollbar-listener
detach/reattach dance now in exactly one helper instead of four copies.

Note this is deliberately **not** the god-class split GUIDE.md §1.6 gates
behind characterization tests: no new class boundary was introduced and no
state moved, so the coupling that rule warns about cannot be made worse.
The state already lived on `JE802GuiContext` (every drawable reads it
during `draw()`); only the operations moved next to it. The bigger
decomposition of `JE802GuiTimePanel` remains available now that the
viewport maths has coverage, but is not required for the fixes above.

## Phase 8 — Defects hiding behind the harness's blind spots — DONE. [collapsed; full detail in the Log at bottom]

Defects the golden master could not see by construction, including a `Phymode` algorithm that had never worked.

## Phase 9 — AODV routing was dead code, and it was broken — DONE. [collapsed; full detail in the Log at bottom]

Routing could not be switched on at all (uninitialised `int` channel fields); fixed and given permanent harness coverage.

## Phase 10 — Measured performance pass — DONE. [collapsed; full detail in the Log at bottom]

Profiled with JDK Flight Recorder, then optimised: 101.8s to 71.5s on MobComp_assignment04, output byte-identical.

## Phase 11 — Test-suite hardening (mutation-checked) — DONE. [collapsed; full detail in the Log at bottom]

Every new test proven to fail under the mutation it exists to catch; several that passed regardless were rewritten.

## Phase 12 — Documentation pass — DONE (100% class-level Javadoc, both repos)

Class-level Javadoc coverage of public types in `jemula802` went from
**14/89 (15%) to 34/89 (38%)**, prioritised by size and by how central the
class is to understanding the simulator rather than alphabetically.

Written to GUIDE.md rule 6's standard - *why*, not *what* - and each one
names the constraint that would actually bite someone changing the file:
`JE802GuiTimePanel` (written to from the simulation thread; view state
deliberately lives elsewhere), `JE802Gui` (non-focusable buttons, manual
layout, why the scrollbar needs a custom UI delegate), `JE802Station` (a
composition root whose constructor ordering is load-bearing),
`JE802_11Vch` (why virtual carrier sense is what makes RTS/CTS work at
all), `JE802_11Phy`, `JE802Mobility`, `JE802AODVRoutingTable` (freshness
rules and why invalidation is not deletion), `JE802TCPSender`,
`JE802HybridChannelManager`, `JE802StatEval` (the de facto definition of
"observable behavior" for this project), and the KML/visualization layers.

Remaining 55 are mostly small data holders; the high-value ones are done.

### Harness reliability caveat learned along the way

Running `./gradlew` builds *while* a verify is in flight invalidates that
verify: the harness runs each scenario against
`build/install/engine/lib`, so a concurrent rebuild swaps the jar mid-run
and earlier scenarios get compared against different bytecode than later
ones. One run was discarded and repeated for this reason. Not a harness
bug, but a real usage constraint worth writing down.

---

## Phase 13 — GUI rendering: tests, a visual harness, and three real defects — DONE. [collapsed; full detail in the Log at bottom]

First rendering tests, the `renderPreview` PNG harness, and three GUI defects it immediately exposed.

## Phase 14 — 802.11 formulas made testable, and the print-and-continue sweep finished — DONE. [collapsed; full detail in the Log at bottom]

Nine spec formulas extracted and tested; `printStackTrace` removed from both source trees.

## Phase 15 — the long-method audit — DONE. [collapsed; full detail in the Log at bottom]

30 methods over the 60-line guidance, down to 16, with a verdict recorded for each one left.

## Phase 16 — the plan itself — DONE. [collapsed; full detail in the Log at bottom]

Phase numbers de-duplicated and renumbered, a duplicate write-up merged, a contents list added.


## Phase 17 — chasing the author's own TODO

`JE802TCPSender.packetTimeout` opens with a comment the original author left:
*"there is a nasty bug, sometimes a wrong parameter list is added, this is
just an ugly workaround"*. Phase 6 had noted it and moved on. It is correct,
and the bug is still live.

**The mechanism took three attempts, and only measurement settled it.** Four
facts combine:

1. `JEEvent`'s constructor *does* defensively copy the list it is given, and
   always has (`new Vector(...)` originally, `new ArrayList<>(...)` now).
2. But `JEEvent.getParameterList()` returns that internal list **directly**.
3. `event_handler` aliases it - `this.parameterlist =
   anEvent.getParameterList()` - so the field points *into the event just
   delivered*; `transmit()` then clears and refills that field, overwriting
   the delivered event's own payload.
4. `JETimer` re-sends the **same event object** on every restart.

So a timer's first firing corrupts its own event, and a second firing is
handed the wreckage.

**Measured rather than argued.** Instrumenting the method and running
`scenarios/examples/tcp.xml`:

```
construction:  4367 events, ALL size=1
delivery:       694 size=1,  1 size=4    <- same eventId as one of the above
```

On the one bad call the workaround reads `.get(1)` - the access category,
`2` - and retransmits sequence number 2. The number it should have used,
`180`, is in the same list one index over. So once per run the sender
retransmits a packet nobody asked for and fails to retransmit the one that
timed out.

Logged as item 14 with the three-line fix; not applied, because the
baselines contain that wrong retransmission. The `TODO` now points at the
analysis instead of just naming the symptom.

**The wider pattern was swept, and the sweep came back clean - with one
stated gap.** `this.parameterlist` is a *field* that every handler aliases,
clears and refills, and it is handed straight to outgoing events in six other
methods (`JE802_11Phy.handleTxStartReq`, three in `JE802_11BackoffEntity`,
two in `JE802TCPManager`). Since `send()` only *queues* an event rather than
delivering it, any of those could in principle have its payload rewritten
before the consumer reads it.

Rather than reason about six call sites, a detector went into
`JEEventScheduler`: fingerprint each event's parameter list at
`queue_event` (size, element types, identity hashes - never `toString`), and
compare at dispatch. **Zero mismatches** across `MobComp_assignment01` and
`tcp.xml`. So those six sites do not actually corrupt anything.

**But the detector cannot see the item-14 bug, and that is the important
caveat.** Running it against `tcp.xml` - where corruption is *known* to occur
- also reported zero. The reason is structural: `JETimer.start()` creates and
sends its own `timer_expired_ind` event, so the timeout event built in
`deliveryRequest` never passes through `queue_event` at all. Its corruption
also happens *before* any queueing. A queue-to-dispatch comparison is simply
the wrong instrument for it.

So the honest statement is narrower than "the pattern is swept": **no event
that goes through `queue_event` has its payload mutated before delivery, in
the two scenarios measured.** Timer-delivered events are not covered, and
pre-queue corruption is not covered. Item 14 remains the one confirmed case.

Checking the detector against a known-positive is what produced that caveat.
It reported zero on `tcp.xml`, which would have been a comfortable "nothing
else to find" - and was instead the signal that the instrument had a blind
spot exactly where the known bug lives.

**Method note, and it is the real lesson here.** *Three* explanations of this
were written before one was right:

1. "The workaround inspects one list and reads from another." False -
   `event_handler` aliases them at the top.
2. "`deliveryRequest` hands its own list to the timeout event, and
   `transmit` overwrites it in the same call." Also false - `JEEvent` copies
   on construction, so the event was never exposed to that list.
3. The actual chain above, which needed instrumenting *both* the construction
   site and the delivery site and matching events by identity hash.

Each wrong version was internally consistent and survived a careful re-read.
What killed the second one was not more reading but checking a specific
assumption in the source (does `JEEvent` copy?) and then in git history (has
it always?). The observation - a four-element list reaching a handler that
expects one - was solid the whole time; the story about *why* took three
goes. Worth remembering the next time a mechanism "obviously" follows from
reading the code.

## Phase 18 — the gate was not locked

For several sessions `JE802_11BackoffEntity` and `JE802StatEval` have been
described as "deferred by GUIDE.md §1.6 pending characterization tests", and
that was repeated often enough to start sounding like a blocker. It is not a
blocker. §1.6 says such tests are *a prerequisite*, and writing them was work
nobody had done - including me, while quoting the rule as a reason not to.

**`JE802_11BackoffEntityStateTest` opens it.** Eight characterization tests
that construct the real object and pin its observable state: EDCA parameters
read from nested MIB XML, AIFS derived from the PHY at construction, queue
and retry counters at their starting values, and an unknown event aborting
rather than being ignored.

The stated obstacle - *"needs a JE802_11Mac, a JE802_11Vch, a JE802Gui and a
nested MIB XML element before it can even be constructed"* - turned out to
cost about twenty lines of setup: a real `JEEventScheduler`, real XML parsed
from a string, mocked MAC/PHY/VCH, and `null` for the GUI, which the
production code already tolerates everywhere. `JE802_11Mac` is `final`, which
would have blocked mocking on older Mockito; the project is on 5.11, whose
inline mock maker handles it.

Mutation-verified: breaking `arbitrationInterFrameSpace` to return a bare
SIFS reddens the new state test alongside the two formula tests, so it is
exercising the object's real construction path and not just re-checking a
static helper.

**The second tranche went in immediately after**, because naming the next
step and then not taking it is how "deferred" became a habit in the first
place. Three more tests now drive `event_handler` itself:

- an `MSDUDeliv_req` is turned into an MPDU and re-sent as an
  `MPDUDeliv_req` rather than enqueued inline - pinning *when* the queue
  fills relative to everything else at that timestamp;
- a `tx_timeout_ind` arriving in the idle state does **not** increment the
  collision count. That guard matters most: collisions drive the contention
  window, so a phantom one does not stay a cosmetic counter bug - it changes
  every subsequent backoff draw;
- a `virtual_collision_ind` returns the entity to idle without counting a
  medium collision. Losing an internal contention between one station's own
  queues is not the same event as two stations colliding on the air.

Driving the delivery path meant stubbing the whole PHY surface it reads
(PLCP preamble, header, service field, symbol duration, current and basic
PHY modes, CCA) plus six MAC header sizes. That stubbing **is** the
characterization harness: the production code runs unmodified, and further
state tests are now cheap.

Mutation-verified twice - breaking `arbitrationInterFrameSpace`, and
incrementing the collision counter unconditionally - each reddening exactly
the test written for it and no other.

**The third tranche reached the transmit states**, which the previous two
notes had each predicted would be the hard part.

Injecting events by hand gets as far as "the frame is queued" and no
further: `checkAndTxDATA` opens with
`if (theBackoffTimer.is_active()) return false;` and guards its transmit
branch on `!cca_busy()` - it reads **live JETimer state**, not the arrival of
a `backoff_expired_ind`. Two tests written on the opposite assumption failed
against entirely correct code, and were deleted rather than weakened: a test
that fails because the harness cannot reach the state is not evidence about
the state.

Letting the scheduler genuinely run is what works. The timers fire for real,
the entity walks IFS -> backoff -> transmit on its own, starts an ACK
timeout, gets no answer, and climbs its retry ladder to a discard. Two tests
now cover that whole arc: an unanswered transmission is counted as a
collision and retried, and an unanswerable frame is eventually discarded
rather than retried forever.

**The predicted difficulty was wrong, and the real one was elsewhere.** This
was written up as "a bigger piece of work than the twelve tests above". It
was two stubs and a five-line inner class. What actually blocked it was
routing: the entity addresses the MAC and the VCH *by handler id*, a bare
Mockito mock reports `0`, that is not a registered handler, and the run died
with `NullPointerException: ... because "handler" is null` - naming nothing
useful. Backing both ids with one real registered sink handler fixed it.

Mutation-verified: disabling the discard branch (`if (false)`) reddens the
retry-bound test and nothing else.

**The fourth tranche covers the receive path**, and it turned out to be the
most worthwhile of the four - because the property it pins is the one the
mechanism exists for.

Two tests, deliberately built as exact complements of the transmit test:
identical setup, identical scheduler run, one extra received frame, opposite
outcome.

- An `MPDUReceive_ind` for a frame addressed to a **different** station arms
  this station's NAV, and while it runs the station does not transmit -
  even though its own radio hears nothing and it has a frame queued and
  ready. That is virtual carrier sense, and it is what protects a
  transmission from a hidden terminal that cannot detect it directly.
- A frame addressed to **this** station and access category does *not* arm
  its own NAV, so the queued frame still goes out. Inverting that guard
  would make every station stop transmitting the moment it was addressed -
  which would look like a working simulation right until throughput
  collapsed.

Mutation-verified: forcing the NAV never to arm reddens the first and leaves
the second passing, which is what proves the pair is testing the guard from
both sides rather than one condition twice.

**15 tests on this class**, covering construction, initial state, four
transitions, the transmit/retry/discard arc, and virtual carrier sense.
Together with the 8 on `JE802StatEval`, both classes GUIDE.md §1.6 defers
now have a characterization net around the behaviour a decomposition would
most plausibly break.

## Phase 19 — the first two slices of a god class

With characterization tests in place (Phase 18), GUIDE.md §1.6's precondition
for decomposing `JE802_11BackoffEntity` is met. Two slices taken, both chosen
for the same reason: the state machine never *branches* on them, so moving
them cannot change control flow.

**`JE802_11BackoffStatistics`** - the seven counters (transmitted frames and
bytes, acknowledgements, collisions, discards, and the two retry maxima).
Only ever incremented, set and read.

**`JE802_11TransmitQueue`** - the bounded FIFO of frames waiting to be sent.
The entity asks it three questions (full? empty? next?) and never inspects
its contents. Extracting it made a behaviour directly testable that
previously needed a whole entity driven through a scheduler run: five tests
now cover FIFO order, the capacity boundary, the degenerate zero-capacity
case, and channel-switch clearing.

Both statement-diffed against a pre-edit snapshot: exactly the intended lines
moved, nothing else.

**The characterization net earned itself immediately.** Dropping a single
increment inside the extracted statistics class reddened two behavioural
tests. That is the whole reason §1.6 requires the net before permitting the
split, and it is the first time in this project the requirement has actually
been exercised rather than cited.

**Honest accounting of the win.** The entity went 1470 -> 1454 lines while
the two collaborators total 187. Measured as "lines removed from the big
file" this is a wash, and it would be easy to present it as more than it is.

What actually moved is **nine fields and their invariants**, not lines. The
entity no longer holds the queue's capacity rule, its FIFO order, or seven
counters' update logic. Much of the 187 is Javadoc explaining why each piece
is separable and what it buys - the kind of explanation that could not be
written while the state was scattered through a 1500-line class. And both
new types are small enough to test directly, which is where the five new
tests came from.

**Three clusters deliberately NOT extracted**, each for the same reason -
they would relocate coupling rather than reduce it, which is precisely what
§1.6 warns against:

- the frame builders (`generateRts`/`generateCts`/`generateAck`) write
  `theMpduData`, `theMpduRts` and read `theSIFS` and the MAC;
- the timers - `checkAndTxDATA` branches on their *live* state, which is the
  same fact that defeated the event-injection test harness in Phase 18;
- the `txState` machine itself, which is the class's actual reason to exist.

The next slice is genuinely harder than these two, and the honest position is
that it needs the receive-path and timer behaviour pinned further first.

## Phase 20 — the fairness property nobody had tested

Phase 19 left the timer cluster deliberately un-extracted, because
`checkAndTxDATA` branches on live timer state. The prerequisite for ever
taking that slice is pinning what the timers actually do, and one behaviour
in particular had no coverage anywhere: **a backoff freezes rather than
restarting.**

`JETimerTest` in the kernel covers generic start/pause/resume. It does not
cover what 802.11 adds, which is the part that matters: a station which has
already waited nine slots keeps that credit when the medium goes busy. If a
backoff restarted on every interruption, a station on a busy medium would be
sent back to a fresh random draw over and over and could starve, while one
arriving in a quiet moment would win. Freezing is what turns "random" into
"fair over time" - and it was asserted nowhere.

`JE802_11TimerBackoffTest`, six tests:

- a draw is a whole number of slots, inside [0, CW);
- a busy medium at start time pauses immediately;
- **pausing preserves the remaining count** - the fairness property itself;
- **resuming costs exactly one slot**, pinned as an exact value because the
  two plausible misreadings (resume as pure continuation, or as a decrement
  of something other than one slot) are both wrong and both readable from the
  method name;
- resuming onto a still-busy medium re-pauses;
- the countdown floors at zero rather than going negative, which would
  schedule an expiry in the past and abort the run through the scheduler's
  own guard.

Mutation-verified: turning `resume()` into a pure continuation reddens two of
the six and leaves the other four passing - the asymmetry showing the tests
distinguish *freezing* from *counting down*, which one test alone could not.

402 tests. The timer slice is still not taken, and should not be yet, but its
prerequisite now exists.

## Log of collapsed / completed topics

### Phase 0 — Safety net & baseline (done)

**0.1 Golden-master harness.** `_project/golden_master/run_harness.py`,
modes `baseline`/`verify`. For each of 19 scenario XMLs: force
`showGui=false` for the run only (restore after), run headless, snapshot the
results folder under `_project/golden_master/baseline/<scenario_stem>/`.
`.m` files' embedded `java.util.Date` timestamps (there are two per file —
a header comment *and* one trailing the closing `];`, discovered the hard
way, see Phase 1 below) are stripped before comparing; everything else must
match exactly. First run immediately found two real, previously-unknown
bugs (full detail in `_project/notes/inventory.md`):
1. `MobComp_assignment07.xml` crashes — `layer1_802Phy/
   JE802MobilitySimTraceParser.java:75` falls back to a hardcoded personal
   path (`H:/MobilitySim/Ugur_test/Filter_0`) when no trace file is given;
   `listFiles()` returns null there and the next line NPEs. Marked
   `EXPECTED_TO_FAIL` in the harness; real fix is a Phase 2 item (below).
2. `MobComp_assignment08.xml` "succeeds" but silently substitutes a no-op
   `None` algorithm when `NameOfAlgorithm` doesn't resolve
   (`JE802_11Mlme.java:96-98` catches `ClassNotFoundException` and falls
   back instead of failing loudly) — a real, higher-stakes bug for a course
   with an algorithm-competition assignment. Current (buggy) behavior is
   deliberately what's snapshotted, so later phases aren't blamed for an
   unrelated pre-existing issue; fixing it is a tracked Phase 2 item.
`MobComp_assignment04_long.xml` (37 stations, 400s simulated) needs a 900s
subprocess timeout, not 180s.

**0.2 Restored the deleted kernel test suite.** Recovered all 9 test files
and their exact dependency jars from git history at commit `d67c592~1` (the
commit that deleted them in 2023, see GUIDE.md §5) — 135/165 passed as-is;
the other 30 were all 2018-era test-tooling rot (dead `SecurityManager`-based
`junit5-system-exit`, Mockito vs JDK18, an LF-vs-CRLF assertion), zero
evidence of a kernel logic regression. Fixed all three: (1) added
`kernel/JEmulaFatalException.java`, changed `JEmula.error()` to throw it
instead of `System.exit(0)` — turned out to be a systemic, one-point fix
since `error()` is inherited by ~90 call sites across both repos, and it
fixes a real latent bug (fatal errors used to exit with status 0 = success);
(2) bumped to mockito-core 5.11.0 + byte-buddy/objenesis current versions;
(3) made `JEStatsOutput.write()` always emit `\n` instead of
`PrintWriter.println()`'s platform-dependent separator (a real, if minor,
cross-platform bug — two students on different OSes got byte-different
result files for identical simulations). Result: 165/165 green.

**0.3 Inventory & risk map** (`_project/notes/inventory.md`, from a
background Explore agent). Confirmed `error()`'s reach (~90 call sites, one
fix); found 10 XPath/DOM config-parsing sites, not the originally-known 8;
quantified the `layer2_802Algorithms/Bss{1,2,3}{Station,AccessPoint}`
duplication at ~95-100% (217 lines, 6 files); flagged
`layer2_80211Mac/JE802_11BackoffEntity.java` (1,177 lines, the largest file
in either repo) as the top refactor target; identified string-keyed
if/else-if event dispatch as the root cause of most oversized methods
project-wide. Full risk-ordered module list seeds Phase 2.

**0.4 Performance opportunity list** (`_project/notes/performance_findings.md`,
from a second background agent that read the actual DES kernel and hottest
MAC/PHY/medium classes). 7 ranked, cited, behavior-preserving findings.
Items 1/4/5 (gate log-string building behind a level check; array-indexed
handler dispatch instead of `HashMap<Integer,...>`; PHY bit-error-probability
table as `double[]` instead of `HashMap<Integer,Double>`) were risk-free
enough to fold directly into Phase 2 module 1 (see below) rather than wait
for a separate Phase 3. Items 2 (`Vector`→`ArrayList` for event parameters)
and 6 (memoize `crossChannelInterference`) are wider or more novel, kept as
their own Phase 3 tasks. Item 3's safe half (a double tree-lookup in
`JEEventList.add()`) was also folded into module 1; its unsafe half (do NOT
swap in `java.util.PriorityQueue` without an explicit tiebreaker — same-
timestamp events rely on FIFO bucket order) is a documented "don't" for
Phase 3, not a task. Item 7 (the medium's per-transmission interference
summation) is explicitly inherent physics cost, not a bug — left alone.

### Phase 1 — Ant → Gradle multi-module (done)

Root `settings.gradle.kts` (project `jemula-modern`) declares `:kernel`
(→ `jemula/`, `java-library`, exposes jfreechart/jcommon/commons-io/xstream
as `api` since `:engine` uses all four directly) and `:engine`
(→ `jemula802/`, `application`, `mainClass=emulator.JE802Starter`,
`implementation(project(":kernel"))`). Both keep their existing `src`/`test`
layout (not Maven's `src/main/java` — moving 100+ files for a cosmetic
convention wasn't worth the diff noise) and stay independent git checkouts
(GUIDE.md rule 7) — Gradle just treats their directories as subprojects.
Bootstrapped the wrapper by downloading Gradle 8.7 once
(`_project/tools/gradle-8.7/`, not committed, just the bootstrap tool) and
running `gradle wrapper --gradle-version 8.7`; `./gradlew` now works
standalone for anyone else with no local Gradle install.

`./gradlew :kernel:test` (165/165), `:engine:compileJava`, and
`:engine:installDist :engine:jar :kernel:jar` all pass — the last produces
`jemula/dist/jemula.jar` and `jemula802/dist/jemula802.jar` (same paths the
old manual build used, so nothing downstream needed to change) plus a
complete runnable distribution at `jemula802/build/install/engine/{bin,lib}`
that the golden-master harness and the Docker image both target instead of a
hand-maintained classpath string. Migrated the last 2 test files still on
the dead `junit-pioneer` `@TempDir` extension to JUnit 5.10's built-in
`@TempDir`, fully retiring that dependency.

Ran golden-master `verify` against the Gradle-built artifacts to prove the
migration didn't change behavior — **found and fixed a bug in the harness
itself in the process**: the `.m` timestamp filter only matched the header
comment line, missing a second embedded timestamp trailing the closing `];`
on a line that also has real content, so the original whole-line-drop
approach couldn't strip it without also dropping the `];`. Fixed by
stripping just the matched date pattern from each line instead. Final
19-scenario verify run: clean (see Phase 2 module 1 log below for the
combined re-verify after the perf fixes that followed immediately after).

Deferred, not forgotten: retire `jemula/build.xml` / `jemula802/build.xml`
(Ant) once everything above is fully trusted — kept one extra round as a
fallback reference; delete the leftover `jemula/restore_lib/` scratch dir
from Phase 0.2's investigation (superseded by Gradle's dependency
resolution) — already done during cleanup.

### Phase 2, Module 1 — `jemula/src/kernel/` + `jemula/src/statistics/` (done)

**Three confirmed production bugs found and fixed** (full detail in
`_project/notes/inventory.md`): (1) `JE802MobilitySimTraceParser`'s mobility
trace fallback pointed at a hardcoded personal path
(`H:/MobilitySim/Ugur_test/Filter_0`) that existed on no machine but the
original developer's, NPE-ing `MobComp_assignment07.xml` — now falls back to
the bundled `resources/traces/*.txt` samples, with a round-robin-with-
wraparound instead of an unbounded counter, cleaned-up singleton, and the
raw debug print replaced with the file's own logging convention. (2)
`JE802_11Mlme`'s reflective algorithm loader silently substituted a no-op
`None` algorithm on `ClassNotFoundException`/`NoClassDefFoundError` instead
of failing — `MobComp_assignment08.xml` "succeeded" while silently never
using the algorithm it claimed to; both handlers now call `error()` (→
`JEmulaFatalException`), so this scenario correctly fails loudly until the
"Jemula Changes" overlay supplies the missing classes. (3)
`JE802TCPRetransmissionEval` wrote its `.txt` output in append mode with no
truncate-at-start-of-run step (found via the harness itself: two baseline
captures without deleting `results_*` in between silently doubled every
row) — fixed with a per-run `Set<String>` of already-(re)started filenames.

**Harness gotchas found and fixed along the way** (not Jemula bugs): the
`.m` timestamp filter only matched the header comment, missing a second
embedded timestamp trailing the closing `];` on a line with real content —
fixed by stripping just the matched date pattern instead of dropping whole
lines. Two independent GUI toggles exist (`JE802Control@showGui` and
`JE802Mlme@ShowPlot`), not one — `MobComp_assignment07.xml` has the first
off but one station's `ShowPlot="true"`, which alone spawned a JFreeChart
window and hung the JVM indefinitely during baseline regeneration (cost
real time to trace via two stuck `java.exe` processes before finding it) —
`force_headless()` now neutralizes both. Also hardened the harness to
delete a scenario's results folder before every run (not just between
manual invocations) and added a `--quick` flag that skips the one
~5-8-minute scenario for fast iteration.

**Performance items applied** (from `_project/notes/performance_findings.md`,
items 1/4/5 and the safe half of item 3 — items 2/6 deferred to Phase 3,
item 7 explicitly left alone as inherent cost): `JEEventScheduler` now
dispatches to handlers via a directly-indexed `List` instead of
`HashMap<Integer,...>` (handler ids are dense/sequential/zero-based);
`JEmula` gained an `isLoggable(level)` guard applied at the two genuinely
hot, non-error-branch logging call sites in `JE802_11BackoffEntity`
(`event_handler()`'s entry and `generateAck()`); `JE802PhyMode`'s
bit-error-probability table is a `double[]` instead of
`Map<Integer,Double>`; `JEEventList.add()` does one `computeIfAbsent` tree
lookup instead of `containsKey`+`get`/`put`. The `TreeMap<Long,
LinkedList<JEEvent>>` structure itself was deliberately left alone — same-
timestamp events rely on FIFO bucket order that a bare `PriorityQueue`
would silently break.

**General cleanup**: `JEEventList.java` and `JEStatEval.java`'s
`import java.util.*;` → explicit imports (confirmed no wildcard imports
remain anywhere in `jemula/src`); class-level Javadoc added to `JETime`
(previously-undocumented internal microsecond unit convention) and
`JEEventList` (the stable-priority-queue contract and why not to swap in
`PriorityQueue`); a design-smell comment on `JEEventHandler
.theUniqueHandlerId` (process-wide static, not per-scheduler — harmless for
real runs, why the old tests needed a reflection-based reset, deliberately
not changed for lack of behavioral payoff); removed a commented-out debug
print in `JERandomVar`. Confirmed `JEStatEval` really is
`JEStatEvalDelay`/`JEStatEvalThrp`'s shared abstract base, not a
Bss*-style copy-paste triple — no duplication finding there after all.

**Final state**: golden master clean — 18/19 scenarios match, 1 confirmed
expected-failure (`MobComp_assignment08.xml`, correctly failing now instead
of silently succeeding), 0 surprises, reproducible across repeated verify
runs. `./gradlew :kernel:test` 165/165 green throughout every step above.

### Phase 2, Module 2 — `jemula802/src/layer2_80211Mac/` (done)

### Module 2: `jemula802/src/layer2_80211Mac/` [IN PROGRESS — plan revised after reading the code]

**Plan correction, cross-checked with an independent review agent before
acting on it**: the original plan ("split `JE802_11BackoffEntity.java` into
focused collaborators") turned out to be the wrong call once actually read
in full. Nearly every method reads/writes the same ~10 shared mutable
fields (`theMpduData`, `theMpduRts`, `theMpduCtrl`, `theTxState`, `theCW`,
both retry counters, three timers) as one coherent CSMA/CA state machine —
a split would mean passing most of that state across new class boundaries
anyway (refactoring theater, not reduced coupling), and this module has
**zero unit test coverage** of individual branches (hidden-station RTS/CTS
paths, ACK-loss retries) — only whole-simulation golden-master output. A
wrong-but-plausible move during a forced split could ship silently broken
in exactly the branches the 19 scenarios don't happen to exercise. An
independent Explore-agent review reached the same conclusion unprompted
(asked to give a second opinion without seeing my reasoning) and confirmed
the specific dead-code line numbers before I acted on them.

**Revised approach**: mechanical, provably-safe cleanup only; real
decomposition stays blocked on adding characterization tests first (not
scheduled yet — flag for a future phase). Done so far, each step
compiled + kernel-tested along the way:
- [x] `JE802_11BackoffEntity.java`: removed all confirmed dead/commented-out
      code (debug `addLine`/`println` calls, a tautological `if(true){...}`
      wrapper in `deferForIFS()` with its disabled original condition,
      a stray dead `//deferForIFS();` line); rewrote
      `event_InterframeSpace_expired_ind`'s nested empty-branch-with-comment
      pattern into early-return guard clauses (identical short-circuit
      order, verified against the original by hand); kept (didn't delete)
      the one comment that documents a real landmine — a prior regression
      from resuming the backoff timer in a branch that must stay a no-op —
      reworded as a proper warning instead of dead code beside it; added a
      class-level Javadoc explaining the coupling and *why* it isn't split
      right now, so the next reader doesn't have to rediscover this
      reasoning. One more `isLoggable()` gate added (`deferForIFS`'s
      "backoff busy" message, same pattern as Module 1).
- [x] `JE802_11Mac.java`: removed a genuine copy-paste bug — `dot11MacFCS_byte`
      was assigned from the same XML attribute twice in a row (harmless
      since idempotent, but real duplication); removed a stray Italian
      debug comment (`// System.out.println("fin qui");` - "up to here");
      removed a completely empty `else {}` block.
- [x] `JE802_11Mlme.java`: removed one stray dead trailing comment.
- [x] `JE802_11Vch.java`: rewrote an empty-if/logic-in-else pattern in the
      `tx_timeout_ind` handler into a single guard condition (same
      semantics, more readable).
- [x] `JE802HopInfo.java`: added a missing `hashCode()` — the class already
      overrode `equals()`, violating the equals/hashCode contract; not
      currently exercised (nothing puts this in a hash-based collection
      today, confirmed by grep) but a latent bug for the first caller that
      does, free to fix now.
- Read and confirmed clean, no changes needed:
  `JE802_11TimerBackoff.java`, `JE802_11TimerNav.java`, `JE802_11Mpdu.java`,
  `JE802HopInfo.java` (pre-hashCode-fix), `JE802_11MacAlgorithm.java` — all
  reasonably sized with no dead code or wildcard imports.
- [x] **`JE802_11Mac.java`'s 254-line `event_handler` extracted into 13 named
      private methods** (`handlePhyRxEndInd`, `handlePhyRxStartInd`, etc.),
      one per event branch, leaving the top-level method as a ~45-line
      dispatch table. Unlike `JE802_11BackoffEntity`, this was judged safe
      to do (per the new GUIDE.md §1.6 rule): most branches here just read a
      few fields, build a parameter list, and send an event — they don't
      share a tangle of mutable state the way the backoff state machine
      does. Pure "extract method," zero logic changes: every extracted body
      is character-for-character identical to the original inline block
      (verified by direct visual diff against the pre-extraction read, not
      just "it compiles"). The one `packet_forward` branch was left inline
      since it was already a single statement, not worth a named method for
      one line. Moved `@SuppressWarnings("unchecked")` off the now-clean
      top-level method onto just the three extracted methods that actually
      have an unchecked cast.
- [x] Golden-master `verify` (full, not `--quick`) covering everything above
      together, including this extraction: **18/19 match, 1 confirmed
      expected-failure, 0 surprises. Module 2 done.**
- [x] `JE802_11Mlme`'s reflective plugin-loader contract deliberately left
      untouched throughout (per the original plan) — it's the extension
      point the resource-sharing-competition assignment depends on.
- [x] **Looked at the `layer2_802Algorithms` Bss1/2/3 duplication — deliberately
      deferred, not done.** Read all six files: they really are ~95-100%
      duplicate (confirmed), but they're template/example algorithm files in
      the one directory explicitly meant for students to read and imitate
      (same directory as `WNMC_MYALG.java`'s fill-in-the-blank template) —
      GUIDE.md §1.6's own caveat applies directly ("consolidated where it
      doesn't obscure the pedagogical intent of files students read").
      `Bss1AccessPoint.java`'s extra ~40 lines beyond its siblings are a
      fully commented-out *example* algorithm sketch (PHY mode / tx power
      schedule) — almost certainly intentional teaching scaffolding, not an
      accidentally-forgotten debug leftover like the ones removed elsewhere
      in this module, so left alone rather than deleted. None of the six are
      exercised by any current scenario (confirmed via inventory.md), so
      there's also no golden-master coverage to verify a consolidation
      against. Net: real duplication, but low urgency and a real risk of
      making the examples *less* instructive by collapsing them behind a
      shared base — not worth doing without being asked. Documented here so
      it isn't silently dropped, not treated as done.

### Phase 2, Module 4 — `jemula802/src/layer3_network/` (AODV routing) (done)

Surveyed first via a background Explore agent (all 15 files read in full),
then acted on its findings directly rather than re-reading everything.
Routing is disabled by default in every current scenario XML (confirmed
earlier in Phase 0), so **nothing in this module is exercised by the golden
master** — every fix here is compile-verified and hand-checked for
correctness, not behaviorally verified end-to-end the way every other
module's changes have been. Documented explicitly rather than glossed over.

**Three real bugs found and fixed:**
1. `JE802AODVRoutingTable.invalidateRoutes(JE802RERRPacket)` — the loop
   correctly indexes `rerr.getUnreachDestAddr().get(i)` but then always read
   `rerr.getUnreachDestSeqNo().get(0)` instead of `.get(i)`, so every
   unreachable destination past the first got the wrong sequence number
   written into the routing table. Classic copy-paste-loop-index bug.
2. `JE802HybridChannelManager.JE802QueueEntry` overrode `equals(Object)`
   (comparing by the wrapped packet's identity) without overriding
   `hashCode()` — a latent equals/hashCode contract violation, same category
   as the one already fixed on `JE802HopInfo` in Module 2. Fixed by deriving
   the hash from the same wrapped packet, matching the identity-based equals.
3. `JE802RoutingStatistics.addPacketReport()`'s retry-decay loop recomputed
   `pNew` from the same `probabilityOld` every iteration instead of
   compounding onto the previous iteration's result — the `retries` count
   only ever mattered for whether the loop body ran at all, not how many
   times. Fixed to compound (`pNew = 0.99 * pNew + 0.01`) so multiple retries
   actually push the failure-probability estimate further, as the EWMA
   formula's shape implies was intended.

**Structural risk assessment (per §1.6):** `JE802RouteManager` (627 lines)
and `JE802HybridChannelManager` (703 lines, a State-pattern with three
mutable inner classes sharing outer fields) both have the same flavor of
deep, load-bearing mutable-state coupling as `JE802_11BackoffEntity` did in
Module 2 — and *zero* test coverage, not even indirect (routing is off by
default). Left both structurally untouched; did mechanical cleanup only:
removed dead/commented-out code (a fully-commented `killRoute` handler body
replaced with a documented-empty branch since the event genuinely is sent
elsewhere; ~30 lines of old alternate link-break/RERR logic in
`JE802RouteManager`; a dead `addMetricRecord` reference in
`JE802HybridChannelManager` that calls a method that doesn't exist on the
type in scope; a stray `// print();` and a dead alternate-value comment in
`JE802RoutingConstants`). Deduped a `copyPacket` instanceof-chain that
existed verbatim in three places (`JE802IPPacket` as a static method,
copy-pasted again into `JE802RouteManager` and `JE802FixedChannelManager`)
down to the one static method, updating both call sites.

**Deliberately left alone, documented not silently dropped:**
`JE802PacketQueue.addPacket()` has the original author's own `// TODO:
remove this, make queue fixed size` next to a crude policy (drop the entire
100-packet queue rather than trim the oldest entry) — a real design smell,
but changing eviction behavior in an already-zero-coverage module is a
design decision, not mechanical cleanup; not done without being asked.
`handleRERR`'s and `invalidateRoutes(RERR)`'s handling of only the *first*
unreachable destination in a multi-destination RERR (`.get(0)` in
`JE802RouteManager.handleRERR`) is a real design gap (RERR packets can carry
several unreachable destinations; only one gets processed) but distinct
from the off-by-index bug fixed above — fixing it would change routing
*behavior*, not just correct an obvious copy-paste slip, or so a §1.6-style
judgment call landed; flagged here for a future pass with real routing test
coverage, not fixed now.

**Adversarial review (per GUIDE.md §1.10) caught one thing worth calling out
more honestly than the first pass did:** `JE802RouteManager`'s `"killRoute"`
event is still genuinely fired (from `handleRREP`, rate-limited, gated on
`MCRMetricEnabled`) but its handler is, and was already before this pass, a
no-op — the original code's handler body was fully commented out, so the
"cleanup" here (replacing the dead comment block with a one-line "documented
no-op" note) didn't change runtime behavior, but it also didn't resolve the
underlying gap: a live event that's scheduled, carries a parameter list, and
accomplishes nothing. That's a real half-finished feature, not settled
cleanup — same category as the RERR multi-destination gap above, and should
have been flagged alongside it the first time instead of read as "handled."
Left as a known, explicitly-deferred item: either restore real kill-route
logic or stop sending the event, both of which are behavior changes needing
real routing test coverage first, not mechanical cleanup.

**Final state:** compiles clean, `./gradlew :kernel:test` still 165/165
(unaffected — this module is entirely in `:engine`), golden master clean
(18/19 match, 1 confirmed expected-failure) — confirming no *other* module
regressed, though as noted above this says nothing about `layer3_network`
itself since no scenario exercises it.

### Phase 2, Module 5 — `jemula802/src/visualization/` (KML/Google Earth output) (done)

**Consolidation question resolved first, before any editing.** A background
survey agent read all 10 files and the one orchestrator
(`JE802EarthVisualization.java`) to answer the inventory's open question
about the 6 `JE802KmlGenerator*` subclasses. Verdict: **not a duplication
cluster.** `JE802EarthVisualization.createDOM()` unconditionally
instantiates all 6 (station icons, heatmaps, antenna cones, traffic blocks,
links, and 3 background variants of one class) — there's no algorithm-name
or scenario-attribute switch choosing between them the way the inventory's
naming-based suspicion implied. Each has genuinely distinct rendering logic
(pixel-sampling heatmaps vs. 3D block stacking vs. line-string links). Two
of the six are actually abstract intermediate bases
(`JE802KmlGeneratorStation`, `JE802KmlGeneratorTrafficLinks`) with exactly
one concrete subclass each — normal inheritance, not sibling duplication.
Correcting this false positive before touching any code avoided consolidating
things that shouldn't be consolidated.

**Mechanical cleanup done**, each step compiled and golden-master verified:
- Removed a dead commented-out alpha-handling block in
  `JE802KmlGenerator.redToBlueGradient()`, and — since the block was the
  *only* thing that would have used the method's `alpha` parameter — removed
  the now-fully-dead parameter itself, updating its one call site.
- Removed `JE802KmlGeneratorBackground.writeImage(Color[][])`, confirmed via
  grep to be called nowhere (the heatmap class has its own separate,
  actually-used `writeImage`), along with the 5 imports it alone required.
- Removed two dead commented-out blocks in `JE802KmlGeneratorTrafficLinks`
  (superseded/never-finished vector-offset math for multi-link separation).
- Removed a dead commented-out field in `JE802StationKml`
  (`smallAntennaModelName`) and its constructor's unused `filename`
  parameter (single call site, updated).
- Replaced a wildcard import (`org.w3c.dom.ls.*`) in
  `JE802EarthVisualization.java` with the three explicit types actually used.
- Deliberately left alone: `JE802KmlGeneratorHeatMap.getChannelColor()`'s
  int-keyed `switch` (already idiomatic, not the string-dispatch pattern
  worth converting); `calculatePowerColor()`'s dead `alphaValue` parameter
  that gets silently overwritten inside the method body — a real bug, but
  "fixing" it changes actual PNG pixel output that the golden master
  currently locks in as the baseline, so it needs a deliberate, documented
  re-baselining decision, not a silent cleanup-pass fix; noted here, not
  applied. Golden master (`--quick`) clean: 17/18 match, 1 confirmed
  expected-failure, 0 surprises — including `Montana.xml`, confirmed to
  exercise this exact code path.

**Adversarial review (per §1.10) caught a real miss:** the unused-parameter
fix applied to `JE802StationKml`'s constructor was not applied to
`JE802KmlGeneratorStation` (the abstract base of
`JE802KmlGeneratorTrafficBlocks`), which had the exact same dead `filename`
parameter threaded through its constructor, its one subclass's constructor,
and that subclass's one call site in `JE802EarthVisualization`. This
undercut the claim that the cleanup was a systematic sweep rather than a
one-off fix. Fixed all three sites in the same pass (base constructor,
subclass constructor, call site), recompiled, and re-verified: clean again,
17/18 match, 1 confirmed expected-failure, 0 surprises. The review also
confirmed everything else — the boilerplate-DOM-building duplication across
Antenna/TrafficBlocks/StationKml is real but distinct from the
false-positive 6-subclass question, flagged as a legitimate future
consolidation candidate, not attempted in this pass.

### Phase 2, Module 6 — `layer4_transport`, `layer1_802Phy`, `layer1_80211Phy`, `layer5_application`, `layer0_medium`, `station`, `layer2_802Mac`, `util` (done)

**Split into two parallel background surveys** (29 files total) given the
size of this batch — one covering TCP/application/util, one covering the
PHY layers/medium/station/MAC-base. `station`, `layer2_802Mac`, and `util`
came back clean (no dead code, no wildcard imports, no equals/hashCode
gaps, nothing to fix) — confirmed and left untouched.

**One real, previously-unknown bug found and fixed:** `JE802Phy`'s
constructor logs a warning referencing `this.theMac.getMacAddress()` when a
scenario's PHY XML omits the `JEAntenna` tag — but `theMac` is only ever
set later via `setMac()`, so it's `null` at construction time, making this
an unconditional NPE on that code path. Confirmed unreachable by all 19
current scenarios (every one specifies a `JEAntenna` element, which is why
this was never caught before), so fixing it — dropping the mac address from
the message — carries zero regression risk to anything the golden master
covers, while fixing a real crash for any future scenario that omits the
tag. Full 19-scenario verify afterward confirmed no behavior changed
anywhere else.

**Two resource leaks fixed:** `JE802TxtTraceParser` and
`JE802MobilitySimTraceParser` both opened a `BufferedReader` without
closing it if `readLine()` threw — converted both to try-with-resources.
Behavior-preserving (same read logic, same exception handling), pure
correctness improvement.

**Mechanical cleanup:** removed a dead debug comment already partially
cleaned during Phase 0 (`// double minTime = getMinimumTime(infos);` in
`JE802MobilitySimTraceParser`, referencing a method that isn't even defined
in that class), a dead alternate-computation comment block in `JEAntenna`,
a pointless `parameterlist.clear()` immediately followed by
`parameterlist = anEvent.getParameterList()` (the clear is a no-op since
the reference is replaced on the very next line) at 3 sites in
`JE802_11Phy`, and 8 dead commented-out blocks in `JE802TrafficGen`
referencing two fields (`hopThrpResults`/`hopDelayResults`) that don't
exist anywhere in the current class — all safely removed, including the
fields' own dead declarations. Renamed a cryptically-named debug counter
(`private static int f`) in `JE802TCPSender` to `bufferSlotCollisionCount`
with an explanatory comment, and removed one dead commented-out line
(`// cwMin = (cwMin+1) % buffer.length; ...`).

**One claimed bug investigated and found to be a false alarm:**
`JE802TrafficGen.initFromXml`'s unrecognized-`type` branch only prints to
`System.err.println` without setting `this.type`, which looked at first
glance like it would leave `type` as `null` and NPE somewhere downstream.
Reading the constructor further showed an `else { this.error(...) }` guard
immediately after `initFromXml` returns, which already fails loudly
(throws `JEmulaFatalException`) the moment `this.type` doesn't match any
known `TrafficType` — so the "bug" was already handled, just two branches
away from where it first looked unhandled. No change made; verifying this
before touching anything avoided a wasted or wrong "fix."

**Two real bugs found and deliberately left unfixed, flagged in code with
`NOTE` comments instead:**
1. `JEWirelessMedium.updateAttenuations` (hot path): when registering a new
   phy's attenuation to a not-yet-registered neighbor, the method builds a
   `Map<Integer,Double>` for that neighbor but never stores it into
   `attenuationTable` — the map is discarded. Traced through the call
   pattern: this branch only fires when the *other* phy's own
   `attenuationTable` entry doesn't exist yet, which in the normal
   registration order (each phy calls this against all already-registered
   phys) appears to never actually happen in practice — but "appears to"
   isn't "proven," and this is the SINR hot path, so it's flagged with a
   code comment, not silently fixed or left silent.
2. `JE802TCPSender`'s contention-window-check condition and
   `JE802TCPReceiver`'s cumulative-ack condition both contain a disjunct
   that's either redundant (TCPSender: `A || (B || C)` where B and C
   largely overlap) or effectively dead at small `lastReceived` values
   (TCPReceiver: an unsigned-style subtraction that goes negative early in
   a connection). Both flagged with `NOTE` comments citing this Phase 2
   pass; neither touched, since correcting congestion-control/ACK boolean
   logic without per-branch test coverage is exactly the kind of
   "corrected" that GUIDE.md §1.1 reserves for a proven bug, not a
   suspicious-looking one.

**Final state:** compiles clean, golden master clean (full 19-scenario run,
not `--quick`, since this batch touched PHY construction): 18/19 match, 1
confirmed expected-failure, 0 surprises.

**Adversarial review (per §1.10) caught three real things:**
1. The claim that the medium bug (item 1 above) was "flagged with a code
   comment instead of fixed" was **false** — it was investigated and
   decided-not-to-fix, but the code comment itself was never actually
   written, so a future reader would have no signal this was looked at.
   Fixed by adding the `NOTE` comment that should have been there from the
   start, matching the treatment the TCPSender/TCPReceiver findings
   correctly got.
2. `layer2_80211Mac/JE802_11Mac.java` (cleaned in Module 2, not Module 6 —
   the review initially flagged this as an entirely skipped package before
   the name collision with `layer2_802Mac` was sorted out) still had one
   leftover dead commented-out import (`//import layer1_802Phy.JE802Phy;`,
   directly above the real, used import for the same class) that Module 2's
   pass missed. Removed.
3. `layer1_802Phy/JE802Mobility.java` had one leftover dead commented-out
   line (`// locations = new ArrayList<JE802LocationInfo>();`) inside the
   very package this module was cleaning, that the survey's own report
   didn't catch. Removed.

Re-verified after all three fixes: clean, 17/18 match (`--quick`), 1
confirmed expected-failure, 0 surprises. Everything else the review checked
(the JE802Phy fix, both resource leaks, the JE802_11Phy/TrafficGen dead-code
removal, the TrafficGen false-alarm investigation, the TCPSender/TCPReceiver
NOTE comments, and station/layer2_802Mac/util being genuinely clean) held up.

### Phase 2, Module 7 — `gui`, `emulator` (done)

**The one bug in this module that actually matters to a user:**
`JE802Gui.java` had two fields for the same time panel —
`timePanel` (correctly created and wired to every listener in the
constructor) and `jTimePanel` (declared, never assigned, always `null`).
Four of five `addXxx()` methods correctly called `this.timePanel`; `addText()`
and `changeFrameWidth()` called `this.jTimePanel` instead — a one-character-
different field name that would NPE immediately if either method was ever
invoked. Since `showGui=false` for every automated scenario run, this bug
(and now its fix) has no golden-master coverage in either direction — the
only reason it's confirmed correct is that `this.jTimePanel` no longer
exists as a field at all after the fix, so any remaining wrong reference
would be a compile error, not a silent runtime bug. Also removed the dead
`jTimePanel` field and about a dozen lines of commented-out
`jTabbedPane`-based dead branches sitting in the same five methods.

**One more dead-in-practice logic bug, same treatment as `layer3_network`:**
`JE802RouteEval.JE802RouteInfo.hasHop()` initializes `lastHop = hops.get(0)`
before its loop but never reassigns it inside the loop body, so every
iteration compares the *first* hop against every later one instead of
walking consecutive hop pairs — it can never correctly detect a broken link
in the middle of a route longer than 2 hops. Only caller is `linkBroken()`,
itself only reachable when routing is active — off by default in every
current scenario, so zero regression risk either way. Fixed (`lastHop = hop;`
added at the end of the loop body).

**Resource leaks fixed:** `JE802Starter.copyDir()`'s `Files.walk()` stream
wasn't closed (directory handle leak on every scenario run, since this
method copies the scenario file into the results folder every time);
`JE802PowerEval.evaluatePowerConsumption()` had two `FileWriter`s that
leaked on exception mid-write. All converted to try-with-resources.

**Mechanical cleanup:** removed a `javax.swing.*` wildcard import from
`JE802Control.java` that turned out to be almost entirely dead (only one
real symbol, `WindowConstants`, was actually used — missed on the first
pass, caught by the compiler, fixed with one explicit import instead of
the wildcard); removed a fully dead commented-out `g.drawRect(...)` line
and fixed a `|` that should have been `||` (`JE802Frame.java`, no behavior
difference since both operands are side-effect-free booleans, but `||`
correctly documents short-circuit intent); removed a ~15-line dead
commented-out fallback-search block in `JE802GuiTimePanel.redraw()` that a
simpler `lastStart`/`lastEnd` fallback (right below it) already
superseded; removed a confirmed-unreachable `if (true) {...} else {
<dead reporting code> }` branch in `JE802PacketCountEval.endOfEmulation()`
(same pattern already fixed in Module 1), replacing it with an honest
"intentionally empty, no reporting destination exists yet" no-op and a
comment explaining the gap is a real missing feature, not something this
cleanup pass silently papered over. Converted `JE802Line`'s 8-branch
`if/else-if` color-name-to-`Color` dispatch into a static lookup map — a
safe, self-contained, low-risk enum/map-style conversion since it's a pure
function with no side effects beyond the final `g.setColor()`.

**Confirmed, not changed:** `JE802GuiTimePanel.redraw()`'s ~88-line method
(matches the inventory's "~92 lines" note almost exactly) and `drawGrid()`
both read/write the same shared mutable fields (`guiContext`, `drawableList`,
`indexMap`, `lastTime`/`lastStart`/`lastEnd`) as one coherent state machine
tied to Swing's paint-cycle ordering — per §1.6, left structurally alone.
`JE802Control`, `JE802StatEval` similarly confirmed as coherent
construction/dispatch pipelines, cleanup-only.

**Final state:** compiles clean, golden master clean (full 19-scenario
run): 18/19 match, 1 confirmed expected-failure, 0 surprises — with the
explicit caveat that this says nothing about the `gui/` package's own
correctness, since none of the 19 scenarios run with `showGui=true`.

**Adversarial review (per §1.10) caught a real miss:** the entire
`JE802Gui.addLine()` → `JE802GuiTimePanel.addLine()` → `JE802Line` chain has
zero callers anywhere in the codebase — confirmed by grep, and consistent
with Module 2's log noting a debug `addLine` call site was removed from
`JE802_11BackoffEntity` back then. This makes the `JE802Line` string-
dispatch-to-map conversion (done in this module) a refactor of dead code,
and the review is right that a thorough dead-code sweep of `gui/` should
have surfaced this. **Deliberately not deleted**, unlike other dead code
removed elsewhere this session: `addLine` is structurally symmetric with
`addFrame`/`addNav`/`addText`/`addBackoff` — a general "draw a marker" API
primitive, not an accidental leftover like a stray comment or an unused
private field — and GUIDE.md §1.5 says existing GUI capabilities are only
ever added to or modernized, never removed, without the user weighing in.
Flagged here instead: `addLine` is currently unreachable from anywhere in
either repo and its null-safety (both the old chain and the new map lookup
NPE identically on a null color, so no regression was introduced) has never
mattered in practice because nothing calls it. Worth asking the user
whether to keep it as a documented extension point or actually remove it,
rather than deciding unilaterally either way.

### Phase 3 — Performance optimization pass (done)

**Item 2 — `Vector` → `ArrayList`/`List` for event parameters.** Wider than
originally scoped: beyond the `JEEvent`/`JEEventHandler`/`JEEventScheduler`
core (Module 1) and `layer2_80211Mac` (Module 2), grepping for remaining
`Vector<Object>` usage found it was still silently present in ~10 more files
across `layer0_medium`, `layer1_80211Phy`, `layer3_network`,
`layer4_transport`, and `station` — compiling fine only because `Vector`
IS-A `List`, so a fresh `Vector` passed to a `List`-typed parameter/field
still type-checks even though it defeats the entire point of removing
synchronization overhead. Converted all of them. The mechanical renames
(`elementAt`→`get`, `addElement`→`add`) were done via `sed`; the
argument-order-reversing ones (`setElementAt(obj, index)` →
`set(index, obj)`) were fixed by hand in `JE802RouteManager` and
`JE802Sme` specifically, since an automated rename would have silently
swapped the arguments and shipped a real bug. Confirmed via grep: zero
remaining `Vector<Object>` anywhere in either repo. Golden-master verified
clean twice (once per batch) — 18/19 match, 1 confirmed expected-failure
each time.

**Item 6 — memoize `crossChannelInterference(a, b)`.** Precomputed a
`Map<Integer, Map<Integer, Double>>` lookup table in `JEWirelessMedium`'s
constructor instead of recomputing the same
`Math.max(0, range - |a-b|) / range` formula on every call inside the
transmit-start/end hot loops. **First attempt shipped a real bug, caught
immediately by the verify run, not by inspection:** the table was populated
*after* the loop that constructs each `JE802ChannelEntry`, but
`JE802ChannelEntry`'s own constructor calls `crossChannelInterference()`
(to compute its list of interfering neighbor channels) — so the very first
channel entry built triggered a `NullPointerException` reading from a table
that didn't exist yet. Fixed by moving the table's construction earlier,
right after `theAvailableChannels` itself is populated and before any
`JE802ChannelEntry` is built, keyed off `theAvailableChannels.keySet()`
rather than the not-yet-existing `theChannels.keySet()` (same key set
either way, since every available channel gets exactly one entry). Re-ran
the full 19-scenario verify (not `--quick`, since this is a hot-path change
touching every scenario with more than one channel): clean, 18/19 match, 1
confirmed expected-failure, 0 surprises. This is exactly the kind of mistake
GUIDE.md's "nothing ships unverified" rule exists to catch — recorded here
rather than smoothed over.

### Ant build.xml retirement (done)
`jemula/build.xml` and `jemula802/build.xml` deleted. Phase 1's condition
for keeping them ("once Phase 2 module 1 is fully trusted") was satisfied
long ago — every module has since been rebuilt and golden-master-verified
via Gradle repeatedly. Confirmed via grep that nothing outside this
project's own planning docs referenced either file, and
`./gradlew :kernel:test :engine:installDist` still builds clean with them
gone.


### Visualization DOM-boilerplate consolidation (done)
The real duplication cluster flagged during Module 5 (distinct from the
false-positive "6 subclasses are duplicates" question already resolved
there) was the KML `<Model>` element's sub-tree construction — `<altitudeMode>`,
`<Location>`, `<Scale>`, `<Orientation>`, `<Link>` — copy-pasted
near-identically across `JE802KmlGeneratorAntenna.createAntennaModels()`,
`JE802StationKml.createStationModels()`, and
`JE802KmlGeneratorTrafficBlocks.createOfferBlocks()` (~35-45 lines each).
Extracted 6 small helper methods onto the shared `JE802KmlGenerator` base
(`createAltitudeMode`, `createLocation`, `createScale`, `createOrientation`,
`createModelLink`, `createModel`), each building exactly the DOM sub-tree
the original inline code built, with the same text-node values. Each of the
three callers now builds its `Model` via one `createModel(...)` call
instead of ~35 lines of copy-pasted DOM code.

**Care taken to preserve exact output:** the three callers don't append
`name`/`timeSpan`/`model` to their `Placemark` in the same order (Antenna
and StationKml put `model` before `timeSpan`; TrafficBlocks puts `timeSpan`
before `model`) — since the golden master byte-diffs `.kml` files, this
ordering had to be left untouched in each caller rather than folded into
the shared helper, which only assembles the `Model` sub-tree itself (whose
child order — altitudeMode, location, scale, orientation, link — *was*
identical across all three, confirmed by reading all three before touching
any of them). `JE802KmlGeneratorAntenna` also has an asymmetric `Scale`
(separate X vs Y/Z factors, for the antenna cone's aspect ratio) while
StationKml/TrafficBlocks use the same factor for all three axes -
`createScale(x, y, z)` takes three independent arguments so both usages
call it correctly without a special case.

Also removed two dead commented-out lines discovered while reading
`JEWirelessMedium.calcPathloss()` in the course of writing this section's
Javadoc note on directional-gain heading (an old alternate implementation
using trace heading, superseded by the current always-0 heading version)
— unrelated to the DOM consolidation itself but found in the same reading
pass, in the same file family (KML/visualization-adjacent physics).

**Final state:** compiles clean, golden master clean (full 19-scenario
run, not `--quick`, since this is a real behavioral refactor of KML
generation): 18/19 match, 1 confirmed expected-failure, 0 surprises —
critically including `Montana.xml`, confirmed earlier this session to
exercise this exact code path, matching byte-for-byte.

**Adversarial review (per §1.10):** found nothing wrong. Verified by direct
diff against the pre-refactor code (not reconstruction from memory) that
all three call sites pass arguments in the correct order — including
`JE802KmlGeneratorAntenna`'s asymmetric X vs Y/Z scale factors, and the
already-existing lon/lat argument order inherited unchanged from
`convertXYZtoLatLonAlt`'s `position` array in `TrafficBlocks`, which the
refactor correctly preserved rather than "fixing" (it isn't a bug to fix
mid-refactor - just an existing convention). Confirmed no other file in the
package (`Background`, `HeatMap`, `TrafficLinks`) builds a `<Model>`
element, so there was no missed extraction candidate. One process note:
nothing has been committed to git yet this session (only commit when
asked, per standing instructions), so this refactor's golden-master run
verified the full cumulative working tree, not an isolated diff — not a
gap in practice, since every prior step this session was independently
verified as it landed, but worth a real commit at some point to give
future `git diff`/`git blame` a clean trail to work from.


### Harness robustness — scenario files could be corrupted by an interrupted run (done)

Found the hard way, by actually corrupting a tracked file. `run_scenario()`
force-headlessed a scenario by **overwriting the real, git-tracked scenario
XML in place**, running Java against it, and restoring the original text in
a `finally`. That is safe only as long as the process always gets to run its
`finally` — and it doesn't: killing the harness mid-run (which this session
did, to stop a long verify) skipped the restore and left
`scenarios/ETH_Course/MobComp_assignment04_modified_phy.xml` **truncated to
0 bytes in the working tree**. Every later run then died with a confusing
`xml.etree.ElementTree.ParseError: no element found: line 1, column 0` that
pointed at the parser, not at the real cause.

Fixed at the root rather than by "don't kill the harness":
- The patched scenario is written to a throwaway copy under
  `scenarios/.harness-tmp/`, keeping the ORIGINAL FILENAME. The tracked file
  is never opened for writing at all, so the worst case for any interruption
  is a stray temp file instead of a corrupted repo.
  Two things about that location are load-bearing, and a first attempt at
  this fix got both wrong:
  (a) it sits at the same *depth* as a real scenario
  (`scenarios/<sub>/x.xml`), so the `../Jemula802XmlScenarioFileConstraints.dtd`
  DOCTYPE still resolves; and (b) it keeps the original filename, because
  Jemula names some outputs after the scenario file (the results directory
  gets a `<scenario>.kml` and a copy of `<scenario>.xml`). Renaming the input
  renamed those outputs, which surfaced as spurious MISSING/EXTRA mismatches
  - caught by the very next verify run.
- `SCENARIOS` (a `scenarios/**/*.xml` glob) **excludes that directory** -
  without it, a leftover from a killed run would be discovered and executed
  *as if it were a real scenario*.
- `sweep_harness_temp_files()` runs at startup and deletes any leftovers.
- `scenarios/.harness-tmp/` added to `jemula802/.gitignore`.
The corrupted scenario file itself was restored from git (`git checkout --`)
after confirming git's copy was the intact 736-line original and that the
file had no legitimate uncommitted edits.


### Phase 8 — Defects hiding behind the harness's blind spots (done)

A final adversarial review, told explicitly to answer whether safe work
remained rather than to produce findings, said the mechanical seam (dead
code, duplication, unused imports, resource handling) was genuinely
exhausted - but that **correctness in `gui/` and the GUI-feeding paths was
not**, precisely because the harness forces `showGui=false` and can never
execute a line of it. It was right on both counts.

### The `Phymode` algorithm had never worked

`layer2_802Algorithms/Phymode.java` - two independent defects, both present
for the whole life of the repository:

1. It matched the algorithm name `"phymode_06Mbps"` (zero-padded). Every
   scenario writes `"phymode_6Mbps"` - **40 occurrences**. Those stations
   fell through all eight branches and `compute()` did nothing at all.
2. Every guard compared `getCurrentPhyMode().toString()` - which renders as
   `"54.0Mb/s"` - against a mode *name* like `"BPSK12"`. Never equal, so all
   eight guards were dead and the setter ran on every `compute()`, harmless
   only because `setCurrentPhyMode` short-circuits on an unchanged mode.

**Why nobody noticed, which is the interesting part.** The PHY's default
mode is the first entry in its list - BPSK12, which *is* 6 Mbps. So an
algorithm that did nothing produced exactly the numbers an algorithm that
worked would have produced. The bug and the intent agreed by coincidence.
Rename the first `<aPhyMode>` element in a scenario and 40 stations silently
change data rate, with the golden master dutifully re-baselining the new
numbers as correct.

Rewritten as a name→mode map accepting both spellings, comparing
`getName()`, and warning loudly on an unrecognised name rather than silently
doing nothing. **Verified output-neutral: 0 mismatches, 19 ok / 0 failed.**
That run was the arbiter, not the reasoning - analysis said it *ought* to be
neutral, but only the harness could distinguish "no-op that coincides with
intent" from "no-op that has been masking a real difference".

### A live NPE that this project's own new scenario made reachable

`layer1_80211Phy/JE802_11Phy.java:283` guarded `getPayload() != null` and
then dereferenced `getPayload().getPayload()`. Every routing control packet
(`JE802RREQPacket`, `JE802RREPPacket`, `JE802RERRPacket`) passes `null`
there, so `showGui="true"` plus routing crashed on the first RREQ - made
reachable by the routing scenario added in Phase 9. The correct two-level
check already existed 140 lines away in `JE802_11Mac`. Also fixed a
transposed `"RRER"` string test, so the RERR label now actually renders.

### Four defects introduced by this modernization effort itself

Worth listing separately, because they show the failure mode of heavy
editing rather than of the original code:

- The new SAX `ErrorHandler` printed a clear DTD message and then returned
  `null`, so the caller died with an unrelated `NullPointerException` -
  burying the explanation under a second stack trace. Now exits 1 cleanly
  with one message.
- The extraction of the medium's formula helpers left **two consecutive
  Javadoc comments**; javac keeps only the second, so the channel-leakage
  documentation was silently attached to the wrong method.
- A test comment claimed its WCAG helper "shares no arithmetic with [the
  production code] and cannot rubber-stamp a broken implementation". True
  when written; false after the saturated-blue fix moved
  `contrastingTextColor` onto the same WCAG ratio.
- Zoom buttons were styled at construction but omitted from
  `refreshToolbar()`, which re-colours each button individually - so they
  would have kept the previous theme's colours after a switch.

Also added channel-membership validation at PHY registration:
`dot11CurrentChannelNumber` was never checked against the declared
`<aChannel>` list, so a scenario typo produced a bare NPE. Third
scenario-authoring mistake this effort converted from a cryptic crash into
a message naming the attribute to fix.


### Phase 9 — AODV routing was dead code, and it was broken (done)

The single most consequential find of the whole effort, and it came from
following up a review finding rather than from the code itself.

**The situation.** `jemula802/src/layer3_network/` - AODV route discovery,
the RREQ manager, the routing table, and the hybrid/fixed channel managers,
around 180 lines of which had been modified during earlier phases - was
completely unexercised. Every scenario in the repository ships with
`routingEnabled="false"`, so `JE802RouteManager` returned at its first
`if (routingEnabled)` guard and nothing past it ever ran. No unit tests, no
golden-master coverage, no execution at all. Changes had been made to it
across several phases with literally nothing to catch a mistake.

**The bug.** Enabling routing for the first time crashed the run within
three simulated seconds:

```
java.lang.NullPointerException: Cannot invoke "java.util.List.add(Object)"
  because the return value of "java.util.Map.get(Object)" is null
    at JE802HybridChannelManager.addUsage(JE802HybridChannelManager.java:272)
    at ...JEBroadcastState.broadcast(...)
    at JE802RouteManager.sendRREQ(JE802RouteManager.java:537)
```

`fixedChannel` and `switchableChannel` are plain `int` fields that nothing
ever initialized, so they held Java's default `0`. Zero is not a valid
channel number - the scenario defines 1, 6 and 11 - so the first RREQ
broadcast looked up `channelUsagesTime.get(0)`, got `null`, and threw.
Both fields are only ever assigned inside the channel-switching paths, which
cannot run before the first broadcast. **The feature could not be switched
on at all**, which is the most plausible explanation for why every shipped
scenario disables it.

**The fix.** Seed both fields in the constructor from the channels actually
available - the lowest channel number for the fixed one, the highest for the
switchable one, matching how `checkFixedSwitch` and the switching logic
later reassign them. This only supplies the starting state that the existing
code already assumed was there. It is safe under GUIDE.md rule 1 by
construction: routing is disabled in all pre-existing scenarios, so the code
is unreachable in every baseline and no output can move.

**Making it stay fixed.** A regression here would be invisible again the
moment nobody is looking, so the coverage is now permanent:
`scenarios/examples/HelloWorld_FourStations_routing.xml` is
`HelloWorld_FourStations` with `routingEnabled="true"`. It was checked for
determinism first (two consecutive runs produce byte-identical CSV and KML;
only the wall-clock stamps in `.m` headers differ, which the harness already
strips), then baselined. **The harness now covers 20 scenarios, and the
latest full run is 19 ok / 0 failed / 1 confirmed expected-failure.**

**The general lesson, worth keeping.** "It has no test coverage" and "it has
never been run" are different statements, and the second is far more
dangerous. The golden master gave a comfortable green tick across 19
scenarios while an entire subsystem sat behind a feature flag in a state
where it could not execute one route request. Any future claim that an area
is "verified" should be checked against whether the verification actually
reaches it.

Put more sharply: the absence of coverage here was not an oversight to be
tidied up later, it was the *symptom* of a feature nobody could run. "This
has no tests" and "this does not work" sit much closer together than they
look.


### Phase 10 — Measured performance pass (done)

The earlier Phase 3 "performance pass" reasoned about performance but never
measured it. This one profiled first (JDK Flight Recorder,
`-XX:StartFlightRecording=settings=profile`, ~3700 execution samples over a
full `MobComp_assignment04` run) and only then changed anything.

**Result: `MobComp_assignment04` went from 101.8s to 71.5s, a 29.7%
reduction.** Both figures are the best of 3-4 runs with ~1% spread, on an
otherwise idle machine, and every step was golden-master verified
byte-identical across all 19 scenarios.

**What the profile actually said.** The hottest thing in the simulator was
not an algorithm, it was a data structure: `HashMap.getNode` alone was ~15%
of all self time, and 421 of those 570 samples came from a single method,
`JEWirelessMedium.getPathloss()`.

1. **Attenuation table: nested `HashMap<Integer, Map<Integer, Double>>` ->
   dense `double[][]`.** Every SINR calculation did two hash probes plus
   autoboxing of both MAC addresses. MAC addresses are small dense integers,
   so a matrix indexes directly with no boxing and no hashing. Dropped
   `HashMap.getNode` by 63%. The tricky part was *preserving* the flagged
   "dropped reverse entry" behavior rather than accidentally fixing it -
   `stationRegistered[]` reproduces exactly what the old
   `attenuationTable.get(x) != null` test stood for.
2. **`JEEventList.removeFirst()`: one redundant O(log n) traversal per
   dequeue.** It handed the timestamp to a helper that re-looked-up the
   bucket `firstEntry()` had just returned. This runs once per event for the
   whole simulation - the single most frequent operation in the kernel.
   `TreeMap.getEntry` (352 samples) disappeared from the profile entirely.
3. **Reverted Phase 3's `crossChannelInterference` memo table.** It replaced
   a subtract/abs/max/divide with two boxed hash lookups in the innermost
   loop, was never measured, and caused a real initialization-order NPE when
   it was introduced. Deleting it removed a field, a constructor loop and
   that hazard, and is faster. A cache is not automatically an optimization.

**Deliberately NOT optimized, and this is the important part.** The
remaining top entries (`Integer.equals`, `HashMap$HashIterator.nextNode`)
live in `JE802MediumTxRecord`'s two `Map<Integer, Double>` interference
maps. They look like the obvious next target and they must not be touched:
`getRxStations()` returns `rxInterference_mW.keySet()`, and the caller draws
from `theUniqueRandomGenerator` **once per receiver**. Iteration order
therefore decides which random number reaches which station, so any change
of collection - even to a faster one with identical contents - changes
every result. Documented at length in the code so the next reader doesn't
"fix" it.

**That exposes a real latent risk, flagged for a decision:** simulation
reproducibility currently depends on `java.util.HashMap`'s iteration order
for `Integer` keys, which is an unspecified implementation detail. The
Java 18 toolchain pin masks it; a JDK upgrade could silently shift every
published result. Making the order explicit (e.g. iterating a sorted
station list) is the real fix, but it changes today's output and so needs a
deliberate re-baselining decision under GUIDE.md rule 1.

**A long-standing flagged "bug" was resolved as a non-bug.** The
"attenuation reverse entry silently dropped" item, carried unfixed for
several phases, is unreachable: `registerPhy` appends the new PHY to
`allPhys` *before* calling `updateAttenuations`, so the only unregistered
element the loop can encounter is the new PHY itself - and for that
self-iteration the forward write has already filled the very same matrix
cell with the very same value. No entry is ever lost. Proven by an
independent adversarial review and now documented in the code.

**A robustness regression I introduced, then fixed.** Making MAC addresses
into array indices meant a scenario with a negative or huge
`dot11MACAddress` would throw `ArrayIndexOutOfBoundsException` or try to
allocate an ~80GB matrix, where the old `HashMap` tolerated both. Caught by
the adversarial review, fixed with a validated range
(`MAX_SUPPORTED_MAC_ADDRESS`) that fails with an explanatory message
pointing at the offending XML attribute.


### Phase 11 — Test-suite hardening (mutation-checked) (done)

Writing tests for previously-untested code carries a specific risk: a test
that passes whether or not the code is correct is *worse* than no test,
because it stops people looking. An adversarial review was run against the
new suite with exactly that brief, and it found real instances.

**What it found, and what was done:**
1. **A test that never called production code at all.**
   `the_one_metre_expression_disagrees_...` recomputed both sides of the
   flagged pi-squared bug *inside the test*, so it was really a test of
   `Math.log10` and would have passed for any implementation - while its
   name and comment claimed it pinned a real bug. Fixed by extracting the
   buggy expression as a named production method
   (`pathLossAt1m_dB_asCurrentlyImplemented`) and asserting against that, so
   the test now fails loudly if anyone silently "fixes" the formula - which
   is the intended signal.
2. **`JEAntenna.getDirectionForLatLon` was effectively untested.** Every
   fixture used lat=90 with a (0,0,1) antenna, where all three rotations are
   no-ops - so `return direction;` passed the entire file. Added
   rotation-sensitive cases with independently computed expected values.
3. **The negative-contention-window floor was never exercised.** The test
   used PF 0.5, where `round(1*0.5) = 1` keeps the result at 0; deleting
   `if (grown < 0) return 0;` passed everything. PF 0.4 actually drives the
   expression to -1.
4. **A coordinated multiply/divide swap survived.** `pixelToTime_ms` and
   `timeToPixel` were only round-trip tested, and a round trip cancels the
   error if *both* are inverted. Added literal expected values.
5. Several assertions that could not fail (range checks satisfied by
   construction), names claiming more than the assertion checked, and
   tolerances so loose they were meaningless (`EPS = 1e-9` compared against
   a floor of `1e-8`).

**Verified by actually running the mutations.** Each fix was checked by
applying the exact mutation the review predicted would slip through and
confirming the suite now fails:

| Mutation | Before | After |
|---|---|---|
| delete `if (grown < 0) return 0;` | passed | **caught** |
| `getDirectionForLatLon` -> `return direction;` | passed | **caught** |
| swap `*`/`/` in both coordinate conversions | passed | **caught** |

The round-trip test still passes under the third mutation, exactly as
predicted - which is precisely why the literal-value pin was needed.

**The hardened suite immediately caught two errors of my own:** a claim that
the pi-squared bug flips the sign of the 1m path loss (it does not - it is
-20.3dB versus Friis's -40.2dB, an *understated* loss), and a mistyped
reference constant. Both were corrected against computed values. The review
also independently recomputed every numeric constant in the suite and found
no others wrong.


### Phase 13 — GUI rendering: tests, a visual harness, and three real defects (done)

Context: the `gui` package was the last area with no automated coverage of
any kind. The golden-master harness forces `showGui=false` on all 20
scenarios, so it cannot execute a line of it; the GUI tests that existed
covered pure helpers only (palette, viewport arithmetic, input wiring) and
none of them called a `draw()` method. Every visual bug ever reported here
was found by a person looking at a screenshot.

**Rendering tests (new).** Three classes, all headless, all painting onto a
`BufferedImage` and asserting on pixels:

- `JE802FrameRenderingTest` — frame geometry and label fitting.
- `JE802DrawableRenderingTest` — the other four drawables, pinning the row
  and access-category arithmetic. Both `aSta` and `anAC` are 1-based, and
  `anAC` must be used as `(anAC - 1)` as a band offset; `JE802Line` had that
  wrong, and the fix had been living in a code comment with nothing
  enforcing it.
- `JE802GuiTimePanelRenderingTest` — the panel as a whole, which is the only
  level that can see the clip, the paint order and the station chips.

Each was mutation-verified: eleven mutations applied to production code, each
caught by exactly the test written for it and by no other. Two further
mutations initially **survived**, which is how the two rewritten tests below
were found - a test only counts once you have watched it fail.

**Two tests were rewritten after failing to catch their own mutation** —
recorded because the first versions looked perfectly reasonable:

1. `a_narrow_frame_draws_a_block_but_no_text` compared non-background pixel
   *counts* between a narrow and a wide frame. Deleting the label-width guard
   left it green: the wide frame's own 400x46 fill dwarfs the few hundred
   pixels a spilled label adds. Rewritten to assert *containment* — nothing
   painted beyond the block's own right edge — which is the actual property.
2. `a_frame_that_began_before_the_visible_window_does_not_paint_the_gutter`
   put one frame at 0ms and scrolled to 200ms. That falls outside `redraw`'s
   index window, so nothing was drawn at all, the gutter was trivially clean,
   and the test passed with the clip deleted. Its "sanity check" was
   satisfied by grid lines. Rewritten against the frame's own fill colour and
   a setup that is actually inside the scan window.

**Defect 1 — station name chips were painted over the timeline.** The chips
are pinned to the viewport (they have to be, or you lose track of which row
is which when you scroll) and were drawn last, straight on top of the
content. Anything in the leftmost ~80px was permanently hidden behind them,
and it was worst zoomed out, where a whole run compresses into exactly that
strip — the previews show the entire simulation invisible behind three chips.
Fixed with a reserved left gutter: `JE802GuiContext.LEFT_GUTTER_PX`, applied
inside `timeToPixel`/`pixelToTime_ms`. Those two methods are the only place
the GUI converts between time and horizontal position — drawables, grid lines
and mouse hit-testing all route through them — so the change lands in one
place and cannot be disagreed with. That single-point conversion was itself
the payoff of the earlier viewport consolidation.

Reserving it in the conversion is necessary but not sufficient: that only
places an element's *start*, and an element that began before the current
view gets a negative x and fills rightwards across the gutter anyway. The
panel therefore clips timeline content to the plot area and lifts the clip
before drawing the chips, making the reservation structural rather than
something each of the five drawables has to remember.

**Defect 2 — wide elements vanished when you scrolled past their start.**
Found while building the gutter test, not by looking for it. `redraw`
selects what to paint from an index keyed on each drawable's *start* time,
with a lookback of `100 / thePixel_per_ms` milliseconds. Anything longer than
that lookback which began before the visible window was excluded entirely —
so a wide frame popped out of existence the moment its leading edge left the
viewport, while the user was still looking at the middle of it. It gets worse
the further you zoom in, because the lookback shrinks as `thePixel_per_ms`
grows. Fixed by tracking the longest duration added so far and using it as
the lookback floor, maintained at all four sites that create or extend a
timed element (`addFrame`, `addNav`, `addBackoff` — where the contention
window can outlast the elapsed bar — and `changeFrameWidth`, which is where a
frame's real duration is actually established).

**Defect 3 — the panel depended on its container to theme it.**
`JE802GuiTimePanel` drew in whatever theme `guiContext` said while its own
JPanel background was only ever set from outside, by `JE802Gui`. The
application never showed the mismatch because `JE802Gui` patched it one line
after construction; anything else building a panel got dark-theme grid lines,
labels and outlines on Swing's default light grey. The panel now sets its own
background at construction.

**`renderPreview` (new Gradle task).** `./gradlew :engine:renderPreview`
renders the timeline to PNGs — dark, light, zoomed out — with no display and
no window. It is not a test and asserts nothing; it exists for the judgements
only an eye can make, and it is how all three defects above were spotted. It
lives in the test source set so it stays out of the shipped jar.

**Error handling — print-and-continue removed from seven sites.** All of the
same shape: catch, `printStackTrace()`, carry on with corrupt state, finish
the run, write a full and plausible-looking set of results.

- `JE802_11Mlme` — six separate catch blocks around reflective construction
  of the MAC algorithm, collapsed to one multi-catch. The class was found but
  could not be constructed (typically a student's own algorithm whose
  constructor signature does not match, or throws); `theAlgorithm` stayed
  null and the simulation ran with no algorithm at all. Same silent-wrong-
  answer failure the `ClassNotFoundException` branch beside it had already
  been fixed for, reached by a different route. The cause is chained rather
  than printed, since an `InvocationTargetException`'s own trace names only
  the reflection machinery.
- `JE802Control` — the catch wrapped construction of the *entire* model, so a
  malformed scenario left half of it built and surfaced later as an unrelated
  NPE.
- `JEWirelessMedium` — inconsistent with the `else` branch directly above it,
  which already failed loudly on the same condition.
- `JE802_11Mac` — left `aTargetBe` null and the next statement dereferenced
  it, turning a clear XPath error into a confusing NPE two lines later.
- `JE802MobilitySimTraceParser`, `JE802TxtTraceParser` — an unreadable trace
  silently turned a mobility scenario into a static one.

`JEmula.error(String, Throwable)` and a matching `JEmulaFatalException`
constructor were added to carry the cause. One site went the *other* way:
`JE802Gui`'s look-and-feel fallback now fails silently and catches a narrower
type, because a platform L&F that is not installed is an ordinary condition
and a stack trace for it trains everyone to ignore the console on startup.

**Also:** the duplicated band arithmetic in `JE802Backoff` and `JE802Nav`
(which are drawn on top of each other and are only legible while they agree)
moved to `JE802Drawable`, where the two coordinates are now named the right
way round — both copies called the 0.8 coordinate `y_top` and the 0.2 one
`y_bottom`, backwards for screen coordinates. And `JEmulaPlotDemo`'s three
identical empty catch blocks around `Thread.sleep`, which cleared the
interrupt flag so its `while (true)` loop could not be stopped by
interrupting it.

**Still open, needs a decision rather than a fix:** backoff labels from
adjacent access categories still overlap each other when two are active at
once. The label is drawn above its own bar, which puts it on top of the band
above. Every placement that avoids this is a visual trade-off (inside the
bar, which is ~7px tall and cannot hold 8pt text; to the right of the bar,
where it can land on a frame; or suppressed at tight zoom, which removes
information). Flagged to the user with previews rather than decided
unilaterally.


### Phase 14 — 802.11 formulas made testable, and the print-and-continue sweep finished (done)

**Four more pure formulas extracted from `JE802_11BackoffEntity`**, expressions
unchanged, continuing the characterization gate GUIDE.md §1.6 requires before
that 1300-line class can be decomposed. Deliberately the ones a student is
being taught rather than the ones easiest to lift out:

- `frameSizeBytes` — body + MAC header + FCS, with the WEP term now visible on
  its own. The WEP overhead is `8 * 32` = 256 bytes where real WEP costs 8,
  which looks like a byte/bit mix-up; it is preserved and now *pinned by a
  test*, because no scenario here enables WEP and a change could not be
  verified against the golden master. "Tested, documented, known to differ
  from the spec" beats "untested and probably wrong".
- `transmissionDuration` — the full airtime calculation: preamble, PLCP
  header, and a padded whole number of OFDM symbols. Everything downstream
  (NAV durations, ACK and CTS timeouts, throughput) is this number plus
  arithmetic. Tested against a duration computed by hand in the comment, so
  the expectation is checkable rather than copied from the code.
- `rtsNavDuration`, `ctsNavDuration`, `ackNavDuration` — the NAV chain that
  makes virtual carrier sense work.

**Found while testing the NAV chain: the CTS NAV over-reserves the medium.**
Substituting one formula into the other gives
`ctsNav = (SIFS + DATA + SIFS + ACK) + (rtsTx - 2*plcpHeader)`, so a station
that heard only the CTS — the hidden terminal, which is the entire point of
RTS/CTS — defers about 12us longer than the exchange actually needs. The
cause is a convention mismatch: NAV is measured here from the end of the PLCP
header while 802.11 measures the Duration field from the end of the frame,
and the CTS formula subtracts a PLCP header again rather than cancelling it.

Parked rather than fixed (it changes output; GUIDE.md rule 1), logged as item
12 in `correctness-defects-and-fixes.md`, and pinned by a characterization test
so it cannot drift in either direction while the decision is open. A companion
test asserts the CTS NAV never ends *before* the exchange it protects, which
is the property that would matter if someone corrected it too enthusiastically.

**Two test-writing lessons worth recording**, both caught by the tests
failing rather than by review:

1. `JETime` stores milliseconds as whole microseconds. Expectations built from
   sub-microsecond constants (0.0392ms) fail against the quantized result
   (0.039ms) — the code was right and the test's constants were
   unrepresentable. All the timing tests now use microsecond-aligned values.
2. An assertion that a 9x faster PHY mode gives a 9x shorter payload is
   wrong: symbol padding is proportionally more expensive the more each
   symbol carries, so the real ratio is 514/58 = 8.86. The shortfall is the
   actual behaviour and is now what gets pinned.

**`printStackTrace` is gone from both source trees — zero calls remain.**
Beyond the seven sites in Phase 11, this pass covered the result writers,
which are the worst place for the pattern because the file that ends up
truncated or holed is the thing a student plots:

- `JE802PowerEval` (two writers) and `JE802TCPRetransmissionEval` — the
  latter writes once per evaluation interval, so a failure punched a hole in
  the middle of a results file rather than truncating it visibly at the end.
- `JE802EarthVisualization` (four sites) — two of them left a field null that
  the next statement dereferenced, so the printed trace was followed by an
  unrelated-looking NPE; the other two produced a half-written `.kml`/`.kmz`
  that Google Earth cannot open and gives no reason for.
- `JE802KmlGeneratorHeatMap` — a missing overlay renders a map with nothing
  on it, which reads as "the simulation found no coverage" rather than as a
  failed write.
- `JE802Starter`'s three file utilities. `copyFile` also had its
  `catch (Exception)` narrowed to `IOException`, since the broad catch would
  otherwise have swallowed the unchecked failure `copyDir` now throws and
  turned it straight back into print-and-continue.

**Backoff label placement (the item flagged for a decision in Phase 11).**
Attempted rather than left open, because the rendered previews made the
constraint measurable: at a 50px lane the four access-category bands are
~12px each, the drawn bar is the middle 60% of one, and the label is ~11px
tall - so the ~5px gap above a bar cannot hold it, and every category except
the first was writing its label across the bar above it.

Moved to the right of the bar, vertically centred on it, which clears the
neighbouring bands entirely. A backing plate in the canvas colour goes down
first so the label stays legible over whatever it crosses.

Honestly: improved, not solved. Drawables paint in simulated-time order, so a
NAV marker that starts *after* a backoff is drawn on top of it and its line
still crosses that label - the backing plate only covers what was drawn
earlier. Two of the three labels in the preview scene are now clean and the
third has a thin line through it, against a starting point where two labels
were superimposed and unreadable. Fixing the last case means changing global
paint order, which is a bigger change than the defect justifies.

Pinned by `a_backoff_label_stays_clear_of_the_category_above_it`, mutation-
verified against the old placement, with a companion test asserting labels
are still drawn at all so the overlap test cannot pass by silently
suppressing them.

**A seventh formula: `responseTimeout`.** RTS-waiting-for-CTS and
DATA-waiting-for-ACK were written out separately at two call sites in
identical shape - `frame + SIFS + response + slotTime`. One function now
serves both, which is worth more than the four lines it saves: this formula
decides whether a transmission counts as failed, so it drives the retry
count, the contention window, and every collision statistic a student
measures. The trailing slot time is the slack that stops a punctual response
being read as a loss; dropping it breaks nothing visibly, it just makes the
simulator retry too eagerly and inflates the collision rate.

Mutation-verified by deleting the slot term, which reddened three tests.
That run also corrected a claim in one of the test comments: it said the
ordering assertion would "still pass by a hair" without the margin, when in
fact the timeout then equals the arrival instant exactly and the strict
inequality fails. The comment now says what the mutation actually showed,
and explains why the explicit margin assertion is kept anyway - it pins the
*size* of the slack, which the ordering alone does not.

**Two more, taking the tested-formula count to nine: `arbitrationInterFrameSpace`
and `needsRtsProtection`.** Both already existed as named private methods from
an earlier pass; both were still unreachable from a test because they read
fields. Static overloads taking their inputs explicitly, with the instance
methods delegating.

AIFS is worth having pinned because it *is* EDCA's priority mechanism -
`SIFS + AIFSN * slotTime`, and a smaller AIFSN is the entire reason voice
beats background with no scheduler anywhere in the system. The test asserts
the ordering across the 802.11e default AIFSNs and that the gap between two
categories is exactly their AIFSN difference in slot times.

**Found while extracting it: the doc comment on `needsRtsProtection` was
backwards.** It claimed "a frame exactly at the threshold is NOT protected".
The expression is `!(size < threshold)`, which at `size == threshold` is
`!(false)` - protected. The threshold is inclusive. Comment corrected, and
the boundary is now pinned by `the_threshold_itself_is_inclusive`, mutation-
verified by flipping `>=` to `>`.

Worth noting how that one slipped through: the method had been *named* and
*documented* in an earlier cleanup pass specifically to make a confusing
double negative readable, and the documentation written in that pass got the
direction wrong. Naming a predicate makes call sites clearer without making
the predicate itself correct - only executing it does that. It is a
one-character boundary that no scenario would visibly break, so nothing else
would have caught it.

**Tests that pin known-wrong output now say so.** `JEStatEvalThrpTest`
asserted `Infinity` and `JEStatEvalDelayTest` asserted `NaN` as expected
values, with nothing beside them - and the decisions note had itself
described this as "the test enshrines the bug". Both are now annotated with
what the value actually is, why it is not the specification, why it is
asserted rather than fixed, and where the open decision lives.

No behaviour change, no re-baseline, and worth doing on its own: the
difference between a test that enshrines a bug and one that records it is
entirely in whether the next reader can tell. A passing test asserting
`Infinity` with no comment reads as intent, and the reader who fixes the
defect then sees a red test and assumes they broke something.

**Every parked defect is now findable from the code.** The 12 items in
`correctness-defects-and-fixes.md` were, with three exceptions, invisible to
anyone reading the source: the notes file records them, but nothing in
`JE802TCPSender` told a reader that its congestion-avoidance floor inverts
RFC 2581, and nothing in `JE802RouteManager` said data packets never lose
TTL. Ten files now carry a comment at the exact line, saying what the
behaviour is, why it deviates, that it is deliberate, and pointing at the
item number.

The ones that mattered most to reach were items 1 and 2 in
`JE802TCPSender` - the congestion-avoidance floor and the swapped RFC 2988
RTT coefficients - because that file is the one a student reads while trying
to understand why their `cwnd` plot does not look like the textbook.

Same reasoning as annotating the tests, applied to the other side: a defect
recorded only in a notes directory is a defect nobody reading the code will
ever learn about, and "why is this wrong?" is exactly the question that
arises at the line, not in a document.

**A duplication cleanup deliberately not done.** `inventory.md` had flagged
the six `Bss{1,2,3}{Station,AccessPoint}` classes as 95-100% duplicate (217
lines) with a concrete proposed fix: thin subclasses over a shared base,
keeping the class names because reflection loads them by name. The
measurement was right; the conclusion missed two things.

No scenario in the repository references any of them - the only
`NameOfAlgorithm` values that appear are `phymode_*` (302), `None`,
`ShutDown`, `MobComp_Assignment07`, and the student placeholders
`MYALG`/`YOURALG`. So the harness cannot execute a line of these files and
any refactor would ship unverified.

More decisively, they are templates. A student writes their own class name
into the scenario XML and copies the nearest example to start from, and the
duplication is what makes that work: a self-contained 34-line class shows the
whole shape of a MAC algorithm on one screen. Replacing them with five-line
stubs over a shared base would leave a student copying something that
demonstrates nothing, in order to remove duplication in code nobody runs.

Both the inventory note and `Bss1AccessPoint` itself now say this, and its
~45 lines of commented-out code - which GUIDE.md §4's "no commented-out
blocks" would otherwise mark for deletion - are labelled as what they are:
worked examples of the algorithm API (reading queue depth and EDCA
parameters, changing PHY mode and transmit power mid-run, driving a live
plotter), kept inactive so the template stays a neutral starting point.

Worth recording as a pattern: a metric can be correct and still point the
wrong way, if it does not know what the code is for.

**The remaining duplication investigation is closed, with nothing to do.**
`inventory.md` had three unquantified "secondary duplication candidates"
left open. Checked, all three:

- `JE802_11Mpdu` vs `JE802_Mpdu` — already a hierarchy (`extends`), sharing
  no private fields. What looked like duplication was the base class showing
  through.
- The six `JE802KmlGenerator*` classes — already a two-level hierarchy.
- The four standalone `*Eval` classes — share a naming convention and
  nothing else: different data structures, different aggregation, different
  output formats, and called explicitly rather than polymorphically, so an
  extracted interface would have no call site that used it.

Recorded rather than left open, because an unquantified TODO reading
"probably duplicated, worth a pairwise diff" costs the next person the same
investigation. Both remaining structural items - `JE802StatEval` and
`JE802_11BackoffEntity` - stay deferred on characterization tests, which is
a real gate and not a placeholder.


### Phase 15 — the long-method audit (done)

An audit against GUIDE.md §4's "no method > ~60 lines without a documented
reason" found 33 methods over the limit. The worst was
`JE802_11Phy.event_handler()` at **189 lines** - the PHY event loop, executed
for every frame of every scenario, and the single hardest thing in the
codebase to read.

Decomposed the way `JE802_11Mac` already was: a thin dispatcher plus named
handlers, statements preserved in order. **189 lines to 42**, and the
dispatcher now shows the whole PHY state machine on one screen - which state
accepts which event, and nothing else.

Seven handlers came out (`handleStartReq`, `handlePhySyncEndInd`,
`handleMediumRxStartInd`, `handleMediumRxEndInd`, `handleChannelSwitchReq`,
`handleTxStartReq`, `handleLocationUpdate`) plus `reportFrameToGui`, which
was the single largest block inside the transmit branch and had nothing to do
with transmitting - the `send()` calls that actually put the frame on the
medium followed it.

Checked before verifying: the count of `send(new JEEvent(...)` calls in the
file is identical to the original (11), so no event emission was lost,
duplicated or reordered. That is the property that matters for a
discrete-event simulator, and it is cheap to assert on a mechanical
extraction like this one.

**Three more event handlers decomposed the same way**, all pure branch
extraction with statement order preserved:

| method | before | after |
|---|---|---|
| `JE802_11Phy.event_handler` | 189 | 42 |
| `JE802TrafficGen.event_handler` | 155 | 40 |
| `JE802StatEval.event_handler` | 151 | 35 |
| `JE802RouteManager.event_handler` | 114 | 33 |

That takes the over-60-line count from 30 to 26. Being honest about the
ratio: decomposing four methods removed four from the list. Most of what
remains is `event_handler` dispatchers in smaller classes, XML parsers, and
constructors, where length follows from the number of cases rather than from
tangled logic - so the next tranche is worth less than this one was.

**`JE802StatEval` was one of the two classes GUIDE.md §1.6 defers.** This
does not discharge that gate and is not meant to: §1.6 gates splitting a god
class into *several classes*, which still needs characterization tests. §4's
60-line rule is a separate requirement, and satisfying it by extracting
methods *within* the class is the incremental step that makes the eventual
split legible - the branch boundaries are now named and visible instead of
buried in a 151-line chain.

**One mistake worth recording.** The `JE802TrafficGen` extraction inserted
its new methods into the middle of the constructor, because the anchor I
searched for ("initFromXml") matched the *call site* before the declaration.
The compiler caught it on the next command, and the fix was to move the block
and switch to a structural anchor - the class's final closing brace - which
cannot match a call. Cheap because the feedback was immediate; the same
mistake in a transformation the compiler could not see would have been a
silent behaviour change.

Also checked before verifying, since it is the failure mode this kind of
transformation actually has: none of the four dispatchers touch shared state
(`this.parameterlist` in particular) *after* the if/else chain, so extracting
whole branches cannot leak state between them.

**Three more, taking the over-60 count from 30 to 23:**

| method | before | after |
|---|---|---|
| `JE802Sme.event_handler` | 95 | 48 |
| `JE802_11Vch.event_handler` | 88 | 54 |
| `JE802GuiTimePanel.drawGrid` | 106 | 56 (+ `drawGridLine`, 54) |

**`drawGrid` was done differently, on purpose.** It has no golden-master
coverage - the harness forces `showGui=false` - so the safety net had to be
built first. Four characterization tests went in ahead of the change, pinning
the properties the grid actually has: a 100ms rule is drawn 4px wide against
1px for finer tiers, labels are suppressed a zoom band before their lines
are, nothing is drawn below the 0.2 px/ms floor (the hang fix), and no
gridline reaches into the station-name gutter. Mutation-verified by
flattening the major gridline to 1px, which reddened the right test.

One of those four was **weak on first writing** and was rewritten: the
label-suppression test used 0ms at 5px/ms, where the visible window is 103ms
wide and therefore always contains 100 - so the 100ms tier drew labels and
the "suppressed" case was in fact labelled. The assertion had been written
loosely enough (an `||`) not to notice. It now uses 110-196ms at 6 vs 7
px/ms, which isolates the 10ms tier's label gate with no 100ms multiple in
view. That is the third time this session a test looked reasonable and
proved nothing.

**And `drawGrid` was NOT made table-driven**, which was the obvious move. Its
four tiers differ in more than thresholds: line weight, vertical extent, and
for the sub-millisecond tier the label format and font size - and two tiers
use `fillRect` while two use `drawLine`, which differ by a pixel at the ends.
Collapsing them into one table would have meant re-expressing one primitive
as the other and accepting a pixel-level risk for a cosmetic gain. Extracted
the cascade into its own named method instead: same lines, one clear name,
zero risk.

**`redraw` split into its three actual jobs** (101 lines to 43): install the
clip and draw the ruler; paint the drawables that are on screen; lift the
clip and draw the station chips. The middle one became
`drawVisibleDrawables` (11 lines) over `visibleDrawableRange` (47), which is
where the index-map lookup and its lookback now live with a comment
explaining why the window is widened backwards at all.

The first attempt at that split left `drawVisibleDrawables` at 61 lines -
one over the limit it was meant to fix, and with the moved body a tab short
of the surrounding indentation, because the script's dedent assumed a nesting
level the block did not have. Rewritten by hand rather than patched.

Over-60 count now **22, from 30**. Rendering confirmed unchanged by the
preview PNGs as well as the tests - worth doing for a refactor of the paint
path, since the tests assert properties while the image shows the whole
result.

**`JE802TCPSender.receiveAck` (100 lines) split into five.** The two arms of
the ACK path became `receiveDuplicateAck` and `receiveCumulativeAck`, and the
latter - still 69 lines - split again into `retireAcknowledgedPackets`,
`growCongestionWindow` and `transmitWithinWindow`.

`growCongestionWindow` is the one that mattered. It is TCP's slow-start
versus congestion-avoidance switch - the sawtooth a student is asked to plot
- and it had no name, just fifteen lines in the middle of an ACK handler. Its
Javadoc also now notes that the method itself is faithful to the RFC while
the `slowStartThreshold` it reads is not (item 1), so someone reading the
growth rule is not misled into thinking the whole path is correct.

Over-60 count: **21, from 30.**

**A verification technique worth naming**, now in GUIDE.md §4. These
extractions are checked by diffing the *statement sets* - original method
body from `git show HEAD:`, versus the new method plus everything extracted
out of it, comments stripped, compared as multisets. The only difference
should be signatures, calls and braces.

The reason to bother: the failure mode of a mechanical extraction is a
statement silently moving between branches, which compiles, passes tests, and
is invisible in a diff that is mostly re-indentation. It settled one case
here in seconds - a `} else {` in `receiveAck` looked like a dropped
top-level branch when read, and the statement diff showed nothing lost,
because it was nested inside the branch above.

**`JE802Backoff.draw` (98 lines) rewritten, not split.** It was 48 lines of
code and 41 of comment - the code was already inside the limit, and the prose
was what made it unreadable. The explanations moved to Javadoc on a new
`drawLabel`, the two bar fills became one `drawBar` helper, the pixel-width
floor became `widthInPixels`, and four magic numbers got names.
`draw()` is now 23 lines. Rendering confirmed pixel-identical by the preview.

**`JE802Station`'s constructor (109 lines) deliberately NOT split.** Six
phases - SME, mobility, PHY, MAC, router, TCP, traffic generators - each
labelled, each linear, each communicating with the next only through fields.
Splitting it would produce six private methods taking three to six
constructor parameters apiece, and a reader following how a station comes
together would have to jump between them to see an order that is currently
just top to bottom. The Javadoc now says so, which is what GUIDE.md §4's
"without a documented reason" is for.

What WAS worth removing from it: five hand-written lookup-and-null-check
blocks for required child elements, now `requiredChild()`. Their error
messages had drifted to wildly different quality - one explained what was
missing and why it was needed, another said only `"No JE80211Mac found."`,
and a fourth had no check at all until a bare NullPointerException prompted
one. A student with a malformed scenario is exactly the person least able to
work out which of those means what; they now all name the missing element and
its parent.

That also let the MAC phase's `else` block go: with the null check inside the
helper (which throws), the branch had nothing to guard.

**`JE802Frame.draw` (84 lines) rewritten like `JE802Backoff` was** - 52 code,
32 comment, so again the prose was the problem rather than the logic. Split
into `drawBlock` and `drawLabels` with the explanations as Javadoc.
Rendering confirmed pixel-identical.

### Where the long-method audit ended: 30 over the limit, now 19

The nineteen that remain, and what should happen to each. This list exists so
the next person does not re-derive it, and so nobody mechanically splits the
ones that should be left alone.

**Worth splitting (5).** Real branching or several distinct jobs:

- `JE802KmlGeneratorAntenna.createAntennaModels` (82 code)
- `JE802KmlGeneratorTrafficBlocks.createOfferBlocks` (77 code)
- `JEWirelessMedium.transmitStart` (65 code) — hot path; needs care and a
  verify of its own
- `JE802HybridChannelManager.handleBroadcastSent` (62 code)
- `JE802KmlGeneratorTrafficLinks.computeDuplicateLinks` (58 code)

**Leave alone — linear construction or parsing (7).** Splitting these means
threading three to six parameters into helpers and making a reader jump
around to follow an order that is currently top to bottom. `JE802Station`'s
constructor already carries a Javadoc saying exactly this; the others should
get the same treatment rather than the knife:

- `JE802TrafficGen.initFromXml`, `JE802Control.setRoutingConstants`,
  `JE802Starter.parseDocument`, `JE802EarthVisualization.createDOM` — XML
  parsing, one element per stanza
- `JE802Gui` constructor, `JE802Gui.createToolbar` — Swing layout
- `JE802Station` constructor — done, documented

**Leave alone — dispatchers (2).** `JE802_11Mac.event_handler` (60 code) and
what remains of the others are `if/else if` chains over event names, already
delegating to named handlers. Their length is their branch count.

**Leave alone — other (5).** `JEStatEvalThrp.evaluation` and
`JEStatEvalDelay.evaluation` are the statistics writers, and several of the
defects parked in `correctness-defects-and-fixes.md` item 7 live inside them -
touching their structure before that decision is made would make the eventual
fix harder to review, not easier. `JEmulaPlotDemo.main` is an unreferenced
demo. `JE802EarthVisualization.createKMZArchive` and
`JE802TCPSender.deliveryRequest` are borderline at 43 and 49 code lines.

**The honest summary of this audit:** it removed eleven long methods, and
roughly half the remaining ones should stay long. A line-count rule finds
real problems and imaginary ones in the same list, and the work is in telling
them apart - `JE802_11Phy.event_handler` at 189 lines was genuinely the
hardest thing in the codebase to read, while `JE802Station`'s 109-line
constructor is a numbered list.

**`JEWirelessMedium.transmitStart` (83 lines to 52)**, the first of the five
"worth splitting" items. Two extractions, both named for the physics rather
than the code:

- `recordInterferenceAtOngoingTransmissions` — tells every reception already
  in progress that a new transmission has started interfering with it.
- `totalInterferenceAt` — the interference power a given receiver sees, which
  is the denominator of the SINR and therefore what decides whether a frame
  survives.

The pair is worth naming because they are mirror images and both have to
happen: one asks "how much noise does this receiver already see", the other
says "here is one more source for everyone already listening". Miss either
and interference is only counted in whichever direction the packets happened
to arrive.

The Javadoc on `totalInterferenceAt` records something the code cannot: the
own-channel and neighbouring-channel terms are summed *in that order*, and
the neighbours in `getInterferingChannels()` order, because floating-point
addition is not associative and the baselines were produced with exactly this
sequence. That is the kind of constraint a future reader would otherwise
violate while "tidying up" and only discover via a golden-master diff.

**The statement-diff technique needed sharpening**, and GUIDE.md §4 now says
so. Comparing against `HEAD` only works if the file is otherwise untouched
since; here it drowned the real signal in this session's earlier changes to
the same file, producing a dozen spurious "lost" lines to match by hand.
Snapshot the file immediately before the edit instead. Verified this one by
asserting the moved blocks appear verbatim in the new methods and no longer
appear in the old one, which is the same check done directly.

**`JE802KmlGeneratorAntenna.createAntennaModels` (91 lines) into three**
(22 + 42 + 32): the outer loop, `createAntennaPlacemark` for one antenna at
one point on its trace, and `modelGeometryFor` beneath it.

The geometry step needed a small holder class, `ModelGeometry`, because it
produces five values that are only meaningful together - the alternative
being five out-parameters or a `String[5]`, both worse than a named type with
named fields.

Its Javadoc records something the code genuinely does not explain: the cone
scaling is *two* factors, not one. The source mesh has a fixed shape, so the
cone is first widened to the configured beamwidth and then the whole model is
rescaled so its slant radius still matches the mesh's - otherwise widening
the beam would also make the cone longer. That is why
`yzScaleFactor * overallScaleFactor` appears in one axis and
`overallScaleFactor` alone in the other, which reads as arbitrary otherwise.

Directly golden-master covered: `antennas.kml` is in the baseline and
compared byte-exactly, so a mistake in the scaling or heading arithmetic
shows up as a diff rather than as a subtly wrong cone nobody opens Google
Earth to notice.

**The statement-diff done properly this time** - against a snapshot taken
immediately before the edit, per the sharpened rule. Result was exactly the
expected delta: `models.add(placemark)` replaced by
`models.add(createAntennaPlacemark(...))` plus `return placemark`, the new
signature, and one brace. Nothing else moved. Compare that with the HEAD-based
attempt on `JEWirelessMedium` an hour earlier, which produced a dozen
spurious entries.

**`JE802KmlGeneratorTrafficBlocks.createOfferBlocks` (87 lines) into two**
(42 + 37). Four nested loops; the innermost body - building one cube in a
station's offered-load stack - became `createOfferBlock`.

Worth the Javadoc more than the split: the stack is read bottom-up, the
lowest `blockCount - deliveredBlocks` cubes are red and the rest grey, so the
height of the red section is the packet loss at a glance. That is the entire
point of the visualisation and nothing said it anywhere.

Three small restructurings went in with it, so this is not a pure move and
the golden master is doing real work rather than confirming a copy:
an if/else assigning a scale factor became a ternary, an if/else appending to
a path prefix became one expression, and the delivered-block count was
hoisted out of the innermost loop - it depends only on the outer index, so it
was being recomputed once per cube instead of once per interval. All three
are behaviour-identical; `antennas.kml` and the other baseline KML files are
compared byte-exactly, which is what proves it.

**`computeDuplicateLinks` (65 to 45), and a new defect out of it.** The
method had the same twelve-line block written twice - four timestamp locals
and a three-clause overlap condition - differing only in whether it matched
the hop in one direction or either. Extracted as `sameHop`,
`sameHopEitherDirection` and `overlapInTime`.

**Extracting `overlapInTime` is what exposed it.** Written out on its own,
the three clauses are visibly a case analysis with a case missing: does `b`
start inside `a`, end inside `a`, or lie entirely within `a` - and nothing
for `b` entirely *containing* `a`, which answers false. Two links that
plainly overlap are counted as not overlapping. Confirmed by enumerating the
six arrangements against the correct one-line form
(`aStart <= bStop && bStart <= aStop`); exactly one disagrees.

The effect is on the Google Earth animation: concurrent traffic ribbons over
a hop are undercounted whenever a longer link spans a shorter one, so they
are drawn at the wrong thickness and can sit on top of each other instead of
side by side - the animation understates how much traffic is sharing a link,
which is what it exists to show.

The method already carries `assert (index == counter - 1)`, which would fire
on exactly this. Java assertions are off unless the JVM is started with
`-ea`, and nothing here does, so it never has.

Parked as item 13 rather than fixed: it changes the generated KML, which the
golden master compares byte-for-byte. But the predicate now lives in one
named place with the analysis attached, so the fix is a one-line change when
the decision is made rather than the same edit in two loops.

**Two of the five "worth splitting" items were deliberately left**, and the
reasoning is the same in both cases: `JEStatEvalThrp.evaluation` /
`JEStatEvalDelay.evaluation` and `JE802HybridChannelManager.handleBroadcastSent`
all contain defects already parked in this list (items 7 and 8). Restructuring
code around an open defect makes the eventual fix harder to review, not
easier - the reviewer has to separate the restructure from the correction.
They should be split *after* those decisions land, not before.

**Long-method audit closes at 16, from 30.** Fourteen removed.



### Phase 16 — the plan itself (done)

`PLAN.md` is the project's working document and GUIDE.md §2 makes it the
thing you read to know where the work stands. It had quietly become unusable
in three ways, all of them from appending across many sessions without
looking at the whole:

**The phase numbers had collided.** Two Phase 9s, two Phase 10s, and a Phase
11 whose subject duplicated Phase 9's, in the order 10, 9, 8, 9, 11, 10.
Renumbered uniquely in file order (8-15) and cross-references in GUIDE.md
updated. Checked first that nothing outside `PLAN.md` referenced 8-11 - the
references elsewhere are all to Phases 0-5, which were never ambiguous.

**The AODV discovery was written up twice, in full.** Two ~50-line sections
describing the same root cause (`JE802HybridChannelManager`'s uninitialised
`int` fields), the same crash, the same fix, the same new scenario - written
in different sessions, neither aware of the other. Merged: kept the more
detailed one, folded in the second's sharper closing line, deleted the rest.
Verified by statement-diff that the 41 removed lines were exactly the
duplicate and nothing else.

**The three newest sections had been appended inside the "Log of collapsed
topics"** rather than above it, so current work was filed as history and
nested a heading level too deep. Moved out and promoted.

Also added a contents list, because at 2800 lines the file needs one.

**And the collapsing itself, which was the rule being broken.** GUIDE.md §2
says only the current topic stays expanded; finished ones become a single
line pointing at the detail. Full detail had been appended instead, session
after session, until the file was 2900 lines of which almost none was about
what is actually in progress.

Eleven finished sections collapsed to a one-line summary each, their bodies
moved into the Log at the bottom where Phases 0-3 already lived. The active
part of the file is now the first ~1175 lines - the status, the five topics
genuinely in progress or on hold, and a stub per finished one - with
everything else below the Log heading.

Verified by comparing body lines before and after as multisets: **zero
lost**. The same statement-diff discipline used for code extractions applies
just as well to moving prose around, and for the same reason - a 1700-line
move is not something you check by reading the diff.

### Completion (this session)

**Every public type in both repositories now carries class-level Javadoc:
106/106.** The trail: 15% when this phase opened, 38% at the end of the
previous session, 44% at the start of this one, then 50 → 57 → 71 → 85 → 100.

The rule for what to write was the one in GUIDE.md §1.6 - explain *why*, not
restate the signature - which for a teaching simulator mostly means naming
the thing the class exists to demonstrate:

- `JE802_11TimerBackoff` explains that a backoff *freezes* rather than
  restarting when the medium goes busy, and that this is what gives waiting
  stations priority and makes the scheme fair over time rather than only on
  average.
- `JE802RREQPacket` explains that the two sequence numbers are what make
  AODV loop-free, and what breaks without each of them.
- `JE802RREPPacket` explains reverse-path routing: the reply needs no route
  of its own because every forwarder remembered where the request came from.
- `TxPower` is documented as a **counter-example** - raising transmit power
  in response to collisions is the wrong reflex, and saying so is more useful
  than describing the three `if` statements.
- `JE802Ppdu` explains why the medium clones one per receiver and marks each
  clone's jammed flag independently: the same transmission can arrive intact
  at one station and corrupted at another, which is the whole reason
  interference is modelled per-receiver.
- `JE802LinksKml` explains what the ribbons show that a throughput plot
  cannot - *where* the traffic went, since a run can hit its aggregate target
  with one link doing all the work.

Five classes also got a pointer to the specific item in
`correctness-defects-and-fixes.md` that lives in them (`JE802IPPacket` → item
6, `JE802_11TimerNav` → item 5, `JE802TCPRetransmissionEval` → item 10, and
the two already noted), so the parked defects are reachable from the class a
reader lands on rather than only from the notes file.

Comment-only throughout; verified against the golden master anyway, because
"comments cannot change behaviour" is exactly the kind of reasoning that has
been wrong twice this session.

**A latent NPE found by the detector crashing on it.** The first version of
the detector fingerprinted lists with `String.valueOf(...)`, which invoked
`JE802_11Ppdu.toString()` - and that method opened with
`theUniqueEventScheduler.now()`. A PPDU is constructed as
`new JE802_11Ppdu(mpdu, power, channel)` and never given a scheduler, so the
field is always null and `toString()` threw for every PPDU ever created.

Nothing in the simulator prints a PPDU, so it had never fired in a normal
run - it fires the moment someone tries to debug one, which is exactly when
a crash inside `toString` is least welcome. Fixed rather than parked:
unreachable code cannot change simulation output, and the golden master
confirms it. The method now describes duration, channel, power and payload,
and says nothing about *when*, since a PPDU has no way to know.

## Phase 21 — the routing layer, and eight mutations that each found exactly one test

`layer3_network` was the largest completely untested subsystem left in the
engine: 2965 lines, zero test classes. It is also the part of the simulator
with the clearest teaching content, since AODV is the thing the course
actually lectures on, and the part where a silent regression would be least
visible — routing only runs under `routingEnabled="true"`, which one scenario
in the repository sets.

**Where to start mattered more than how much to write.** The two largest
classes, `JE802HybridChannelManager` (750 lines) and `JE802RouteManager`
(637), are event-driven and would need the same mock scaffolding that made
`JE802_11BackoffEntity` expensive to test. `JE802AODVRoutingTable` (338) and
`JE802RoutingTableEntry` (178) are plain data structures: no scheduler
interaction beyond reading the clock, no mocks at all. They also hold the
invariants the two big classes depend on, so pinning them first means the
harder tests later can assume a correct table rather than re-establishing it.

**The distinction the table exists to make.** There are two lookup methods,
`lookupRoute` and `lookupValidRoute`, and the difference between them is the
whole design. An expired or invalidated route is *not* deleted — AODV keeps
it, because the destination sequence number it carries is still needed to
judge whether a later reply is genuinely fresher. But it must stop being
*used*. Conflating the two would leave a station forwarding into a topology
that has moved on, which is precisely the failure AODV's lifetimes exist to
prevent. Both tests assert the pair: not usable, still stored.

**Aging a route turned out to need a real clock.** The obvious way to test
expiry is to jump the clock forward, and there is no way to do that:
`JEEventScheduler.schedule()` is private, and `JE802RoutingTableEntry` has no
`setExpiryTime` — `updateExpiryTime` only ever extends. Simulated time in
this kernel advances by *dispatching events*, and by nothing else. So the
test registers a minimal handler, schedules a single wake-up one millisecond
past the route's expiry, and lets `scheduler.start()` run to it. The route
ages the same way it would in a real run. This is worth recording because the
first two attempts were a private-method call and a missing setter, and both
were signs of reaching for a shortcut around a design that does not have one.

**Eight mutations, eight caught, and — the part that matters — no overlap.**

| mutation | caught by |
| --- | --- |
| expiry check dropped from `lookupValidRoute` | the expiry test |
| validity check dropped from `lookupValidRoute` | the invalidation test |
| `getActiveRoutes` ignores validity | the active-set test |
| self-entry not seeded at construction | the route-to-self test |
| `clear()` does nothing | the clear test |
| reverse-path install removed from `update(RREP)` | the route-reply test |
| next hop taken from the packet, not the forwarder | the route-reply test |
| hop count hardcoded instead of read from the reply | the route-reply test |

A suite where every mutation is caught by every test is not a discriminating
suite — it usually means one broad assertion is doing all the work and the
rest are decoration. Here each of the first five mutations was caught by
exactly one test and no other, and the three `update(RREP)` mutations were
caught by the one test that covers that method, via three different
assertions. That is the shape a targeted suite should have, and it is
evidence the tests are pinning distinct behaviours rather than overlapping on
a single happy path.

One test, `an_unknown_destination_has_no_route`, has no mutation behind it.
It is a baseline guard — that a lookup for something never heard of returns
null on both methods — and the honest description is that it documents an
entry condition for the other tests rather than pinning a behaviour a
plausible edit would break. Recorded as such rather than padded with a
contrived mutant.

**`updateExpiryTime` is the entry's one real algorithm.** It reads like a
setter and is not one: an earlier time is silently discarded. The reason is
that its callers disagree about how far ahead they are looking — a data
packet extends a route by `ACTIVE_ROUTE_TIMEOUT` from now, while a route
reply can carry a lifetime computed several hops away and therefore already
partly spent. Without the guard, a short-lived update arriving after a
long-lived one would pull a healthy route's deadline *in* and could expire a
route demonstrably in use. Three tests pin it: later wins, earlier is
ignored, equal is a no-op (`isLaterThan`, not `!isEarlierThan`).

**One observation parked rather than fixed.** `addPrecursor` de-duplicates
via `List.contains`, which uses `JE802HopInfo.equals` — and that compares
address *and* channel. So in a multi-channel scenario the same physical
station reached on two channels occupies two precursor slots and would
receive two route errors when the link breaks. The test pins current
behaviour and says explicitly that it is not an endorsement of it. Changing
it is a behaviour change and belongs with the other multi-channel decisions,
not in a test-writing phase.

Result: 17 tests across two new classes, 416 tests total in the suite, all
green, and the first coverage the routing layer has ever had.

## Phase 22 — the parked defects, fixed, and the baseline moved once

`_project/notes/correctness-defects-and-fixes.md` had been accumulating for
several phases: fourteen confirmed defects, each one verified against the
source, each one parked because fixing it would move the numbers the golden
master compares byte-for-byte. GUIDE rule 1 allows that only as a deliberate
decision, and the decision was not the cleanup's to make.

It was taken on 2026-09-13: fix them, and re-baseline. This phase is that
work. **Thirteen of the fourteen are fixed** (the fourteenth was a product
question, answered by finishing the feature rather than deleting it), plus
three further defects found while fixing them, plus the determinism risk the
notes file recorded separately.

### The two that were written down wrong

Worth putting first, because the lesson is about the notes rather than the
code. Both were caught by checking a claim against the source instead of
trusting a previous pass that had already "verified against the source"
before writing it down.

**Item 12's sign was backwards.** The note recorded the CTS NAV as
over-reserving the medium by 12us and reasoned that this was "the safe
direction - stations defer slightly too long rather than too little, so it
costs a little throughput and causes no collisions". That reasoning is what
kept it at the bottom of the priority list.

The target it measured against was `SIFS + DATA + SIFS + ACK`. But
`JE802_11Phy` schedules `PHY_SyncEnd_ind` at `now + PLCPPreambleAndHeaderDuration`, and
the `PHY_RxStart_ind` that follows is what starts the NAV timer - so every
NAV in this simulator is measured from the *end of the PLCP header* of the
frame carrying it, and must therefore cover the remainder of its own frame.
The same file's own ACK test says so out loud: `ackNav = ackTx - plcp`, "the
rest of itself". The correct target is `(ctsTx - plcp) + SIFS + DATA + SIFS
+ ACK`, and against that the old formula was 12us **short**.

Short, not long. A hidden terminal - the station RTS/CTS exists to protect
against - could begin transmitting 12us before the ACK it was deferring for.
That is a collision, not lost throughput. Same magnitude, opposite sign,
opposite consequence, and the wrong sign was the reason it was deprioritised.

The corrected formula drops out to one line: `ctsNav = rtsNav - rtsTx -
SIFS`. The responder recomputes the RTS's transmission time the same way its
sender did, since the received frame carries the NAV but not its own
duration.

**Item 8's "hellos install a route to the broadcast address 255" is false.**
A HELLO is a RREP whose `rreqDestAddr` is the sender's own address, so it
installs a route to the *neighbour* through the ordinary reverse-path
machinery, and the one field that does hold 255 (`rreqOriginAddr`) is already
guarded. The claim mattered because
`getNeighborhoodChannelUsages()` counts every entry within two hops and feeds
the result to the fixed-channel switch decision, so a phantom entry for the
broadcast address really would have biased which channel every station settled
on. It does not exist. Settled by writing the test rather than by reading
harder, and the test now keeps it true.

### The fixes

Ordered by how badly the old behaviour misled a student.

**TCP congestion control backed off the wrong way (item 1).** On timeout,
`ssthresh = max(flightSize / 2, 2 * cwSize)` - twice the *current* window.
RFC 2581 has a constant floor. So every timeout *raised* the threshold, each
slow-start restart began higher than the last, and the sender never backed
off at all. A student plotting cwnd from `tcp.xml` saw the inverse of the
textbook sawtooth, from a simulator whose reason for having TCP in it is to
show that sawtooth. The window here is counted in segments rather than bytes,
so RFC 2581's `2*SMSS` is literally `2`.

**The send window admitted almost everything (found this phase).** The
in-window test carried a comment from an earlier pass saying it "looks nearly
always true" and had been left alone for want of per-branch coverage. It was:
its third disjunct compared the slot against `cwMin + cwSize` without
reducing modulo the buffer length, so for any window not near the end of the
buffer it admitted everything the first disjunct had not already admitted.
The window was not limiting anything. Now `isInSendWindow`, which treats the
wrapped and unwrapped arcs as the separate tests they are - and which five of
its seven tests reject when the old condition is put back.

**The retransmission loop's guard did not mention the loop variable (found
this phase).** On timeout it walked `i` across the window and transmitted
`buffer[i]`, but the condition it was guarded by tested `sequenceNo`, the
packet that had timed out. It was loop-invariant: it admitted every slot in
the window or none of them, and the per-packet test it appeared to be doing
was not happening. It also read `A && B && C || D`, and `&&` binds tighter
than `||`, so the trailing disjunct alone could admit a packet that the
leading `sequenceNo > lastAcked` existed to exclude - retransmitting data the
receiver had already acknowledged. Replaced with plain Go-Back-N: every
still-unacknowledged record in the window goes out again.

**RTS/CTS was silently lost on every retry (item 3).** `receiveCts()` nulls
`theMpduRts` once the handshake has done its job. `retryData()` never rebuilt
it, so `checkAndTxRTS` found nothing and `checkAndTxDATA` sent the frame bare.
Every retry of a frame at or above `dot11RTSThreshold` went unprotected -
precisely the hidden-terminal case RTS/CTS is taught to solve, and precisely
when a hidden terminal is the most likely reason the retry is happening.

**The retry limit was off by one (item 4).** Three comparisons used `>`
against a pre-incremented counter, so `dot11ShortRetryLimit=7` bought 8
transmission attempts. One free retransmission per frame, inflating delivery
ratio and airtime under loss.

**The NAV could not be cleared (item 5).** `JETimer.stop()` cancelled the
scheduled event but `reset()` left `theExpiryIndicator` set, and
`cca_busy()` decides "the NAV is set" by asking whether that expiry is still
in the future. So `theNavTimer.stop()` did not clear virtual carrier sense at
all: a station told the medium was free stayed deferred until the original
reservation ran out. One line in `reset()`.

**Data packets never lost TTL (item 6).** The decrement happened on a copy;
the original was forwarded. Control packets used the copy and expired
correctly, data packets never did, so any transient routing loop circulated a
packet until the run ended. The channel managers already refuse to send
anything with `getTTL() < 1`, so making the decremented copy the one that
goes onward was the entire fix.

**The statistics (item 7), six defects in the two files students actually
read.** The overall-average loop started at index 1, skipping interval 0's
contribution while still dividing by a count that included it - so every
"avrg overall" was biased low and the first row of every delay file was
exactly `0.0`. An interval with no packets computed `0.0/0 = NaN`, and since
the overall columns multiply each interval's average by its sample count,
`0 * NaN = NaN` poisoned every subsequent row: one idle interval made the
rest of the file unusable. "overall max" was a packet-weighted *mean of
maxima*, structurally always at or below the true maximum, published under
the heading `max`. The throughput denominator started at the first evaluation
call while its numerator accumulated from t=0, overestimating by about 11% at
100ms intervals and printing `Infinity` in the first row. The histogram
allocated `n` nulls and then *inserted* `n` zeros, producing a list of length
`2n` whose index 0 was null - so any sample landing there died on an unboxing
NPE - and clamped only the upper end.

**Routing robustness (item 8).** The RERR path dereferenced `lookupRoute`
results without guards in four places; a RERR is often broadcast, so it
reaches stations that never had a route to the unreachable destination, and
the first real link break in a chain topology was an NPE.
`getPrecursorList()` hands back the live list, and the code added the
destination to it - so a destination became a permanent precursor of itself
and every later RERR carried one more copy than the last. `isDuplicateRREQ`
had the same `&&`/`||` precedence trap as the retransmission loop, with the
self-check as the trailing disjunct *inside* the loop: for a station's own
request the answer came from an unrelated entry's hop count, and with nothing
remembered the loop did not run and the station re-flooded its own request.
Route discovery retried forever, since nothing counted attempts - and because
each attempt built a `JETimer`, and this kernel registers handlers
permanently with no way to deregister one, the unbounded retry was an
unbounded handler leak. Now RFC 3561's `RREQ_RETRIES`.

**A channel switch destroyed every queued packet (item 8).** `discardQueue()`
dropped the lot. The push-back path to recover them was already built and
still there - `JE802_11Mac` forwards the event to the SME, which forwards it
to the channel manager, which re-inserts the packet at the *front* of that
channel's queue - and only the first send was missing, commented out behind
the original author's TODO about it doing "something weird in the IP layer".
Three quarters of a working mechanism wired up to nothing. Control frames are
deliberately still dropped: an RTS or ACK is meaningless once its exchange is
abandoned, and data frames are the only ones carrying the payload the layer
above needs, which is the likeliest thing that TODO was about.

**KMZ archives were unopenable (item 9).** ZIP entry names were absolute
Windows paths, complete with drive letter and backslashes, where the format
requires relative `/`-separated names. Google Earth could not open them at
all, and each archive embedded the build machine's directory layout.
`listFiles()` order is also unspecified, so the archives were not
reproducible; now sorted.

**NaN retransmission rates (item 10).** `sent/acked - 1` is `0/0` for any
interval a connection was quiet, which for bursty traffic is most of them.
Now `0.0`, with the raw `sent` and `acked` counts still on the same row - so
a reader can still tell a quiet interval from one where everything was lost,
and the column stays safe to sum, average or plot.

**The half-built PHY-mode evaluator (item 11).** The one item that was a
product question rather than a defect: every simulation paid per-transmission
bookkeeping into a nested map that nothing read, no one displayed, and which
was never written to a file - the class took a `path2Results` and ignored it.
Finished rather than deleted: it now writes `phymodes.csv`, one row per hop
per interval giving the mode that hop used most. The data is exactly what a
rate-adaptation assignment needs, which is presumably why it was started, and
finishing it is cheaper than the collection already being paid for.

**The interval-overlap test missed a case (item 13).** Three explicit cases,
and the fourth - one link entirely containing the other - fell through all of
them and answered false. `a = [10,20]` against `b = [5,30]` returned false.
The count of concurrent ribbons over a hop came up short whenever a longer
link spanned a shorter one, so they were drawn at the wrong thickness and
stacked on top of each other rather than side by side - misrepresenting how
much traffic shares a link, which is the one thing the visualisation exists
to show. The method's own `assert (index == counter - 1)` would have caught
it, but Java assertions are inert without `-ea`.

**A handler overwrote the payload of an event a timer still held (item 14).**
`JEEvent` copies the list it is constructed with, but `getParameterList()`
returns that internal list directly; the TCP sender aliased it onto the
inherited `parameterlist` field on every delivery, and `transmit()` cleared
and refilled that field. So handling an event rewrote that event's own
payload - and `JETimer` re-sends the same event object on every restart.
Measured over `tcp.xml`: 4367 timeout events constructed, all with one
element; one delivered with four, matching a construction record by identity.
On that one the author's workaround read index 1 - the access category, 2 -
and retransmitted sequence number 2 instead of the 180 the packet carried.
Fixed at the source: nothing in the class reuses the shared field any more,
so the workaround and its decade-old `TODO: there is a nasty bug` are both
gone.

**Reproducibility rested on unspecified behaviour.** The notes file recorded
this separately from the numbered items, and `JEWirelessMedium` carried a
long comment about it: `getRxStations()` returns a `HashMap` key set, and the
caller draws from the random generator once per receiver, so *iteration order
decides which random number reaches which station* and therefore decides
simulation output. `HashMap` iteration order for `Integer` keys is an
implementation detail; the Java 18 toolchain pin masked it, and a JDK upgrade
could have silently shifted every published result with nothing in the output
to say so. The comment named the fix and said it needed a re-baselining
decision. Seven maps whose iteration reaches behaviour or output are now
`TreeMap`s - ascending by station address, access category or destination,
which is both specified and meaningful to a reader.

### Tests

448 tests, up from 416, all green. New coverage where the fixes created
something testable rather than everywhere:

- `JE802TCPSendWindowTest` (7) - the send-window arithmetic, including a
  property test that the window admits exactly `cwSize` slots at every
  offset, which catches an off-by-one in either branch even if the
  branch-specific tests were written to agree with the same mistake.
- `JE802RREQManagerTest` (8) - duplicate suppression and the retry cap.
- `JE802TrafficLinkOverlapTest` (8) - all four interval arrangements plus
  symmetry, the property the old three-case form violated.
- `JE802AODVRoutingTableTest` gained the HELLO/broadcast test that settled
  item 8's false claim.
- `JETimerTest`, `JEStatEvalDelayTest`, `JEStatEvalThrpTest` and
  `JE802_11BackoffEntityFormulaTest` had assertions that deliberately pinned
  the old wrong behaviour, each with a comment saying so and predicting it
  would go red when fixed. All four went red. They were rewritten to the
  corrected values with the reasoning recorded, which is what those comments
  were for.

Every fix with an extractable predicate was mutation-verified by putting the
original expression back and confirming the right tests - and only the right
tests - fail. The send-window fix rejects the old condition in five of seven
tests; the overlap fix in exactly two; the two RREQ fixes in three and two,
with no overlap between them.

### One prediction that was wrong, recorded

`JEStatEvalDelayTest.reset_test`'s post-reset row was predicted as
`3.0 / 5.5` on the reasoning that an idle interval adds no packets and so
cannot move a packet-weighted average or lower a running maximum. That
reasoning is correct and is now in the test as a comment - but the row is
`0.0 / 0.0`, because `reset()` is called immediately before that evaluation
and clears the accumulated history. The right answer for a reason adjacent to
the one given. Worth recording because the test would have been just as green
with the wrong explanation attached.

### Four more found while fixing the fourteen

Each came out of checking a claim rather than reading code, which is the
pattern worth keeping:

**The WEP frame overhead was 256 bytes instead of 8.** Real WEP adds a 4-byte
IV and a 4-byte ICV; the code added `8 * 32` - the right number of bytes
multiplied by the bits in each. It had been left alone deliberately, behind
the reasoning that no scenario enables WEP so the change could not be
verified against the golden master. That reasoning is an argument for a
different instrument, not for keeping a wrong constant: the method is
`static`, so a unit test covers both branches in milliseconds. All 311
occurrences of `dot11WepEncryption` in the scenarios are `"false"`, so the
correction provably moves nothing the harness measures - which is exactly why
the harness could never have found it.

**The throughput denominator ignored a non-zero evaluation start.** The
first version of the fix for item 7 divided bytes-so-far by time measured
from t=0. But sampling is gated on the scenario's `EvaluationStarttime_ms`,
so for a scenario that starts evaluating at 2000ms the numerator covers
`[2000, T]` while the denominator covered `[0, T]` - under-reporting by a
third at T=3000. Caught by asking where the numerator actually starts
accumulating instead of assuming. `JEStatEvalThrp` is now told when sampling
began. Only one scenario sets a non-zero start and it is in
`EXPECTED_TO_FAIL`, so again there is no baseline behind this and a unit test
is the whole verification - and a mutation run confirms the change is inert
for the zero-start case, which is what made it safe to land mid-baseline.

**`RREQ_RETRIES` did not mean what its citation said.** The first
implementation gave two broadcasts in total for `RREQ_RETRIES = 2`. RFC 3561
section 6.3 says a node may retry "up to a maximum of RREQ_RETRIES times",
i.e. retries *beyond* the first attempt - three broadcasts. Citing an RFC and
then implementing something adjacent to it is the kind of quiet inaccuracy
that is worse than not citing it.

**The harness's own progress output was misleading.** Only the "scenario
starting" half of each line was flushed; the result was not. Redirected to a
file, stdout is block-buffered, so a run appeared to sit on one scenario for
many minutes and then jump several at once - indistinguishable from a hang,
and a hang is precisely what one goes looking for in that log. It cost real
time during this phase before the cause was spotted.

### The harness bug behind the seven-hour background run

Not a simulator defect, but the most expensive one in this session. The user
reported background tasks running for seven hours. The cause was two harness
runs in flight at once - an orphan from an earlier killed session, plus a new
one - and `run_scenario`'s docstring had *always* warned that concurrent runs
corrupt each other: same per-scenario results directory, same temp scenario
filename. Nothing enforced it.

The failure it produces is thoroughly misleading. The two runs delete each
other's temp scenario, so Java reports "cannot find the file specified" for a
scenario sitting on disk, and the natural reading is a harness path bug. It
cost a full verify to diagnose.

There is now a PID lock: a live holder is refused with an explanatory
message, a stale one is taken over so a killed run cannot wedge the harness
permanently, and the lock is released via `atexit`. Verified all three ways.
`shutil.rmtree` also gained a retry loop - a verify had died mid-run with
`FileNotFoundError` raised from *inside* rmtree, because on Windows a delete
completes only when the last handle closes, so a just-exited JVM is enough to
make a single pass race with itself. The instrument that decides whether a
change shipped should not crash halfway and leave no verdict.

A comment telling a human not to do something is not a safeguard when the
thing doing it is an agent that has forgotten its own earlier background run.

### RFC 2988 finished, not just corrected

The notes file listed the absent exponential RTO backoff as "a feature
addition rather than a correction" and left it out of the batch. On a second
look that framing does not hold up, and both halves went in:

**Backing off the timer (section 5.5).** The congestion window shrank on a
timeout but the retransmission timeout did not move, so a sender kept probing
a link that had genuinely gone away just as hard after the tenth failure as
after the first. Doubling is what converts repeated failure into
exponentially less traffic, and it is the direct partner of the `ssthresh`
floor fixed as item 1 - a student watching only one of the two sees half the
mechanism. Bounded at 60s per section 2.5, floored by the scenario's
configured minimum.

**Karn's algorithm (section 3).** Every acknowledgement fed the round-trip
estimator, including the ones that arrive after a retransmission and cannot
be attributed to a particular transmission. Because `transmit()` resets the
packet's creation time on every send, those samples read *short* - so an
ambiguous ACK pulled the estimate down and shortened the very timeout that
had produced the retransmission. The estimator chased its own tail exactly
when the network was worst. Samples from packets sent more than once are now
discarded, which also means a backed-off RTO holds until there is an
unambiguous measurement to replace it: precisely the pairing the RFC
describes.

**One trap, caught before it shipped.** The first implementation derived
"was retransmitted" from the existing `sent` flag. That flag means
*currently counted as in flight* and is cleared on a timeout and on a
duplicate ACK so the packet can go out again - so a genuine retransmission
almost always arrives with `sent == false`, and the check would have answered
"not retransmitted" for nearly every case it existed to catch. It also
silently added a fifth `setSent(true)` call inside `transmit()`, which would
have changed the two retransmit paths that deliberately leave the flag alone.
Replaced with an independent transmission counter, and the test
`clearing_the_sent_flag_does_not_forget_a_retransmission` exists specifically
to keep anyone from re-deriving it from `sent` later.

Four mutations, four caught: removing the ceiling, swapping the two clamps,
removing the doubling, and deriving Karn's flag from `sent`. The swapped
clamps are caught by exactly one test - the one written for clamp ordering,
which is the kind of thing that is invisible at every value a normal run
reaches.

Final state of the batch: **459 tests across 53 classes, zero failures, zero
skipped.**

### Phase 23 — the diamond operator, proved by bytecode rather than by argument

123 explicit type arguments across 44 files went from
`new ArrayList<JE802HopInfo>()` to `new ArrayList<>()`. Java 7 syntax, so
this is fourteen years of catching up on one idiom, and it is the last
mechanical modernization left in the tree - a re-scan finds zero remaining.

**The verification is the interesting part.** Generic type arguments on a
constructor call are erased, so this change cannot alter bytecode - but
"cannot" is exactly the kind of reasoning that has been wrong before in this
project. Rather than argue it, the compiled output was compared directly:
every `.class` file hashed before the change, the tree rewritten, recompiled,
and the hashes compared.

**144 of 144 class files byte-identical.** No differences, no missing or new
classes. That is a stronger guarantee than the golden master can give - it
shows the JVM will execute precisely the same instructions, rather than that
one particular set of scenarios produced the same numbers - and it costs
seconds instead of half an hour. Worth remembering as a technique: for a
transformation that should be erasure-invariant, bytecode comparison is both
the faster and the more complete check.

The rewriting script is deliberately conservative: it skips anonymous classes
(diamond there needs Java 9 and the surrounding code was not audited for it),
skips occurrences inside comments and string literals by blanking them
positionally first, and only rewrites type arguments immediately followed by
`(`, i.e. genuine constructor calls.

### Phase 24 — a sweep for tests that cannot fail

This project has twice shipped an assertion that could not fail: a
`A || !B || B` disjunction in the Vch priority test, and a narrow-frame
rendering test whose pixel counts were swamped by a block fill. Both passed,
both proved nothing. So the whole suite was swept for the shapes that
produce that.

Three checks, run over all 53 test classes:

- **Tautological assertions** (`assertTrue(true)`, `assertEquals(x, x)`, a
  disjunction with a term and its own negation). One hit,
  `assertEquals(hop, hop)` - which is the reflexivity clause of the `equals`
  contract and belongs there. No action.
- **Multi-term disjunctions inside assertions**, the shape of the Vch bug.
  Zero hits; that pattern is gone from the tree.
- **Test methods containing no assertion at all.** Fifteen hits, thirteen of
  them false positives - they delegate to a helper that asserts, which the
  detector does not follow.

**The two real ones were `JEEventSchedulerTest.queue_event` and
`register_handler`.** Each was three lines: construct a thing, call the
method, end. No assertion of any kind. They would have passed against an
empty implementation of the method they are named after - which, for the
function that puts events into a discrete-event simulator's queue, is the
single outcome worth ruling out.

Both now assert delivery: a recording handler, an event queued for it, the
scheduler run, and the event checked for arrival *and* for arriving at the
time it was queued for. `register_handler` additionally registers a handler
that already registered itself through its constructor, pinning that a second
registration is idempotent rather than duplicating or wiping the slot.

Verified by neutering `queue_event` to drop the event on the floor: both go
red, where before both stayed green.

**The lesson generalises past this codebase.** A test named after the method
it calls reads as covering it. Whether it does is a separate question, and
the cheap way to ask it is to break the method and see if anything notices.

### Phase 25 — two exit codes and a diagnostic

Small, but they are the first thing a person meets when they get something
wrong, and one of them was an inconsistency the codebase had already reasoned
its way out of once.

**A usage error exited 0.** `JE802Starter.main` checked `args.length != 1`,
printed "Argument missing", and `return`ed - and a `return` from `main` exits
zero. The very next method, `parseDocument`, exits non-zero on a missing file
and carries a comment explaining exactly why:

> Exit non-zero: this is a failure, and anything driving the simulator by exit
> code - the golden-master harness, a shell script, CI later - would otherwise
> read a missing scenario file as a completely successful run.

That argument applies word for word to a missing argument. It had been made,
written down, and then not applied one method higher up. Now `System.exit(1)`,
and the message carries an actual usage line and a runnable example - the old
one told a student what was wrong without telling them what to type. Verified
by running it: exit code 1.

**A parse failure could print "Error: null".** The XML catch block reported
`e.getMessage()`, which is null for several exception types, leaving a student
with a malformed scenario and no clue which. Falls back to `toString()`, which
at minimum names the exception class.

Both are unreachable from the golden master by construction - the harness
always passes exactly one argument, and no baselined scenario has malformed
XML - so this is another case where the whole-simulation diff is structurally
blind and reading the code is the only way the defect surfaces.

**Checked and found already correct:** a fatal simulation error does exit
non-zero. `JEmulaFatalException` is unchecked and nothing catches it at
`main`, so it propagates out and the JVM exits 1, which is what the harness
reads to decide a scenario failed.

### Phase 26 — labels stopped being painted over

Found by rendering the timeline previews and *looking* at them, which is the
only way anything in this category gets found: the harness runs every
scenario with `showGui=false`, and the unit tests assert pixels rather than
legibility.

Two defects, both the same cause:

- A NAV line drawn straight through a backoff's `CW (15) 1.060 ms`
  annotation, leaving text with a green line through the middle of it.
- A backoff bar cutting the top line off a frame's label, so `data 512B`
  read as a strikethrough and `DA: 1` / `24 Mb/s` below it were fine.

**The cause is paint order between drawables, not within them.** Both
`JE802Frame` and `JE802Backoff` already separated their label drawing into
their own methods, and the backoff already painted an opaque backing plate
under its text - careful work, all of it defeated by a *different* drawable
painting afterwards. Drawables are drawn in time order, which is right for
shapes (a NAV really does lie across the backoff beneath it) and wrong for
text, which stops being readable the moment anything crosses it.

`JE802GuiTimePanel` now runs two passes: every shape, then every label.
`JE802Drawable` gained a `drawLabels` hook that defaults to no-op for the
purely geometric drawables (`JE802Nav`, `JE802Line`), and `JE802Frame`,
`JE802Backoff` and `JE802Text` moved their text into it. Text uniformly wins,
which is the right precedence - a shape behind a label is still legible as a
shape; a label with a line through it is not legible at all.

Confirmed by re-rendering and comparing the same two crops before and after,
in both themes.

**The characterization tests did their job twice over.** Four rendering tests
went red immediately, because they called `draw()` and expected labels - they
now drive both passes exactly as the panel does, which also makes them
exercise the real sequence rather than an approximation of it.

**And the regression test for this was vacuous on the first attempt.** It
rendered a backoff and the 1ms NAV from the existing `nav()` helper, and
passed just as happily with the paint order collapsed back to the old one.
The reason: at 200px/ms behind an 84px gutter, a 2ms backoff's label sits at
roughly x=484-574 while a 1ms NAV stops at x=284. A test for an overlap
whose two elements never overlap proves nothing. With the NAV lengthened to
2.5ms it fails under the old order and passes under the new one.

That is the third first-draft test this session that could not fail, after
the Vch priority tautology and the gutter test that drew nothing. The habit
that catches them is cheap and worth stating plainly: **after writing a test,
break the thing it is meant to protect and confirm it goes red.**

### Phase 27 — the two defects that were filed as "not worth fixing"

A sweep for comments still describing a defect as open turned up five hits.
Two were history in fixed code and one was a stale line of my own. The other
two were live, and both had been filed as deliberately out of scope.

**The pi-squared precedence bug in the one-metre path loss.** Written
`coeff * 10 * log10(lambda / 4 * Math.PI)`, which Java evaluates as
`(lambda/4) * PI` where Friis needs `lambda / (4*PI)` - off by a factor of
pi^2, about 9.94dB, in the direction that *understates* attenuation. A
station one metre away appeared around 20dB louder than physics allows
(-20.3dB against Friis's -40.2dB).

It sat in the "deliberately NOT on this list" section on the grounds that it
is "only consulted for station separations under 1m, which no scenario has".
That is the identical argument that kept the WEP overhead wrong, and it is
backwards. A path no scenario takes is one the whole-simulation diff can
*never* check - which makes a unit test the only instrument that can reach
it, not a reason to leave the formula wrong.

Fixed by **deleting** the second expression rather than repairing it.
`freeSpacePathLoss_dB` is the same formula with the parenthesisation already
correct, so the one-metre reference now just calls it at `d = 1`. Two copies
of a formula, one of them wrong for years, is the argument against keeping
two copies.

The two tests that pinned the discrepancy said in their own comments that
they would "fail loudly and point straight at the decision" if anyone
corrected it, and that this was "the intended signal, not a nuisance". They
did precisely that. They now assert agreement with Friis across three
attenuation coefficients, and fail again if the old expression is put back.

**The TCP receiver "underflow" was not a bug.** A note claimed that early in
a connection `lastReceived - receiverWindow.length` "underflows negative and
is effectively always false". Neither half holds: `lastReceived` is a
`long`, so nothing underflows - and always-false is the *correct* answer
there, because when fewer than a window's worth of packets have arrived, no
packet can be more than a window behind. The comment was rewritten to say
what the condition is for.

That is the third note in this file to have described correct behaviour as
broken, or broken behaviour with the wrong sign, after item 12's inverted
CTS NAV and item 8's phantom broadcast route. **A defect note is a claim, not
a finding.** Re-derive it before acting - and especially before deciding not
to act, since that decision is the one nobody revisits.

### Phase 28 — documentation that points at nothing, and one confusing loop

**Eight of the plan's own contents links were broken.** Seven predate this
session: their target headings had gained a `— DONE. [collapsed; full detail
in the Log at bottom]` suffix, which changes the generated anchor, and nobody
re-checked the links afterwards. The eighth was mine, from an em-dash in a
title I added. All 28 links now resolve, checked by generating the anchors
the same way a Markdown renderer does and diffing against the headings.

A contents list whose entries silently do nothing is worse than no contents
list: it costs a reader a click to discover the document is not maintained.
Worth automating as a habit - the check is fifteen lines and runs in a
second.

The same check across `README.md`, `GUIDE.md` and the notes found 50 of 53
file references resolving. The three that do not are deliberate: two name the
Ant `build.xml` files in the section describing their retirement, and one is
a DTD path quoted as it appears *inside a scenario file*, where it is correct
relative to the scenario.

**And a loop in `handleBroadcastSent` that re-read its own first element.**
Picking which channel to switch the switchable radio to, it seeded
`switchTo` from element 0 and an index also from 0, so when element 0 *was*
the fixed channel the first iteration re-read the same element and compared
it again. It also walked off the end of the list rather than stopping if
every remaining channel were the fixed one - which cannot happen, but only
because of a `size == 1` early return several lines earlier that was doing
load-bearing work nobody had noticed. Now a plain "first candidate that is
not the fixed channel" loop, which is what it always meant.

### Phase 29 — determinism without paying 9.7% for it

Phase 22 made simulation output stop depending on `HashMap` iteration order
by converting seven maps to `TreeMap`. Correct, and for six of them free. The
seventh was not free, and the note written at the time said so: *measure
before keeping this.*

**The measurement.** `MobComp_assignment04`, three runs each, medians:

| interference maps | median wall time |
| --- | --- |
| `TreeMap` (specified order, O(log n) lookups) | 74.31s |
| `HashMap` (O(1) lookups, order unspecified) | 67.73s |
| `HashMap` + sorted address list | **67.96s** |

`TreeMap` cost **+9.7%**, which is not noise. The reason is exactly where
finding 7 of `performance_findings.md` says the inherent hot path is:
`getNoisePlusInterference_mW` does one lookup per receiver per transmission,
and that lookup went from a hash to a tree descent.

**The design that keeps both.** The maps are `HashMap`s again, and the
iteration order lives beside them in a sorted `rxAddressesAscending` list.
Every iteration in the class goes through that list and never through a key
set; the maps are then free to be the fastest thing available, since nothing
depends on how *they* iterate. **8.5% faster than the TreeMap and within
noise of the plain HashMap** - the order is specified and costs 0.3%.

**Why the obvious alternative does not work.** `LinkedHashMap` looks like the
cheap answer - insertion order, O(1) - and it is wrong here: the receiver set
is assembled as a `HashSet` in `addTransmittingPhy` before it ever reaches
the record, so insertion order is itself unspecified. Sorting is the only
order available that does not rest on an implementation detail.

Both variants iterate ascending by station address, so this is a pure
performance change: byte-identical output, confirmed by a full verify against
the baseline the `TreeMap` version produced.

**A note on the measurement script.** It asserted its own search anchors
before editing, and that assertion fired on the first run - the diamond
operator pass earlier in the session had rewritten
`new TreeMap<Integer, Double>()` to `new TreeMap<>()`. Without the assert the
script would have edited nothing, timed the same build twice, and reported a
confident 0.0% difference. Throwaway measurement code deserves the same
"prove it can fail" discipline as a test, for the same reason: a number that
comes out of a broken harness looks exactly like a number.

### Phase 30 — the verify caught me claiming something was unreachable

The pi-squared path-loss fix in Phase 27 was landed with the claim that it
could not move any baselined number, because `calcPathloss` consults the
one-metre reference "only when two stations are within one metre of each
other, which no scenario puts them". The scenario coordinates were checked -
smallest separation 1.0458m - and the fix shipped.

**The frozen-tree verify came back MISMATCH on `MobComp_assignment04`.**

**The reading error.** The branch is `if (distance > 1.0) ... else`. The
`else` is not "within one metre", it is "one metre or less" - which includes
`distance == 0`, a station's path loss *to itself*, an entry the attenuation
matrix holds for every station. Instrumenting one run counted **796,629**
hits, every one of them at distance 0. The claim in the original note was
wrong for the same overlooked reason, and re-deriving it reproduced the
mistake instead of catching it.

**How it was narrowed, in order:**

1. *Is the run even deterministic now?* Two runs of the same build differed
   in 39 files - which looked alarming for about a minute, until all 39 turned
   out to be `.m` files differing only in the embedded wall-clock timestamp
   the harness already strips. Zero `.csv` differences. Deterministic.
2. *Is it the HashMap/sorted-list change?* A probe compared
   `rxAddressesAscending` against a sorted copy of the map's key set on every
   call: **0 disagreements** over a full run. The iteration order is exactly
   what the `TreeMap` produced.
3. *Bisect.* Reverting the medium to its `TreeMap` form still mismatched -
   so the medium was not the cause. Reverting only the pi-squared fix made
   assignment04 match the baseline **byte-for-byte**, which named the cause
   and simultaneously proved every other post-baseline change inert.

**The decision.** The fix stays. Friis is unambiguous and the old expression
was wrong by 9.94dB, and correcting the baseline was explicitly authorised.
Re-baselined, and the new figures are the corrected ones.

**The caveat that has to travel with it.** The dominant case is not sub-metre
station pairs, it is the self-entry, where "path loss at one metre" is a
placeholder standing in for a zero-metre separation. Neither -20.3dB nor the
correct -40.2dB means anything physical for a station receiving its own
transmission. The formula is now right; whether that entry should exist at
all is a modelling question, newly visible because of this, and recorded
rather than silently decided.

**What generalises.** "Unreachable, therefore safe" is the most dangerous
category of claim in this project - it has now been wrong three times (WEP
was right, this was not, and two defect notes described correct behaviour as
broken). It is also the easiest to check, and the check is not reading the
condition: it is *instrumenting the branch and counting*. Fifteen seconds of
`System.err.println` would have settled this before the fix shipped, instead
of after a full verify. **When the argument for safety is "this never runs",
make it print something and run it.**

### Phase 31 — the last long method, and an Infinity found by trying to test it

`JE802HybridChannelManager.handleBroadcastSent` was the final entry on the
Phase 15 "worth splitting" list, blocked since then on GUIDE section 1.6's
prerequisite: a large stateful class gets characterization tests before it is
decomposed. Those were written first (`JE802HybridChannelManagerTest`, 11
tests), and the split followed - three named jobs, `markBroadcastDoneOn`,
`followBroadcastWithSwitchableRadio` and `startNextQueuedBroadcast`.

**The statement-set diff was weaker evidence than usual and it is worth
saying so.** GUIDE section 4 expects the only differences to be new
signatures, call sites and braces. This diff had more, because three
conditions were inverted into early returns to flatten the nesting - so five
`if`/`else` pairs became guard clauses. Every difference was accounted for by
hand, and no statement from inside any branch moved, which is the property
that actually matters. But an extraction that also inverts conditions is not
the mechanical case the check was designed for, and leaning on it as if it
were would be overclaiming.

**Three tests were written for this method before one of them was worth
keeping.** Recorded because the pattern is the same one that keeps recurring:

1. The first asserted a second broadcast reached the air, comparing usage
   against zero - which the first broadcast had already made non-zero. It
   passed vacuously.
2. Strengthened to compare against the usage already recorded, it failed -
   and the failure was mine, not the code's.
3. Diagnosing that turned up the real reason: **`getChannelUsage` returned
   `Infinity`.**

**The Infinity is a genuine defect, and this is how it was found.** The
method computes a rate as `sizeSum / (interval / 1000)` where `interval` is
now minus the timestamp of the oldest retained usage entry. When the only
usage on a channel was recorded at the current instant, that interval is
zero. It does not stay contained: `broadcast()` computes an RREQ's switching
cost as `(1 - channelUsage) * CHANNEL_SWITCHING_DELAY / 1000`, so an infinite
usage makes the cost `-Infinity` and poisons the MCR metric the routing layer
ranks paths by. Exactly the same shape as the `Infinity` that used to head
every throughput file (item 7), in a different file, found only because a
test asked the method a question at time zero. Now guarded: no elapsed time
means no measurable rate, so it returns 0.

**And the test that remains is a smoke test that says it is one.** With
`getChannelUsage` correctly returning 0 at time zero, the state machine has
no observable output a test can read without driving a real clock - the
queues are private and usage is a rate. Rather than assert a quantity that
cannot move, the test drives all three extracted branches, checks nothing
throws and the manager stays usable, and names the golden master's routing
scenario as where the behavioural verification actually lives. A mutation run
confirms the limit honestly: making `markBroadcastDoneOn` a no-op is **not**
caught by this test. That is recorded rather than papered over.

### Phase 32 — compiler warnings, and one more division by zero

**The build was reporting zero warnings because nothing was asking for
any.** `-Xlint` was never enabled, so "compiles with no warnings" - a line in
GUIDE.md's definition of done - was being satisfied vacuously. Compiling both
trees with `-Xlint:all` turned up four:

- A redundant `(int)` cast on `Math.floorMod(long, int)`, which already
  returns `int`. Mine, from the send-window fix earlier in this session.
- Three fall-through reports in `JETimer`. One is the deliberate
  `active -> idle` case sharing a body, marked with Eclipse's
  `$FALL-THROUGH$` comment, which javac does not understand - now
  `@SuppressWarnings("fallthrough")` with the reason written out, so both
  tools and readers are told the same thing.
- The other two came from `default: break;` branches sitting after a call to
  `error()`, which always throws. They were unreachable twice over: `error()`
  does not return, and `timerstate` has exactly three values, all handled.
  **Deleted rather than suppressed** - dead code that also produced a
  misleading warning is worse than either problem on its own.

`-Xlint:all` is now on in the build, so the claim is checked rather than
assumed. Deliberately without `-Werror`: a future JDK can introduce a warning
category and break a build that was fine, which is a poor trade for a
teaching codebase a student may compile years from now.

**A first attempt at this audit reported 59 redundant casts.** That was
noise - the classpath filter had accidentally excluded every dependency jar
(it matched on the path, which contains `install/engine/lib`, rather than on
the jar names), so the compile failed with 100 errors and its warning output
described a half-resolved program. The real number, once it compiled, was
four. Worth recording as the same trap as everywhere else in this session: a
measurement taken from a broken harness looks exactly like a measurement.

**And one more zero-interval division, found by grep rather than by
accident.** After `JEStatEvalThrp` and `getChannelUsage` both turned out to
divide by an elapsed time that can be zero, the tree was swept for the same
shape. `JE802StatEval` parses `EvaluationInterval_ms` and never checks it: a
zero would divide by zero in `getSampleCount()` and, worse, make evaluation
reschedule itself with `now.plus(interval)` - an event queued at the current
instant, for ever, hanging the run at one timestamp with nothing said. Now
fatal at parse time with a message naming the attribute.

That guard also covers `JE802KmlGeneratorAntenna` and `JE802StationKml`,
which divide by the same interval. `JE802Mobility.interpolate` was checked
and is safe - its `t1 < time && time < t2` guard forces a positive
denominator.

Unlike most reachability claims in this session, grepping the scenarios
settles this one completely: the guard tests a parsed attribute directly, not
a branch over computed state, and every `EvaluationInterval_ms` in the
repository is 200, 500 or 1000.

### Phase 33 — the .kmz that was built and deleted, and a false pass in the harness

**Item 9 was worse than recorded.** The note said Google Earth could not open
the `.kmz` because its ZIP entry names were absolute Windows paths. True, and
beside the point: `createDOM()` called `createKMZArchive()` and then deleted
the result three statements later. Every animated run zipped the KML
document, 70 `.dae` models and 140 textures and threw the archive away. No
results directory and no baseline has ever held a `.kmz`. The deletion is in
the original code, not something the cleanup introduced.

**The repository's own intent settled what to do about it.** The item-9 fix
had sorted the archive entries with a comment saying it was "so the archive
is byte-reproducible" - and sorting for reproducibility only makes sense for
a file that is kept and compared. So the archive is kept, and finished:
entries carry a fixed timestamp via `setTimeLocal` rather than `setTime`,
because ZIP stores MS-DOS timestamps and `setTime(long)` converts through the
default time zone, which would make the same run differ between machines.

Verified rather than asserted, on a headless animated scenario run twice: 22
entries, zero absolute paths or drive letters or backslashes, one distinct
timestamp, `testzip()` clean, and **byte-identical across the two runs**.

**Which exposed a false pass in the harness itself.** `compare_file` read
every result with `read_text(encoding="utf-8", errors="replace")`. That maps
each undecodable byte to U+FFFD, so two *different* binaries collapse to the
same string and compare **equal**. Demonstrated with two twelve-byte files
differing in one byte: the old comparison reported them identical.

This was not new - the baseline has held 100 `.png`, 40 `.jpg` and 70 `.dae`
files all along, every one of them compared as lossy text. It never bit
because those files are copied from `resources/` and never change. Adding a
`.kmz` that is genuinely regenerated each run would have made it matter.

`compare_file` now compares bytes first and only falls back to the line-based
path for diagnostics and for the `.m` timestamp exemption. A file that is
genuinely binary and genuinely different reports as such instead of a
meaningless line diff.

**Worth stating as a principle:** the verification instrument is code, and it
had a bug that made it *quieter* than it should have been. A tool that fails
to report is worse than one that reports badly, because nothing about the
output tells you it happened. This one was found only by asking what the
harness would do with a new kind of file.

### Phase 34 — the harness can now check itself

The golden-master harness decides whether every change in this project
shipped, and it had no tests at all. Phase 33 found a real bug in it - a
false pass on binary files - which is the worst failure an instrument has,
because nothing in its output says it happened.

`python run_harness.py --self-test` now checks seven properties of the
comparison logic: that differing binaries are reported and identical ones are
not, that a `.m` file differing only in its wall-clock timestamp is exempt
while one differing in its data is not, that a differing `.csv` names the
first differing line, and that files appearing or vanishing are reported. It
takes no lock and runs no scenario, so it is safe at any time.

**Proven able to fail, and the first attempt at proving it was wrong.** The
first mutation removed the byte-comparison early return but kept the strict
`decode()`. The self-test went red - via the wrong check. Strict decode
raises on *identical* binaries too, so what failed was "identical binaries
are reported as identical", not the binary-difference check. That would have
supported a false claim: that the suite catches the original bug, when it was
catching a different one.

Mutating faithfully - putting back the actual `errors="replace"`
implementation - fails precisely the check written for it and leaves the
other six green.

**The general lesson, which has now cost time twice in this project:** a
mutation has to reproduce the *original defect*, not merely break something
nearby. A red test proves the suite noticed a change; only a faithful
mutation proves it would have noticed *that* bug.

**And the self-test now runs automatically, before every baseline and every
verify.** Leaving it as a command someone remembers to type would have left
the original gap open: the Phase 33 false pass survived for the life of the
project precisely because a broken instrument reports success and failure
identically, so nobody had a reason to go looking.

It costs a fraction of a second and it aborts the run rather than producing a
verdict. Demonstrated by breaking `compare_file` so that it reported *every*
file as identical - a harness that would print "19 ok, 0 failed" for any
change at all - and confirming it refused to start, naming three failed
checks.

Exit codes, since a script or CI would branch on them: **4** = refused to run
on a broken harness, **1** = `--self-test` found a problem, **0** = clean.
Checked individually, after a first attempt read `head`'s exit code instead
of Python's and reported a reassuring 0.

### A note on the tooling used to make these edits

Four times in this session a shell heredoc silently mangled backslash escapes
in a Python or Java string literal - `	` and `
` arriving as real tabs and
newlines, producing unterminated string literals. Once it left
`run_harness.py` unparseable, i.e. the verification instrument broken, and
that was noticed only because the next command happened to syntax-check it.

The fix that works is boring: write the script to a file and run the file,
rather than piping a heredoc. Recorded here because the failure is
invisible at the point it happens - the edit reports success - and the cost
lands later, somewhere unrelated.

### Phase 35 — four controls the scenario schema requires and nothing reads

Run on one question, asked mechanically rather than by reading: *for every
attribute the scenario XML declares, what reads it?* All 111 DTD-declared
attributes, cross-checked against every string literal in both source trees.
One came back with no reader at all, and following it turned up three more
controls that are inert for other reasons.

**`orthogonalChannelDistance` — `#REQUIRED`, set in all 20 scenario files,
read by nothing.** `crossChannelInterferenceFactor` instead used
`theCoverageRange_m` — a distance in *metres* — as the channel-number
separation scale. With the 50m fourteen scenarios declare, channels 1 and 11
came out **80% interfering**: ten channels apart, treated as nearly the same
channel. A previous pass had recorded the metres/channel-number conflation
and preserved it under the behaviour-preserving rule; what it did not connect
is that the scenario schema already carried the right quantity, in the same
element, required of every author.

**`basic="true"` — `#REQUIRED` on every `<aPhyMode>`, read by nothing.**
`getBasicPhyMode` decides the rate every CTS and ACK goes out at, and it
indexed the mode table by *position* — `get(4)`, `get(2)`, `get(0)` — off
mode-id thresholds. `isBasic()` was parsed, copied by the copy constructor,
printed by `display_status()` and asserted by a test, and never reached the
simulation. Two sources of truth, the authoritative-looking one inert.

They agreed only by coincidence of table layout: all 20 scenarios ship the
same 802.11a table in the same order, where positions 0/2/4 are exactly the
basic entries. Verified across all 20 first, which is why the rewrite moves
no numbers — and proved directly by mutation, below.

**`useBasicModesForCtrl` — the switch that enables all of that — was not in
the DTD.** It appears in no scenario, and since Phase 18 a DTD violation
aborts the run, so adding it made the scenario invalid. The mechanism was
unreachable through the only supported path. The schema *required* every
author to declare a basic-rate set and provided no valid way to make it do
anything. Now declared `#IMPLIED`, which changes no existing scenario.

**`Mbps` and `bit_per_symbol` both state the rate; only one is obeyed.**
Airtime comes from `bit_per_symbol`; `Mbps` is used in exactly one place in
the codebase, the `rate[Mb/s]` column of `phymodes.csv`. Editing `Mbps` alone
relabels the output and changes nothing else — the simulation keeps running
at the old rate and every number stays plausible. The README encourages
students to build scenarios by copying an existing one, which is the direct
path to this mistake. `JE802_11Phy.phyModeTableProblem` now rejects a table
where `bit_per_symbol != Mbps * symbol duration in us`, at load. All 160
mode/symbol pairs in the tree satisfy it, so it rejects nothing that exists.

**One more in the same subsystem, found while checking the first.**
`getNoisePlusInterference_mW` summed neighbouring-channel transmitters at
*full power*, with no cross-channel factor, while its sibling
`totalInterferenceAt` applied it. The same physical quantity — power arriving
at a receiver from elsewhere — with only one of the two applying the
receiver's channel filter. It feeds CCA and the noise floor, so the
overestimate would make a station defer to transmissions on a channel it is
not listening to.

**I predicted this would move nothing, and the verify disagreed — again.**
Every scenario sets `channelSwitchingEnabled="false"` and gives every station
`dot11CurrentChannelNumber="6"`, from which it appears to follow that no
transmission ever happens on another channel and every neighbouring-channel
list is empty. It does not follow.
`JE802HybridChannelManager.broadcastIPPacketAll` sends route discovery across
*every declared channel*, precisely so discovery is not confined to the
sender's own — so `HelloWorld_FourStations_routing`, the one scenario with
`routingEnabled="true"`, genuinely has traffic on channels 1 and 11. Under
the metres scale those interfered with channel 6 at 90%.

This is the third time in this project that a "provably cannot move a
number" argument was built by reading configuration rather than measuring
execution, and the third time the verify was the thing that caught it. The
station *channel assignments* were checked; what transmits on which channel
was not.

**Attributed by reverting each edit independently** and rerunning that one
scenario: both reverted reproduces the baseline exactly, the scale change
alone produces the 23 differences, and the missing-factor fix alone moves
nothing (it is genuinely latent). So one scenario's numbers move, and the
baseline was regenerated for it.

**The correction does not depend on reading the attribute's intent
precisely.** Does `orthogonalChannelDistance` mean "channels this far apart
or more are orthogonal" (1, as every scenario declares) or the real 802.11
adjacent-channel overlap width (5, since 1/6/11 is the non-overlapping
2.4GHz set)? Every scenario declares exactly those three channels, five
apart, so both readings give the same answer — no interference — and only
the metres scale disagreed. Pinned by a test.

**Covering what the golden master cannot see.** The formula test next door
could not see the scale fix either: it exercises the arithmetic, and what
changed is which number the caller feeds it. `JEWirelessMediumChannelTest`
builds a medium from XML and asks it which channels it thinks interfere —
the only instrument that covers this. Reverting the caller turns two of its
three tests red.

**And a print-and-continue that survived the earlier sweep.**
`JE802TrafficGen.initFromXml` ended its type dispatch with a bare
`System.err.println("Undefined traffic type" + typeStr)` — no separating
space — leaving `type` at `null`. With a positive load the first
`switch (this.type)` throws `NullPointerException`, and the switch's own
`default:` cannot catch it, since switching on a null enum throws before any
case is considered; with a zero load the guard below rewrites `type` to
`disabled` and the station silently generates no traffic while the run
completes. Now fatal, and the DTD enumerates the five valid values so a typo
is caught at parse time with a line and column instead.

**Mutations.** Each new test was run against the defect it prevents, not
against a nearby break:

| mutation | red | stayed green |
|---|---|---|
| `basicModeFor` back to positional indexing | reordering, different-basic-set, short-table | **the whole 802.11a mapping** — the proof no numbers moved |
| caller back to the metres scale | both medium-construction tests | the arithmetic tests, correctly |
| `phyModeTableProblem` stops checking bits/symbol | all four rejection tests | — |
| CTS NAV 12us short (the shipped defect) | the same-instant invariant, and three more | — |

### Phase 36 — the NAV convention, written down where it is defined

`PLCPHeaderDuration` was preamble + header (16us + 4us = 20us), not the
header alone, and nothing at the definition said so — while the getter beside
it is `getPLCPHeaderWithoutServiceField()`, a name that does say what it
excludes, which makes the silent one read as its complement.

This project has already shipped one NAV bug from misreading exactly this
convention: the CTS, 12us short, item 12, first written down with the sign
backwards. The convention *was* documented — in `ctsNavDuration`'s javadoc,
in a different class in a different layer. Renamed to
`PLCPPreambleAndHeaderDuration` at the field, the getter and the two NAV
helper parameters that carried the same misleading name, and documented at
the definition, where the next person looking at a `.minus(...)` will be.

The DATA frame's NAV was the only one of four still inline in
`event_MPDUDeliv_req` while the other three were extracted, and so the only
one nothing tested — despite being the sole thing that tells a station which
heard the DATA but missed the RTS/CTS that an ACK is still to come. Extracted
as `dataNavDuration`.

The test that matters is neither of those. **Every NAV in an exchange must
expire at the same absolute instant: the end of the ACK.** Each existing test
checked one formula against its own hand-computed literal, so a change to the
convention could have updated them one at a time and left the chain
internally inconsistent with all of them green. The invariant cannot be
satisfied piecemeal, and it catches the 12us CTS with the right sign — it
expired *during* the ACK, not after it.

### Phase 37 — the first error a student ever sees

`MobComp_assignment08.xml` ships pointing at `NameOfAlgorithm="MYALG"`, a
class the student is assigned to write. So the missing-algorithm error is,
for a good fraction of the course, the first output Jemula produces — and it
ended "Check NameOfAlgorithm in the scenario XML", sending the reader to edit
the one file the assignment does not want them to touch.

It now names the fully qualified class the loader looked for, the path to
create, the base class to extend and the constructor signature it needs, and
offers writing the class *before* renaming it. Six tests pin those, including
the ordering — presence alone is not the property that matters here.

### Phase 38 — what 20 scenarios actually execute

A reachability sweep: every scenario run under `-Xlog:class+load`, and the
loaded set crossed against the source tree. Not a proxy — a class that never
loads cannot have run.

82 of 108 production classes are loaded by at least one scenario. Of the 26
that never load: nine GUI classes (the harness forces `showGui=false`; they
have unit tests), four plot classes, ten student-facing example algorithms —
all expected. Three are not:

- **`JE802FixedChannelManager`** (124 lines) implements `JE802IChannelManager`
  and is documented as "the baseline that `JE802HybridChannelManager` is
  measured against". `JE802RouteManager` hardcodes
  `new JE802HybridChannelManager(...)`. There is no way to select the baseline.
- **`JE802TxtTraceParser`** implements `JE802TraceParser` for a
  `lat:/lon:/alt:/time:/accuracy:` format. `JE802Mobility` hardcodes
  `new JE802MobilitySimTraceParser(...)`, and the bundled traces are in that
  other format. Nothing can reach it.
- **`JE802MCRHopRecord`** is used only on the `multiChannelPathMetricEnabled`
  path, which is `false` in all 20 scenarios.

Three interfaces, two implementations each, the choice hardcoded and the
alternative unreachable — plus, from Phase 35, a fourth mechanism whose
switch was missing from the schema. Together with the commented-out
queue-drain in `JE802RouteManager.handleEmptyQueueInd` (which is what
`channelSwitchingEnabled` would need in order to release packets the hybrid
manager is holding), the multi-channel feature is not finished rather than
merely unused. Recorded, not acted on: finishing it or marking it
experimental is a product decision.

### Phase 39 — the event bus is a configuration surface too

Phase 35 asked what reads each scenario attribute. The same question applies
to any string-keyed seam, and Jemula's event bus is the biggest one in the
tree: 56 names constructed as `new JEEvent("...")`, dispatched by
`eventName.equals("...")` chains, with nothing making the two sides agree.

Cross-checking them found a broken four-link chain in the PHY-rate signalling
path - two unreachable MLME branches forwarding two events nothing handles, at
a destination the model does not represent, plus a dispatch guard
(`equals("undefinded")` behind `contains("MLME")`) that is false by
construction. Full detail in `notes/correctness-defects-and-fixes.md`.

Deleted rather than completed, for the same reason the multi-channel
alternatives were: an API that looks like the extension point and aborts the
run one hop later costs more than it offers. What replaced it is a sentence in
`JE802_11Mlme`'s javadoc saying how rate changes actually work.

`architecture/JEEventNameConsistencyTest` now enforces the invariant, with the
vacuity guard this project has learned to write first. Mutation: restoring the
deleted MLME branch turns it red and names `increase_phy_mode`.

**A note on that mutation.** The first run reported "not caught" and it was
wrong - the check grepped stdout for a marker while passing `--quiet` to
Gradle, which suppressed exactly that output. Same shape as the earlier
pipeline that read `head`'s exit code instead of Python's: the measurement was
broken, not the thing being measured. Re-run with output, the test fails with
`failures=1` and names the event. **When a mutation reports "not caught",
suspect the harness before concluding the test is weak.**

### Phase 40 — looking at the pictures

The timeline previews exist so a person can make the judgements no assertion
makes. Two problems turned up on actually opening them.

**The zoomed-out preview was 97% empty background.** It rendered the same
2.75ms scene as the detail previews but at 15 px/ms, where the canvas covers
80ms - so every element sat in the leftmost 41 of 1200 pixels. The file's
stated purpose is the state "where 'readable when zoomed out' complaints come
from", and a nearly-blank canvas looks fine however badly the renderer handles
density. It could not have shown the problem it exists to show.

The exchange is now repeated across the full visible axis, so the zoomed-out
preview is a full canvas of small crowded elements. The dark and light
previews still render the single cycle and are byte-for-byte unchanged - they
are reviewed for detail at a zoom where every label is drawn, and filling them
would defeat that purpose exactly as emptying the other one did.

**A comment that advised against a fix already applied.**
`JE802Backoff.drawLabel` documented its backing plate as protecting only
against what was drawn earlier, said a NAV starting later would still cross
the text, and concluded that "changing global paint order is a larger change
than a crossed label justifies" - explicitly telling the next reader not to
assume the plate does more than it does.

`JE802GuiTimePanel.drawVisibleDrawables` has since been made two-pass: every
shape, then every label. No shape can land on any label whatever its start
time. The comment described a limitation that no longer existed and steered
readers away from the change that had removed it. Rewritten to say what the
plate does now (repaint a known background so the text reads against a
predictable colour rather than against a frame block), what was corrected, and
the one thing it still cannot do - protect against another *label*, since
labels do paint in time order within the second pass.

Stale comments are worse here than absent ones for the same reason a
`#REQUIRED` attribute nobody reads is worse than an absent one (Phase 35): the
reader takes it as current and acts on it.

### Phase 41 — two sweeps that came back clean, and both were worth running

Not every check finds something, and a check that finds nothing is only
useful if you can say what it ruled out.

**Delay histograms: 70 series, 0 mismatches.** Every emitted `BinWidth[ms]`
and bin count matches the histogram its scenario configured.

The first attempt reported **38 mismatches** and every one was an artefact.
`HistogramMax_ms` and `HistogramNumOfBins` live on *two* elements:
`<JE802StatEval>` configures the aggregate series (`total_delay`,
`delay_AC*`), and each `<JE802TrafficGen>` configures its own per-flow series
- typically `60`/`600` against the aggregate's `100`/`100`. The check took the
first match in the file and compared every output against it. Re-run against
the right config per file, the answer is zero.

That is the second heuristic sweep in as many phases to produce candidates
that dissolved on inspection (the other: three of four "unread field"
candidates turned out to be read through getters). The rule written in
Phase 39 earned itself twice over - **a sweep produces candidates, never
verdicts** - and the cost of forgetting it would have been a confident report
of 38 defects that do not exist.

**MATLAB output: 495 `.m` files, 160,926 data rows, 0 structural problems.**
Every file is a valid `name = [ ... ];` assignment with a MATLAB-legal
identifier, balanced brackets, a rectangular matrix, and every token parseable
as a number. Worth checking because these are what a student loads into
MATLAB or Octave, and a ragged matrix or a stray token fails at their end with
an error that says nothing about which run produced it.

### Phase 42 — the six open decisions, taken

All six open decisions were handed back with "decide what makes sense in the
context of the app". The full reasoning is in
`notes/correctness-defects-and-fixes.md`; what belongs here is the shape of
the answer, because one principle produced three different verdicts.

**The principle**, arrived at separately four times already in this project: a
scenario that cannot be simulated as written must fail, not produce plausible
numbers for a different configuration. So the question was never "is this
feature missing?" but "is this a simplification the model is entitled to, or a
configuration the scenario asserts and the simulator ignores?"

**Made honest (fragmentation, TXOP).** `dot11FragmentationThreshold="512"`
against 1500-byte frames asserts three-fragment bursts that never happened;
`dot11EDCATXOPLimit="3008"` asserts a 3ms hold on the medium that never
happened. All 20 scenarios now declare 802.11's "off" values - 2346 and 0 -
and `fragmentationProblem`/`txopProblem` reject anything else at load. Both
halves are load-bearing. Nine tests, including the boundary.

No numbers moved, and the check that established it needed correcting first.
Checksums of all 1266 baseline files flagged 514 as changed - 19 scenario
copies plus **every one of the 495 `.m` files**. A raw checksum is the wrong
instrument there: Jemula stamps a wall clock into each `.m` header and after
its closing `];`, which is exactly why `compare_file` strips those lines.
Running one scenario twice with nothing changed settled it - **0 `.csv`
differed, 15 `.m` differed, every differing line a timestamp**. The `.csv`
files carry the same data without the timestamp, and not one of them moved.

**Reversed mid-decision (the MSDU lifetimes).** These were about to get the
same treatment until the obvious question was asked: at 1000ms, would the
lifetime ever bind? **The largest delay in the baselines is 1134.9ms.** It
would. One scenario's delay tail contains a frame a conforming station would
have discarded, so a cosmetically honest value would have hidden a real
distortion behind an honest-looking number. Verdict: implement it, as scoped
work - and the machinery is already there unused
(`JE802_Mpdu.getLastArrivalTime`, the discard counter, the discard event).

**Left alone (basic rates, the single RNG, mesh-route input, multi-channel,
JaCoCo).** Each for a stated reason; the one worth repeating is mesh routes,
which looks inconsistent and is not. Declining to make it reachable is the
same principle as the two fixes above: it is the input path to a subsystem
already marked unfinished, and opening it would invite the silent wrong answer
being removed everywhere else.

**The lesson worth carrying.** "Missing feature" is not one category. A model
may legitimately not fragment; it may not legitimately claim to fragment at
512 bytes and then not. Separating the two took one measurement per case, and
in one of three cases the measurement reversed the answer.

### Phase 43 — dot11EDCAMSDULifetime, built

Phase 42 split six decisions three ways and left exactly one saying *build
this*. Built. Full detail in `notes/correctness-defects-and-fixes.md`.

Frames now leave a transmit queue by expiry as well as by transmission:
`JE802_11TransmitQueue` carries each frame's enqueue instant, `removeExpired`
returns the expired prefix, and `discardExpiredFrames` counts and reports each
one through the path a retry-limit discard already used.

**The result is the interesting part.** In `MobComp_assignment07`, 16,601
frames expire and **one** fewer packet is delivered, while the longest delay
falls from 1134.9 ms to 990.1 ms - below the configured limit. The queue is
saturated, so discarding a stale frame frees a slot a fresh one immediately
takes: an MSDU lifetime changes *which* frames are dropped, not *how many* get
through. It bounds latency and does not buy throughput, and the numbers say so
precisely.

`assignment01` and `assignment04` expire nothing, which is the check rather
than an absence - their measured queue residency peaks at 839 ms and 122 ms,
both under the limit.

**Three things were checked before any code was written**, each of which would
have been a defect: that a prefix scan is complete (strict FIFO, clock never
goes backwards, `discardQueue` never re-inserts); that the discard must report
`queueFull=false` or `handleMsduDiscardedInd` swallows it before the layer
above hears; and that the loop must not use the inherited `parameterlist`
field, which is aliased to the delivered event's payload.

Three mutations, each restoring a specific defect - expiry disabled, the
boundary slipped to `>=`, the zero-lifetime guard removed - redden four, one
and one test respectively. The boundary mutation reddening exactly one test is
the property worth having: each test pins its own claim.

