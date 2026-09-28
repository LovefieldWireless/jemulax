# Jemula Modernization — Guide

This document is the constitution for the Jemula modernization project. It does not
change. Read it in full before resuming work from `PLAN.md`. If a decision below
turns out to be wrong, fix it here first, then continue — do not silently drift.

## 0. What this project is

Jemula is a Java discrete-event Wi-Fi (802.11) simulator used to teach ETH Zurich's
Wireless Networking and Mobile Computing course. It lives (upstream) as two
Bitbucket repos, `jemula` (the DES kernel, ~2.9k LOC) and `jemula802` (the 802.11
PHY/MAC/algorithm engine, ~16.6k LOC), glued together by relative-path Ant builds.
Students never read the Java — they run scenarios from Jupyter notebooks and read
CSV/plot output — except for one hand-edited algorithm file in a competition
assignment, and the live Swing GUI some scenarios pop up.

The mandate, in the user's own words: **"code is fully revamped, clean, optimized,
corrected and redone so it's a super modern solid base to build upon."** This is a
multi-session, multi-month-scale effort by design, not a single sitting.

## 1. Non-negotiable rules

1. **Behavior-preserving unless explicitly told otherwise.** Every refactor,
   cleanup, or optimization must produce numerically identical simulation output
   to the pre-change baseline, verified by the golden-master harness
   (`_project/golden_master/`). "Corrected" only applies where the golden master
   or a restored/new test *proves* the current behavior is a bug, not a guess.

   **The exception was taken once, on 2026-09-13.** The user instructed:
   *"if there are logic flaws, fix them. make it fully correct and working,
   clean and nice. if the baseline is false, then correct it!"* Thirteen
   defects parked in `notes/correctness-defects-and-fixes.md`, three found
   while fixing them, and the `HashMap`-iteration-order determinism risk were
   fixed in one batch, and the baseline was regenerated once. See Phase 22 in
   `PLAN.md`.

   That instruction covered **that batch**. It is not a standing licence: a
   later cleanup still has to be behaviour-preserving, and a newly found
   defect goes back into the notes file for a decision rather than being
   fixed silently. What the batch establishes is the *procedure* - fix, prove
   with tests, re-baseline once, record what moved and why, in that order.

   **Three lessons from it, worth more than the fixes:**
   - *Two of the parked items were written down with the wrong conclusion*,
     both after a pass that had "verified against the source". One had its
     sign backwards and had been deprioritised because of it. Re-derive a
     claim before acting on it, especially one that justifies inaction.
   - *An unexercised path cannot be verified by a whole-simulation diff, but
     it can be verified by a unit test.* The WEP overhead sat wrong for years
     behind the reasoning "no scenario enables it, so a fix can't be
     checked". That is an argument for a different instrument, not for
     leaving a known-wrong constant in place.
   - *A test that pins known-wrong behaviour must say so and predict its own
     death.* Four did, in three files. All four went red exactly when
     intended, and each carried the reasoning needed to update it. A passing
     test asserting `Infinity` with nothing beside it reads as intent.
2. **Nothing ships unverified.** Before any change is considered done: it compiles,
   the full test suite passes, and the golden-master diff is clean (or the diff is
   the deliberate, documented fix of a confirmed bug).
3. **No CI/GitHub Actions yet.** The user does not want this wired up until the
   project has a settled GitHub home. Tests must be runnable locally
   (`./gradlew test` or equivalent) — that's the bar for now. Revisit this rule
   once told the repo has a GitHub home.
4. **Docker/devcontainer must be free and easy.** No paid services, no cloud
   dependency required to use it locally. A student with Docker Desktop (or
   GitHub Codespaces, optionally, for free via the same devcontainer.json) gets a
   working environment with zero JDK/Ant/Gradle install. Do not require
   Google Earth Pro inside the container — it's proprietary and doesn't
   containerize; point users to Google Earth Web (browser, no install) for KML
   viewing instead.
   **Deprioritized 2026-09-08 by the user**: this machine's Docker Desktop has
   a broken WSL2 backend (`HCS/ERROR_FILE_NOT_FOUND` on `wsl.exe --import`)
   needing admin-level fixes outside what this project or an unprivileged
   shell can do. User said to skip it for now and keep going on everything
   else — Phase 4 is on hold, not blocking, revisit later.
5. **UI: only add and modernize, never remove.** Existing GUI capabilities
   (packet timeline, backoff/NAV display, Google Earth animation) are enhanced or
   given a modern equivalent alongside the old one — not deleted, not collapsed
   into vaguer "info/detail" panels. If a new visualization is added, the old one
   still works until the user says otherwise. UI work is explicitly lower
   priority than the core code cleanup — sequence it after Phase 2 (see PLAN.md).
   **Sharpened 2026-09-08 by the user** — two concrete pain points for Phase 5
   (not before): (a) navigation is keyboard-only and undiscoverable (scroll
   via `<`/`Y`, zoom via `I`/`O`/`+`/`-`, single-letter toggles `F`/`B`/`N`/`C`
   for packet/backoff/NAV/channel views) — add mouse-driven navigation
   (wheel-zoom, click-drag pan, visible toggle buttons/legend) alongside the
   existing shortcuts, don't remove them. (b) station/algorithm properties
   should be visible live as they change during a run (e.g. an algorithm's
   `compute()` adjusting PHY mode/CW/tx power), not just as static end-state.
6. **Real code quality, not clever code.** "Optimized" does not mean dense
   one-liners. Target: short, well-named functions, one clear responsibility per
   class/method, no line beyond ~120 chars, real Javadoc on public APIs
   explaining *why* not *what*, magic numbers named as constants, duplicated
   logic (e.g. the near-identical Bss1/Bss2/Bss3 AccessPoint/Station algorithm
   classes) consolidated where it doesn't obscure the pedagogical intent of
   files students read.
   **Added 2026-09-08, after Module 2** (`layer2_80211Mac`): structural splits
   ("break this God class into collaborators," "replace this string-dispatch
   chain with an enum/map") are NOT automatically safe just because they look
   mechanical — they're gated by how deeply coupled the shared state is and
   how fine-grained the test safety net is. This codebase's only safety net
   for `jemula802`'s MAC/PHY classes is whole-simulation golden-master output
   across 19 scenarios, not per-branch unit tests. Before doing a structural
   split anywhere in Phase 2: (a) read the whole file first, don't split
   from a summary or a plan written before reading it; (b) if most methods
   read/write the same handful of fields as one coherent state machine, a
   split would just move that coupling across new class boundaries, not
   reduce it — treat that as a sign to defer the split, not force it; (c)
   get an independent Explore-agent review before committing to a big
   structural change either way, the way Module 2's decision was
   cross-checked. Default to mechanical, provably-safe cleanup (dead code,
   empty branches, Javadoc, obvious duplication) instead, and note the
   deferred structural work explicitly in PLAN.md rather than silently
   skipping it. Real decomposition of a class like this should wait until
   characterization tests exist for its key branches — that's a
   prerequisite, not a "nice to have," and applies to every future module
   with this same risk profile (large, stateful MAC/PHY/algorithm classes),
   not just the one that surfaced it.
7. **Don't touch upstream remotes.** `jemula` and `jemula802` are cloned from
   Lovefield Wireless's Bitbucket. We do not push there. This local checkout is
   the new base going forward; commit locally as normal, but pushing anywhere
   (a new GitHub remote included) requires the user's explicit go-ahead.
8. **Structural call already made:** unify `jemula` + `jemula802` into a single
   Gradle multi-module project (`:kernel`, `:engine`) as the new home, replacing
   the two-separate-repos-glued-by-relative-Ant-paths setup. Original repos stay
   on disk as reference/rollback until the new structure is proven equivalent.
9. **Ant → Gradle.** Dependency jars currently committed into `lib/` get resolved
   from Maven Central instead — this is also *why* stale test dependencies
   silently rotted and got deleted in 2023 (see `_project/notes/`).
10. **Every "done" claim gets challenged.** Before marking any topic complete in
    `PLAN.md`, run it past a fresh adversarial subagent whose only job is to find
    what's incomplete, inconsistent, or lower-quality than it should be. Fix or
    consciously defer what it finds (write down the deferral, don't just drop it).

## 2. Process — how PLAN.md is used

`PLAN.md` is a living document with two states per topic:
- **Expanded** (current topic, or one being drilled into): full detail, subtasks,
  open questions, findings, in-progress notes.
- **Collapsed** (finished topic): one line — a header and a done-marker — plus a
  pointer to where the detail went (a note in `_project/notes/<topic>.md` if
  worth preserving).

Only the *current* topic (and anything blocking it) should ever be expanded at
once. When a topic finishes: verify it (rule 10), collapse it in `PLAN.md` to one
line, move to the next topic, expand that one. This keeps `PLAN.md` short and
exactly reflects where the project stands at any point in time — reading it top
to bottom should make the current state legible in under a minute.

When a topic turns out to need more depth than fits inline, split it into
numbered sub-steps in place (1.1, 1.2, ...) and drill into whichever sub-step is
current, same expand/collapse rule applying recursively.

## 3. How subagents get used

- **Analysis / research subagents** (`Explore`, `general-purpose`) — dispatched
  before starting a non-trivial topic, to inventory the relevant files, find
  prior art/best practice, and surface risks. Run in background where possible
  so work continues in parallel. Findings get folded into the expanded PLAN.md
  section for that topic before execution starts.
- **Execution** happens directly (Read/Edit/Write/Bash), not delegated —
  refactors need continuity of judgment across files that a fresh subagent
  wouldn't have. Subagents are for *breadth* (reading/searching a lot of code
  fast) and *independent judgment* (critique), not for writing the final diff.
- **Adversarial review subagents** — spawned at the end of every topic, prompted
  specifically to argue against "this is done." Told to check: missed files,
  inconsistent style with the rest of the module, golden-master coverage gaps,
  Javadoc quality, whether a "quick fix" quietly changed behavior. Their findings
  either get fixed immediately or logged as an explicit deferral in `PLAN.md`.
- Never run two agents editing the same files concurrently. Analysis/critique
  agents are read-only by instruction.

## 3.5 Running the simulator ad-hoc (outside the harness)

**Every ad-hoc engine run must be bounded.** `run_harness.py` already passes
`timeout=900` per scenario, so a verify cannot hang. A hand-run
`build/install/engine/bin/engine <scenario>` has no such guard, and two
things will hang it forever:

1. **A scenario with `showGui="true"`** — AWT starts a non-daemon thread, so
   the JVM never exits after "All done". Do not go by the examples named
   here; *check the file*, because the list is longer than it looks:

   ```bash
   grep -o 'showGui="[^"]*"' <scenario.xml>          # one scenario
   grep -rl 'showGui="true"' jemula802/scenarios     # all of them
   ```

   A later session hit this on `HelloWorld_FourStations.xml` after reading
   this very rule, because the rule named `HelloWorld_TwoStations.xml` and
   the similar name read as "already checked". Either grep it, or pass
   `-Djava.awt.headless=true`.
2. **An unbounded waiter.** `until grep -q DONE file; do sleep N; done` spins
   forever if the thing it waits on never finishes — which is exactly what
   happens when combined with (1).

So: run ad-hoc simulations in the foreground with an explicit timeout, or
background them only with a hard deadline.

**A timeout on the command does not guarantee the JVM died.** `timeout 300
java ...` returning 124 means the *wrapper* gave up; on Windows the Java
child is not in a job object and routinely survives it. So **always check
afterwards**, and kill by command line rather than by name so the Gradle
daemon is left alone:

```powershell
Get-CimInstance Win32_Process -Filter "Name='java.exe'" |
  Where-Object { $_.CommandLine -like '*JE802Starter*' } |
  ForEach-Object { Stop-Process -Id $_.ProcessId -Force }
```

This rule exists because a debugging session left engine runs alive for seven
hours, and the follow-up about verifying the kill exists because a later one
hit the same hang while believing `timeout` had handled it.

## 4. Definition of done (per file / module)

A file is "done" when all of the following hold:
- [ ] Compiles under the new Gradle build with no warnings introduced.
- [ ] Golden-master diff clean for every scenario that exercises this file.
- [ ] No method > ~60 lines without a documented reason; no line > ~120 chars.
- [ ] No dead code, no commented-out blocks, no unused imports/fields.
- [ ] Public classes/methods have Javadoc explaining intent, not restating the
      signature.
- [ ] Naming is consistent with the rest of the module (fixed where it wasn't).
- [ ] Direct `System.exit()` calls replaced with exceptions where testability
      allows it, *unless* the call is intentionally a hard simulation-abort the
      grading scripts depend on (check before changing).
- [ ] A mechanical extraction (splitting a long method into named pieces)
      is checked by **diffing the statement sets**, not by reading the diff.
      Take the original method's body from `git show HEAD:<file>`, take the
      new method plus everything extracted out of it, strip comments and
      blank lines, and compare as multisets. The only difference should be
      the new signatures, the call sites, and their braces.

      This is worth the two minutes because the failure mode of these
      transformations is *statements silently moving between branches*, which
      compiles cleanly, passes unit tests, and is invisible in a diff that is
      mostly indentation changes. Reading the diff proves nothing; this
      proves something. It has been used on every extraction from Phase 15
      on, and settled one case where a nested `} else {` looked like a
      dropped top-level branch.

      **Snapshot the file immediately before the edit — do not compare
      against `HEAD`** unless the file is otherwise untouched since. On
      `JEWirelessMedium` the HEAD comparison drowned the real signal in this
      session's earlier changes to the same file (`Vector`→`List`, the
      attenuation matrix), producing a dozen spurious "lost" lines that each
      had to be matched by hand against its replacement. `cp` the file to the
      scratchpad first; it costs nothing and keeps the diff to exactly what
      the extraction did.
- [ ] No `printStackTrace()` in a catch block. As of Phase 14 there are zero
      in either source tree, so this is an invariant to hold, not a goal to
      work towards. The pattern's failure mode is specific and bad: the run
      continues in whatever broken state the exception left it in and
      produces a full, plausible-looking set of results, with the trace
      scrolled off the top of the console. Use `error(msg, cause)` to abort,
      or catch a narrow type and say in a comment why continuing is correct
      (`JE802Gui`'s look-and-feel fallback is the one legitimate case).
- [ ] Covered by at least one test that **has been proven** to fail if its
      core logic breaks — not merely one that exercises it.

      **The mutation must reproduce the original defect, not merely break
      something nearby.** This has cost time twice. Restoring a bug
      *approximately* — same area, different mechanism — can turn a test red
      through an unrelated path, which looks like proof and is not: it
      establishes that the suite noticed *a* change, not that it would have
      noticed *that* bug. When re-introducing a fixed defect, put back the
      original expression, not a paraphrase of it.

      This is the difference between a test and a passing test. Break the
      logic on purpose, watch the test go red, put it back. Three tests
      written *this project* satisfied every other box here and caught
      nothing: one compared pixel counts where the signal was swamped by a
      large constant; one was set up outside the code path it was written
      for, so its own "sanity check" passed on unrelated output; and one
      asserted that two elements did not overlap, using two elements that
      never overlapped in the first place — at that zoom the label sat at
      x≈484 and the line it was supposed to collide with stopped at x=284.
      All three were found by running the mutation, not by review. They read
      perfectly well; that is the point.

      **A test for an interaction must first be checked to produce the
      interaction.** Assert the setup, not just the outcome — if the test
      says "A must not overwrite B", something in it should fail loudly when
      A and B are not even in the same place.

      Also check the mutation is caught by the *right* test and not by
      half the suite: a mutation that reddens everything tells you nothing
      about what any individual test is pinning.
- [ ] **A path no scenario reaches is a reason to write a unit test, not a
      reason to leave it wrong.** Two defects survived for years behind the
      reasoning "no scenario exercises this, so the change cannot be verified
      against the golden master": the WEP frame overhead (8 bytes written as
      `8 * 32`) and the π² precedence bug in the one-metre path loss (which
      understated attenuation by ~20dB). Both arguments are backwards. A
      whole-simulation diff is structurally blind to code no simulation runs,
      which makes a unit test the *only* instrument that can reach it. Both
      were static, pure functions — each took minutes to test once someone
      stopped treating unreachability as an exemption.

      **But "unreachable" is a measurement, not a reading.** The corollary
      looks obvious — provably unreachable means provably unable to move a
      baseline — and the trap is in the word *provably*. The π² path-loss fix
      shipped with exactly that justification, derived by reading
      `if (distance > 1.0) … else` as "only fires for stations within one
      metre" and checking the scenario coordinates (smallest separation
      1.0458m). The `else` also catches `distance == 0`: a station's path loss
      to *itself*, held for every station. A probe counted **796,629** hits in
      one run. The verify caught it; the reading had not.

      So: when the argument for a change being safe is "this code never runs",
      do not settle it by reading the condition. Put a `System.err.println` in
      the branch, run one scenario, and count. It costs fifteen seconds and it
      is the difference between a claim and a fact. `grep`ping the scenarios
      is a useful first filter and is not sufficient — it tells you about the
      inputs, not about which branches those inputs reach.

- [ ] **For every knob the configuration exposes, ask what reads it — and
      check mechanically, not by memory.** A scenario DTD is an inventory:
      extract every declared attribute, grep both source trees for the
      string, and look at what comes back empty. That sweep found
      `orthogonalChannelDistance` — `#REQUIRED` of every scenario, set by
      every scenario, read by nothing — while the formula that needed it was
      using `theCoverageRange_m`, *a distance in metres*, as a channel-number
      separation. The right value was sitting in the same XML element the
      whole time, and correcting it moved a published baseline.

      Three more controls in the same sweep were inert for adjacent reasons,
      and each shape is worth recognising on sight:

      - **a flag that is parsed, stored, printed and never consulted**
        (`basic="true"`, while `getBasicPhyMode` indexed the table by
        position instead) — two sources of truth, the authoritative-looking
        one dead;
      - **a switch the schema forbids** (`useBasicModesForCtrl` was not in
        the DTD, and a DTD violation aborts the run), so the feature could
        not be turned on through any supported path;
      - **the same quantity declared twice with only one obeyed** (`Mbps`
        and `bit_per_symbol`; airtime follows the second, the results label
        follows the first, so editing one relabels the output and changes
        nothing).

      **A `#REQUIRED` attribute nobody reads is worse than an absent one.**
      It makes every scenario author state something the simulator ignores,
      and it reads to the next person as the control that governs the
      behaviour. Either wire it up or take it out of the schema.

      **Ask it of the value, not only of the name.** A sweep that matches
      declared names against string literals in the source finds controls that
      are *never parsed*; it passes anything that is parsed and then ignored.
      `dot11EDCATXOPLimit` is `#REQUIRED`, set by all 339 `<MIB802.11e>`
      elements in the tree, parsed, and exposed by a getter and setter - and
      no logic reads it, so this simulator models no TXOP bursting at all.
      Every visible sign says the control works. Follow the field to a use, or
      the check does not mean what you think.

      It surfaced from a different sweep - public methods with no caller -
      which flagged `setDot11EDCATXOPLimit` beside three sibling setters that
      turned out to be genuinely live student-facing API. **Two sweeps
      disagreeing about the same cluster is the signal**: work out which of
      the group are real before deleting or dismissing any of them.

      **The scenario schema is not the only such surface.** Any seam where
      one side writes a string and the other side matches it has the same
      property, and the event bus is the biggest one here: 56 names built as
      `new JEEvent("...")`, dispatched by `eventName.equals("...")` chains,
      with nothing making them agree. Cross-checking those two sets found a
      four-link dead chain in the PHY-rate signalling path, including a guard
      (`equals("undefinded")` reached only via `contains("MLME")`) that is
      false by construction. `architecture/JEEventNameConsistencyTest` now
      enforces it. When you find one of these by hand, leave behind the check
      rather than only the fix - the sweep is cheap to automate and the defect
      class recurs.

      **When a mutation reports "not caught", suspect the harness first.**
      The mutation check for that test said the test was weak; it was not.
      The check grepped Gradle's stdout for a marker while passing `--quiet`,
      which suppresses exactly that output. Same shape as the pipeline that
      read `head`'s exit code instead of Python's. A negative result from a
      measurement you just wrote is evidence about the measurement until you
      have shown otherwise.

- [ ] **"Latent" is the same claim as "unreachable", and fails the same way.**
      Third instance in this project, and the first two are above: a defect
      on a path no scenario takes cannot move a baseline, so a clean `verify`
      says nothing about it either way — which is a reason to reach for a
      unit test, and never a licence to skip the measurement.

      What went wrong here is worth naming exactly, because the reading was
      not careless. Every scenario sets `channelSwitchingEnabled="false"` and
      gives every station `dot11CurrentChannelNumber="6"`, which really does
      mean no station is *configured* onto another channel. The conclusion
      drawn — that no transmission ever happens on another channel — does not
      follow, and `JE802HybridChannelManager.broadcastIPPacketAll` is why: it
      sends route discovery across every declared channel on purpose. One
      scenario moved.

      **Configuration tells you where things start, not where they go.** When
      the safety argument is "nothing ever reaches this state", the thing to
      enumerate is the *writers* of that state — grep for what sets or
      transmits on it — not the declared initial values. And the cheap
      settlement is unchanged from the π² case: instrument the branch, run
      one scenario, count.

- [ ] **When what changed is which value a caller passes, test at the
      construction boundary.** A test of the called function cannot see it —
      the arithmetic is unchanged and stays green under the mutation, which
      looks like coverage and is not. Build the object from its XML and ask
      it what it concluded. For the scale fix above, that test
      (`JEWirelessMediumChannelTest`) is the only thing in the repository
      that reddens when the caller is reverted.

- [ ] **When a fix rests on an interpretation, check whether the answer
      depends on it.** `orthogonalChannelDistance` could mean "channels this
      far apart are orthogonal" (1, as declared) or the real 802.11
      adjacent-channel overlap width (5). Rather than argue it, both were
      run against the channel set every scenario declares — 1, 6 and 11, five
      apart — where they agree exactly. A disputed premise that does not
      change the conclusion is worth one test and no discussion.

## 5. Known findings carried in from initial investigation (context, not TODOs — see PLAN.md for where these live)

- A real 165-test JUnit5 suite for the kernel existed and was deleted in commit
  `d67c592` (Oct 2023) with no explanation. Recovered from git history; 135/165
  passed as-is against current code, 30 failures were all 2018-era test-tooling
  rot (dead SecurityManager-based `junit5-system-exit` dep, stale Mockito vs
  JDK18, one hardcoded-LF-vs-CRLF assertion) — **zero evidence of a kernel logic
  regression.** `jemula802` (the larger, riskier 16.6k-LOC engine) has never had
  a test, as far as history shows.
- Config parsing is scattered: at least 8 classes each run their own XPath/DOM
  queries against the scenario XML directly, instead of one typed loader.
  Confirmed once-per-station at construction time, not in the hot per-event loop.
- Algorithm plugins load via Java reflection (`Class.forName` in
  `JE802_11Mlme.java`) keyed on the XML `NameOfAlgorithm` attribute — this
  mechanism must keep working unchanged; it's what the resource-sharing
  competition assignment depends on.
- The `Jemula Changes/` folder (ETH's customizations: `WNMC_MYALG.java`,
  `WNMC_PID.java`, modified `layer2_802Algorithms/*`, `scenarios/ETH_Course/*`)
  is not wired into the automated setup notebook — currently a manual/
  undocumented overlay step. Needs folding into the new base cleanly.
- The `layer2_802Algorithms` package has several near-duplicate
  AccessPoint/Station pairs (Bss1/Bss2/Bss3) — real consolidation candidate,
  pending the file-by-file inventory confirming the actual overlap.
- Separately, the ETH assignments repo (`WirelessNotebooks-main` +
  `generator/`) has one confirmed bug — `saveAssignmentConfig` referenced but
  never defined in `generator/ui/static/app.js:87`, blanking the Studio
  dashboard. Out of scope for this project unless the user asks; noted here so
  it isn't lost.
