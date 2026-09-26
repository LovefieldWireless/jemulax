package util;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Locale;

/**
 * Opens a page in the default browser with the operating system's own
 * command: no AWT, so nothing is left running that keeps the JVM alive.
 *
 * <p>Nothing is tried where there is no desktop to open it on: inside a
 * container, in a JVM started with {@code -Djava.awt.headless=true}, on a
 * Linux machine without a display, or when {@code JEMULA_OPEN_BROWSER} is
 * {@code 0}, {@code false}, {@code no} or {@code off}.
 */
public final class Browser {

	private Browser() {
	}

	/** Opens the URL; false when there is no desktop to open it on, or the command could not start. */
	public static boolean open(String url) {
		if (!desktopAvailable()) {
			return false;
		}
		String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
		String[] command = os.contains("win") ? new String[] { "rundll32", "url.dll,FileProtocolHandler", url }
				: os.contains("mac") ? new String[] { "open", url } : new String[] { "xdg-open", url };
		try {
			new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD)
					.start();
			return true;
		} catch (IOException | RuntimeException e) {
			return false;
		}
	}

	/** Whether {@link #open} would try to open anything here. */
	public static boolean desktopAvailable() {
		if (Files.exists(Paths.get("/.dockerenv")) || Boolean.getBoolean("java.awt.headless")) {
			return false;
		}
		if (switchedOff()) {
			return false;
		}
		String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
		return os.contains("win") || os.contains("mac") || !blank(System.getenv("DISPLAY"))
				|| !blank(System.getenv("WAYLAND_DISPLAY"));
	}

	/** Whether opening is switched off with JEMULA_OPEN_BROWSER (0, false, no or off), e.g. for batches. */
	public static boolean switchedOff() {
		String setting = System.getenv("JEMULA_OPEN_BROWSER");
		return setting != null && setting.trim().toLowerCase(Locale.ROOT).matches("0|false|no|off");
	}

	private static boolean blank(String s) {
		return s == null || s.trim().isEmpty();
	}
}
