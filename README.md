# Jemula (modernization base)

This directory holds the Jemula 802.11 discrete-event simulator — `jemula`
(the DES kernel) and `jemula802` (the 802.11 PHY/MAC/algorithm engine) —
being modernized as one Gradle multi-module project.

**Start here:** [`_project/GUIDE.md`](_project/GUIDE.md) (the rules this
project follows — read once, doesn't change) and
[`_project/PLAN.md`](_project/PLAN.md) (the living plan — what's done, what's
next, always reflects current status).

## Quick start

```bash
./gradlew test                  # run every test in both modules
./gradlew :engine:installDist   # build a ready-to-run distribution
./gradlew :engine:run --args="scenarios/examples/Jemula802GettingStarted.xml"
./gradlew :engine:console       # the browser console on http://localhost:8080/
./gradlew :engine:renderPreview  # PNGs of the packet timeline, no display needed
```

Results land in `jemula802/results_<Path2Results>/` — the `Path2Results`
attribute of the scenario's `<JE802StatEval>` element, resolved relative to
the `jemula802/` module directory (not your shell's working directory).
Each run writes `.csv` (data), `.m` (the same data as a MATLAB/Octave
matrix) and, for scenarios with mobility, `.kml` for Google Earth.

> **The browser console, natively and in Docker.** `./gradlew :engine:console`
> here, or `docker run -p 127.0.0.1:8080:8080 jemula-dev` (below), serve the same page
> at <http://localhost:8080/>: pick a scenario, change its settings, run it,
> and watch its timeline and log. Natively it opens in your browser by
> itself. Either way only this machine can reach it; to share it on your
> network, set `JEMULA_CONSOLE_HOST=0.0.0.0` natively, or publish with
> `-p 8080:8080`.
>
> **The timeline of a run from the command line or a notebook.** Every run
> writes `timeline.html` next to its results. A scenario with
> `showGui="true"`, such as `HelloWorld_TwoStations.xml`, opens it in your
> browser when the run is done; there is no Java window, and the command ends
> on its own. `JEMULA_OPEN_BROWSER=0` switches the opening off.

Or with Docker (no JDK/Gradle install needed at all):

```bash
docker build -t jemula-dev .
docker run -p 127.0.0.1:8080:8080 jemula-dev    # the console on http://localhost:8080/
```

**Status: written but not yet verified end-to-end** — see
`_project/PLAN.md`'s Phase 4 section. If `docker build`/`docker run` fails
for you, it's most likely a local Docker Desktop setup issue (this has been
hit before), not a problem with the `Dockerfile` itself; the Gradle path
above always works without Docker.

See the [`Dockerfile`](Dockerfile) for what it does and doesn't include
(notably: no live GUI, no Google Earth Pro — see the comments there for why
and what to use instead).

## Verifying nothing broke

Two layers, and they catch different things — run both.

**1. Unit tests** (fast, per-branch):

```bash
./gradlew test
```

**2. The golden-master harness** (slow, whole-simulation):

```bash
python _project/golden_master/run_harness.py verify           # all 20 scenarios, ~10 min
python _project/golden_master/run_harness.py verify --quick   # skips the slowest one
python _project/golden_master/run_harness.py --self-test      # checks the harness itself, seconds
```

The self-test exists because the harness is code and was once wrong in the
worst way an instrument can be: it compared every file as text with
`errors="replace"`, so two *different* binary files collapsed to the same
string and were reported identical. A false pass says nothing about itself.
Run it after touching the harness; it takes no lock and runs no scenario.

This reruns all 20 known scenarios and diffs their output against
`_project/golden_master/baseline/`. It must report zero failures (beyond the
one documented pre-existing bug — see `_project/notes/inventory.md`) before
any change is considered safe.

Why both: the golden master proves *numeric* output is unchanged across a
whole simulation, but it cannot tell you which branch broke, and it runs
every scenario headlessly (`showGui=false`), so it executes no GUI code at
all. The unit tests cover exactly those blind spots, and a steady stream of
real bugs has come out of them — a channel palette that rendered different
channels in near-identical colors; a zoom control that silently stopped
responding below 3 px/ms; wide frames that vanished from the timeline the
moment you scrolled past their left edge; a send window whose membership test
was so permissive it excluded nothing; and a CTS reserving the medium for
12us less than the exchange it is protecting actually needs. All of them were
invisible to the harness by construction.

That last one is worth dwelling on, because it was first written down as the
opposite — an over-reservation, and therefore harmless. Every NAV here is
measured from the end of the PLCP header of the frame carrying it, since that
is when the receiver's NAV timer starts, so a NAV has to cover the remainder
of its own frame. Measured against that convention the CTS was *short*, which
lets a hidden terminal transmit into the ACK. Same magnitude, opposite sign,
opposite consequence.

Those defects, and a dozen more, are recorded in
`_project/notes/correctness-defects-and-fixes.md`. They were fixed as one
batch on 2026-09-13 and the golden master was regenerated then, so results
produced before and after that date differ — the file says exactly what moved
and why.

It was regenerated a second time on 2026-09-15, for one scenario only:
`HelloWorld_FourStations_routing`. The cross-channel interference model was
scaling channel separation by `CoverageRange_m` — a distance in *metres* —
instead of the `orthogonalChannelDistance` every scenario is required to
declare and nothing read, which made channels 1 and 6 interfere at 90%. It
shows up only there because that is the one scenario with routing enabled,
and route discovery broadcasts across every declared channel.

That change is narrower than a re-baseline usually implies: the scenario's
throughput and delay output is byte-identical before and after — eleven of its
sixteen result files did not move at all. Only the `offer_*` series changed,
by 0.3%, which counts how many packets the saturation generator *attempted* to
inject and is queue-churn timing rather than physics.

Tests here are used to pin known-wrong behavior as well as correct
behavior; where the two differ the test says so in a comment and predicts its
own death, which is how four of them came to go red at exactly the right
moment.

**3. Timeline previews** (visual, for the GUI):

```bash
./gradlew :engine:renderPreview
```

Renders the packet timeline to PNGs under `jemula802/build/preview/` — dark,
light, and zoomed out — with no display and no window. The GUI is the part of
this project a student actually looks at and the part neither layer above can
see: the harness runs every scenario with `showGui=false`, and unit tests
assert pixels, not taste. Every visual defect found so far (labels overflowing
their boxes, text coloured against the wrong background, station chips painted
over the timeline) was found by a person looking at a screenshot. This makes
that screenshot reproducible, reviewable in a diff, and attachable to a bug
report.

⚠️ **Don't run a Gradle build while a verify is in flight.** The harness
executes each scenario against `jemula802/build/install/engine/lib`, so a
concurrent rebuild swaps the jar mid-run and the earlier scenarios end up
compared against different bytecode than the later ones.

**Two harness runs at once is refused, not merely discouraged.** They would
share a per-scenario results directory and a temp scenario filename, so each
deletes the other's input - and the symptom is thoroughly misleading: Java
reports "cannot find the file specified" for a scenario sitting on disk, which
reads like a path bug in the harness rather than a second process. There is a
PID lock at `_project/golden_master/.harness.lock`; a second run exits with a
message naming the holder, and a lock left behind by a killed run is taken
over rather than blocking forever.

If a run does need killing, kill the Python process *and* its Java child -
`subprocess.run` does not put the scenario JVM in a job object, so a killed
harness can leave one running. This is how a background run once survived a
session and spent hours fighting the next one for the same files.

## Adding a scenario

Scenarios live in `jemula802/scenarios/` and are picked up by the harness
automatically (it globs `scenarios/**/*.xml`), so adding one has two steps.

**1. Write it.** Copy an existing scenario, or clone one with a different
station count:

```bash
cd jemula802/resources
python generate_scenario.py --stations 8
```

Scenario XML is validated against `scenarios/Jemula802XmlScenarioFileConstraints.dtd`
on every run, and a violation now aborts with the offending line and column.
Set `showGui="false"` unless you want the timeline opened in your browser when the run is done.

**2. Give it a baseline.** Until it has one, `verify` reports
`NO BASELINE FOUND` for it:

```bash
python _project/golden_master/run_harness.py baseline   # snapshots every scenario
```

Before trusting a new baseline, run the scenario twice and confirm the CSV
and KML output is byte-identical — some configurations are not deterministic,
and baselining a non-deterministic scenario makes every later verify fail at
random. (The `.m` files always differ in their header timestamp; the harness
strips that automatically.)

## Comparing two scenarios (read this before reporting a difference)

Every random number in a run - backoff slots, traffic arrivals, channel
errors - comes from **one** `java.util.Random`, seeded by the `seed` attribute
of `<JE802StatEval>`. Change a parameter that alters how many numbers get
drawn and every later draw shifts to a different consumer, so the two runs you
are comparing no longer share a random realisation. What you measure is the
parameter's effect *plus* a different dice roll, with no way to separate them
from a single run.

Whether that matters depends entirely on the comparison. Measured over six
seeds on 2026-09-15:

| comparison | spread across seeds | effect | verdict |
|---|---|---|---|
| `MobComp_assignment03`, 1000B vs 120B packets | 0.02% | −80% | sound from one run |
| `MobComp_assignment04`, CWmin 5 vs 8 | 3.63% | +0.45% ± 1.51% | **not resolvable** |

The CWmin comparison is negative for two of six seeds — a student running the
scenario as shipped concludes that raising CWmin increases throughput, and a
student who changes the seed concludes the opposite. Roughly 44 seeds would be
needed just to show the effect is non-zero.

So sweep seeds instead of trusting one:

```bash
cd jemula802/resources
python sweep_seeds.py ../scenarios/ETH_Course/MobComp_assignment04.xml ../scenarios/ETH_Course/MobComp_assignment04_modified_dot11EDCACWmin.xml --seeds 5
```

It prints each seed's result and then says whether the difference is
resolvable — including refusing to let you read a mean difference as an effect
when the sign changes across seeds. Give it one scenario instead of two to
just measure that scenario's own run-to-run spread.

## Control frames and basic rates

Real 802.11 sends CTS and ACK at a *basic* rate — the highest rate in the
basic-rate set that does not exceed the data rate — so every station that
could decode the data can decode the response. Jemula models this, but it is
**off by default**: control frames go out at the data rate unless a scenario
sets `useBasicModesForCtrl="true"` on its `<JE80211PHY>` element.

Turning it on is a modelling choice, not a bug fix, which is why the default
was left alone. Measured on 2026-09-15:

| scenario | PHY mode | effect on throughput |
|---|---|---|
| `HelloWorld_FourStations` | 6 Mb/s | **none at all** |
| `tcp` | 6 Mb/s | **none at all** |
| `MobComp_assignment04` | 54 Mb/s | **−2.45%** |

The zeros are the feature working, not the feature failing: 6 Mb/s is itself
the lowest basic rate, so the basic rate for a 6 Mb/s frame *is* 6 Mb/s and
nothing can change. At 54 Mb/s the ACK drops to 24 Mb/s, which costs about
4 µs on a ~136 µs exchange — around 3% by hand, −2.45% measured.

Switch it on per scenario if you want standards-accurate control-frame timing;
every scenario already declares which of its rates are basic. Note that
enabling it invalidates that scenario's existing baseline, so re-run
`run_harness.py baseline` afterwards.

## What the model does not include

Several MIB attributes are `#REQUIRED` by the scenario DTD and read by no
logic at all. Every visible sign says they work; only the absence of a reader
says otherwise, and absence is not something you notice. They fall into two
groups, and the difference matters.

**Asking for these now stops the run.** The scenarios declare what the model
actually does, and any other value is rejected at load with a message naming
the replacement — rather than being silently ignored:

| attribute | scenarios declare | meaning | what is missing |
|---|---|---|---|
| `dot11FragmentationThreshold` | `2346` | 802.11's "do not fragment" | no fragmentation — frames go out whole |
| `dot11EDCATXOPLimit` | `0` | no transmission opportunity | no bursting — one exchange per contention win |

Those values used to be `512` and `3008`, which claimed three-fragment bursts
and a 3 ms hold on the medium. Neither happened. Changing the values alone
would have left the next author free to write `512` again and get silence;
guarding alone would have rejected every shipped scenario. Both together make
the scenario file a description of what the simulator does.

**These are still inert**, though none of them distorts a result any more:

| attribute | value | status |
|---|---|---|
| `dot11MaxTransmitMSDULifetime` | `1000` | **superseded**, not missing — this is the DCF-level MSDU lifetime, and every station here is EDCA, so the per-AC `dot11EDCAMSDULifetime` governs instead (and is enforced) |
| `dot11MaxReceiveLifetime` | `1000` | no reassembly timeout, because there is no reassembly, because there is no fragmentation — downstream of the row above |
| `dot11MacAddress4_byte` | — | getter exists, nothing calls it |

**`dot11EDCAMSDULifetime` used to be on this list and is now implemented**
(2026-09-16). A probe timestamping each frame into the MAC transmit queue
found waits of up to **1260.3 ms** against the 1000 ms every scenario
declares, so frames really were outliving their configured lifetime. Enforcing
it moved two scenarios, and what it did is worth knowing before you read them:

| | `MobComp_assignment07` | `HelloWorld_FourStations_routing` |
|---|---|---|
| frames expired | 16,601 | 31 |
| packets delivered | **−1** | unchanged |
| longest delay | **1134.9 → 990.1 ms** | unchanged |

Sixteen thousand frames discarded and one fewer delivered is not a
contradiction — it is the mechanism working. The queue is saturated, so
discarding a stale frame frees a slot a fresh one immediately takes. **An MSDU
lifetime changes which frames are dropped, not how many get through**: it
bounds latency, it does not buy throughput. `MobComp_assignment01` (839 ms
worst wait) and `MobComp_assignment04` (122 ms) expire nothing at all.

Note what it bounds: residency in *one MAC transmit queue*. End-to-end delay
also includes TCP and routing queues, so it is not capped at 1000 ms by this —
that the worst case here lands at 990 ms is a consequence, not a guarantee.

What *is* live, for contrast: `dot11EDCAAIFSN`, `dot11EDCACWmin`,
`dot11EDCACWmax` and `dot11EDCAPF` all feed the contention logic, and
`dot11RTSThreshold`, `dot11ShortRetryLimit` and `dot11LongRetryLimit` all feed
the transmit path. Every one of these attributes parses identically, so the
only way to tell the groups apart is to follow each field to a use.

## What is experimental

**Multi-channel operation is a sketch, not a feature.** Every scenario sets
`channelSwitchingEnabled="false"`, and the pieces that would make `true` work
are missing rather than merely untested: no scenario attribute selects a
channel strategy, the one implementation of `JE802IChannelManager` calls
`error()` from `broadcastIPPacketChannel`, and the hook that releases packets
held while a radio is between channels has no caller. `JE802IChannelManager`'s
javadoc lists the gaps individually.

Two classes that looked like working alternatives were deleted on 2026-09-15
because nothing could select them — `JE802FixedChannelManager` (documented as
the baseline to compare the hybrid strategy against) and `JE802TxtTraceParser`
(a mobility-trace format nothing in the repository uses). Both are in git
history. They were removed rather than kept because an unreachable
implementation reads as an available option and costs the next person the time
it takes to discover otherwise.

**Its input format is unreachable too.** `JE802TrafficGen` parses static mesh
routes in three forms, and the DTD rejects all three — verified by running
each one:

| form | what the validator says |
|---|---|
| `<MeshRoute a="2"/>` child element | `Attribute "MeshRoute" must be declared…` (element undeclared) |
| `MeshRoute="(2,6);(3,6)"` attribute | same — not in the DTD |
| `DA="(2,6)"` addr-with-channel | `Attribute value "(2,6)" of type NMTOKEN must be a name token` |

The parsing code is complete and even warns you to migrate from the first form
to the second — to a format that cannot be used either. Nothing in the
repository uses any of them, so this is dead on arrival rather than broken in
use. Making it reachable needs three schema changes, one of which (relaxing
`DA` from `NMTOKEN` to `CDATA`) weakens validation on an attribute every
scenario sets, so it is recorded here rather than done.

If you enable channel switching, treat every number it produces as unverified.

## Layout

- `jemula/` — DES kernel (its own git history, cloned from Bitbucket).
- `jemula802/` — 802.11 engine (its own git history, cloned from Bitbucket).
- `_project/` — everything about *this* modernization effort: the guide, the
  plan, working notes, and the golden-master harness. Not part of upstream
  Jemula.
