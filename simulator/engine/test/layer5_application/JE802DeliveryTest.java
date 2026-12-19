package layer5_application;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.io.StringReader;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.xml.sax.InputSource;
import emulator.JE802StatEval;
import kernel.JEEvent;
import kernel.JEEventScheduler;
import kernel.JETime;
import layer4_transport.JE802TCPManager;
import layer4_transport.JE802TCPPacket;

class JE802DeliveryTest {
    private final JEEventScheduler scheduler = mock(JEEventScheduler.class);
    private final List<JEEvent> events = new ArrayList<>();
    private JE802TrafficGen flow;

    @BeforeEach
    void setup() throws Exception {
        String xml = """
                <JE802TrafficGen AC="2" DA="1" type="cbr" port="80" isTcpTraffic="true"
                    starttime_ms="0" stoptime_ms="600" max_packet_size_byte="64" mean_load_Mbps="1"
                    EvalThrp="false" EvalDelay="false" EvalOffer="false"
                    HistogramMax_ms="60" HistogramNumOfBins="600"/>
                """;
        var node = DocumentBuilderFactory.newInstance().newDocumentBuilder()
                .parse(new InputSource(new StringReader(xml))).getDocumentElement();
        var stats = mock(JE802StatEval.class);
        when(stats.getEvaluationStarttime()).thenReturn(new JETime(0.0));
        when(scheduler.now()).thenReturn(new JETime(0.0));
        doAnswer(call -> { events.add(call.getArgument(0)); return null; })
                .when(scheduler).queue_event(any(JEEvent.class));
        flow = new JE802TrafficGen(scheduler, new Random(1), node, 2, stats, mock(JE802TCPManager.class));
        events.clear();
    }

    private void send(String name, double time, Object... values) {
        when(scheduler.now()).thenReturn(new JETime(time));
        flow.event_handler(new JEEvent(name, flow, new JETime(time), List.of(values)));
    }

    @Test
    void packetCopiesCountOnceEvenWhenPerFlowStatisticsAreOff() {
        var first = new JE802TCPPacket(1, 64, 80, new JETime(0.0), false, false, 10, null);
        var retry = new JE802TCPPacket(first);
        retry.setAck(true);
        send("packet_exiting_system_ind", 10, first);
        send("packet_exiting_system_ind", 510, retry);
        assertEquals(1, events.size());
        assertEquals(64, retry.getPayloadLength());
        var later = new JE802TCPPacket(1, 64, 80, new JETime(520.0), false, false, 10, null);
        send("packet_exiting_system_ind", 530, later);
        assertEquals(2, events.size());
    }

    @Test
    void transportLengthStaysIntactForAirtime() {
        var data = new JE802TCPPacket(1, 84, 80, new JETime(0.0), true, false, 10, null);
        assertEquals(84, data.getLength());
        assertEquals(64, data.getPayloadLength());
    }

    @Test
    void bufferReadyResumesBeforeStopButCannotRestartAnEndedFlow() {
        send("TCPBufferFull", 10);
        send("TCPBufferReady", 20);
        send("newpacket_ind", 30);
        assertTrue(events.stream().anyMatch(e -> e.getName().equals("TCPDeliv_req")));
        events.clear();
        send("newpacket_ind", 600);
        send("stop_req", 600);
        send("TCPBufferReady", 610);
        send("newpacket_ind", 620);
        assertTrue(events.isEmpty());
    }
}
