package layer4_transport;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import kernel.JEEvent;
import kernel.JEEventScheduler;
import kernel.JETime;
import layer2_80211Mac.JE802HopInfo;
import layer3_network.JE802RouteManager;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class JE802TCPReceiverIsolationTest {
    private final JEEventScheduler scheduler = mock(JEEventScheduler.class);
    private final JETime now = new JETime(1.0);

    private JEEvent data(String name, int source, long sequence) {
        var route = new ArrayList<>(List.of(new JE802HopInfo(1, 6)));
        var packet = new JE802TCPPacket(sequence, 120, 80, now, true, false, source, route);
        return new JEEvent(name, 1, now, List.of(packet, 1, 2));
    }

    private List<JEEvent> events(int count) {
        var requests = ArgumentCaptor.forClass(JEEvent.class);
        verify(scheduler, times(count)).queue_event(requests.capture());
        return requests.getAllValues();
    }

    @Test
    void samePortFromDifferentSendersUsesSeparateReceiveWindows() {
        when(scheduler.now()).thenReturn(now);
        var manager = new JE802TCPManager(scheduler, new Random(1), null, mock(JE802RouteManager.class), null);
        for (int source : new int[]{10, 20, 10}) {
            manager.event_handler(data("packet_exiting_system_ind", source, 0));
        }
        var deliveries = events(3);
        assertNotEquals(deliveries.get(0).getTargetHandlerId(), deliveries.get(1).getTargetHandlerId());
        assertEquals(deliveries.get(0).getTargetHandlerId(), deliveries.get(2).getTargetHandlerId());
    }

    @Test
    void acknowledgmentCannotCrossAGapOrLoseABufferedSegmentToAnOldDuplicate() {
        var receiver = new JE802TCPReceiver(scheduler, new Random(1), 1, 3, 1, 0);
        for (long seq : new long[]{1, 0, 3, 0, 2}) {
            receiver.event_handler(data("TCPPacketReceived", 10, seq));
        }
        assertEquals(List.of(-1L, 1L, 1L, 1L, 3L), events(5).stream()
                .map(e -> ((JE802TCPPacket) e.getParameterList().get(3)).getSeqNo()).toList());
    }
}
