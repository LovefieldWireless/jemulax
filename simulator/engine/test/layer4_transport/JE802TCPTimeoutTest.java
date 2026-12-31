package layer4_transport;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.util.*;
import emulator.JE802StatEval;
import kernel.*;
import layer2_80211Mac.JE802HopInfo;
import layer3_network.JE802RouteManager;
import org.junit.jupiter.api.Test;

/** RFC 6298 section 5: a lost window causes one timeout and one back-off, not one per packet. */
class JE802TCPTimeoutTest {
    @Test void aLostWindowBacksOffOncePerTimeout() throws Exception {
        var scheduler = new JEEventScheduler();
        scheduler.setEmulationEnd(new JETime(8000.0));
        var sent = new ArrayList<String>();
        var network = new JEEventHandler(scheduler, new Random(1)) { // delivers nothing, so nothing is acknowledged
            @Override public void event_handler(JEEvent event) {
                if (event.getName().equals("TCP_Deliv_req"))
                    sent.add(((JE802TCPPacket) event.getParameterList().get(3)).getSeqNo() + "@" + Math.round(scheduler.now().getTimeMs()));
            }
        };
        var router = mock(JE802RouteManager.class);
        when(router.getHandlerId()).thenReturn(network.getHandlerId());
        var sender = new JE802TCPSender(scheduler, new Random(1), router, 10, network.getHandlerId(), 80, 10, 50, 1,
                mock(JE802StatEval.class), 1);
        var window = JE802TCPSender.class.getDeclaredField("cwSize");
        window.setAccessible(true);
        window.set(sender, 3);
        for (int i = 0; i < 3; i++) {
            var route = new ArrayList<>(List.of(new JE802HopInfo(1, 6), new JE802HopInfo(2, 6)));
            scheduler.queue_event(new JEEvent("TCP_Deliv_req", sender, new JETime((double) i),
                    Arrays.asList(1000, null, null, null, 2, route, 80)));
        }
        scheduler.start();
        // Timeouts of 1, 2 and 4 seconds, each sending the first packet again.
        assertEquals(List.of("0@0", "1@1", "2@2", "0@1000", "0@3000", "0@7000"), sent);
    }
}
