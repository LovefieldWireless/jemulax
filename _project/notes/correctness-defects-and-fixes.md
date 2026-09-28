# Correctness bugs — FIXED, with the baseline moved to match

**Status: decided and applied.** The decision this file was waiting for was
taken on 2026-09-13: fix the defects and re-baseline. Items 1-10 and 12-14
are fixed; the golden master was regenerated in one batch so the numbers move
exactly once, and this file is now the record of *what changed and why the
published figures differ*, not a list of pending decisions.

Every item below keeps its original analysis, with the fix and its
consequence recorded underneath. Read it as a changelog for anyone comparing
results produced before and after this batch.

## Where the original analysis was wrong

Two items were written down with the wrong conclusion. Both were caught by
checking against the code rather than trusting the note, and both are worth
recording because the errors were in the *reasoning*, not the observation:

- **Item 12 had the sign backwards.** It recorded the CTS NAV as
  over-reserving by 12us and called that "the safe direction - stations defer
  slightly too long". In fact `JE802_11Phy` schedules `PHY_SyncEnd_ind` at
  `now + PLCPPreambleAndHeaderDuration`, so every NAV timer starts at the *end of the
  PLCP header* and a NAV must therefore cover the remainder of its own frame.
  The note's target omitted that term. Measured against the convention the
  simulator actually uses, the CTS NAV was 12us **short** - letting a hidden
  terminal transmit into the ACK. A collision, not lost throughput.
- **Item 8's "hellos install a route to the broadcast address 255" is
  false.** A HELLO is a RREP whose `rreqDestAddr` is the sender's own
  address, so it installs a route to the *neighbour* through the ordinary
  reverse-path path, and the one place 255 appears (`rreqOriginAddr`) is
  already guarded. Verified by test
  (`JE802AODVRoutingTableTest.a_hello_does_not_install_a_route_to_the_broadcast_address`),
  which now keeps it true.

## Fixed: three silent failures in JE802HybridChannelManager

`JE802HybridChannelManager` extends `JEEventHandler` but handled three
conditions with a bare `System.err.println` and then carried on:

| line | message | what it should be |
| --- | --- | --- |
| `event_handler` else-branch | `"Undefined Event " + name` | `error()` - every other handler in the engine aborts here |
| `broadcastIPPacketChannel` | `"Not yet implemented because not needed"` | `error()` - the caller otherwise believes it broadcast |
| `switchFromTo` | `"Switching while switching"` | `warning()` - a real condition, but not fatal |

This is the same shape as the defect already fixed in `JE802_11Mlme`, where a
missing algorithm class printed a stack trace and silently substituted a
no-op, producing plausible-looking results for an algorithm that never ran.

**How it was checked before changing.** The first two turn a
currently-silent condition into an aborted run, so whether they fire today
mattered. The harness's captured logs could not answer it - they hold only
its own progress lines, since `run_scenario` captures scenario stdout/stderr
and discards it unless the scenario fails. So
`examples/HelloWorld_FourStations_routing.xml` (the only scenario that
reaches this class at all) was run directly and its 4066 lines of output
grepped for all three messages: **none of them fire**. Making them fatal
therefore cannot turn a passing scenario into a failing one.

That is the pattern worth copying. "Does this branch ever execute?" is a
question with an answer, and the answer took about fifteen seconds to get -
considerably less than the time already spent arguing about it in this
file.

## Where unit-test coverage actually stands, and where it does not matter

A survey, so the gap is visible and correctly characterised rather than
guessed at. Of 108 production classes: 20 have a dedicated `*Test` class, 34
more are named by some test, and **54 are referenced by no test at all**.

That number sounds worse than it is, and the distinction is the useful part:

- **Covered end to end, just not per branch.** `JE802TrafficGen` (627 lines),
  `JE802Station`, `JE802Control`, `JE802Starter`, `JE802Mobility`,
  `JE802TCPManager`, `JEStatEval` - every scenario runs all of these on every
  golden-master pass, and their output is diffed byte for byte. A unit test
  would add branch precision, not first coverage.
- **Likewise the visualisation classes.** `JE802EarthVisualization` and the
  `JE802KmlGenerator*` family run for the ten animated scenarios, and their
  `.kml` and (since this session) `.kmz` output is compared byte for byte.
- **Genuinely unverified** is a much shorter list, and it is the one worth
  attacking next: code paths no scenario takes. This session found three of
  those the hard way - the WEP frame overhead, the one-metre path loss, and
  the evaluation-interval guard - and the lesson each time was that a
  whole-simulation diff is structurally blind to them.

### The tool this project actually wants next: scenario coverage

Three defects this session were mis-assessed because someone - the original
notes, and then me - reasoned about whether a branch was reachable instead of
measuring it. The π² path loss was declared unreachable and turned out to run
796,629 times in a single scenario. The technique that settles it is in
GUIDE.md section 4: put a `System.err.println` in the branch, run one
scenario, count. It takes fifteen seconds and it is never wrong.

The general version of that is a coverage report over a *scenario* run rather
than over the test suite - which line of production code does any scenario
actually execute? That map is exactly the "genuinely unverified" list above,
and it would turn every future reachability claim from an argument into a
lookup.

**Sketch, for whoever picks this up.** JaCoCo is the obvious choice and is not
currently in the Gradle cache, so it needs a download. Note that the default
`jacoco` plugin instruments the *test* task, which is the wrong target: the
interesting question is what the SCENARIOS reach. That means attaching the
agent to the scenario JVM instead - add
`-javaagent:<jacocoagent.jar>=destfile=...` to the `java` command in
`run_scenario()`, run a full pass, and merge the exec files. Expect the
report to show the visualisation and routing packages very unevenly covered,
and expect at least a few surprises: this session produced one every time it
looked.

**So the honest priority is not "raise the number".** It is: for any class
here, ask whether a scenario reaches the branch in question. If yes, the
golden master already guards it and a unit test buys diagnosis speed. If no,
the unit test is the *only* thing that can ever guard it, and its absence is
a real hole.

`JE802TrafficGen` is the largest class with no unit test. Its public surface
is almost entirely getters; the logic worth pinning
(`getEvaluationStopTimeStep`'s fallback to `getSampleCount()` when no stop
time is set) needs a whole station to construct, which is why it has been
left. Worth doing when someone next needs to touch traffic generation, not
before.

## How much of this the golden master can actually see

Worth knowing when judging how well these fixes are covered, because the
answer is uneven:

- **`routingEnabled="true"` is set by exactly one scenario**
  (`examples/HelloWorld_FourStations_routing.xml`), and it is single-hop. So
  every routing fix - the TTL decrement, the RERR guards, the precursor-list
  copy, the RREQ precedence bug, the retry cap - is exercised by one short
  run, and the multi-hop paths where they matter most are not exercised at
  all. The unit tests carry the weight there, not the harness.
- **Channel switching rides on the same flag**, so the push-back of queued
  packets is inert in all 19 other scenarios.
- **`dot11WepEncryption` is `"false"` in all 311 occurrences**, so the WEP
  frame-size correction changes nothing any scenario computes.
- **`EvaluationStarttime_ms` is non-zero in exactly one scenario**
  (`MobComp_assignment08.xml`), which is in the harness's `EXPECTED_TO_FAIL`
  list - so the throughput denominator's start-time handling has no baseline
  behind it either.

That is three separate corrections whose entire verification is unit tests,
and it is the general shape of the problem: a whole-simulation diff is a
powerful instrument for the paths the scenarios take and completely blind to
the ones they do not. Both instruments are needed, and neither substitutes
for the other.

## The shared-parameterlist hazard, and why it is now closed

Item 14's mechanism was `JEEventHandler.parameterlist` - a field shared by
every handler - being aliased to a delivered event's internal list and then
cleared to build a new payload, while a `JETimer` still held that event for
redelivery.

The idiom itself is not the bug and must not be swept away wholesale:
measurement over `tcp.xml` found **4334 legitimate enrich-and-forward
operations per run** against **one** corruption. `JE802TrafficGen` appends to
the event it was handed and re-sends that same object onward, and the
consumer expects the longer list. Making `getParameterList()` return an
unmodifiable view - an early draft's "root fix" - would have broken all 4334.

What actually makes it dangerous is an event that can be **delivered twice**,
which in this engine means one held by a timer. There are exactly two:

| timer | payload built from | status |
| --- | --- | --- |
| `JE802TCPSender:301` retransmission timeout | its own local list | fixed in this batch |
| `JE802RREQManager:71` RREQ expiry | its own local list | already safe |

`JE802RREQManager` never touches the shared field at all, and
`JE802TCPSender` now references it only in comments explaining why it does
not. Every other timer in the engine (`theTxTimeoutTimer`,
`theInterFrameSpaceTimer`, the backoff and NAV timers) is constructed with an
event *name* rather than an event object, so `JETimer` builds a fresh
payload-free event on each firing and there is nothing to corrupt.

23 clear-and-reuse sites remain across six other classes. They are left
deliberately: none backs a payload-carrying timer, so none can exhibit this
failure, and changing them would move output for no correctness gain. The
rule worth remembering is the narrow one - *do not hand the shared
`parameterlist` field to an event that outlives the current handler call.*

## Item 9 was worse than recorded: the .kmz was built and then deleted

The original entry said "Google Earth cannot open the `.kmz`" because the ZIP
entry names were absolute Windows paths. True, and incomplete. `createDOM()`
called `createKMZArchive()` and then, three statements later:

```java
JE802Starter.removeFile(... + this.theFilename + ".kmz");
```

Every animated run zipped the KML document, 70 `.dae` models and 140 textures
and threw the archive away. No results directory and no golden-master
baseline has ever contained a `.kmz`. The deletion is in the original code -
`git show HEAD` has it - so this is not something the cleanup introduced.

**Decided by looking at the repository's own intent.** The item-9 fix had also
sorted the archive entries, with a comment saying it was "so the archive is
byte-reproducible". Sorting for reproducibility only makes sense for a file
that is kept and compared. Between removing the wasted work and completing
the feature, the code says which was meant.

So the archive is now kept, and made reproducible to go with it: every entry
carries a fixed timestamp (`setTimeLocal` rather than `setTime`, because ZIP
stores MS-DOS timestamps and `setTime(long)` converts through the default
time zone - the same run in two zones would otherwise differ byte for byte).

**Consequence:** ten scenarios gain a `.kmz`, so this required a re-baseline.
It is also the first *binary* artifact the golden master compares, which is
worth knowing: if a future JDK changes ZIP framing, these will differ while
every `.csv` still matches, and that is a toolchain change rather than a
simulation regression.

## Newly visible: a station's path loss to itself

Not a defect, and not something to change without a decision - but it became
visible while fixing the pi-squared bug and should not disappear again.

`calcPathloss` branches on `if (distance > 1.0)`, so the `else` covers both
genuine sub-metre separations *and* `distance == 0`, which is a station's
path loss to **itself**. The attenuation matrix holds that entry for every
station, and instrumenting one run of `MobComp_assignment04` counted 796,629
evaluations of it - every single one at distance 0. Real sub-metre station
pairs: none, in any scenario here.

So the one-metre reference is, in practice, almost entirely a stand-in for a
zero-metre separation. Whatever number it returns is a placeholder: a station
does not receive its own transmission through free space, and neither the old
-20.3dB nor the corrected -40.2dB describes anything physical. Correcting the
formula was still right - it is the value used for any genuine close pair,
and a scenario author may well create one - but it means the *dominant*
effect of that correction was on a quantity that is arbitrary by
construction.

The questions worth asking, if anyone picks this up:

- Should a station appear in its own `rxStations` set at all?
  `addTransmittingPhy` includes every phy with an attenuation entry, which
  includes the transmitter - so the medium computes an SINR for a station
  receiving its own packet and may jam it on that basis.
- If it should, is "free-space loss at one metre" the right stand-in, or
  should distance 0 have its own explicit constant with a name that says what
  it is?

Both change output, so both need a deliberate decision. Flagged, not taken.

## Status of the fourteen, and what went in beyond them

**All fourteen are closed.** Items 1-10 and 12-14 were defects and are fixed;
item 11 was a product question (a half-built evaluator collecting data nobody
read) and was closed by *finishing* it - it now writes `phymodes.csv`.

Two items were closed differently than this file originally proposed:

- **RFC 2988's exponential RTO backoff (section 5.5) and Karn's algorithm
  (section 3) went in**, after a second look at the claim that backoff was "a
  feature addition rather than a correction". A sender that halves its window
  on a timeout but keeps retrying at the same interval is not implementing
  the RFC it cites, and without backoff the `ssthresh` fix in item 1 teaches
  half a lesson.
- **The pi-squared path-loss bug, filed under "deliberately NOT on this
  list", was fixed** - and unlike the WEP overhead beside it, it was *not*
  unreachable. See the section above on path loss to self.

### Genuinely still open

- **Whether a station should appear in its own receiver set** - see the
  path-loss-to-self section above. Newly visible, changes output, not taken.
- **Splitting `JE802HybridChannelManager.handleBroadcastSent`** (67 lines),
  the last entry on the Phase 15 "worth splitting" list. It was blocked on
  GUIDE section 1.6's prerequisite that a large stateful class gets
  characterization tests before decomposition; those now exist
  (`JE802HybridChannelManagerTest`), so it is unblocked rather than done.
- **`JE802GuiTimePanel.updateIndexMap`'s memory growth** - one boxed entry
  per millisecond of simulated time. Deliberately left: the behaviour is
  correct, the GUI is only opened for short demonstration runs, and the
  alternative changes which index `redraw` starts from in edge cases with no
  coverage behind them. Documented at the method.
- **`Bss1/2/3` consolidation** - declined, and the reason is not laziness:
  the class name *is* the API (`Class.forName` from scenario XML) and
  one-file-per-student is the teaching model.
- **Docker/devcontainer end-to-end verification** - deprioritised by the user
  (broken WSL2 backend on this machine).

---

---

# The fourteen items, as originally filed

What follows is each item's original write-up, preserved, with its resolution
recorded underneath. **The headings are the original diagnoses and two of them
were wrong** - item 9 understated the problem and item 12 had the sign
backwards - so read the resolution under an item before trusting its title.
That is not tidiness for its own sake: the wrong framing in item 12 is exactly
why it sat at the bottom of the priority list for months.

## 1. TCP congestion control backs off the wrong way — teaches the inverse of the lesson

`layer4_transport/JE802TCPSender.java:384`

```java
slowStartThreshold = Math.max(flightSize / 2, 2 * cwSize);
```

RFC 2581/2988 is `max(FlightSize/2, 2*MSS)` — a **constant** floor. Here the
floor is `2 * cwSize`, i.e. twice the *current window*, so on every timeout
`ssthresh` **rises** to double the present window. The sender never backs
off; each slow-start restart begins from a higher threshold than the last.

Congestion collapse avoidance is the single thing TCP congestion control
exists to demonstrate, and a student plotting `cwnd` from this simulator sees
the opposite of the textbook sawtooth. Affects `scenarios/examples/tcp.xml`.

**Recommendation: fix.** This is the highest-value item in the list.

## 2. RFC 2988 RTT constants are swapped, and RTO never backs off - both fixed

`JE802TCPSender.java:124,127` (applied at 423-424)

The RFC uses `alpha = 1/8` for SRTT and `beta = 1/4` for RTTVAR. This file has
`alpha = 1/4`, `beta = 1/8` — swapped. Separately there is **no exponential
RTO backoff** anywhere (RFC 2988 §5.5): `rto` only ever moves through
`adjustSmoothedRTT`.

**Recommendation: fix the swap.** Adding RTO backoff is a larger behavioral
change; treat separately.

## 3. Retransmitted frames silently lose RTS/CTS protection

`layer2_80211Mac/JE802_11BackoffEntity.java:410-428`

`receiveCts()` nulls `theMpduRts` (:634). On a later ACK timeout,
`retryData()` never calls `generateRts()` again, so `deferForIFS` →
`checkAndTxDATA` sends bare DATA. **Every retry of a frame at or above
`dot11RTSThreshold` goes unprotected** — precisely the hidden-terminal case
RTS/CTS is taught to solve, and precisely when a retry is most likely to be
happening because of a hidden terminal.

**Recommendation: fix.** Looks accidental, not pedagogical.

## 4. Retry limit is off by one — 8 attempts for a limit of 7

`JE802_11BackoffEntity.java:394, 412, 437`

These use `>` against a pre-incremented counter, so `dot11ShortRetryLimit=7`
yields 8 transmission attempts. The standard discards when the counter
*reaches* the limit. Inflates delivery ratio and airtime under loss.

## 5. NAV cannot be cleared — virtual carrier sense sticks

`jemula/src/kernel/JETimer.java:109-112`, consumed at
`JE802_11BackoffEntity.java:872`

`JETimer.stop()` cancels the scheduled event but leaves `theExpiryIndicator`
set, and `cca_busy()` decides "NAV is set" via
`theNavTimer.getExpiryTime().isLaterThan(now)`. So `theNavTimer.stop()`
(:616) does **not** clear virtual carrier sense; the station stays deferred
until the original expiry. `JETimerTest.getExpiryTime` *asserts* the stale
value; that assertion now carries a comment saying it pins this defect and
naming the NAV consequence, so whoever fixes it and sees the test go red
knows the red is expected rather than a break they caused.

## 6. Data packets never lose TTL — routing loops run forever

`layer3_network/JE802RouteManager.java:290-291, 299`

TTL is decremented on a **copy**, then line 299 forwards the *original* via
`parameters.get(0)`. Control packets use the copy, so only data is affected.
Any transient routing loop on a 3+ hop topology circulates the packet until
the run ends. Not reachable from the current single-hop routing scenario.

## 7. Statistics: the numbers students read as results

All in `jemula/src/statistics/`. These are the output, so they matter
disproportionately.

- **`JEStatEvalDelay.java:158`** — the overall-average loop starts at index 1,
  skipping interval 0's contribution to the numerator, but divides by
  `theSum1`, which counts **all** intervals including 0. Every "overall avrg"
  is biased low and the first CSV row is always `0.0`.
- **`JEStatEvalDelay.java:135,158-164`** — one empty interval yields
  `0.0/0 = NaN`, and `0 × NaN = NaN`, so **every subsequent row** of the
  overall columns is NaN for the rest of the run.
- **`JEStatEvalDelay.java:167`** — "overall max overall [ms]" is
  `Σ(weight × per-interval-max) / Σweight`, a packet-weighted **mean of
  maxima**, labelled `max`. Structurally always ≤ the true maximum. Either
  fix the computation or rename the column.
- **`JEStatEvalThrp.java:110-115`** — the denominator starts at the *first
  evaluation call* while the numerator accumulates from t=0, overestimating
  overall throughput (~+11% at 100ms intervals over 1000ms). The first row is
  `Infinity` (division by 0.0), and `JEStatEvalThrpTest` **asserts** that
  `Infinity`. That assertion now carries a class comment saying it pins a
  known defect and pointing here, which is the difference between a test
  that enshrines a bug and one that records it — a passing test asserting
  `Infinity` with nothing beside it reads as intent. `JEStatEvalDelayTest`'s
  `NaN` expectations are annotated the same way. Both will go red when the
  defects are fixed, which is what you want: update them with the baseline.
- **`JEStatEvalDelay.java:204-206`** — histogram bin index has no lower clamp
  and index 0 is `null` (built with `add(index, e)`, an insert), so a
  negative value NPEs.

## 8. Routing robustness (only reachable with `routingEnabled="true"`)

Now partially covered by `HelloWorld_FourStations_routing.xml`, but that
scenario is single-hop so items 6 and most of these stay unexercised.

- **RERR path is unguarded end to end** — `JE802RouteManager.java:345-349,
  548-549, 307` dereference `lookupRoute` results without null checks. First
  real link break in a chain topology → NPE.
- **`:333-336` mutates the live precursor list**, so a destination
  permanently becomes its own precursor and every later RERR grows.
- **`JE802RREQManager.java:123-124` operator precedence** — `&&` binds
  tighter than `||`, so a station re-floods its own RREQ.
- **`JE802RouteManager.java:359 vs :386`** — hellos install a route to the
  broadcast address 255, which then biases channel selection via a phantom
  neighbour.
- **Unbounded RREQ retry** (`:233-252`) with no `RREQ_RETRIES` cap, leaking a
  registered `JETimer` handler each time.
- **Channel switch destroys queued packets** — `JE802_11Mac`'s
  `discardQueue()` on switch, with no push-back and no discard indication.

## 9. KMZ archives were unopenable - and were deleted before anyone could try

`visualization/JE802EarthVisualization.java:365`

`new ZipEntry(filesFolder.getAbsolutePath() + ...)` writes **absolute**
Windows paths as ZIP entry names. ZIP requires relative, `/`-separated names,
so Google Earth cannot open the `.kmz`, and the archive embeds the build
machine's directory layout. `listFiles()` order is also unspecified, so the
archive is not byte-reproducible.

## 10. Retransmission rate is NaN for every idle interval

`emulator/JE802TCPRetransmissionEval.java:69`

```java
double rate = (double) record.getSent() / record.getAcked() - 1.0;
```

When a connection sends nothing in an interval this is `0/0`, and the row
written is `2500.0 0 0 NaN`. **The baselines already contain 50 such rows**
(`tcp` and `antennas`), so the current output is enshrined and any fix moves
it.

Arguably NaN is the honest answer - a retransmission rate over zero packets
is genuinely undefined - so this may be fine as-is. But it is worth a
conscious decision rather than an accident, because a student loading these
files into MATLAB/Octave gets NaN propagating through any aggregate they
compute over the column. If it should be fixed, emitting `0` (or omitting
the row) for idle intervals are both defensible; emitting NaN silently is
the one option nobody chose deliberately.

Same file, `:67`: `trafficTypes.get(station).get(port)` is an unguarded
double lookup. It does not fire in the current scenarios, but note the
resulting filenames already show an empty type
(`retransmissions_SA5_Port47768196_.txt`), so the lookup is returning
something empty rather than the expected traffic type - worth a look
alongside any fix here.

## 11. `JE802PhyModeEval` collects per-transmission data nobody reads

`emulator/JE802PhyModeEval.java`

Not an output bug - a *dead weight* one, and the only item here that costs
performance rather than correctness.

The recording path is fully live: `JE802_11Mac` calls
`JE802StatEval.recordPhyMode()` for every transmitted MPDU, which
accumulates into a nested `Map<Integer, Map<Integer, List<JE802ModeRecord>>>`
growing with the number of (source, destination) pairs and evaluation
intervals. But:

- the only reader, `getMostUsedPhymode(int, int, JETime)`, has **no callers**
  anywhere in the engine;
- `JE802StatEval.getPhyModeEval()` has no callers either;
- the class writes **no file at all** - it takes a `path2Results` in its
  constructor and never uses it.

So every simulation pays per-transmission bookkeeping for a result that is
never read, never written and never displayed.

Two honest endings, and this is a product call rather than a cleanup one:

- **Finish it.** Have `evaluate()` write a per-hop PHY-mode time series
  alongside the other CSVs. The data is genuinely useful for a
  rate-adaptation assignment, which is presumably why it was started.
- **Remove it.** Delete the class and the `recordPhyMode` call chain and
  reclaim the cost.

Deliberately left running for now: deleting a half-built teaching feature is
not something a cleanup pass should decide unilaterally.

---

## 12. The CTS NAV mis-reserves the medium (originally filed as over-, actually under-)

`layer2_80211Mac/JE802_11BackoffEntity.java` — `ctsNavDuration`

A station that hears only the CTS — the hidden terminal, which is the entire
reason RTS/CTS exists — should come away deferring for exactly
`SIFS + DATA + SIFS + ACK`. It does not. Substituting the RTS formula into
the CTS one:

```
rtsNav = (rtsTx - plcpHeader) + SIFS + ctsTx + SIFS + dataTx + SIFS + ackTx
ctsNav = rtsNav - SIFS - ctsTx - plcpHeader
       = (SIFS + dataTx + SIFS + ackTx) + (rtsTx - 2*plcpHeader)
```

leaving a residue of `rtsTx - 2*plcpHeader`. With representative 802.11a
values (52us RTS, 20us PLCP header) that is **12us of extra deferral after
every CTS**.

The root of it is that `rtsNav` starts from `rtsTx - plcpHeader`, i.e. NAV is
measured here from the end of the *PLCP header* of the frame carrying it,
while 802.11's Duration field is measured from the end of the *frame*. The
CTS formula then subtracts a PLCP header again, so the two conventions do not
cancel.

**Direction of the error is the safe one:** stations defer slightly too long
rather than too little. It costs a little throughput; it does not cause
collisions. That is why this sits here rather than being treated as urgent.

**Why it is parked:** correcting it changes the NAV values every RTS/CTS
scenario emits, and therefore the numbers. GUIDE.md rule 1 allows that only
as a deliberate re-baselining decision.

**Current behaviour is pinned**, residue and all, by
`JE802_11BackoffEntityFormulaTest.NavChain.the_cts_nav_over_reserves_by_the_rts_residue`,
so it cannot drift unnoticed in either direction while the decision is open.
There is also a companion test asserting the CTS NAV never ends *before* the
exchange it protects, which is the property that would actually matter if
someone corrected this too enthusiastically.

**Recommendation: low priority.** Worth fixing in the same batch as the
others if a re-baseline is happening anyway; not worth one on its own.

## 13. The traffic-link overlap test misses one of the four cases

`visualization/JE802KmlGeneratorTrafficLinks.java` — `overlapInTime`

Two link records overlap in time if either starts before the other ends. The
test asks something narrower:

```java
(aStart <= bStart && bStart <= aStop)      // b starts inside a
    || (aStart <= bStop && bStop <= aStop) // b ends inside a
    || (aStart <= bStart && bStop <= aStop) // b lies entirely within a
```

Three cases, and the fourth — **`b` entirely CONTAINS `a`** — falls through
all of them and answers *false*. Two links that plainly overlap are counted
as not overlapping. Verified by enumeration: `a = [10,20]`, `b = [5,30]`
returns false; the correct answer is true.

The correct form is one line: `aStart <= bStop && bStart <= aStop`.

**Consequence.** `computeDuplicateLinks` uses this to count how many
concurrent traffic ribbons share a hop, and to assign each one an index so
they can be drawn side by side. Whenever a longer link spans a shorter one
the count is short, so the ribbons are drawn at the wrong thickness and can
be placed on top of each other rather than beside each other in Google Earth.

Visual only — it does not touch the simulation — but it makes the animation
misrepresent how much traffic is sharing a link, which is what the
visualisation exists to show.

**Why it has never been noticed:** the method already carries
`assert (index == counter - 1)`, which would fire on exactly this
inconsistency. Java assertions are off unless the JVM is started with `-ea`,
and nothing here does.

**Why it is parked:** fixing it changes the generated `.kml`, and the golden
master compares those byte-for-byte across `antennas`, `Montana`,
`HelloWorld_*` and `interference`.

The predicate is now extracted into one named method with this explanation on
it, rather than being duplicated in two inner loops - so the fix, when it
happens, is a one-line change in a single place.

**Recommendation: fix.** Low risk, clearly wrong, and the only cost is a
re-baseline of the KML files.

## 14. A handler mutates the payload of the event it was just given, and timers re-send that event

`layer4_transport/JE802TCPSender.java` — `packetTimeout` / `transmit`, with
the enabling mechanism in `kernel/JEEvent.getParameterList()`

The method opens with the original author's own note:

```java
// TODO: there is a nasty bug, sometimes a wrong parameter list is
// added, this is just an ugly workaround
if (anEvent.getParameterList().size() < 2) { ... } else { ... }
```

**The mechanism, established by measurement.** Four facts combine:

1. `JEEvent`'s constructor *does* defensively copy the list it is given — it
   always has, `new Vector(...)` originally and `new ArrayList<>(...)` now. So
   the event is safe from the *caller's* list.
2. But `JEEvent.getParameterList()` returns that internal list **directly, with
   no copy**.
3. `JE802TCPSender.event_handler` aliases it on every delivery:
   `this.parameterlist = anEvent.getParameterList();` — so the field now points
   *into the event that was just delivered*. `transmit()` then does
   `this.parameterlist.clear()` and adds four elements, **overwriting the
   delivered event's own payload**.
4. `JETimer` re-sends the *same event object* each time it restarts
   (`this.send(fireEvent)`), and `JE802TCPBufferRecord.setTimer` restarts it on
   every retransmission.

So the first firing of a retransmission timer overwrites its own event's
payload from `[seqNo]` to `[DA, AC, hopAddresses, packet]`, and if that timer
ever fires again, the handler is handed the wreckage. The `size() < 2` test is
detecting exactly that.

**Measured, not argued.** Instrumenting both the construction site and
`packetTimeout` over `scenarios/examples/tcp.xml`:

```
construction:  4367 events, ALL size=1
delivery:       694 size=1,  1 size=4     <- same eventId as one of the above
```

Every timeout event is born with one element. One is delivered with four. On
that one the `else` branch reads `.get(1)` — the **access category**, `2` —
and retransmits sequence number 2 instead of the 180 carried in the packet at
the next index.

**Mutating a delivered event's payload is the architecture here, not the
bug.** A detector was added to `JEEvent`/`JEEventScheduler` — fingerprint each
event's payload at construction, compare at dispatch — and run over
`tcp.xml`:

```
4334  packet_exiting_system_ind
   1  packet_timeout
```

The 4334 are **deliberate and correct**. `JE802TrafficGen` appends the access
category and station address to the event it was handed and re-sends *that
same object* up to `JE802StatEval`, which reads all three elements:

```java
anEvent.getParameterList().add(this.AC);
anEvent.getParameterList().add(this.stationAddress);
this.send(anEvent, theStatEval); // forward all packets for global evaluation
```

That is an enrich-and-forward idiom, and it works because the mutation is
**append-only** and the consumer expects the longer list.

**What makes the TCP case different** is not that an event was mutated. It is
that the mutation was a *clear-and-repurpose* for an unrelated send, while a
`JETimer` still held that same event object for redelivery. The consumer then
got a payload belonging to a different message entirely.

**The fix, smallest first:**

- Narrow: in `packetTimeout`, read the sequence number before anything can
  call `transmit()`, and drop the `else` branch.
- Better: have `transmit()` build its own list rather than clearing and
  reusing the shared `parameterlist` field — that field being reused for
  unrelated sends is what makes it dangerous to hand to a long-lived event.
- **Do NOT** make `getParameterList()` return an unmodifiable view. An earlier
  draft of this item recommended exactly that as the "root fix"; the
  measurement above shows it would break 4334 legitimate enrich-and-forward
  operations per run in this scenario alone. The general rule worth writing
  down is narrower: *do not hand the shared `parameterlist` field to an event
  that outlives the current handler call* — which in practice means
  timer-backed events.

**Why it is parked:** the baselines contain the consequence of that one wrong
retransmission, so correcting it moves `tcp.xml`'s numbers.

**Recommendation: fix, narrow version first.** The bug is confirmed live with
a reproduction and an exact count; the narrow fix is a few lines; and it
retires a `TODO` that predates this project.

**A correction worth recording.** Two earlier explanations of this were wrong.
The first said the workaround "inspects one list and reads from another" —
false, `event_handler` aliases them. The second said `deliveryRequest` hands
its own list to the timeout event which `transmit` then overwrites — also
false, because `JEEvent` copies on construction. Only instrumenting both ends
and comparing event identity produced the actual chain. The observation (a
four-element list reaching a handler expecting one) was solid throughout; the
causal story took three attempts.

## Deliberately NOT on this list

- **`JE802MediumTxRecord`'s boxed `HashMap`s** — iteration order determines
  which random number reaches which station, so the collection type is
  load-bearing. Independently confirmed as the right call to leave alone.
- ~~**The π² precedence bug in `thePathlossAt1m_dB`**~~ — **fixed
  2026-09-13.** It was listed here as out of scope because it is "only
  consulted for station separations under 1m, which no scenario has". That is
  the same reasoning that kept the WEP overhead wrong for years, and it is
  backwards: a path no scenario takes is one the golden master can never
  check, which makes a unit test the *only* instrument that can, not a reason
  to leave the formula wrong. Fixed by deleting the duplicate expression
  rather than repairing it - `freeSpacePathLoss_dB` is the same formula with
  the parenthesisation already right, and one of two copies having been wrong
  for years is the argument against keeping two.
- **`Bss1/2/3` duplication** — genuinely near-identical, but the class name
  *is* the API (`Class.forName` from scenario XML) and one-file-per-student
  is the point. Consolidating would break scenarios and the teaching model.

## Determinism — FIXED, and a JDK bump is no longer dangerous

Reproducibility used to depend on `java.util.HashMap` iteration order for
`Integer` keys, an unspecified implementation detail that happens to come out
ascending for small non-negative ints on current JDKs. The Java 18 toolchain
pin masked it; a JDK upgrade could have shifted every published result with
nothing in the output to say so.

Seven maps whose iteration reaches behaviour or output are now `TreeMap`s -
ascending by station address, access category or destination - and the
PHY-mode writer sorts its keys before emitting rows. The order is now
specified rather than incidental.

**Consequence worth knowing if you are the one bumping the toolchain:** the
Java 18 pin in `build.gradle.kts` exists only because that is the JDK
installed on the reference machine, so Gradle never has to auto-provision a
second one. It is no longer load-bearing for reproducibility. Bumping it is a
build-environment decision, not a correctness one - still re-run a full
`verify` afterwards, but a difference would now be a real regression rather
than the expected consequence of a changed hash order.

## 2026-09-15 — four inert controls, found by asking what reads them

A second pass, run on one question: *for each thing the scenario XML lets an
author set, what actually reads it?* Four answers came back "nothing", and
each one is a control that looks live from the outside.

### 1. `basic="true"` was required of every scenario and read by nothing

`<aPhyMode basic="...">` is `#REQUIRED` in the DTD, so every scenario must
declare a basic-rate set. The only code that could consult it,
`JE802Phy.getBasicPhyMode`, instead indexed the mode table by position —
`get(4)` for 24 Mb/s, `get(2)` for 12, `get(0)` for 6 — keyed off mode-id
thresholds. `isBasic()` was parsed, copied by the copy constructor, printed
by `display_status()` and asserted by a test, and never reached the
simulation.

The two agreed only by coincidence of table layout: all 20 scenarios carry
the same 802.11a table in the same order, where positions 0/2/4 are exactly
the `basic="true"` entries. Verified across all 20 before changing anything,
which is why this moves no numbers. A scenario that reordered its modes,
dropped one, or marked a different set basic would have sent every control
frame at whatever rate landed at index 4 — silently, with plausible output.
A table with fewer than five modes and a high mode id would have thrown
`IndexOutOfBounds` from inside frame-airtime computation.

`getBasicPhyMode` now reads the flag, via a pure `basicModeFor(modes, mode)`
extracted so the rule can be tested without constructing a PHY.

### 2. ...and the switch that would have enabled it is not in the DTD

`useBasicModesForCtrl` gates the whole basic-rate mechanism. It appears in
no scenario, and it was **not declared in the DTD** — so adding it made the
scenario invalid, and since Phase 2 a DTD violation aborts the run. The
feature was unreachable through the only supported path.

So the schema *required* every author to declare a basic-rate set and
provided no valid way to make it do anything. The attribute is now declared
(`#IMPLIED`), which changes no existing scenario and makes the switch
usable.

**Left for a decision, not fixed:** the default stays `false`, so control
frames go out at the data rate. Real 802.11 sends them at a basic rate;
that is what the mechanism is for. Turning it on is a modelling change that
moves every published number, so it is recorded here rather than taken.

### 3. `Mbps` and `bit_per_symbol` both state the rate; only one is obeyed

Every `<aPhyMode>` declares its rate twice. Frame airtime comes from
`bit_per_symbol`; `Mbps` is used in exactly one place in the codebase — the
`rate[Mb/s]` column of `phymodes.csv`. Editing `Mbps` alone therefore
relabels the output and changes nothing else: the simulation keeps running
at the old rate and every number stays plausible. The README encourages
students to build scenarios by copying an existing one, which is exactly the
path to this mistake.

They are related by `bit_per_symbol = Mbps × symbol duration in µs`. All 20
scenarios satisfy it — 160 mode/symbol pairs checked — so the new load-time
check rejects nothing that exists and only fires on a scenario someone is
part way through writing.

### 3b. `orthogonalChannelDistance` — required of every scenario, read by nothing

**This one moved a baseline.** `<JEWirelessChannels orthogonalChannelDistance>`
is `#REQUIRED` by the DTD and set to `1` in all 20 scenario files, and no code
read it. `crossChannelInterferenceFactor` used `theCoverageRange_m` instead —
a distance in *metres* — as the channel-number separation scale. With the 50m
fourteen scenarios declare, channels 1 and 11 came out **80% interfering**;
channels 1 and 6, **90%**.

An earlier pass had already noticed the metres/channel-number conflation and
preserved it under the behaviour-preserving rule. What it did not connect is
that the right quantity was declared in the same XML element, by every
scenario, all along.

**What moved, and the prediction that was wrong.** I recorded this as latent
on the grounds that every scenario sets `channelSwitchingEnabled="false"` and
puts every station on channel 6. That is true and does not imply what I took
it to imply: `JE802HybridChannelManager.broadcastIPPacketAll` sends route
discovery across *every declared channel*, so
`HelloWorld_FourStations_routing` — the one scenario with
`routingEnabled="true"` — really does transmit on channels 1 and 11. The
other nineteen scenarios are byte-identical.

**What changed in that scenario is narrower than "its numbers moved".** Of its
sixteen result CSVs, eleven are byte-identical, including every delivered-traffic
series: `total_thrp`, `total_delay`, and every per-station `thrp_*` and
`delay_*`. Not one delivered packet and not one microsecond of delay differs.
The five that changed are all `offer_*` — the count of packets the saturation
generator *attempted* to inject. That counter drifts both ways (up 16 at the
first divergence at t=10500ms, down 100 by the end of the 39.5s run), which is
the signature of a timing perturbation rather than a physics change: removing
interference that should not have been there flips the CCA busy/idle decision
at some instants, which shifts when MAC queues empty, which shifts when the
generator injects. With 32,777 injection attempts producing 4,319 delivered
packets, ~87% of "offered" is dropped immediately at a full queue, so that
counter is queue churn, not a measurement of the medium.

So no published throughput or delay figure for this scenario is stale. Only
the offered-load series is.

Attributed by reverting each of the two medium edits independently and
rerunning that scenario: both reverted reproduces the baseline exactly, the
scale change alone accounts for all 23 differences, and the missing
cross-channel factor in `getNoisePlusInterference_mW` (fixed in the same
batch, see below) moves nothing on its own.

**Why the new numbers are the right ones.** A routing broadcast on channel 1
should not raise the noise floor of a receiver on channel 6. Every scenario
declares channels 1, 6 and 11 — the non-overlapping 2.4GHz set, five apart —
so a separation scale of 1 ("any distinct channel is orthogonal", as
declared) and of 5 (real 802.11 adjacent-channel overlap) give the same
answer here. Only the metres scale disagreed. Results for
`HelloWorld_FourStations_routing` produced before 2026-09-15 differ.

### 3c. The same subsystem, one method along

`getNoisePlusInterference_mW` summed neighbouring-channel transmitters at
full power with no cross-channel factor, while its sibling
`totalInterferenceAt` applied it — the same physical quantity, with only one
of the two applying the receiver's channel filter. It feeds CCA and the noise
floor, so the overestimate would make a station defer to transmissions on a
channel it is not listening to. Measured as moving nothing on its own; fixed
anyway, because it is wrong and would bite the moment a scenario enabled
channel switching.

### 4. An unknown traffic type printed to stderr and carried on

`JE802TrafficGen.initFromXml` ended its type dispatch with a bare
`System.err.println("Undefined traffic type" + typeStr)` — no separating
space — leaving `type` at `null`. Two endings, neither readable: with a
positive load and packet size, the first `switch (this.type)` throws
`NullPointerException` (and the switch's own `default:` cannot catch it,
since switching on a null enum throws before any case is considered); with
either at zero, the guard below rewrites `type` to `disabled` and the
station silently generates no traffic while the run completes.

Now fatal, with the valid values listed. The DTD also enumerates them
(`data|saturation|saturation_fixed|cbr|disabled`), so a typo is caught at
parse time with a line and column instead of reaching Java at all. Only
`data` and `saturation` appear in shipped scenarios; all five stay valid.

## 2026-09-15 — the NAV convention, written down where it is defined

`JE802_11Phy.PLCPHeaderDuration` was preamble + header (16 µs + 4 µs = 20 µs),
not the header alone, and nothing at the definition said so. It is the offset
every NAV in the simulator is measured from, and the class next to it exposes
`getPLCPHeaderWithoutServiceField()` — a name that does say what it excludes,
which makes the silent one read as its complement.

This project has already shipped one NAV bug from misreading exactly this
convention (the CTS, 12 µs short, item 12). The convention *was* written
down — in `ctsNavDuration`'s javadoc, in a different class in a different
layer. Renamed to `PLCPPreambleAndHeaderDuration`, at the field, the getter
and the two NAV helper parameters that carried the same misleading name, and
documented at the definition.

The fourth NAV, for DATA frames, was the only one still inline in
`event_MPDUDeliv_req` while the other three were extracted — and so the only
one nothing tested, despite being the sole thing that tells a station which
heard the DATA but missed the RTS/CTS that an ACK is coming. Extracted as
`dataNavDuration` and covered.

The new test that matters is neither of those: **every NAV in an exchange
must expire at the same absolute instant**, the end of the ACK. Each existing
test checked one formula against its own hand-computed literal, so a change
to the convention could have updated them one at a time and left the chain
internally inconsistent with all of them green. The invariant cannot be
satisfied piecemeal, and it catches the 12 µs CTS error with the right sign.

## 2026-09-15 — the first error a student sees

`MobComp_assignment08.xml` ships pointing at `NameOfAlgorithm="MYALG"`, a
class the student is assigned to write. So the missing-algorithm error is,
for a good fraction of the course, the first output Jemula ever produces —
and it ended "Check NameOfAlgorithm in the scenario XML", sending the reader
to edit the one file the assignment does not want them to touch.

It now names the fully qualified class the loader looked for, the path to
create, the base class to extend and the constructor signature it needs, and
offers writing the class *before* renaming it. Six tests pin those, including
the ordering — presence alone is not the property that matters.

## 2026-09-15 — basic rates for control frames: measured, then left off

The question was whether to make Jemula model 802.11's rule that CTS and ACK
go out at a basic rate. It was tempting to answer from principle — the
standard requires it, and `basic="true"` is `#REQUIRED` of every
`<aPhyMode>`, which reads like the model intends to use it. That would have
been a guess: the path had never executed in this codebase's life
(`useBasicModesForCtrl` appears in no scenario and until today was not even
declarable), and `getBasicPhyMode` itself was broken until today.

So it was measured instead. Each scenario run twice, switch off and on:

| scenario | PHY mode | throughput | mean delay |
|---|---|---|---|
| `HelloWorld_FourStations` | 6 Mb/s | 0.00% | 0.00% |
| `tcp` | 6 Mb/s | 0.00% | 0.00% |
| `MobComp_assignment04` | 54 Mb/s | −2.45% | −1.11% |

**The measurement validates itself.** The two zeros are not "no effect
observed" — they are the only possible answer: 6 Mb/s is the lowest basic
rate, so the basic rate for a 6 Mb/s frame is 6 Mb/s and the selection cannot
change anything. An effect there would have meant the selection was wrong. At
54 Mb/s the ACK moves to 24 Mb/s, adding roughly 4 µs to a ~136 µs exchange —
about 3% predicted by hand against 2.45% measured.

**Left off, and the reasoning matters more than the verdict.** GUIDE rule 1
permits behaviour changes that fix something *wrong*. Sending ACKs at the data
rate is not wrong the way the metres/channel-number conflation was wrong, or
the way the π² precedence bug was wrong — nobody typed the wrong operator.
It is a deliberate `if/else` with a chosen default, i.e. a simplification of
the kind simulators legitimately make. Defects get fixed; modelling options
get exposed, documented and measured. Flipping this default would move every
published figure in an active course by ~2.5% in exchange for a refinement
nobody had asked for.

What changed instead: the mechanism is now reachable (the attribute is
declared in the DTD), correct (it reads `basic="true"` rather than indexing
the mode table by position), tested, and documented in the README with the
numbers above. Anyone who wants standards-accurate control-frame timing turns
it on per scenario and re-baselines.

## 2026-09-15 — one RNG for the whole simulation, and one assignment that cannot see past it

Jemula draws every random number in a run - backoff slots, traffic arrival
times, channel errors - from a single `java.util.Random` seeded by
`<JE802StatEval seed="...">` (`JE802Control.createControlElement`). One stream,
shared by every station and every component.

That is fine for reproducibility and quietly fatal for the comparison the ETH
course asks students to make. `MobComp_assignment04.xml` and
`MobComp_assignment04_modified_dot11EDCACWmin.xml` are byte-identical apart
from `dot11EDCACWmin` (5 -> 8) and the results path, and both fix `seed="1"`.
But CWmin is precisely the parameter that changes how many random numbers the
backoff draws, so every later draw in the run shifts to a different consumer.
The two runs do not share a random realisation at all.

**Measured, six seeds per arm:**

| | mean | range | spread | sd |
|---|---|---|---|---|
| CWmin=5 | 5.0932 | 5.0171-5.2022 | 3.63% | 0.0720 |
| CWmin=8 | 5.1155 | 5.0177-5.1669 | 2.92% | 0.0595 |

| seed | effect of CWmin 8 vs 5 |
|---|---|
| 1 (shipped) | +0.86% |
| 2 | +1.31% |
| 3 | **-1.93%** |
| 4 | +2.44% |
| 5 | +0.50% |
| 6 | **-0.50%** |

Mean effect **+0.45%**, standard deviation of the per-seed effect **1.51%** -
the noise is more than three times the signal, the two arms' ranges overlap,
and the sign is negative for two of six seeds. A rough sample-size estimate
from these numbers puts **~44 seeds** at the point where a 95% interval would
merely exclude zero; that is about fifty minutes of compute to establish that
the effect is non-zero, before measuring it.

Note also that the shipped `seed="1"` gives +0.86%, nearly double the
six-seed mean. A student running the scenario as distributed gets an
unusually clean-looking positive result.

**This is not a general indictment of the simulator, and that is the useful
part.** The same treatment applied to the packet-size assignment:

| comparison | seed spread | effect |
|---|---|---|
| `MobComp_assignment03`, 1000B vs 120B | **0.02%** | **-80%** |
| `MobComp_assignment04`, CWmin 5 vs 8 | **3.63%** | +0.45%, sign unstable |

Assignment 03 is perfectly well-conditioned - an enormous effect against
almost no run-to-run variation. It is specifically the CWmin comparison that
is under-powered, and specifically because the parameter under test is the one
that re-phases the shared stream.

**What was done about it.** No behaviour change: `jemula802/resources/sweep_seeds.py`
runs a scenario across N seeds, or compares two scenarios seed for seed, and
states plainly whether the difference is resolvable ("the difference CHANGES
SIGN across seeds - do not report the mean difference as the effect" vs "the
two ranges are disjoint"). On the 03 pair it returns the confident verdict; on
the 04 pair it refuses to.

**Left as a decision, not taken.** Giving each stochastic component its own
stream derived from the seed (common random numbers) would remove the
re-phasing of traffic generation and channel errors, and is the standard
variance-reduction answer. It would not remove all of it - the backoff stream
itself still re-phases when CWmin changes - and it moves every published
number in the repository. Recorded here rather than done, because sweeping
seeds is the statistically sound habit to teach either way.

## 2026-09-15 — the same question, pointed at the event bus

The DTD sweep asked "for every knob the configuration exposes, what reads it?"
The event bus is the same kind of surface: events are created as
`new JEEvent("name", ...)` and dispatched by chains of
`eventName.equals("name")`, with nothing connecting the two sides - not the
compiler, not a shared constant, not an enum. So the same cross-check applies,
and it found a four-link chain that no scenario could reveal.

1. `JE802_11Mlme` answered `increase_phy_mode_request` and
   `decrease_phy_mode_request`. **Nothing in either source tree ever sent
   them**, so both branches were unreachable.
2. Had they been reached, they forwarded `increase_phy_mode` /
   `decrease_phy_mode` to a backoff entity, which has no arm for either name -
   so `JE802_11BackoffEntity.event_handler` would have fallen into its final
   `else`, called `error()`, and aborted the run. An API wired to crash, one
   hop from the class that advertised it.
3. The destination was wrong in the model regardless. A backoff entity is per
   access category; the PHY mode is a single value per station
   (`JE802_11Phy.theCurrentPhyMode`). Per-AC rate control is not something this
   simulator represents, so implementing the events would have meant changing
   the model rather than filling in a gap. That is what settled deletion over
   completion.
4. Separately: `JE802_11BackoffEntity` dispatched any event name *containing*
   `"MLME"` to `event_MlmeRequests`, whose only non-error branch tested
   `equals("undefinded")` - a string that cannot contain `"MLME"`. A guard
   false by construction, inside a method nothing could reach, since no event
   name in either tree contains `"MLME"` either.

All four deleted. `JE802_11Mlme`'s class javadoc now states how an algorithm
actually changes the PHY rate - `mac.getPhy().setCurrentPhyMode(...)`,
directly, as `layer2_802Algorithms.Phymode` does - because that is what a
student went looking for when they found the broken events.

**Made permanent** by `architecture/JEEventNameConsistencyTest`: every
constructed event name must have a dispatch arm. Only that direction is
asserted - "handled but never sent" has legitimate instances, since timer
event names arrive as constructor arguments
(`new JE802_11TimerNav(..., "nav_expired_ind", ...)`) where a scan of
construction sites cannot see them. The test first asserts it found >80 files,
>40 names and >40 dispatch arms, so a refactor that changed how events are
built makes it fail rather than pass while matching nothing.

No behaviour change: `verify --quick` is 18 ok, 0 failed.

## 2026-09-15 — the sweep's third surface: XML element and attribute names

The DTD declares elements and attributes; the code looks them up with
`getElementsByTagName`, `xpath.evaluate` and `getNodeName().equals`. Same
two-sided string seam as the scenario attributes (Phase 35) and the event bus
(Phase 39), so the same cross-check applies.

One name the code looks up is **not declared anywhere in the DTD**:
`MeshRoute`, in `JE802TrafficGen`. Following it turned up three input formats
for static multi-hop routes, all of which the schema rejects. Verified by
running each rather than by reasoning about XML's `NMTOKEN` production:

| form | validator's response |
|---|---|
| `<MeshRoute .../>` child element | undeclared element |
| `MeshRoute="(2,6);(3,6)"` attribute | `Attribute "MeshRoute" must be declared for element type "JE802TrafficGen"` |
| `DA="(2,6)"` address-with-channel | `Attribute value "(2,6)" of type NMTOKEN must be a name token` |

The parsing code handles all three, and the first branch emits
`"old mesh route format found, please change to new one!"` - advising a
migration to a format that is equally unusable. Since Phase 18 a DTD violation
aborts the run, so none of this can be reached from a valid scenario, and no
scenario in the repository uses any of it.

**Not fixed, because the fix is a trade rather than a correction.** Making it
reachable means declaring the `MeshRoute` attribute and relaxing `DA` from
`NMTOKEN` to `CDATA` - and that last one weakens validation on an attribute
every scenario sets, losing the check that currently catches a malformed
address. Both halves are needed together: `MeshRoute` supplies the
intermediate hops, and the parenthesised `DA` supplies the final hop's
channel, without which the destination silently defaults to channel 6.

Recorded with the other unfinished multi-channel work. It is the same shape as
`useBasicModesForCtrl` (Phase 35) - a complete implementation behind a schema
that forbids its input - and the third instance of it found this way.

## 2026-09-15 — a fifth inert control, and why the earlier sweep missed it

`dot11EDCATXOPLimit` is `#REQUIRED` by the DTD, set to `3008` in all 339
`<MIB802.11e>` elements in the repository, parsed by
`JE802_11BackoffEntity`, and exposed by a getter and a setter. **No logic
anywhere reads it.** There is no TXOP bursting in this simulator: a station
that wins contention sends one frame exchange and contends again.

A transmission opportunity is a core EDCA concept - it is the mechanism by
which a high-priority access category gets to send a burst rather than one
frame. A student reading a scenario sees it configured and has no reason to
doubt it is modelled.

**The methodological point is why the Phase 35 sweep did not find it.** That
sweep asked, for every DTD-declared attribute, whether its name appears as a
string literal in the source. `dot11EDCATXOPLimit` does appear - in the
`getAttribute` call that parses it. It passes a check for "is this read from
the XML?" and fails a check for "does the value reach any behaviour". Those
are two different questions and only the second one matters:

- **Level 1 inertness** - never parsed at all. `orthogonalChannelDistance`,
  `basic="true"`. Findable by matching attribute names against string literals.
- **Level 2 inertness** - parsed, stored, exposed, and never read.
  `dot11EDCATXOPLimit`. Only findable by following the field.

Level 2 is the harder and more convincing kind, because every visible sign
says the control works. It surfaced here from a different sweep entirely -
public methods with no caller - which flagged `setDot11EDCATXOPLimit`
alongside three sibling setters (`setDot11EDCACWmax`, `setDot11EDCAPF`,
`setDot11EDCAAIFSN`) that turned out to be genuinely live extension API for
student algorithms. Checking which of the four actually feed logic is what
separated them.

**Not fixed.** Implementing TXOP is a modelling change that would move every
published number, with no specification in the repository to implement
against. Removing the attribute would mean editing all twenty scenario files
plus the DTD to delete a value that costs nothing to carry. Documented at the
field instead, in the words a reader needs: parsed, and read by nothing. The
one test that touches it is now labelled as a parse round-trip rather than
coverage of TXOP behaviour.

## 2026-09-15 — five more, from following the field instead of the name

Extending the level-2 sweep from `dot11EDCATXOPLimit` to every DTD attribute -
find where the parsed value lands, then ask whether that field is read
anywhere beyond its own declaration, parse, getter and setter - turned up four
more, and one dead accessor:

| attribute | scenario value | consequence |
|---|---|---|
| `dot11FragmentationThreshold` | 512 | no fragmentation anywhere in either tree |
| `dot11EDCAMSDULifetime` | 1000 | no per-access-category queue aging |
| `dot11MaxTransmitMSDULifetime` | 1000 | no transmit-side aging |
| `dot11MaxReceiveLifetime` | 1000 | no receive-side aging |
| `dot11MacAddress4_byte` | - | getter with no caller |

**Fragmentation is the one that matters.** Every scenario pairs
`dot11FragmentationThreshold="512"` with 1500-byte data frames, so a reader
would expect each of those to become three fragments with their own
acknowledgements. `grep -i fragment` across both source trees returns one hit,
in an unrelated comment about DOM fragments. Frames go on the air whole. That
changes airtime, collision exposure and retransmission cost - it is a
modelling gap, not an unused knob.

**Three of the four candidates the first pass produced were false positives**,
and the reason is worth keeping: the heuristic counted mentions of the *field*
and so missed reads that go through a getter. `showPlot`, `theCenterFreq_MHz`
and `dot11WepEncr` are all live, read at
`JE802_11Mlme:256`, `JEWirelessMedium:183/450/456` and
`JE802_11BackoffEntity:1386` respectively. A sweep like this produces
candidates, never verdicts; each one has to be walked by hand, and saying so
is the difference between a finding and a wrong claim.

**Nothing implemented, everything documented.** Each field now says at its
declaration that it is parsed and unread, and the README has a "What the model
does not include" table so the boundary is visible without reading source.
Implementing any of these is a modelling change that would move every
published number, with no specification in the repository to implement
against - a decision for whoever owns the course, not a defect to fix.

For contrast, and to show the sweep discriminates rather than flagging
everything: `dot11EDCAAIFSN`, `dot11EDCACWmin`, `dot11EDCACWmax`,
`dot11EDCAPF`, `dot11RTSThreshold`, `dot11ShortRetryLimit` and
`dot11LongRetryLimit` all feed live logic. All eleven parse identically.
## 2026-09-15 — the six open decisions, taken

All six were handed back with "decide what makes sense in the context of the
app". Recorded here with the reasoning, because the *split* matters more than
any individual answer: three different verdicts came out of one principle, and
one of them was reversed by a measurement taken while deciding.

### The principle

This project has converged on a single rule, arrived at separately for a
missing algorithm class, an unknown traffic type, an inconsistent PHY-mode
table and a DTD violation: **a scenario that cannot be simulated as written
must fail, not produce plausible numbers for a different configuration.**

So the question for each decision was not "is this feature missing?" but: *is
this a simplification the model is entitled to make, or a configuration the
scenario asserts and the simulator ignores?* The first is legitimate and needs
documenting. The second is a silent wrong answer and needs fixing.

### Made honest: fragmentation and TXOP

`dot11FragmentationThreshold="512"` against 1500-byte data frames is not a
simplification. It is a scenario stating that every data frame goes out as
three fragments with their own acknowledgements. They went out whole.
`dot11EDCATXOPLimit="3008"` likewise claims a station may hold the medium for
just over 3ms; it never held it for more than one exchange.

Both are now fixed in two halves, and neither half works alone:

- **The scenarios declare what the model does.** 802.11 spells "do not
  fragment" as 2346 and "no transmission opportunity" as 0. All 20 scenario
  files now say so - 274 fragmentation thresholds and 339 TXOP limits.
- **Asking for anything else stops the run.**
  `JE802_11Mac.fragmentationProblem` and
  `JE802_11BackoffEntity.txopProblem` reject the configuration with a message
  naming the value, the replacement, and the consequence (airtime, collision
  exposure and retransmission cost would describe a different configuration).

Changing only the values would leave the next author free to write 512 again
and get silence. Adding only the guard would reject all twenty shipped
scenarios. Nine tests cover the pair, including the boundary - one below the
"off" value is a request to fragment, the value itself is not.

**No numbers moved** - and how that was established is worth recording,
because the first instrument said otherwise.

Checksums of all 1266 baseline files were taken before the change. Afterwards,
514 differed: 19 scenario copies, as predicted, and **all 495 `.m` files**,
which was not. A raw `sha256` is the wrong instrument for a `.m` file: Jemula
stamps a wall-clock timestamp into its header and after its closing `];`, so
every `.m` is byte-unstable by construction. That is precisely why
`compare_file` strips those two lines, and a checksum does not.

Settled by running one scenario twice with nothing changed at all: **0 `.csv`
files differed, 15 `.m` files differed, and every differing line was a
timestamp.** So the 495 are timestamp churn. The proof that no number moved is
the other half of the same measurement - not one `.csv` changed, and the
`.csv` carries the identical data without the timestamp.

### Reversed by a measurement: the MSDU lifetimes

These were about to be grouped with the two above and given an honest
"effectively never" value. Then the obvious question got asked: *at the
configured 1000 ms, would the lifetime ever actually bind?*

**The largest delay anywhere in the baselines is 1134.9 ms**, in
`MobComp_assignment07` - above the lifetime every scenario configures.

**That was then over-read, and the correction is the useful part.** The first
conclusion drawn was "if the lifetime were implemented that frame would have
been discarded, so the delay tail is distorted". It does not follow. The delay
that statistic reports is *end-to-end*: `JE802StatEval` computes
`now - tcpPacket.getCreationTime()`, from the packet's creation in TCP to its
exit from the system, which spans TCP buffering, routing queues and every hop
of a multi-hop path. An MSDU lifetime governs residency in a single MAC
transmit queue - one component of that total, and in a routed scenario
possibly a small one.

So the honest position is that the question is **open**: 1134.9 ms end-to-end
is consistent with a frame sitting 50 ms in each of several MAC queues, and
equally consistent with one sitting 1.1 s in a single queue. Nothing
distinguishes them without measuring MAC queue residency directly, which is a
short instrumentation run of exactly the kind that settled the pi-squared
reachability question.

Recorded this way rather than as a defect because the difference matters:
"configured value exceeded somewhere in the system" is not the same claim as
"configured value exceeded where the feature would apply", and only the second
one justifies changing behaviour.

### Then measured, and the first answer was right after all

A probe timestamping each frame as it enters a MAC transmit queue and reading
the clock again on dequeue:

| scenario | max MAC transmit-queue residency | vs the 1000 ms lifetime |
|---|---|---|
| `MobComp_assignment07` | **1260.3 ms** | **over** |
| `MobComp_assignment01` | 839.5 ms | under, by 17% |
| `MobComp_assignment04` | 121.7 ms | comfortably clear |

A frame genuinely sits in a single MAC transmit queue for 1.26 seconds in
`MobComp_assignment07`. A conforming station would have discarded it at 1
second. So the claim now holds *as a claim about where the feature applies*,
which is what was missing before - and note that the correction was still
worth making: the original was true by luck, resting on a statistic that does
not measure what it was being asked to measure. Being right for the wrong
reason is not a position you can build on, and one instrumented run turned it
into one you can.

Worth noting the queue residency (1260 ms) exceeds the largest end-to-end
delay ever sampled (1134.9 ms), which sounds impossible and is not: the delay
statistic only counts packets that were *delivered*, so a frame that waits
that long and is then dropped at the retry limit never appears in it.

**What implementing it involves** - and this too was got wrong first time. An
earlier note here claimed the machinery already existed, citing
`JE802_Mpdu.getLastArrivalTime()`. It does exist and it is unused, but it is
set on *received* MPDUs (`theMpduRx.setLastArrivalTime(...)`) - a receive-side
timestamp, not a transmit-queue enqueue time. There is no enqueue timestamp:
`JE802_11TransmitQueue` is a bare `List<JE802_11Mpdu>` with none. So the work
is: per-frame enqueue times in the queue, an expiry sweep from the head (FIFO
makes expiry a prefix), discard accounting through the existing statistics,
and notifying the layer above. Real work, and it moves baselines - at minimum
`MobComp_assignment07`, whose delay tail loses its longest-waiting frames.

**Verdict: implement it, as scoped work.** Not done here, because it moves
baselines and deserves deliberate design rather than a session-end edit. Worth
knowing before starting: the machinery already exists and is unused -
`JE802_Mpdu.getLastArrivalTime()` (which turned up in the never-called-methods
sweep), the discard counter behind `setTheDiscardCnt`, and the
`TCPPacket_discarded_ind` event. The missing piece is the check.

The same reasoning applies to `dot11MaxTransmitMSDULifetime` and
`dot11MaxReceiveLifetime`, which are also 1000 ms.

### Left alone, with reasons

**Basic rates for control frames stay off.** Sending an ACK at the data rate
is a simplification the model is entitled to make - nobody typed the wrong
operator, it is a deliberate `if/else` with a chosen default. Measured at
-2.45% on a 54Mb/s scenario and exactly 0.00% where the data rate is already
the lowest basic rate. Now reachable, correct, tested and documented; flipping
the default would move every published figure for a refinement no assignment
studies.

**One RNG for the whole simulation stays.** Per-component streams would remove
the re-phasing of traffic and channel draws but not of the backoff itself,
which is the dominant term in the case that motivated it. `sweep_seeds.py`
gives students the statistically sound method instead, which is the better
lesson either way - and the variance reduction from common random numbers is
unmeasured, so committing to a restructure would be acting on a hypothesis.

**Mesh-route input stays unreachable.** This is the one that looks
inconsistent with the rest and is not. Making it usable needs a `MeshRoute`
declaration and relaxing `DA` from `NMTOKEN` to `CDATA` - but the deeper
reason to decline is that it is the *input path to a subsystem already marked
unfinished*. Opening an input to a feature whose queue drain is missing and
whose per-channel broadcast calls `error()` would invite precisely the silent
wrong answer being eliminated everywhere else. If multi-channel is ever
finished, enabling its input is part of that work, not a prerequisite.

**Multi-channel stays experimental**, as decided earlier.

**JaCoCo stays out of the build.** A permanent dependency for a one-off
measurement, in a codebase a student may build years from now - the same
argument `build.gradle.kts` already makes about the JDK pin. The class-level
reachability sweep covers the question that actually needed answering.

## 2026-09-16 — dot11EDCAMSDULifetime implemented

The one gap the previous entry concluded should be *built* rather than
documented. Frames now leave a transmit queue by expiry as well as by
transmission.

**What was added.** `JE802_11TransmitQueue` stores each frame with the instant
it was enqueued (a small `record Queued`, not a second parallel list that has
to stay index-aligned), and `removeExpired(now, lifetime)` returns everything
that has waited too long, oldest first.
`JE802_11BackoffEntity.discardExpiredFrames` counts each one through the
existing statistics and reports it as `MSDU_discarded_ind`.

**Three details that needed checking before writing a line of it:**

- *A prefix scan is complete, not an approximation.* The queue is a strict
  FIFO and the scheduler's clock never goes backwards, so enqueue times are
  non-decreasing head to tail and the expired frames are exactly a prefix.
  Confirmed that `discardQueue` only ever drains and never re-inserts, which
  is what could have broken the ordering.
- *The discard must be reported as a non-queue-full discard.*
  `MSDU_discarded_ind`'s second parameter is a queue-full flag, and
  `JE802_11Mac.handleMsduDiscardedInd` forwards the event upward **only when
  it is false**. An expired frame is genuinely lost, so `false` is correct;
  `true` would have silently swallowed the loss before it reached the layer
  above.
- *The discard loop must not use the inherited `parameterlist` field.* That
  field is aliased to the payload of whatever event is being handled, so
  clearing it to build a new payload erases the delivered event's own -
  `discardQueue` documents the same hazard. A local list is used.
  (`JEEvent` does copy the list it is given, so the loop itself is safe.)

**Expiry is checked at two points**, when the queue is serviced and when a
frame is offered to it. The second is not redundant: without it a queue could
stay full of frames that will never be sent and reject fresh ones.

**A lifetime of zero or less disables expiry** rather than discarding
everything on contact. 802.11 gives no meaning to a zero lifetime, and a
scenario typo that silently dropped every frame a station queued would be a
spectacular way to produce plausible-looking nothing.

### What it did to the results

| | `MobComp_assignment07` | `HelloWorld_FourStations_routing` | `assignment01` | `assignment04` |
|---|---|---|---|---|
| frames expired | 16,601 | 31 | **0** | **0** |
| packets delivered | -1 | unchanged | unchanged | unchanged |
| longest delay | **1134.9 -> 990.1 ms** | unchanged | unchanged | unchanged |
| offered (attempts) | +0.14% | +0.22% | unchanged | unchanged |

The two zeros are a check, not an absence: measured queue residency in those
scenarios peaks at 839 ms and 122 ms, both under the 1000 ms limit, so nothing
*should* expire and nothing does. The implementation fires exactly where the
instrumentation said it would.

**16,601 frames discarded and one fewer packet delivered** is the result worth
dwelling on. It is not a contradiction: the queue in that scenario is
saturated, so discarding a stale frame frees a slot a fresh frame immediately
takes. An MSDU lifetime changes *which* frames are dropped, not *how many* get
through - it bounds latency and does not buy throughput. The delay tail moving
from 1134.9 ms to 990.1 ms, below the configured limit, is the mechanism doing
its job.

**Be careful what that bound covers.** The lifetime governs residency in one
MAC transmit queue. The reported delay is end-to-end and also includes TCP and
routing queues, so it is not capped at 1000 ms by this change - the worst case
landing at 990 ms here is a consequence, not a guarantee.

### Also noticed, not fixed

The queue-full branch of the enqueue path reports `theMpduData` - the frame
currently *in flight* - where `aMpdu` is the frame actually being dropped.
Latent: `handleMsduDiscardedInd` returns early for queue-full discards, so
nothing ever reads the wrong MPDU. Still wrong, and a trap for anyone who
later makes the IP layer care about queue overflows.

`dot11MaxTransmitMSDULifetime` and `dot11MaxReceiveLifetime` stay inert, and
their javadoc now says why rather than only that they are: the first is the
DCF-level equivalent superseded by the per-AC value just implemented, and the
second is a reassembly timeout in a simulator with no reassembly, downstream
of a fragmentation feature that is refused at load.

