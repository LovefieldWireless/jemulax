# Performance findings (Phase 0.4), ranked by impact — for Phase 3

Produced by a background agent that read the actual DES kernel and hottest
MAC/PHY/medium classes. All findings below are claimed behavior-preserving;
each still gets verified against the golden master when acted on in Phase 3.

**Confirmed hot path:** `JEEventScheduler.schedule()`
(`kernel/JEEventScheduler.java:138-158`) → `eventList.removeFirst()` →
`HandlerMap.get(id).event_handler(event)`, once per event, for the whole run.
Everything below sits in or under that loop.

1. **Gate `message()` string-building behind a level check — biggest win,
   near-zero risk.** `JEmula.message(String, int)` (`kernel/JEmula.java:76-88`)
   only decides whether to *print* after the caller has already built the full
   string via concatenation. Every hot-path `event_handler` does this per
   event (e.g. `JE802_11BackoffEntity.java:231-233`), building throwaway
   strings >99% of the time since `debuglevel` defaults to 70 and
   `verbose=false`. Fix: add `protected boolean isLoggable(int level)` on
   `JEmula` mirroring the existing condition, guard each hot call site with
   `if (isLoggable(30)) message(...)`. Byte-identical output, zero wasted
   concatenation when logging is off.
2. **Replace `Vector<Object>` with `ArrayList<Object>` for event parameters —
   big win, mechanical but wide.** Every event carries its parameters in a
   `Vector` (`kernel/JEEvent.java:61-71`, plus every MAC/PHY/medium call site
   building parameter lists) — `Vector` synchronizes every access despite the
   simulator being single-threaded throughout (confirmed: no thread
   pools/executors anywhere in kernel or MAC/PHY/medium code). Swap type
   throughout the event/parameter path; iteration order and `get`/`elementAt`
   semantics are identical, only the synchronization overhead disappears.
3. **`JEEventList` double-lookup on insert — small, safe win. Do NOT swap the
   data structure.** It's already a `TreeMap<Long, LinkedList<JEEvent>>`
   (O(log n) insert/pop, not the naive linear scan originally hypothesized).
   `add()` (`kernel/JEEventList.java:51-62`) does `containsKey` then `get` —
   two tree traversals; replace with one `computeIfAbsent`. **Important
   constraint:** same-timestamp events are served FIFO via each bucket's
   `LinkedList` insertion order — `JEEvent.compareTo()` only compares time.
   Do not replace this structure with `java.util.PriorityQueue` (not stable,
   no secondary key) without first adding an explicit sequence-number
   tiebreaker to `JEEvent.compareTo()`, and even then verify against the
   golden master — 802.11 scenarios routinely have many same-slot events, so
   losing FIFO tie-break would silently change output.
   *Update December 2026: replaced after all, by a structure with the same
   order.* The tree took over 40 % of the time of a busy cell. The list now has
   a FIFO array per time, found through a hash table and served through a heap
   of times. `JEEventListTest` runs 200 random sequences of additions, removals
   and cancellations against the old `TreeMap` of lists.
4. **Array-indexed handler dispatch instead of `HashMap<Integer,
   JEEventHandler>`.** Handler IDs are dense, sequential, zero-based ints
   assigned once at construction (`JEEventHandler.java:45,67`) — replace the
   map in `JEEventScheduler` with an `ArrayList<JEEventHandler>` indexed
   directly by id. O(1) array read instead of box + hash + bucket traversal,
   once per event dispatched.
5. **`JE802PhyMode` bit-error-probability table: `HashMap<Integer,Double>` →
   `double[]`.** Already correctly memoized at setup (good), but keyed by
   dense small ints from a parsed list and queried per-receiver per-
   transmission in the medium's hottest method. A `double[]` (with a sentinel
   for "not present") replaces box+hash+null-check with a direct indexed read.
6. **Precompute `crossChannelInterference(a,b)` once per channel pair.**
   (`layer0_medium/JEWirelessMedium.java:365-368`) is a pure function of two
   channel IDs drawn from a small fixed set configured once at startup, yet
   recomputed from scratch inside the innermost transmit-start/end loops.
   Precompute a small lookup table once in the constructor.
7. **The O(n)-per-transmission interference summation in `JEWirelessMedium`
   (lines 139-274, `calcInterference` at 347-363) is inherent, not a bug —
   leave it alone.** Each receiver's SINR genuinely depends on every
   concurrently active transmitter; this is the physically-required
   computation, not an accidental inefficiency. It is the dominant *real* cost
   for many-station/long-duration scenarios (e.g. the resource-sharing
   competition). An incremental-recompute reformulation is possible in
   principle but is a large, floating-point-order-sensitive rewrite — scope
   separately and only if profiling after items 1-6 shows it's still the
   bottleneck that matters.

## Explicitly checked, no action needed
- No threading/synchronization overhead anywhere beyond the `Vector` usage
  above — confirmed single-threaded throughout.
- Per-event XML/XPath/reflection: none found outside construction-time
  parsing (matches the existing understanding that config parsing is a
  one-time setup cost, not a hot-path problem).
- `JETime`/`JEEvent` allocate a new instance per arithmetic operation
  (`plus`/`minus`/`times`) — idiomatic for a small immutable long-wrapper, low
  cost, not worth the correctness risk of mutating a shared "now" object.
- GUI/JFreeChart overhead when `showGui=false` was **not** audited in this
  pass (out of the time-boxed scope) — follow-up grep of `JE802Gui`/JFreeChart
  call sites gated on `showGui` still needed before Phase 3 closes.

## Sequencing note for Phase 3
Items 1, 4, and 5 are essentially risk-free and mechanical — good candidates
to fold into Phase 2's module cleanup of `kernel/` and `layer1_802Phy/`
directly rather than waiting for a separate Phase 3 pass. Items 2, 3, and 6
touch more files or have a stated correctness constraint — treat as their own
Phase 3 changes, each individually gated on the golden master. Item 7 is a
"do not touch without a very good reason" note, not a task.

---

## Added 2026-09-13: determinism, measured, and then made free

**RESOLVED.** The measurement below was taken and the answer was "yes, it
costs too much", so the design changed. Current state: the maps are
`HashMap`s and the iteration order lives beside them in a sorted
`rxAddressesAscending` list. Measured on `MobComp_assignment04`, medians of
three runs:

| interference maps | median |
| --- | --- |
| `TreeMap` | 74.31s |
| `HashMap`, unspecified order | 67.73s |
| `HashMap` + sorted list (current) | 67.96s |

So the specified order now costs 0.3% instead of 9.7%. Both orderings are
ascending by station address, so output is byte-identical; confirmed by a
full golden-master verify.

The original analysis follows, because the reasoning is what matters if
anyone touches this again.

---

### Original note: determinism was bought with a hot-path cost

`JE802MediumTxRecord`'s `rxInterference_mW` / `rxMaxInterference_mW` were
changed from `HashMap` to `TreeMap`, because `getRxStations()` returns that
key set and the caller draws one random number per receiver with a non-zero
packet-error probability - so **iteration order decides which random number
reaches which station, and therefore decides simulation output.** `HashMap`
order for `Integer` keys is unspecified, so reproducibility rested on an
implementation detail that a JDK upgrade could have shifted silently.

Note `LinkedHashMap` would NOT have fixed this: the receiver set is built as a
`HashSet` in `addTransmittingPhy` before being handed to `addRxStations`, so
the *insertion* order was unspecified too. A sorted order is the only one
available that does not depend on an unspecified detail.

**The cost lands exactly where finding 7 above says not to touch.** The
per-receiver loop is the acknowledged inherent hot path, and each iteration
does a `getMaxInterference(addr)` lookup - now O(log n) instead of O(1).

**If that measures as material, the fix keeps both properties** rather than
trading one for the other: hold the values in a `HashMap` (O(1) lookups) and
keep a separate sorted array of receiver addresses for iteration, rebuilt in
`addRxStations` (called once per transmission record) and insertion-sorted in
`addRxStation`. Iterating a plain `int[]` is faster than either map, so the
result would beat the original *and* be deterministic.

That is strictly more code, so it is worth doing only if the measurement
justifies it. **Measure first:** time one mid-size scenario
(`MobComp_assignment04.xml`) both ways. The two produce byte-identical output
- both iterate in ascending address order - so this is a pure
performance decision and needs no re-baselining either way.

*(Measured: +9.7%. Implemented as described. See the resolution above.)*
