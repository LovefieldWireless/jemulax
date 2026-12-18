# AP beacons

Beaconing is optional and belongs to the station management entity (SME).
Declare the protocol role explicitly; an Earth display model does not turn a
radio into an AP.

```xml
<JE802SME role="ap" beaconEnabled="true"
    beaconInterval_ms="1000" beaconSize_byte="1000" beaconCw="0"
    beaconStart_ms="0" />
```

Set `beaconEnabled="false"` to switch it off. Existing `<JE802SME />` stations
remain unchanged: no beacon queue, events or extra random draws are created.

| Attribute | Default | Meaning |
|---|---|---|
| `role` | `station` | `ap` is required to enable beacons |
| `beaconEnabled` | `false` | Enable periodic AP broadcasts |
| `beaconInterval_ms` | `1000` | Target beacon period, at least 0.001 ms |
| `beaconSize_byte` | `1000` | Dummy frame body, 1–2304 bytes |
| `beaconCw` | `0` | Fixed inclusive random window `[0, CW]` in slots, 0–65535 |
| `beaconStart_ms` | `0` | First target beacon time relative to simulation start |
| `beaconStop_ms` | Unbounded | Exclusive end of generation; a pending transmission can finish later |

## Access and loss

Beacons use a separate internal AC 0 queue, PIFS (`SIFS + one slot`) and the
configured fixed CW. They have priority over queued data at the same station;
ACK/CTS responses win simultaneous local arbitration. A beacon cannot interrupt
an ongoing transmission and still observes physical and virtual carrier sense.
A nonzero random window can let another contender transmit first.

This is an explicit simulation policy, not a claim that every 802.11 AP uses
zero-backoff PIFS beacon access. [ns-3 documents the same default policy as a
non-standard behavior found in some vendor implementations](https://github.com/nsnam/ns-3-dev-git/blob/master/src/wifi/doc/source/wifi-design.rst).
The beacon interval here is in milliseconds, not 802.11 time units (TUs).

The destination is the configured broadcast address. Beacons use the lowest basic PHY
rate, a 24-byte management header, FCS and the unencrypted dummy body. This is
independent of the unicast PHY rate and `useBasicModesForCtrl` setting. They carry zero NAV,
use no RTS/CTS or TXOP, request no ACK and have no retry or exponential CW growth.
Two APs can collide and neither sender learns that its beacon was lost. The next
scheduled beacon is a new frame, not a retransmission.

The SME schedules target times as `start + sequence * interval`, so medium access
delays do not shift subsequent targets. Only one pending beacon is retained;
targets that arrive while one is pending are skipped rather than building an
unbounded backlog. The sequence number can consequently contain gaps.

## Reception and display

A correctly received beacon is delivered to the receiving SME, which records
its source and last-seen simulation time. It does not enter IP, TCP or the
application offered-load/throughput counters. The packet timeline and recorded
spectrum label the physical frame `beacon`, and the transmission also triggers
antenna Activities visibility.

The body is deliberately synthetic. SSID/TIM information elements, TSF clock
synchronization, association, scanning and client power saving are not modeled.

## Constellation example

All 13 ground stations in `JemulaX_Constellation_64.xml` are APs, with 1000-byte
beacons every 1000 ms and CW 0. Their first target times are staggered by 71 ms
in station order. The separate Madrid timing examples explicitly disable
beacons so they retain their isolated DATA exchanges.

Because animation activity uses 10-second samples, these one-second beacons
keep each ground AP's pattern visible continuously in Activities mode. A
satellite receiving a beacon does not transmit an ACK or turn on its own pattern
unless it sends another frame.

After `./gradlew test :engine:installDist`, run:

```sh
python3 -m unittest discover -s tools/tests -p test_beacons.py
```

The checks inspect actual on-air frames: cadence, broadcast destination, long
payload airtime, priority, busy-medium deferral, fixed contention window,
collisions without retries, and bounded pending work. Java tests also verify
SME reception through the real PHY under legacy and power reception models.
