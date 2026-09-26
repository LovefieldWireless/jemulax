package plot;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The plots a run shows on its timeline page: the algorithms' plotters
 * (JEMultiPlotter, and JEPlotter and JESynchroPlotter on top of it) and the
 * statistics plots of JEStatPlots.
 */
class JEPlotsTest {

    @BeforeEach
    @AfterEach
    void clear() {
        JEPlots.clear();
    }

    private static JEMultiPlotter.Series series(JEMultiPlotter plotter, String name) {
        return plotter.getSeries().stream().filter(s -> s.getName().equals(name)).findFirst()
                .orElseThrow(() -> new AssertionError("no series " + name));
    }

    @Test
    void jePlotter_isOnePlotWithOneSeries_titledWithTheSeries() {
        JEPlotter plotter = new JEPlotter("TX time", "time [ms]", "ms", 1000, true, 50, 200);
        plotter.display();
        plotter.plot(1.0, 60.0);
        plotter.plot(2.0, 70.0);

        List<JEMultiPlotter> all = JEPlots.all();
        assertEquals(1, all.size());
        JEMultiPlotter p = all.get(0);
        assertEquals("TX time", p.getTitle());
        assertEquals("time [ms]", p.getXAxisLabel());
        assertEquals("ms", p.getYAxisLabel());
        assertTrue(p.hasFixedYRange());
        assertEquals(1, p.getSeries().size());
        JEMultiPlotter.Series s = series(p, "TX time");
        assertEquals(2, s.size());
        assertEquals(70.0, s.y(1));

        new JEPlotter("auto", "x", "y", 10, false);
        assertFalse(JEPlots.all().get(1).hasFixedYRange(), "without a range, the y axis follows the data");
    }

    @Test
    void jeSynchroPlotter_makesAPlotPerSubPlot_upToItsCount_andRoutesPoints() {
        JESynchroPlotter plotter = new JESynchroPlotter("Live", 2, "time", 60);
        plotter.addSubPlot("Delay", "ms");
        plotter.addSubPlot("Queue", "packets", 0, 100);
        plotter.addSubPlot("Third", "ignored");       // past the count: not added, as before
        plotter.display();
        plotter.plot(1.0, 5.0, 0);
        plotter.plot(1.0, 42.0, 1);
        plotter.plot(1.0, 9.0, 2);                     // no such sub-plot: dropped, as before

        List<JEMultiPlotter> all = JEPlots.all();
        assertEquals(2, all.size());
        assertEquals("Live: Delay", all.get(0).getTitle());
        assertEquals("Live: Queue", all.get(1).getTitle());
        assertEquals(5.0, series(all.get(0), "Delay").y(0));
        assertEquals(42.0, series(all.get(1), "Queue").y(0));
        assertTrue(all.get(1).hasFixedYRange());
        assertFalse(all.get(0).hasFixedYRange());
    }

    @Test
    void statPlots_addUpAPairsFlows_andAverageDelayOverTheirPackets() {
        JEStatPlots.setRunLength_ms(2000);
        // Two flows of the same pair, then a second interval.
        JEStatPlots.row("thrp_SA2_DA1_AC2_ID_15_data__End", 500, 1.5, 10);
        JEStatPlots.row("thrp_SA2_DA1_AC2_ID_16_data__End", 500, 2.0, 20);
        JEStatPlots.row("thrp_SA2_DA1_AC2_ID_15_data__End", 1000, 1.0, 5);
        JEStatPlots.row("delay_SA2_DA1_AC2_ID_15_data__End", 500, 4.0, 1);
        JEStatPlots.row("delay_SA2_DA1_AC2_ID_16_data__End", 500, 1.0, 3);
        JEStatPlots.row("delay_SA2_DA1_AC2_ID_15_data__End", 1000, 0.0, 0);

        List<JEMultiPlotter> all = JEPlots.all();
        assertEquals(List.of("Throughput", "Delay"), all.stream().map(JEMultiPlotter::getTitle).toList());
        assertEquals(2.0, all.get(0).getDuration());

        JEMultiPlotter.Series thrp = series(all.get(0), "SA2→DA1 AC2");
        assertEquals(2, thrp.size());
        assertEquals(0.5, thrp.x(0));
        assertEquals(3.5, thrp.y(0), 1e-12);
        assertEquals(1.0, thrp.y(1), 1e-12);

        JEMultiPlotter.Series delay = series(all.get(1), "SA2→DA1 AC2");
        assertEquals((4.0 * 1 + 1.0 * 3) / 4, delay.y(0), 1e-12);
        assertTrue(Double.isNaN(delay.y(1)), "an interval without packets has no delay");
    }

    @Test
    void statPlots_nameTheTotals_andLeaveOutPerAcFilesAndPerFlowOffer() {
        JEStatPlots.row("total_thrp", 500, 3.0, 30);
        JEStatPlots.row("total_offer", 500, 4.0, 40);
        JEStatPlots.row("thrp_AC2", 500, 3.0, 30);
        JEStatPlots.row("offer_SA2_DA1_AC2_ID_15_data_", 500, 4.0, 40);
        JEStatPlots.row("phymodes", 500, 1.0, 1);

        List<JEMultiPlotter> all = JEPlots.all();
        assertEquals(1, all.size());
        assertEquals(List.of("total", "offered (total)"),
                all.get(0).getSeries().stream().map(JEMultiPlotter.Series::getName).toList());
    }

    @Test
    void statPlots_comeBeforeTheAlgorithmsPlots_andAreNotAlgorithmPlots() {
        JEMultiPlotter algorithm = new JEMultiPlotter("PID", "max", "t", "q", 10, true);
        JEStatPlots.row("total_thrp", 500, 3.0, 30);

        List<JEMultiPlotter> all = JEPlots.all();
        assertEquals("Throughput", all.get(0).getTitle());
        assertSame(algorithm, all.get(1));
        assertTrue(JEPlots.isBuiltIn(all.get(0)));
        assertFalse(JEPlots.isBuiltIn(algorithm));
        assertEquals(List.of(algorithm), JEPlots.algorithms());
    }
}
