package util;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Opens a page in the default browser with the operating system's own
 * command: no AWT, so nothing is left running that keeps the JVM alive.
 *
 * <p>Nothing is tried where there is no desktop to open it on: inside a
 * container, in a JVM started with {@code -Djava.awt.headless=true}, on a
 * Linux machine without a display, or when {@code JEMULA_OPEN_BROWSER} is
 * {@code 0}, {@code false}, {@code no} or {@code off}.
 *
 * <p>On Windows a run's page, a file, goes straight to the browser Windows
 * uses for web links. Handed over as a file, it would open with the app set
 * for .html files, and where none is confirmed yet Windows first asks which
 * app to use - where picking an editor shows the page's source from then on.
 */
public final class Browser {

	private static final String HTTP_CHOICE = "HKCU\\Software\\Microsoft\\Windows\\Shell\\Associations\\UrlAssociations\\http\\UserChoice";

	private Browser() {
	}

	/** Opens the URL; false when there is no desktop to open it on, or the command could not start. */
	public static boolean open(String url) {
		if (!desktopAvailable()) {
			return false;
		}
		String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
		if (os.contains("win") && url.startsWith("file:")) {
			List<String> browser = windowsBrowserCommand(fileUrl(url));
			if (browser != null && start(browser)) {
				return true;
			}
		}
		return start(os.contains("win") ? List.of("rundll32", "url.dll,FileProtocolHandler", url)
				: os.contains("mac") ? List.of("open", url) : List.of("xdg-open", url));
	}

	private static boolean start(List<String> command) {
		try {
			new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD)
					.start();
			return true;
		} catch (IOException | RuntimeException e) {
			return false;
		}
	}

	/** file:/C:/... as file:///C:/..., the form every browser takes. */
	private static String fileUrl(String url) {
		try {
			return Paths.get(URI.create(url)).toUri().toString();
		} catch (RuntimeException e) {
			return url;
		}
	}

	/**
	 * The command of the browser Windows opens web links with, for this URL;
	 * null when the registry does not name one, or its program is not there.
	 */
	static List<String> windowsBrowserCommand(String url) {
		String progId = registryValue(HTTP_CHOICE, "ProgId");
		String template = progId == null ? null : registryValue("HKCR\\" + progId + "\\shell\\open\\command", null);
		List<String> command = template == null ? null : browserCommand(template, url, System::getenv);
		return command != null && Files.isRegularFile(Paths.get(command.get(0))) ? command : null;
	}

	/** A value from the registry, the key's default one for a null name; null when there is none. */
	private static String registryValue(String key, String name) {
		List<String> query = name == null ? List.of("reg", "query", key, "/ve") : List.of("reg", "query", key, "/v", name);
		try {
			Process reg = new ProcessBuilder(query).redirectErrorStream(true).start();
			String output = new String(reg.getInputStream().readAllBytes(),
					Charset.forName(System.getProperty("native.encoding", Charset.defaultCharset().name())));
			return reg.waitFor(10, TimeUnit.SECONDS) && reg.exitValue() == 0 ? registryData(output) : null;
		} catch (IOException | RuntimeException e) {
			return null;
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			return null;
		}
	}

	/**
	 * The data of the value {@code reg query} printed, whatever the value is
	 * called in this Windows' language ("(Default)", "(Standard)", ...).
	 */
	static String registryData(String regQueryOutput) {
		Matcher m = Pattern.compile("(?m)\\sREG_(?:EXPAND_)?SZ[ \\t]+(\\S.*?)\\s*$").matcher(regQueryOutput);
		return m.find() ? m.group(1) : null;
	}

	/**
	 * A registry open command such as {@code "C:\...\chrome.exe" --single-argument %1}
	 * as program and arguments, with the URL where it says %1 (or %L) and
	 * environment variables such as %ProgramFiles% filled in; null when empty.
	 */
	static List<String> browserCommand(String template, String url, UnaryOperator<String> environment) {
		Matcher variable = Pattern.compile("%([A-Za-z_][A-Za-z0-9_()]*)%").matcher(template);
		StringBuilder expanded = new StringBuilder();
		while (variable.find()) {
			String value = environment.apply(variable.group(1));
			variable.appendReplacement(expanded, Matcher.quoteReplacement(value != null ? value : variable.group()));
		}
		variable.appendTail(expanded);

		List<String> command = new ArrayList<>();
		boolean placed = false;
		StringBuilder word = new StringBuilder();
		boolean quoted = false;
		boolean inWord = false;
		for (int i = 0; i <= expanded.length(); i++) {
			char c = i < expanded.length() ? expanded.charAt(i) : ' ';
			if (c == '"') {
				quoted = !quoted;
				inWord = true;
			} else if (Character.isWhitespace(c) && !quoted) {
				if (inWord) {
					String argument = word.toString();
					if (argument.matches(".*%[1lL].*")) {
						argument = argument.replaceAll("%[1lL]", Matcher.quoteReplacement(url));
						placed = true;
					}
					if (!argument.equals("%*")) {
						command.add(argument);
					}
				}
				word.setLength(0);
				inWord = false;
			} else {
				word.append(c);
				inWord = true;
			}
		}
		if (command.isEmpty()) {
			return null;
		}
		if (!placed) {
			command.add(url);
		}
		return command;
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
