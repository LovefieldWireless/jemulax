package gui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import kernel.JETime;

class JE802TimelineRecorderTest {

	@TempDir
	Path dir;

    @Test
    void results_page_is_the_entry_point_with_or_without_packet_recording() throws IOException {
        JE802TimelineRecorder recorder = new JE802TimelineRecorder("orbits.xml");
        for (boolean packets : new boolean[]{false, true}) {
            recorder.setPackets(packets);
            Path page = recorder.writeTo(dir.toFile()).toPath();
            assertEquals(dir.resolve("index.html"), page);
            String html = Files.readString(page);
            assertTrue(html.contains("src=\"timeline.js\""));
            assertTrue(html.contains("id=\"animation\""));
            assertTrue(Files.isRegularFile(dir.resolve("timeline.js")));
        }
    }

    @Test
    void kmz_is_exported_independently_of_animation() throws IOException {
        JE802TimelineRecorder recorder = new JE802TimelineRecorder("map.xml");
        assertFalse(payload(recorder).contains("mapFile"));
        recorder.setKmzFile("map.kmz");
        String output = payload(recorder);
        assertFalse(output.contains("mapFile"));
        assertTrue(output.contains("\"kmzFile\":\"map.kmz\""));
        assertFalse(output.contains("animationFile"));
        assertFalse(Files.exists(dir.resolve("scenario-map.html")));
    }

    @Test
    void spectrum_is_optional_and_preserves_tiny_radio_powers() throws IOException {
        JE802TimelineRecorder recorder = new JE802TimelineRecorder("spectrum.xml");
        assertFalse(payload(recorder).contains("spectrumEnabled"));
        recorder.setSpectrumEnabled(30);
        recorder.addSpectrumSignal(ms(1), ms(.2), 1, 6, 2, "data", 1, 1e-9, 3e-12, 2437, 22);
        String output = payload(recorder);
        assertTrue(output.contains("1.0E-9,3.0E-12"));
        assertTrue(output.contains("\"spectrumCutMs\":null"));
        assertTrue(Files.exists(dir.resolve("spectrum.html")));
        assertTrue(Files.size(dir.resolve("plotly-3.1.0.min.js")) > 1_000_000);
    }

    @Test
    void spectrum_window_clips_crossing_arrivals_and_ignores_later_signals() throws IOException {
        JE802TimelineRecorder recorder = new JE802TimelineRecorder("orbit.xml");
        recorder.setSpectrumEnabled(220);
        for (double time : new double[]{219.875, 220, 5000}) {
            recorder.addSpectrumSignal(ms(time), ms(1), 66, 6, 2, "data", 1, 1e-9, 3e-12, 2437, 22);
        }
        String output = payload(recorder);
        assertTrue(output.contains("\"spectrumEndMs\":220.0"));
        assertTrue(output.contains("\"spectrum\":[219.875,0.125,66.0,6.0,2.0,0.0,1.0,1.0E-9,3.0E-12,2437.0,22.0]"));
        assertTrue(output.contains("\"spectrumCutMs\":null"));
    }

    @Test
    void spectrum_limit_marks_incomplete_time_without_spending_packet_budget() throws IOException {
        JE802TimelineRecorder recorder = new JE802TimelineRecorder("spectrum.xml", 1);
        recorder.setSpectrumEnabled(200_000);
        for (int i = 0; i <= JE802TimelineRecorder.MAX_SPECTRUM_SIGNALS; i++)
            recorder.addSpectrumSignal(ms(i), ms(1), 1, 6, 2, "data", i, 1e-9, 3e-12, 2437, 22);
        assertEquals(0, recorder.size());
        assertEquals("100000", field(payload(recorder), "spectrumCutMs"));
    }

	private static JETime ms(double ms) {
		return new JETime(ms);
	}

	@Test
	void txop_updates_occupied_time_without_adding_another_event() throws IOException {
		JE802TimelineRecorder recorder = new JE802TimelineRecorder("txop.xml", 2);
		recorder.setupStation(10);
		recorder.setupStation(20);
		int index = recorder.addTxop(ms(1), ms(0.4), 10, 20, 2, 6);
		recorder.updateTxop(index, ms(2.5));
		recorder.updateTxop(-1, ms(9));
		assertEquals(1, recorder.size());
		String json = this.payload(recorder);
		assertTrue(json.contains("\"txopFields\":[\"t\",\"dur\",\"row\",\"peerRow\",\"ac\",\"ch\"]"));
		assertTrue(json.contains("\"txops\":[1,2.5,0,1,2,6]"), json);
	}

	private String payload(JE802TimelineRecorder recorder) throws IOException {
		recorder.writeTo(this.dir.toFile());
		return Files.readString(this.dir.resolve("timeline.js"), StandardCharsets.UTF_8);
	}

	private static String field(String payload, String name) {
		Matcher m = Pattern.compile("\"" + name + "\":(null|[0-9.]+)").matcher(payload);
		assertTrue(m.find(), name + " missing");
		return m.group(1).replace(".0", "");
	}

	@Test
	void a_big_run_stops_at_the_limit_and_records_nothing_after_it() throws IOException {
		JE802TimelineRecorder recorder = new JE802TimelineRecorder("big.xml", 3);
		for (int t = 1; t <= 5; t++) {
			recorder.addNav(ms(t), ms(0.5), 1, 1, 6);
		}
		recorder.addText(ms(9), 1, "late", 6);
		assertEquals(3, recorder.size(), "the first three, then nothing");
		assertEquals(3, recorder.skipped());
		assertEquals(4.0, recorder.cutMs(), "the timeline stops where the first event it leaves out starts");
		String payload = this.payload(recorder);
		assertEquals("4", field(payload, "cutMs"));
		assertEquals("3", field(payload, "skipped"));
		assertEquals("9", field(payload, "lastMs"));
		assertFalse(payload.contains("late"), "nothing after the cut, not even a label");
	}

	@Test
	void the_page_says_whether_the_run_has_a_packet_timeline() throws IOException {
		JE802TimelineRecorder recorder = new JE802TimelineRecorder("gui.xml");
		assertTrue(this.payload(recorder).contains("\"packets\":true"), "showGui=\"true\" is the default");
		recorder.setPackets(false);
		assertFalse(recorder.hasPackets());
		assertTrue(this.payload(recorder).contains("\"packets\":false"), "showGui=\"false\": Timeline menu entry is disabled");
	}

	@Test
	void a_small_run_is_recorded_whole() throws IOException {
		JE802TimelineRecorder recorder = new JE802TimelineRecorder("small.xml");
		recorder.addFrame(ms(1), ms(0.2), 6, 1, "data 1", "54Mb/s", "DA:2", 6);
		recorder.addText(ms(3), 1, "txPower", 6);
		assertEquals(0, recorder.skipped());
		assertEquals(-1.0, recorder.cutMs());
		assertEquals("null", field(this.payload(recorder), "cutMs"));
	}

	@Test
	void a_frame_after_the_cut_is_not_given_a_row() {
		JE802TimelineRecorder recorder = new JE802TimelineRecorder("x.xml", 1);
		assertEquals(0, recorder.addFrame(ms(1), ms(0.2), 6, 1, "data 1", "", "", 6));
		assertEquals(-1, recorder.addFrame(ms(2), ms(0.2), 6, 1, "data 2", "", "", 6));
	}
}
