# Power-based reception and bounded capture in JemulaX

Technical model specification and paper draft, 16 December 2026.

## Abstract

JemulaX can model multiple arriving wireless signals as additive interference
while selecting at most one frame for decoding. A signal must exceed an absolute
received-power threshold and an acquisition SINR threshold before it can become
a reception candidate. During an initial bounded capture window, a sufficiently
stronger newly arriving signal can replace the candidate. After synchronization,
the receiver keeps its selection. Signals that were never selected continue to
contribute interference until their final bit arrives. Header acquisition and
packet decoding use separate checks against the receiver-local signal history.
This document specifies an optional discrete-event abstraction, its parameters,
its tests and its limitations. Validation here establishes software behavior
under controlled synthetic scenarios. Hardware calibration and comparison with
measured reception traces remain future work.

## Motivation and scope

The legacy PHY increments its concurrent-reception counter for every delivered
same-channel signal and rejects overlapping frames. Consequently, even a signal
that cannot be decoded can block a later strong frame. The new model separates
signal energy, acquisition and decoding. It supports zero-delay and delayed
media through the same receiver-local arrival mechanism.

Enable the model explicitly on the single shared medium element.

```xml
<JEWirelessChannels receptionModel="power" timeOfFlight="true"
    AttenuationCoeff="2" orthogonalChannelDistance="1" CoverageRange_m="600000">
    <!-- Existing channel declarations -->
</JEWirelessChannels>
```

Omitting `receptionModel`, or setting it to `legacy`, retains the legacy PHY.
`timeOfFlight` remains independently selectable. Existing scenarios therefore
retain their numerical behavior unless the new reception model is requested.

## Signal arrival and energy accounting

For transmitter i and receiver r, propagation delay is

    d_ir = round(distance_ir / c)

where rounding is to the nearest scheduler microsecond and c = 299,792,458 m/s.
With flight time disabled, d_ir = 0. Each received signal occupies the half-open
interval [transmission_start + d_ir, transmission_end + d_ir).

The path loss and antenna gains are sampled at emission, from the same positions
as the flight time. Stations on a geographic trace or inline waypoints are moved to
their interpolated position first. The legacy PHY without flight time keeps the
position of the last mobility update. The current simplified
adjacent-channel leakage factor scales power before it contributes to receiver
interference. Only same-channel signals can become reception candidates.

For a candidate s, all powers use linear milliwatts.

    SINR_s(t) = P_s / (N_r + sum(P_i(t), i != s))
    N_r = thermal_channel_noise_mW * 10^(noiseFloor_dB / 10)

The thermal noise calculation and propagation/antenna formulas are inherited
from the existing medium. All signals admitted by the existing attenuation/link
table contribute energy, including signals below the acquisition threshold and
signals addressed to other stations. That link table still bounds what energy
the simulator knows about.

The scheduler drains ordinary events at a timestamp, including newly generated
ordinary events at that timestamp, before it runs deferred work. Deferred work
uses ascending numbered phases and a per-phase key to coalesce repeated requests.
Callbacks may enqueue ordinary events, which drain before the next phase begins.
A phase is closed before its callbacks execute. Registering work for a closed
phase at the same timestamp raises an error. This prevents late signal production
from silently reopening a receiver decision already made.

Power reception uses four phases.

| Phase | Receiver work |
|---|---|
| 0 | Account preceding energy, remove all ending signals, add all starting signals |
| 1 | Complete previously selected receptions |
| 2 | Choose from the complete set of new same-timestamp arrivals |
| 3 | Evaluate preamble/header completion against the settled energy history |

The medium orders receivers by MAC address and signals by source address,
sequence number and emission timestamp. This also stabilizes floating-point
summation and seeded packet-error draws under arrival insertion permutations.
This ordering does not break acquisition ties. A unique strongest new arrival
must pass the acquisition gates. Equal-power strongest new arrivals select none.

Intervals with zero duration are ignored. Two frames whose intervals merely touch
do not overlap. Header completion at a signal-change boundary uses the energy
history up to that boundary. Completion of an older selected frame precedes
acquisition of a new frame at exactly the same timestamp.

CCA sums arriving energy separately from frame selection and retains the existing
`channelBusyThreshold_dBm` threshold. Receiving a weak frame is not required for
that frame's energy to contribute to interference or carrier sensing.

## Acquisition and capture

For the unique strongest new same-channel arrival in a timestamp batch, the PHY evaluates two gates.

    P_new >= detection_threshold_mW
    SINR_new(arrival) >= acquisition_threshold_linear

If either fails, the signal contributes only interference. The receiver never
revisits an already-arriving signal after conditions improve. A later preamble
arrival is required for a new acquisition attempt.

If the receiver is idle and not transmitting, a passing arrival becomes its
candidate. The first candidate opens a capture window ending at
first_candidate_start + captureWindow_ms. A new passing arrival can replace the
candidate only if all the following hold.

* The header has not synchronized.
* Arrival time is strictly before the original window end.
* New power is strictly greater than the selected power.
* The power ratio is at least 10^(captureMargin_dB / 10).

The capture window does not restart after replacement. Equal-power strongest arrivals in the same batch do not acquire the receiver.
Equal-power later signals do not replace an existing candidate. A replacement begins decoding its own preamble at its
own arrival time. Header completion occurs at that arrival plus the configured
PLCP preamble and header duration. Pending callbacks for abandoned candidates
are ignored by receiver-local reception identity.

At header completion, the selected signal's minimum SINR over its entire
preamble/header must meet the acquisition threshold. Successful synchronization
notifies the MAC and makes the received duration/NAV field available. A failed
header never installs its NAV. The selected signal remains selected until it
ends even if its header fails. A stronger fresh arrival within the original
window may already have replaced it before that decision.

Starting a local transmission or switching channel clears selection. An arrival
during local transmission cannot acquire the receiver. Old completion events
cannot deliver a cleared reception. These rules implement half-duplex operation.
Fixed channels are the supported scenario configuration for this first model.

## Packet error decision

For the selected frame, the current abstraction conservatively uses the minimum
SINR over the complete frame, including its preamble/header. It converts this
ratio to decibels before indexing the scenario's `bitErrorProbabilitiesPerDb`
table through `JE802PhyMode.getPacketErrorProb`.

    gamma_dB = 10 * log10(min_t SINR_s(t))
    B = 8 * (MAC_header_bytes + frame_body_bytes)
    PER = 1 - (1 - BER(floor(gamma_dB)))^B

The existing table method handles negative dB as failure and values above the
table as zero error. The inherited implementation also treats missing/zero BER
entries as zero error. These tail conventions are assumptions of the existing
table model. Control frames include their MAC header bytes, so an empty body
does not make an ACK or CTS immune to packet errors.

The medium draws packet errors at signal completion using the seeded simulation
RNG. Delivery requires the selected identity, successful header synchronization
and a packet-error draw that did not jam the frame. The unconditional legacy
concurrent-reception rejection is bypassed in power mode.

The legacy path continues passing its existing arguments to the existing error
model. Power mode's explicit dB conversion and MAC-header length are scoped to
the new model. They are an additional reason for reporting the chosen reception
model when comparing results.

## Configuration

Parameters on each `JE80211PHY` are optional.

| Attribute | Default | Meaning |
|---|---|---|
| `rxDetectionThreshold_dBm` | This PHY's busy threshold, usually −82 dBm | Individual signal power needed for acquisition |
| `rxSyncThreshold_dB` | 4 dB | Arrival and minimum preamble/header SINR gate |
| `captureMargin_dB` | 5 dB | Required power advantage for replacement |
| `captureWindow_ms` | Smaller of 0.016 ms and preamble duration | Capture window from first eligible candidate |

All thresholds must be finite. Capture margin must be nonnegative, and capture
window must be between zero and the preamble duration. The window uses existing
`JETime(double)` conversion, which truncates fractional microseconds. A zero
window disables replacement while retaining power-gated acquisition and
SINR-based decoding. It does not restore the legacy overlap counter.

Example per-station configuration follows.

```xml
<JE80211PHY rxDetectionThreshold_dBm="-82" rxSyncThreshold_dB="4"
    captureMargin_dB="5" captureWindow_ms="0.016"
    ...>
```

The example ellipsis denotes the scenario's other required PHY attributes.

## Reproducible validation

Build the installed engine, then run the focused Java and end-to-end tests.

```powershell
.\gradlew.bat test :engine:installDist
py -3 -m unittest discover -s tools/tests -p test_power_reception.py -v
```

On macOS/Linux use `./gradlew` and `python3` respectively. The tests launch each
Java simulation in a separate process with a 30-second timeout, fixed seed and
one transmission attempt. Temporary scenarios and output are removed after each test; failures include the simulation log.
The tests assert actual overlapping DATA transmissions, packet delivery counts
and the destination of successful ACKs. This prevents carrier-sense deferral
from masquerading as successful collision handling.

Senders are approximately 100 km from the receiver and sufficiently separated
to start transmitting before hearing one another. The distances and transmit
powers are synthetic test fixtures. They establish controlled arrival order and
SINR relationships, without claiming a practical terrestrial link budget.

| Case | Verified outcome |
|---|---|
| Below-threshold frame, then strong frame 2 µs later | Later frame delivered |
| Two eligible signals, second 10 dB stronger and 2 µs later | Second captured and ACK addressed to it |
| Equal-power signals 2 µs apart | Neither delivered |
| Stronger signal 50 µs late | No late capture, original frame fails under interference |
| Capture window zero, stronger second signal | No replacement and neither delivered |
| Strong first signal and weaker interferer | First delivered |
| Three senders with summed interference | No delivery when aggregate interference defeats the header |
| Same-tick unequal-power arrivals, both event orders | Dominant frame delivered |
| One sender, time of flight disabled | Power model completes DATA/ACK exchange |
| Legacy model with weak overlap | Prior overlap-counter behavior retained |
| Raised detection threshold in XML | Otherwise decodable signal is not acquired |
| Raised acquisition SINR threshold in XML | Otherwise decodable header is rejected |
| Raised capture margin in XML | Otherwise successful replacement is prevented |

Nine focused Java tests cover selection ownership, stale synchronization,
capture-window boundaries, non-extension of the window, capture margin,
half-duplex acquisition gating, header locking, invalid parameters and distinct
header/whole-frame SINR histories. Zero-duration energy is explicitly tested.

All 16 end-to-end tests passed on 16 December 2026. The legacy Sat01–Bern
time-of-flight case also matched the saved pre-change result in all ten CSV
files and in its frame, backoff, NAV and plot payloads. This is a targeted
legacy regression comparison, rather than a newly regenerated whole-project
golden-master baseline.

Implementation is divided between JEWirelessMedium for arriving energy,
JE802Reception for interval histories, JE802Capture for selection rules,
and JE802_11Phy for synchronization and MAC delivery. The scheduler provides
generic deferred phases. Receiver-local histories are currently internal and
can be inspected through the optional spectrum recording described below.

Seven scheduler tests verify same-timestamp draining, nested event creation,
phase ordering, callback coalescing, the closed-phase guard, timestamp reset,
last-timestamp completion and the exclusive simulation endpoint. End-to-end
permutation tests cover all six receiver/sender registration orders for a
4.5 dB power difference with a zero capture window, all six sender orders for
three simultaneous signals, and equal-power ties under a permissive acquisition
threshold. Initial selection in a batch does not use the replacement margin.

The end-to-end regression suite constructs minimal hidden-sender scenarios
at runtime. The retained ETH mobile and three-channel spectrum examples show
the optional power model in interactive results.

## Limitations and publication considerations

The scheduler remains microsecond-based. It cannot represent arrivals 0.1 µs
apart. Power-based selection fixes the weak-signal blocking defect, but does not
increase temporal resolution. Near-boundary overlap remains quantized.

The minimum-SINR packet abstraction can overestimate the effect of a brief
interferer. It does not integrate coded-bit success across interference intervals,
model OFDM subcarriers, fading, interleaving, AGC, measured preamble correlators,
or receiver-specific capture behavior. Thresholds and margin are configurable
model parameters. They have not been fitted to a particular radio.

Movement during propagation, Earth obstruction, Doppler and channel switching
during flight remain outside the supported model. Link powers are sampled at
emission. The MAC's response-timeout and NAV extensions still assume reciprocal
link delays and do not become hardware-validated because capture is enabled.

Before publication as a validated receiver model, compare against measured
packet reception under controlled power ratios and offsets, sweep packet sizes
and rates, report sensitivity to thresholds and time resolution, and evaluate
a duration-aware error model. The tests here support implementation correctness
and reproducibility. They do not constitute experimental validation of a radio.

## Related modeling reference

The configurable power/SINR gates and bounded capture structure follow established
simulation practice. The official [ns-3 Wi-Fi tutorial, 2022, slide 39](https://www.nsnam.org/wp-content/uploads/2022/slides-ns-3-wifi-tutorial-acmse-2022.pdf)
describes −82 dBm and 4 dB preamble gates and a simple capture model with a 16 µs
window and 5 dB margin. Those values inform the initial defaults here.
JemulaX's event rules and conservative packet-error approximation are specified
above and should be reported explicitly when comparing simulators.

## Optional spectrum observation

`recordSpectrum="true"` on `JEWirelessChannels` requires power reception and
attaches an observation sink to settled receiver arrivals. It records start,
duration, receiver, listening channel, transmitter, frame type, sequence,
receiver-filtered power in mW, local noise power, center frequency and bandwidth.
Signals contribute whether or not they acquire synchronization or decode.
Durations are clipped at simulation end. Recording consumes no random draws.

The browser reconstructs half-open intervals [arrival, departure), grouping all
same-microsecond changes before summing powers. Total power is noise plus every
active signal in linear units; the 3D display distributes packet energy using a normalized illustrative
OFDM-like envelope and converts to dBm/Hz. Adjacent-channel contributions use the medium's
existing receiver filter factor. Their filtered energy is drawn with the same visual envelope: 90% flat center
and raised-cosine shoulders extending to 140% of nominal channel width. Dividing
by 1.15 times nominal bandwidth conserves integrated packet power. This display
shape does not add frequency-selective propagation or individual OFDM subcarriers
to the simulation. The 2D trace and reception decisions retain recorded powers.

A separate 100,000-arrival budget bounds storage; the first omitted arrival marks
the valid trace cutoff. Exact interval pages preserve brief overlaps. Integration
checks compare enabled/disabled reception outcomes and verify received power
ratios. Interactive checks use the retained ETH mobile and three-channel spectrum examples.
