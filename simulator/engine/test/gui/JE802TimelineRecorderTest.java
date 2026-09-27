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

	private static JETime ms(double ms) {
		return new JETime(ms);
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
		assertTrue(this.payload(recorder).contains("\"packets\":false"), "showGui=\"false\": no Packets tab");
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
