package gui;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
		Matcher m = Pattern.compile("\"" + name + "\":(\\[\\[.*?\\]\\]|\\[\\]|[0-9.]+)").matcher(payload);
		assertTrue(m.find(), name + " missing");
		return m.group(1).replace(".0", "");
	}

	@Test
	void a_big_run_keeps_its_start_and_a_slice_after_each_tenth() throws IOException {
		JE802TimelineRecorder recorder = new JE802TimelineRecorder("big.xml", 3, 2);
		for (int t = 1; t <= 5; t++) {
			recorder.addNav(ms(t), ms(0.5), 1, 1, 6);
		}
		recorder.startSlice(); // a tenth of the run
		for (int t = 10; t <= 12; t++) {
			recorder.addNav(ms(t), ms(0.5), 1, 1, 6);
		}
		assertEquals(5, recorder.size());
		assertEquals(3, recorder.skipped());
		String payload = this.payload(recorder);
		assertEquals("[[0,4],[10,12]]", field(payload, "recorded"), "the start up to the first skipped event, then the slice");
		assertEquals("3", field(payload, "skipped"));
		assertEquals("12", field(payload, "lastMs"));
	}

	@Test
	void a_small_run_is_recorded_whole() throws IOException {
		JE802TimelineRecorder recorder = new JE802TimelineRecorder("small.xml");
		recorder.addFrame(ms(1), ms(0.2), 6, 1, "data 1", "54Mb/s", "DA:2", 6);
		recorder.startSlice();
		recorder.addText(ms(3), 1, "txPower", 6);
		assertEquals(0, recorder.skipped());
		String payload = this.payload(recorder);
		assertEquals("[[0,3]]", field(payload, "recorded"));
		assertEquals("0", field(payload, "skipped"));
	}

	@Test
	void a_skipped_frame_is_not_given_a_row() {
		JE802TimelineRecorder recorder = new JE802TimelineRecorder("x.xml", 1, 1);
		assertEquals(0, recorder.addFrame(ms(1), ms(0.2), 6, 1, "data 1", "", "", 6));
		assertEquals(-1, recorder.addFrame(ms(2), ms(0.2), 6, 1, "data 2", "", "", 6));
	}
}
