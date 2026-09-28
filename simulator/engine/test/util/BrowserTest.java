package util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

/** How a run's page reaches the browser Windows opens web links with. */
class BrowserTest {

	private static final String PAGE = "file:///C:/Users/me/results/Moving_Stations/timeline.html";

	private static List<String> command(String template) {
		return Browser.browserCommand(template, PAGE, Map.of("ProgramFiles", "C:\\Program Files")::get);
	}

	@Test
	void edge_and_chrome_take_the_page_after_single_argument() {
		assertEquals(List.of("C:\\Program Files (x86)\\Microsoft\\Edge\\Application\\msedge.exe", "--single-argument", PAGE),
				command("\"C:\\Program Files (x86)\\Microsoft\\Edge\\Application\\msedge.exe\" --single-argument %1"));
		assertEquals(List.of("C:\\Program Files\\Google\\Chrome\\Application\\chrome.exe", "--single-argument", PAGE),
				command("\"C:\\Program Files\\Google\\Chrome\\Application\\chrome.exe\" --single-argument %1"));
	}

	@Test
	void firefox_takes_it_quoted_after_url() {
		assertEquals(List.of("C:\\Program Files\\Mozilla Firefox\\firefox.exe", "-osint", "-url", PAGE),
				command("\"C:\\Program Files\\Mozilla Firefox\\firefox.exe\" -osint -url \"%1\""));
	}

	@Test
	void environment_variables_are_filled_in_and_unknown_ones_left_alone() {
		assertEquals(List.of("C:\\Program Files\\Browser\\b.exe", "%NOT_SET%", PAGE),
				command("\"%ProgramFiles%\\Browser\\b.exe\" %NOT_SET% %L"));
	}

	@Test
	void without_a_placeholder_the_page_comes_last_and_percent_star_is_dropped() {
		assertEquals(List.of("C:\\b.exe", "-new-tab", PAGE), command("C:\\b.exe -new-tab %*"));
		assertEquals(List.of("C:\\b.exe", "--url=" + PAGE), command("C:\\b.exe --url=%1"));
		assertNull(command("   "));
	}

	@Test
	void registry_data_is_read_whatever_the_language_calls_the_value() {
		String english = "\r\nHKEY_CLASSES_ROOT\\ChromeHTML\\shell\\open\\command\r\n"
				+ "    (Default)    REG_SZ    \"C:\\Program Files\\Google\\Chrome\\Application\\chrome.exe\" --single-argument %1\r\n\r\n";
		assertEquals("\"C:\\Program Files\\Google\\Chrome\\Application\\chrome.exe\" --single-argument %1",
				Browser.registryData(english));
		String german = "\r\nHKEY_CURRENT_USER\\...\\UserChoice\r\n    (Standard)    REG_EXPAND_SZ    %ProgramFiles%\\b.exe %1\r\n";
		assertEquals("%ProgramFiles%\\b.exe %1", Browser.registryData(german));
		assertEquals("MSEdgeHTM", Browser.registryData("\nHKEY_CURRENT_USER\\x\n    ProgId    REG_SZ    MSEdgeHTM\n"));
		assertNull(Browser.registryData("ERROR: The system was unable to find the specified registry key or value.\r\n"));
	}
}
