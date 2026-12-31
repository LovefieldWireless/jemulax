package layer4_transport;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.util.*;
import java.util.function.LongPredicate;
import emulator.JE802StatEval;
import kernel.*;
import layer2_80211Mac.JE802HopInfo;
import layer3_network.JE802RouteManager;
import org.junit.jupiter.api.Test;

/** RFC 5681: a loss halves the window, which then grows by one packet per round trip. */
class JE802TCPCongestionControlTest {
    private static final double ROUND_TRIP_MS = 100;

    /** A saturated sender on a path with a fixed round trip and a chosen loss. */
    private static final class Path extends JEEventHandler {
        private final JEEventScheduler scheduler;
        private final JE802TCPSender sender;
        private final LongPredicate lose;
        private final Set<Long> waiting = new HashSet<>();
        private final int[] sentPerRound;
        private long received = -1;

        Path(JEEventScheduler scheduler, int rounds, int buffer, LongPredicate lose) {
            super(scheduler, new Random(1));
            this.scheduler = scheduler;
            this.lose = lose;
            sentPerRound = new int[rounds + 1];
            scheduler.setEmulationEnd(new JETime(rounds * ROUND_TRIP_MS));
            var router = mock(JE802RouteManager.class, withSettings().stubOnly());
            when(router.getHandlerId()).thenReturn(getHandlerId());
            sender = new JE802TCPSender(scheduler, new Random(1), router, buffer, getHandlerId(), 80, buffer, 200, 1,
                    mock(JE802StatEval.class, withSettings().stubOnly()), 1);
            scheduler.queue_event(new JEEvent("TCPBufferReady", this, new JETime(0.0)));
            scheduler.start();
        }

        @Override public void event_handler(JEEvent event) {
            JETime now = event.getScheduledTime();
            if (event.getName().equals("TCPBufferReady")) {
                var route = new ArrayList<>(List.of(new JE802HopInfo(1, 6), new JE802HopInfo(2, 6)));
                send(new JEEvent("TCP_Deliv_req", sender, now, Arrays.asList(1000, null, null, null, 2, route, 80)));
            } else if (event.getName().equals("TCP_Deliv_req")) {
                long seqNo = ((JE802TCPPacket) event.getParameterList().get(3)).getSeqNo();
                sentPerRound[(int) (now.getTimeMs() / ROUND_TRIP_MS)]++;
                if (lose.test(seqNo)) return;
                if (seqNo > received) waiting.add(seqNo);
                while (waiting.remove(received + 1)) received++;
                var ack = new JE802TCPPacket(received, 20, 80, now, true, true, 0, null);
                send(new JEEvent("TCP_ACK", sender, now.plus(new JETime(ROUND_TRIP_MS)), new ArrayList<>(List.of(ack))));
            }
        }
    }

    @Test void aSingleLossHalvesTheWindowWhichThenGrowsLinearly() {
        var lost = new HashSet<>(Set.of(40L)); // in the round with 32 packets, 31 to 62
        var path = new Path(new JEEventScheduler(), 14, 1000, lost::remove);
        // Slow start: 1, 2, 4, ... The threshold becomes half of what is in flight when the loss is found.
        assertEquals(List.of(1, 2, 4, 8, 16, 32), Arrays.stream(path.sentPerRound).limit(6).boxed().toList());
        int halved = path.sentPerRound[8];
        for (int round = 8; round < 14; round++)
            assertEquals(halved + round - 8, path.sentPerRound[round], 1, Arrays.toString(path.sentPerRound));
        assertEquals(20, halved, 2, Arrays.toString(path.sentPerRound)); // 40 or 41 packets were in flight
    }

    /** Two senders on one port share a receive window, so an ACK can run ahead of what this sender has sent. */
    @Test void repeatedAcksAheadOfTheSenderAreHarmless() {
        var scheduler = new JEEventScheduler();
        scheduler.setEmulationEnd(new JETime(100.0));
        var router = mock(JE802RouteManager.class, withSettings().stubOnly());
        var sink = new JEEventHandler(scheduler, new Random(1)) {
            @Override public void event_handler(JEEvent event) { }
        };
        when(router.getHandlerId()).thenReturn(sink.getHandlerId());
        var sender = new JE802TCPSender(scheduler, new Random(1), router, 8, sink.getHandlerId(), 80, 8, 200, 1,
                mock(JE802StatEval.class, withSettings().stubOnly()), 1);
        String events = "sssasssaaaa"; // s: the application sends a packet, a: ACK 9 arrives
        for (int i = 0; i < events.length(); i++) {
            JETime time = new JETime(1.0 + i);
            var route = new ArrayList<>(List.of(new JE802HopInfo(1, 6), new JE802HopInfo(2, 6)));
            scheduler.queue_event(events.charAt(i) == 's'
                    ? new JEEvent("TCP_Deliv_req", sender, time, Arrays.asList(1000, null, null, null, 2, route, 80))
                    : new JEEvent("TCP_ACK", sender, time,
                            new ArrayList<>(List.of(new JE802TCPPacket(9, 20, 80, time, true, true, 0, null)))));
        }
        scheduler.start(); // must not stop with an error
    }

    @Test void throughputUnderRandomLossFollowsTheFormulaOfPadhye() {
        for (double p : new double[] {0.005, 0.01, 0.02}) {
            var random = new Random(7);
            int rounds = 20000;
            var path = new Path(new JEEventScheduler(), rounds, 400, seqNo -> random.nextDouble() < p);
            // Packets per round trip, one ACK per packet; the timeout is about two round trips here.
            double expected = 1 / (Math.sqrt(2 * p / 3) + 2 * Math.min(1, 3 * Math.sqrt(3 * p / 8)) * p * (1 + 32 * p * p));
            double measured = (path.received + 1.0) / rounds;
            System.out.printf("loss %.3f: formula %.2f, measured %.2f packets per round trip%n", p, expected, measured);
            assertEquals(1, measured / expected, 0.2, "loss " + p);
        }
    }
}
