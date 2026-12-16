package console;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/**
 * A small web console for running scenarios: pick one, adjust the handful of
 * settings worth adjusting, run it, and open the resulting timeline.
 *
 * <p><b>Why this exists.</b> Running a scenario meant a JDK, Gradle and a
 * command line, and changing anything about a run meant hand-editing XML.
 * That is a lot of setup between a student and their first timeline. With
 * this, the container starts, prints one URL, and everything else happens in
 * a browser - on any device, with nothing installed.
 *
 * <p><b>Deliberate choices.</b>
 * <ul>
 *   <li>The JDK's own {@link HttpServer}. This project has no web framework
 *       and should not acquire one for a settings form; GUIDE.md rule 4 wants
 *       it free, offline and simple.</li>
 *   <li>Edits are written to a <em>copy</em> of the scenario, never to the
 *       file you picked. A UI that silently rewrites the repository's
 *       scenarios would make every run destructive, and the originals are
 *       version-controlled teaching material.</li>
 *   <li>The simulation runs as a subprocess. {@code JE802Starter.main} calls
 *       {@code System.exit} on a malformed scenario - in-process that would
 *       take the console down with it, turning a typo into a dead
 *       container.</li>
 * </ul>
 *
 * <p><b>Not hardened for the open internet.</b> It starts processes and reads
 * and writes files on request, with no authentication. That is appropriate
 * for something you run locally or publish to a trusted network, and not for
 * anything reachable from outside one.
 */
public final class JE802WebConsole {

	/**
	 * Attributes the console exposes: XML element, attribute, kind, label.
	 *
	 * <p>{@code showGui} decides whether a run records its packet timeline, so
	 * it is here as a checkbox, set from the scenario like everything else and
	 * changeable without touching the file. The run's page opens in this
	 * console either way; the subprocess never opens a browser of its own
	 * ({@code -Djemula.console=true}).
	 */
	private static final String[][] SETTINGS = {
			{ "JE802Control", "EmulationDuration_ms", "number", "Simulated duration (ms)" },
			{ "JE802StatEval", "seed", "number", "Random seed" },
			{ "JE802StatEval", "Path2Results", "text", "Results folder" },
			{ "JE802StatEval", "EvaluationInterval_ms", "number", "Statistics interval (ms)" },
			{ "JE802Control", "showGui", "bool", "Show packet timeline" },
			{ "JE802Animation", "generateGoogleEarth", "bool", "Export Google Earth Web KML / KMZ" },
	};

	/**
	 * Every console run writes under this one folder, with the name from the
	 * form as a subfolder.
	 *
	 * <p>That is what makes getting results out a one-time setup rather than a
	 * per-run chore: mount a folder of yours here once
	 * ({@code -v "C:\out:/workspace/results"}) and every run from
	 * then on appears on your machine as it is written. With the folder name
	 * used directly, each new name would have needed its own mount, decided
	 * before you knew you wanted it.
	 */
	static final String RESULTS_ROOT = "results";

	/** The folder a user edits: the scenarios and the MAC algorithms, under one name. */
	static final String SCENARIOS_DIR = "my-simulations/scenarios";
	static final String ALGORITHMS_DIR = "my-simulations/algorithms";

	private final Path baseDir;
	private final Map<String, Run> runs = new ConcurrentHashMap<>();
	private final AtomicInteger nextRunId = new AtomicInteger(1);

	/** One launched simulation: its log, its state and where its results went. */
	private static final class Run {
		private final StringBuilder log = new StringBuilder();
		private final long startedAt = System.currentTimeMillis();
		private volatile String state = "running";
		private volatile String resultsDir;
		private volatile String scenario;
		/** Held so the run can be stopped; null until the JVM has started. */
		private volatile Process process;
		/** Percent complete, scraped from the scheduler's own progress lines. */
		private volatile int percent;
		/** Set before killing, so the exit code is read as "stopped", not "failed". */
		private volatile boolean stopping;

		private synchronized void append(String line) {
			this.log.append(line).append('\n');
		}

		private synchronized String logText() {
			return this.log.toString();
		}
	}

	private JE802WebConsole(Path baseDir) {
		this.baseDir = baseDir;
	}

	public static void main(String[] args) throws IOException {
		int port = args.length > 0 ? Integer.parseInt(args[0]) : 8080;
		Path base = Paths.get(System.getProperty("user.dir")).toAbsolutePath().normalize();
		JE802WebConsole console = new JE802WebConsole(base);

		// Natively only this machine can reach it. Inside a container it has to
		// listen on all of the container's interfaces, or a published port
		// cannot reach it at all; there `docker run -p 127.0.0.1:8080:8080`
		// decides who can. JEMULA_CONSOLE_HOST=0.0.0.0 shares it on the network.
		String host = System.getenv("JEMULA_CONSOLE_HOST");
		if (host == null || host.isBlank()) {
			host = inContainer() ? "0.0.0.0" : "127.0.0.1";
		}
		HttpServer server = HttpServer.create(new InetSocketAddress(host, port), 0);
		server.createContext("/", console::handleRoot);
		server.createContext("/api/scenarios", console::handleScenarios);
		server.createContext("/api/scenario", console::handleScenario);
		server.createContext("/api/run", console::handleRun);
		server.createContext("/api/stop", console::handleStop);
		server.createContext("/runs/", console::handleRunFiles);
		server.createContext("/viewer/", console::handleEmptyViewer);
		server.createContext("/api/paths", console::handlePaths);
		server.createContext("/api/upload", console::handleUpload);
		server.createContext("/api/saved", console::handleSaved);
		server.createContext("/saved/", console::handleSavedFile);
		server.createContext("/api/results", console::handleResults);
		server.createContext("/api/resolve", console::handleResolve);
		server.createContext("/api/open", console::handleOpen);
		// A small pool rather than the default (which runs every request on
		// the accepting thread): a browser opens several connections at once
		// for the page plus its polling, and a single-threaded server makes
		// those queue behind each other.
		server.setExecutor(Executors.newFixedThreadPool(4));
		server.start();

		printAccessUrls(port, base, !InetAddress.getByName(host).isLoopbackAddress());
		// Natively, open it as Docker users do by hand; inside a container, or
		// with JEMULA_OPEN_BROWSER=0, there is nothing to open it on here.
		if (util.Browser.open("http://localhost:" + port + "/")) {
			System.out.println(" Opening it in your browser.");
		}
	}

	/**
	 * Prints every URL this console can actually be reached on.
	 *
	 * <p>Modelled on what Jupyter does when it starts: bind every interface,
	 * then tell the user the addresses rather than making them guess. The
	 * difference matters inside a container, where enumerating interfaces
	 * finds the container's own private address (172.17.x.x) - an address
	 * that is reachable from nothing the user owns. Printing it as if it were
	 * useful would be worse than printing nothing, so containers get the
	 * honest instruction instead.
	 */
	private static void printAccessUrls(int port, Path base, boolean onNetwork) {
		System.out.println();
		System.out.println("-------------------------------------------------------------");
		System.out.println(" Jemula802 console ready.");
		System.out.println();
		System.out.println("   On this machine:   http://localhost:" + port + "/");
		if (inContainer()) {
			System.out.println();
			System.out.println("   Who else can reach it depends on how the port was published:");
			System.out.println("   with -p 127.0.0.1:" + port + ":" + port + " only this machine; with -p " + port + ":"
					+ port);
			System.out.println("   also other devices, at the address of the machine running Docker.");
		} else if (onNetwork) {
			for (String host : localAddresses()) {
				System.out.println("   On your network:   http://" + host + ":" + port + "/");
			}
		} else {
			System.out.println("   Only this machine can reach it. To share it on your network,");
			System.out.println("   start it with JEMULA_CONSOLE_HOST=0.0.0.0.");
		}
		if (onNetwork && !inContainer()) {
			System.out.println();
			System.out.println("   Anyone who can reach that address can run simulations and");
			System.out.println("   read files here. There is no password. Keep it on a network");
			System.out.println("   you trust.");
		}
		System.out.println();
		System.out.println(" Working directory:   " + base);
		System.out.println(" Stop with Ctrl+C.");
		System.out.println("-------------------------------------------------------------");
		System.out.println();
	}

	/** True when this JVM is running inside a container. */
	private static boolean inContainer() {
		return Files.exists(Paths.get("/.dockerenv"));
	}

	/** Every non-loopback IPv4 address this host answers on. */
	private static List<String> localAddresses() {
		List<String> hosts = new ArrayList<>();
		try {
			for (NetworkInterface nic : java.util.Collections.list(NetworkInterface.getNetworkInterfaces())) {
				if (!nic.isUp() || nic.isLoopback() || nic.isVirtual()) {
					continue;
				}
				for (InetAddress address : java.util.Collections.list(nic.getInetAddresses())) {
					if (address instanceof Inet4Address && !address.isLoopbackAddress()) {
						hosts.add(address.getHostAddress());
					}
				}
			}
		} catch (java.net.SocketException noNetwork) {
			// Not fatal: the console still works on localhost, and a machine
			// with no usable interface simply has no LAN URL to print.
		}
		return hosts;
	}

	// ---------------------------------------------------------------- routes

	/** Where the console reads scenarios from and whether it can be written to. */
	private void handlePaths(HttpExchange exchange) throws IOException {
		Path scenarios = this.baseDir.resolve(SCENARIOS_DIR);
		sendJson(exchange, 200, "{\"scenarios\":" + jsonString(scenarios.toString())
				+ ",\"uploads\":" + jsonString(scenarios.resolve("uploaded").toString())
				+ ",\"writable\":" + Files.isWritable(scenarios)
				+ ",\"inContainer\":" + inContainer() + "}");
	}

	/**
	 * Accepts a scenario file uploaded from the browser.
	 *
	 * <p>This is here instead of an "open the scenarios folder" button because
	 * no such button can exist. A web page cannot open a native folder, and
	 * when the console runs in a container the folder it reads is inside that
	 * container - not one the user could drop a file into anyway. Sending the
	 * file to the server is the operation that actually does what "put my
	 * scenario where the app can see it" means here.
	 *
	 * <p>Saved under {@code my-simulations/scenarios/uploaded/}, one level below
	 * {@code my-simulations/scenarios/}, so each file's {@code ../Jemula802XmlScenarioFileConstraints.dtd}
	 * still resolves - the same constraint the run copies obey.
	 */
	private void handleUpload(HttpExchange exchange) throws IOException {
		if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
			send(exchange, 405, "text/plain", "Use POST".getBytes(StandardCharsets.UTF_8));
			return;
		}
		String name = safeFileName(query(exchange).get("name"));
		if (name == null) {
			sendJson(exchange, 400, "{\"error\":\"a scenario must be a .xml file with a simple name\"}");
			return;
		}
		byte[] body = exchange.getRequestBody().readAllBytes();
		if (body.length == 0) {
			sendJson(exchange, 400, "{\"error\":\"the file was empty\"}");
			return;
		}
		Path dir = this.baseDir.resolve(SCENARIOS_DIR).resolve("uploaded");
		try {
			Files.createDirectories(dir);
			Path target = dir.resolve(name);
			Files.write(target, body);
			sendJson(exchange, 200, "{\"path\":"
					+ jsonString(this.baseDir.relativize(target).toString().replace('\\', '/')) + "}");
		} catch (IOException e) {
			// The scenarios folder can legitimately be read-only - it is when
			// someone mounts theirs with :ro - so say that rather than failing
			// with a bare stack trace.
			sendJson(exchange, 500, "{\"error\":" + jsonString(
					"could not write to " + dir + " (" + e.getMessage() + ")") + "}");
		}
	}

	/** Keeps an uploaded name to a plain .xml filename in that one folder. */
	static String safeFileName(String requested) {
		if (requested == null) {
			return null;
		}
		String name = requested.trim();
		// Refuse a name with any path in it rather than quietly reducing it to
		// its last segment. Stripping was safe - "../../evil.xml" landed in
		// the uploads folder as "evil.xml" and escaped nothing - but a file
		// saved somewhere other than the caller asked for is a surprise, and a
		// surprise is a poor foundation for a security property. Say no.
		if (name.indexOf('/') >= 0 || name.indexOf('\\') >= 0) {
			return null;
		}
		if (!name.toLowerCase(java.util.Locale.ROOT).endsWith(".xml") || name.length() > 128) {
			return null;
		}
		// Anything outside this set could change where the file lands.
		if (!name.matches("[A-Za-z0-9._ -]+")) {
			return null;
		}
		return name;
	}

	/**
	 * Says where a results folder will actually land, in terms the user can
	 * act on.
	 *
	 * <p>The folder is a plain name now, not a path. Free-text paths produced
	 * the worst failure this console has had: typing
	 * {@code C:\Users\me\Desktop\out} inside a container is not a path at
	 * all - it is a legal Linux <em>filename</em> - so the run succeeded, and
	 * created a directory with that literal name next to the sources while the
	 * Desktop stayed empty. A name cannot fail that way, and "where is it" is
	 * answered here instead of guessed by the user.
	 */
	private void handleResolve(HttpExchange exchange) throws IOException {
		String requested = query(exchange).getOrDefault("path", "");
		String problem = folderNameProblem(requested);
		Path resolved = this.baseDir.resolve(
				problem == null ? resultsPathFor(requested) : RESULTS_ROOT).normalize();
		sendJson(exchange, 200, "{\"absolute\":" + jsonString(resolved.toString())
				+ ",\"exists\":" + Files.exists(resolved)
				+ ",\"writable\":" + Files.isWritable(resolved.getParent() == null ? resolved : this.baseDir)
				+ ",\"problem\":" + jsonString(problem == null ? "" : problem)
				+ ",\"canOpen\":" + !inContainer()
				+ ",\"inContainer\":" + inContainer()
				+ ",\"hostHint\":" + jsonString(hostHint()) + "}");
	}

	/** The path a named results folder actually maps to, under RESULTS_ROOT. */
	static String resultsPathFor(String name) {
		String cleaned = name == null ? "" : name.trim();
		if (cleaned.isEmpty() || folderNameProblem(cleaned) != null) {
			return RESULTS_ROOT + "/run";
		}
		return RESULTS_ROOT + "/" + cleaned.replace('\\', '/');
	}

	/**
	 * @return why this is not usable as a folder name, or null when it is fine
	 */
	static String folderNameProblem(String requested) {
		if (requested == null || requested.trim().isEmpty()) {
			return "Give the folder a name.";
		}
		String name = requested.trim().replace('\\', '/');
		if (name.length() > 1 && Character.isLetter(name.charAt(0)) && name.charAt(1) == ':') {
			return "A drive letter cannot be used here - this is a folder name, not a path.";
		}
		// Sub-folders are fine - the course scenarios group their results, as
		// in WiFi_Multistation/Base - but only below results/: nothing that
		// starts at the top of a drive, climbs out, or leaves a name empty.
		boolean inside = !name.startsWith("/") && !name.endsWith("/");
		for (String part : name.split("/", -1)) {
			inside &= !part.isEmpty() && !part.equals(".") && !part.equals("..");
		}
		if (!inside) {
			return "This is a folder name, not a path - sub-folders like WiFi_Multistation/Base "
					+ "are fine, but it always stays inside results/. Results always go "
					+ "next to the simulator; use \u201cOpen file location\u201d or "
					+ "\u201cSave to folder on this PC\u201d to get at them.";
		}
		return null;
	}

	/**
	 * Where the results folder shows up outside this process, when that can be
	 * known. Set {@code JEMULA_HOST_RESULTS} to the host side of a bind mount
	 * and the console can name a path the user recognises instead of
	 * {@code /workspace}, which means nothing on their machine.
	 */
	private static String hostHint() {
		String configured = System.getenv("JEMULA_HOST_RESULTS");
		return configured == null ? "" : configured;
	}

	/**
	 * Opens the results folder in the operating system's own file manager.
	 *
	 * <p>Only possible when the console runs directly on the machine the user
	 * is sitting at. From inside a container there is no host desktop to open
	 * - the request is refused with the reason rather than failing quietly,
	 * and the browser offers the save-to-folder route instead.
	 */
	private void handleOpen(HttpExchange exchange) throws IOException {
		if (inContainer()) {
			sendJson(exchange, 409, "{\"error\":" + jsonString(
					"This console is running inside a container, which has no desktop to open a "
					+ "window on. Use \u201cSave to folder on this PC\u201d to copy the results "
					+ "somewhere you can browse, or start the container with a folder of yours "
					+ "mounted.") + "}");
			return;
		}
		String requested = query(exchange).getOrDefault("path", "");
		Path dir = this.baseDir.resolve(requested).normalize();
		if (!dir.startsWith(this.baseDir) || !Files.isDirectory(dir)) {
			sendJson(exchange, 404, "{\"error\":\"that folder does not exist yet\"}");
			return;
		}
		try {
			String os = System.getProperty("os.name").toLowerCase(java.util.Locale.ROOT);
			List<String> command = new ArrayList<>();
			if (os.contains("win")) {
				// explorer.exe exits 1 even when it worked, so its exit code is
				// deliberately not checked below.
				command.add("explorer.exe");
			} else if (os.contains("mac")) {
				command.add("open");
			} else {
				command.add("xdg-open");
			}
			command.add(dir.toString());
			new ProcessBuilder(command).start();
			sendJson(exchange, 200, "{\"opened\":" + jsonString(dir.toString()) + "}");
		} catch (IOException e) {
			sendJson(exchange, 500, "{\"error\":" + jsonString(
					"could not open a file manager (" + e.getMessage() + ")") + "}");
		}
	}

	/** Lists a finished run's output files so they can be seen and downloaded. */
	private void handleResults(HttpExchange exchange) throws IOException {
		Run run = this.runs.get(query(exchange).get("id"));
		if (run == null || run.resultsDir == null) {
			sendJson(exchange, 404, "{\"error\":\"unknown run\"}");
			return;
		}
		Path dir = this.baseDir.resolve(run.resultsDir).normalize();
		if (!Files.isDirectory(dir)) {
			sendJson(exchange, 404, "{\"error\":\"results folder is missing\"}");
			return;
		}
		StringBuilder json = new StringBuilder("{\"path\":" + jsonString(dir.toString())
				+ ",\"canOpen\":" + !inContainer()
				+ ",\"inContainer\":" + inContainer()
				+ ",\"hostHint\":" + jsonString(hostHint())
				+ ",\"files\":[");
		try (Stream<Path> list = Files.walk(dir)) {
			List<Path> files = list.filter(Files::isRegularFile).sorted().collect(Collectors.toList());
			for (int i = 0; i < files.size(); i++) {
				Path file = files.get(i);
				json.append(i == 0 ? "" : ",")
						.append("{\"name\":").append(jsonString(dir.relativize(file).toString().replace('\\', '/')))
						.append(",\"size\":").append(Files.size(file)).append('}');
			}
		}
		json.append("]}");
		sendJson(exchange, 200, json.toString());
	}

	private void handleRoot(HttpExchange exchange) throws IOException {
		if (!"/".equals(exchange.getRequestURI().getPath())) {
			send(exchange, 404, "text/plain", "Not found".getBytes(StandardCharsets.UTF_8));
			return;
		}
		try (InputStream in = JE802WebConsole.class.getResourceAsStream("/viewer/console.html")) {
			if (in == null) {
				send(exchange, 500, "text/plain",
						"console.html missing from the classpath".getBytes(StandardCharsets.UTF_8));
				return;
			}
			send(exchange, 200, "text/html; charset=utf-8", in.readAllBytes());
		}
	}

	/**
	 * The viewer with nothing in it, so the console can show the timeline - its
	 * toolbar, axis and scrollbar - before any run exists, instead of a
	 * placeholder that has to be swapped out later.
	 *
	 * <p>The empty payload is produced by an empty recorder rather than written
	 * out by hand here: that way it cannot drift from the real format when
	 * fields are added to it.
	 */
	private void handleEmptyViewer(HttpExchange exchange) throws IOException {
		String path = exchange.getRequestURI().getPath();
		if (path.endsWith("/timeline.js")) {
			send(exchange, 200, "application/javascript; charset=utf-8",
					emptyTimelinePayload().getBytes(StandardCharsets.UTF_8));
			return;
		}
		if (path.endsWith("/timeline.html")) {
			try (InputStream in = JE802WebConsole.class.getResourceAsStream("/viewer/timeline.html")) {
				if (in == null) {
					send(exchange, 500, "text/plain",
							"timeline.html missing from the classpath".getBytes(StandardCharsets.UTF_8));
					return;
				}
				send(exchange, 200, "text/html; charset=utf-8", in.readAllBytes());
			}
			return;
		}
		send(exchange, 404, "text/plain", "Not found".getBytes(StandardCharsets.UTF_8));
	}

	private static String emptyTimelineCache;

	private static synchronized String emptyTimelinePayload() throws IOException {
		if (emptyTimelineCache == null) {
			Path temp = Files.createTempDirectory("jemula-empty-viewer");
			try {
				new gui.JE802TimelineRecorder("").writeTo(temp.toFile());
				emptyTimelineCache = new String(
						Files.readAllBytes(temp.resolve("timeline.js")), StandardCharsets.UTF_8);
			} finally {
				// Best effort: a leftover temp directory is untidy, not harmful.
				try (var entries = Files.list(temp)) {
					for (Path entry : entries.toList()) {
						Files.deleteIfExists(entry);
					}
				}
				Files.deleteIfExists(temp);
			}
		}
		return emptyTimelineCache;
	}

	/** Every scenario under my-simulations/scenarios/, so the console never guesses a path. */
	private void handleScenarios(HttpExchange exchange) throws IOException {
		Path scenarios = this.baseDir.resolve(SCENARIOS_DIR);
		List<String> found = new ArrayList<>();
		if (Files.isDirectory(scenarios)) {
			try (Stream<Path> walk = Files.walk(scenarios)) {
				// Hidden folders are tools' scratch space - the harness and
				// sweep_seeds copy scenarios into them while they run - not scenarios.
				found = walk.filter(p -> p.toString().endsWith(".xml"))
						.map(p -> this.baseDir.relativize(p).toString().replace('\\', '/'))
						.filter(p -> !p.contains("/."))
						.sorted()
						.collect(Collectors.toList());
			}
		}
		StringBuilder json = new StringBuilder("{\"scenarios\":[");
		for (int i = 0; i < found.size(); i++) {
			json.append(i == 0 ? "" : ",").append(jsonString(found.get(i)));
		}
		json.append("]}");
		sendJson(exchange, 200, json.toString());
	}

	/** The current value of each exposed setting, read from the chosen file. */
	private void handleScenario(HttpExchange exchange) throws IOException {
		String path = query(exchange).get("path");
		Path file = this.resolveInside(path);
		if (file == null || !Files.isRegularFile(file)) {
			sendJson(exchange, 400, "{\"error\":\"no such scenario\"}");
			return;
		}
		try {
			Document doc = parse(file);
			StringBuilder json = new StringBuilder("{\"settings\":[");
			for (int i = 0; i < SETTINGS.length; i++) {
				String[] setting = SETTINGS[i];
				Element element = firstElement(doc, setting[0]);
				String value = element == null ? "" : element.getAttribute(setting[1]);
				// The file says results/<name>; the form takes just the name.
				if ("Path2Results".equals(setting[1]) && value.startsWith(RESULTS_ROOT + "/")) {
					value = value.substring(RESULTS_ROOT.length() + 1);
				}
				json.append(i == 0 ? "" : ",")
						.append("{\"element\":").append(jsonString(setting[0]))
						.append(",\"name\":").append(jsonString(setting[1]))
						.append(",\"kind\":").append(jsonString(setting[2]))
						.append(",\"label\":").append(jsonString(setting[3]))
						.append(",\"value\":").append(jsonString(value))
						.append(",\"present\":").append(element != null)
						.append('}');
			}
			json.append("]}");
			sendJson(exchange, 200, json.toString());
		} catch (Exception e) {
			sendJson(exchange, 500, "{\"error\":" + jsonString(String.valueOf(e.getMessage())) + "}");
		}
	}

	/** POST starts a run; GET ?id= reports on one. */
	private void handleRun(HttpExchange exchange) throws IOException {
		if ("GET".equalsIgnoreCase(exchange.getRequestMethod())) {
			Run run = this.runs.get(query(exchange).get("id"));
			if (run == null) {
				sendJson(exchange, 404, "{\"error\":\"unknown run\"}");
				return;
			}
			sendJson(exchange, 200, "{\"state\":" + jsonString(run.state)
					+ ",\"log\":" + jsonString(run.logText())
					+ ",\"percent\":" + run.percent
					+ ",\"elapsedMs\":" + (System.currentTimeMillis() - run.startedAt)
					+ ",\"results\":" + jsonString(run.resultsDir == null ? "" : run.resultsDir) + "}");
			return;
		}
		if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
			send(exchange, 405, "text/plain", "Use POST".getBytes(StandardCharsets.UTF_8));
			return;
		}
		Map<String, String> form = parseForm(
				new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
		Path source = this.resolveInside(form.get("path"));
		if (source == null || !Files.isRegularFile(source)) {
			sendJson(exchange, 400, "{\"error\":\"no such scenario\"}");
			return;
		}
		try {
			String id = String.valueOf(this.nextRunId.getAndIncrement());
			Path prepared = this.writeAdjustedCopy(source, form, id);
			Run run = new Run();
			run.scenario = this.baseDir.relativize(source).toString().replace('\\', '/');
			this.runs.put(id, run);
			this.launch(id, run, prepared, resultsPathFor(form.get("Path2Results")));
			sendJson(exchange, 200, "{\"id\":" + jsonString(id) + "}");
		} catch (Exception e) {
			sendJson(exchange, 500, "{\"error\":" + jsonString(String.valueOf(e.getMessage())) + "}");
		}
	}

	/**
	 * Stops a running simulation.
	 *
	 * <p>A scenario can simulate a very long time - the getting-started one
	 * runs for 1,000 simulated seconds - and before this there was no way out
	 * of a run you started by mistake except killing the container. Asks
	 * politely first and escalates, because a JVM that ignores SIGTERM would
	 * otherwise leave the console reporting "running" forever.
	 */
	private void handleStop(HttpExchange exchange) throws IOException {
		Run run = this.runs.get(query(exchange).get("id"));
		if (run == null) {
			sendJson(exchange, 404, "{\"error\":\"unknown run\"}");
			return;
		}
		Process process = run.process;
		if (process == null || !process.isAlive()) {
			sendJson(exchange, 200, "{\"state\":" + jsonString(run.state) + "}");
			return;
		}
		run.stopping = true;
		run.append("[stopping on request]");
		process.destroy();
		try {
			if (!process.waitFor(3, java.util.concurrent.TimeUnit.SECONDS)) {
				process.destroyForcibly();
			}
		} catch (InterruptedException e) {
			process.destroyForcibly();
			Thread.currentThread().interrupt();
		}
		sendJson(exchange, 200, "{\"state\":\"stopping\"}");
	}

	/** Serves a finished run's own result files, and nothing else. */

	/** Discover finished sibling results independently of this console session. */
	private void handleSaved(HttpExchange exchange) throws IOException {
		Path root = baseDir.resolve("results").toRealPath();
		Path parent = root;
		String requested = query(exchange).get("current");
		if (requested != null && !requested.isBlank()) {
			Path current = baseDir.resolve(requested).normalize();
			if (!current.equals(root) && current.startsWith(root) && Files.isDirectory(current)
                    && current.toRealPath().startsWith(root)) parent = current.getParent();
		}
		record Saved(Path folder, long timestamp) { }
        var saved = new java.util.ArrayList<Saved>();
        try (Stream<Path> paths = Files.list(parent)) {
            for (Path folder : paths.filter(Files::isDirectory).collect(Collectors.toList())) {
                if (!folder.toRealPath().startsWith(root) || !Files.isRegularFile(folder.resolve("timeline.html"))) continue;
                saved.add(new Saved(folder, savedResultTime(folder)));
            }
        }
        saved.sort(java.util.Comparator.comparingLong(Saved::timestamp).reversed().thenComparing(item -> item.folder().toString()));
        StringBuilder json = new StringBuilder("[");
        for (Saved item : saved) {
            Path folder = item.folder();
            if (json.length() > 1) json.append(',');
            String relative = root.relativize(folder).toString().replace('\\', '/');
            json.append("{\"name\":").append(jsonString(folder.getFileName().toString()))
                .append(",\"path\":").append(jsonString("results/" + relative))
                .append(",\"timestamp\":").append(item.timestamp())
                .append(",\"url\":").append(jsonString("/saved/" + relative + "/timeline.html")).append('}');
        }
		sendJson(exchange, 200, json.append(']').toString());
	}

    /** Run wall-clock time, independent of simulation calendar dates and viewer refreshes. */
    static long savedResultTime(Path folder) throws IOException {
        Path data = folder.resolve("timeline.js");
        if (Files.isRegularFile(data)) {
            try (var input = Files.newInputStream(data)) {
                String header = new String(input.readNBytes(4096), StandardCharsets.UTF_8);
                var match = java.util.regex.Pattern.compile("\\\"runStartedAt\\\"\\s*:\\s*([0-9]+)").matcher(header);
                if (match.find()) try { return Long.parseLong(match.group(1)); } catch (NumberFormatException ignored) { }
            }
        }
        return Files.getLastModifiedTime(Files.isRegularFile(data) ? data : folder.resolve("timeline.html")).toMillis();
    }

	/** Serve persisted results with canonical containment checks. */
	private void handleSavedFile(HttpExchange exchange) throws IOException {
		Path root = baseDir.resolve("results").toRealPath();
		Path file = root.resolve(exchange.getRequestURI().getPath().substring("/saved/".length())).normalize();
		if (!file.startsWith(root) || !Files.isRegularFile(file) || !file.toRealPath().startsWith(root)) {
			send(exchange, 404, "text/plain", "Not found".getBytes(StandardCharsets.UTF_8));
			return;
		}
		send(exchange, 200, contentType(file), Files.readAllBytes(file));
	}

	private void handleRunFiles(HttpExchange exchange) throws IOException {
		String path = exchange.getRequestURI().getPath().substring("/runs/".length());
		int slash = path.indexOf('/');
		if (slash < 0) {
			send(exchange, 404, "text/plain", "Not found".getBytes(StandardCharsets.UTF_8));
			return;
		}
		Run run = this.runs.get(path.substring(0, slash));
		String rest = path.substring(slash + 1);
		if (run == null || run.resultsDir == null) {
			send(exchange, 404, "text/plain", "Unknown run".getBytes(StandardCharsets.UTF_8));
			return;
		}
		Path dir = this.baseDir.resolve(run.resultsDir).normalize();
		if ("all.zip".equals(rest)) {
			// One download for the whole run. Inside a container the results
			// are otherwise only reachable one file at a time, or by mounting
			// a volume before you knew you wanted one - and the browser's own
			// save dialog then lets the user put the zip wherever they like,
			// which is the folder picker they actually wanted.
			this.sendZip(exchange, dir);
			return;
		}
		Path file = dir.resolve(rest).normalize();
		// Containment check, not decoration: without it "../../etc/passwd"
		// through this handler would serve any file the process can read.
		if (!file.startsWith(dir) || !Files.isRegularFile(file)) {
			send(exchange, 404, "text/plain", "Not found".getBytes(StandardCharsets.UTF_8));
			return;
		}
		send(exchange, 200, contentType(file), Files.readAllBytes(file));
	}

	/** Streams a results folder as a zip, without staging it on disk first. */
	private void sendZip(HttpExchange exchange, Path dir) throws IOException {
		exchange.getResponseHeaders().set("Content-Type", "application/zip");
		exchange.getResponseHeaders().set("Content-Disposition",
				"attachment; filename=\"" + dir.getFileName() + ".zip\"");
		// Length unknown up front; 0 means chunked, which is what lets this
		// stream rather than buffering tens of megabytes in memory.
		exchange.sendResponseHeaders(200, 0);
		try (ZipOutputStream zip = new ZipOutputStream(exchange.getResponseBody());
				Stream<Path> walk = Files.walk(dir)) {
			for (Path file : walk.filter(Files::isRegularFile).collect(Collectors.toList())) {
				zip.putNextEntry(new ZipEntry(dir.relativize(file).toString().replace('\\', '/')));
				Files.copy(file, zip);
				zip.closeEntry();
			}
		}
	}

	// ---------------------------------------------------------------- work

	/**
	 * Writes the chosen scenario with the console's edits applied, leaving the
	 * original untouched.
	 *
	 * <p>The copy goes two levels deep under {@code console-runs/} because a
	 * scenario's DOCTYPE points at {@code ../Jemula802XmlScenarioFileConstraints.dtd}
	 * - a relative reference that has to keep resolving, or the run aborts on
	 * validation. The DTD is copied to the parent for exactly that reason.
	 */
	private Path writeAdjustedCopy(Path source, Map<String, String> form, String runId) throws Exception {
		Document doc = parse(source);
		for (String[] setting : SETTINGS) {
			String submitted = form.get(setting[1]);
			if (submitted == null) {
				continue;
			}
			// The results folder is a name in the form and a path in the file,
			// so it is the one setting that is not written through verbatim.
			if ("Path2Results".equals(setting[1])) {
				submitted = resultsPathFor(submitted);
			}
			Element element = firstElement(doc, setting[0]);
			if (element != null) {
				element.setAttribute(setting[1], submitted);
			}
		}

		Path runDir = this.baseDir.resolve("console-runs").resolve("run-" + runId);
		Files.createDirectories(runDir);
		Path dtdSource = source.getParent().resolve("../Jemula802XmlScenarioFileConstraints.dtd").normalize();
		if (Files.isRegularFile(dtdSource)) {
			Files.copy(dtdSource, runDir.getParent().resolve(dtdSource.getFileName()),
					StandardCopyOption.REPLACE_EXISTING);
		}

		Path target = runDir.resolve(source.getFileName().toString());
		Transformer transformer = TransformerFactory.newInstance().newTransformer();
		transformer.setOutputProperty(OutputKeys.INDENT, "yes");
		if (doc.getDoctype() != null && doc.getDoctype().getSystemId() != null) {
			transformer.setOutputProperty(OutputKeys.DOCTYPE_SYSTEM, doc.getDoctype().getSystemId());
		}
		try (OutputStream out = Files.newOutputStream(target)) {
			transformer.transform(new DOMSource(doc), new StreamResult(out));
		}
		return target;
	}

	/** Returned by {@link #compileAlgorithms} when the algorithms do not compile. */
	private static final Path COMPILE_FAILED = Paths.get("");

	/**
	 * Compiles the project's my-simulations/algorithms/ before a run, so an algorithm just
	 * edited there is the one that runs, with no build step in between. The
	 * classes go in front of the engine's own on the run's classpath, so they
	 * replace the ones it was built with.
	 *
	 * @return the folder of compiled classes; null when there is nothing to
	 *         compile or no compiler (a JRE), so the built algorithms run; or
	 *         {@link #COMPILE_FAILED}, with the compiler's messages in the log
	 */
	private Path compileAlgorithms(Run run) throws IOException {
		Path sources = this.baseDir.resolve(ALGORITHMS_DIR);
		List<String> files = new ArrayList<>();
		if (Files.isDirectory(sources)) {
			try (Stream<Path> walk = Files.walk(sources)) {
				walk.filter(p -> p.toString().endsWith(".java")).forEach(p -> files.add(p.toString()));
			}
		}
		if (files.isEmpty()) {
			return null;
		}
		javax.tools.JavaCompiler javac = javax.tools.ToolProvider.getSystemJavaCompiler();
		if (javac == null) {
			run.append("[no Java compiler here (a JRE rather than a JDK): the algorithms run as they were built]");
			return null;
		}
		Path out = Files.createTempDirectory("jemula-algorithms-");
		out.toFile().deleteOnExit();
		List<String> args = new ArrayList<>(List.of("-d", out.toString(), "-encoding", "UTF-8", "-nowarn",
				"-cp", System.getProperty("java.class.path")));
		args.addAll(files);
		java.io.ByteArrayOutputStream messages = new java.io.ByteArrayOutputStream();
		int exit = javac.run(null, messages, messages, args.toArray(new String[0]));
		if (exit != 0) {
			run.append("The algorithms in " + ALGORITHMS_DIR + "/ do not compile, so nothing ran:");
			run.append(messages.toString(StandardCharsets.UTF_8).replace(this.baseDir.toString() + java.io.File.separator, ""));
			return COMPILE_FAILED;
		}
		return out;
	}

	/** Runs JE802Starter in its own JVM and streams its output into the run. */
	private void launch(String id, Run run, Path scenario, String requestedResults) {
		Thread worker = new Thread(() -> {
			try {
				List<String> command = new ArrayList<>();
				command.add(Paths.get(System.getProperty("java.home"), "bin", "java").toString());
				command.add("-Djava.awt.headless=true");
				// The console shows the run's timeline itself; the run need not
				// say where to open it.
				command.add("-Djemula.console=true");
				command.add("-cp");
				Path algorithms = this.compileAlgorithms(run);
				if (algorithms == COMPILE_FAILED) {
					run.state = "failed";
					return;
				}
				command.add(algorithms == null ? System.getProperty("java.class.path")
						: algorithms + java.io.File.pathSeparator + System.getProperty("java.class.path"));
				command.add("emulator.JE802Starter");
				command.add(this.baseDir.relativize(scenario).toString().replace('\\', '/'));

				ProcessBuilder builder = new ProcessBuilder(command);
				builder.directory(this.baseDir.toFile());
				builder.redirectErrorStream(true);
				run.append("$ " + String.join(" ", command.subList(command.indexOf("emulator.JE802Starter"), command.size())));
				// Set before the process starts, not after it finishes. The engine
				// writes a timeline snapshot on every ten-percent boundary, and
				// handleRunFiles serves nothing while this is null - so setting it
				// at the end made every mid-run request for the timeline answer
				// 404, and the viewer could only ever show a finished run.
				run.resultsDir = requestedResults.isEmpty() ? null : requestedResults;
				Process process = builder.start();
				run.process = process;
				try (var reader = new java.io.BufferedReader(
						new java.io.InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
					String line;
					while ((line = reader.readLine()) != null) {
						run.append(line);
						run.percent = percentFrom(line, run.percent);
					}
				}
				int exit = process.waitFor();
				if (run.stopping) {
					// A killed process exits non-zero by definition; reporting
					// that as a failure would blame the user for their own
					// cancellation.
					run.state = "stopped";
				} else {
					run.state = exit == 0 ? "done" : "failed";
					if (exit == 0) {
						run.percent = 100;
					} else {
						run.append("[exited with code " + exit + "]");
					}
				}
			} catch (IOException | InterruptedException e) {
				run.append("[console could not run the simulation: " + e.getMessage() + "]");
				run.state = "failed";
				Thread.currentThread().interrupt();
			}
		}, "jemula-run-" + id);
		worker.setDaemon(true);
		worker.start();
	}

	/**
	 * Reads progress out of the scheduler's own output.
	 *
	 * <p>JEEventScheduler already prints "*** jemula 40% done ***" every ten
	 * percent, so the console reports real progress by reading what the
	 * simulation says rather than by guessing from elapsed time - which would
	 * be wrong for any scenario whose cost is not uniform over its duration.
	 */
	static int percentFrom(String line, int current) {
		int marker = line.indexOf("% done");
		if (marker < 0) {
			return current;
		}
		int start = marker;
		while (start > 0 && Character.isDigit(line.charAt(start - 1))) {
			start--;
		}
		if (start == marker) {
			return current;
		}
		try {
			return Math.max(current, Math.min(100, Integer.parseInt(line.substring(start, marker))));
		} catch (NumberFormatException notANumber) {
			return current;
		}
	}

	// ---------------------------------------------------------------- helpers

	private static Document parse(Path file) throws Exception {
		DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
		// The console only reads attribute values and writes them back; it is
		// not the validator. JE802Starter still validates for real when the
		// run starts, which is where a malformed scenario should be caught.
		factory.setValidating(false);
		factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
		DocumentBuilder builder = factory.newDocumentBuilder();
		return builder.parse(file.toFile());
	}

	private static Element firstElement(Document doc, String tag) {
		NodeList list = doc.getElementsByTagName(tag);
		return list.getLength() == 0 ? null : (Element) list.item(0);
	}

	/** Resolves a client-supplied path, refusing anything outside the base. */
	private Path resolveInside(String relative) {
		if (relative == null || relative.isEmpty()) {
			return null;
		}
		Path candidate = this.baseDir.resolve(relative).normalize();
		return candidate.startsWith(this.baseDir) ? candidate : null;
	}

	private static Map<String, String> query(HttpExchange exchange) {
		String raw = exchange.getRequestURI().getRawQuery();
		return raw == null ? new HashMap<>() : parseForm(raw);
	}

	private static Map<String, String> parseForm(String body) {
		Map<String, String> values = new LinkedHashMap<>();
		for (String pair : body.split("&")) {
			if (pair.isEmpty()) {
				continue;
			}
			int eq = pair.indexOf('=');
			String key = eq < 0 ? pair : pair.substring(0, eq);
			String value = eq < 0 ? "" : pair.substring(eq + 1);
			values.put(URLDecoder.decode(key, StandardCharsets.UTF_8),
					URLDecoder.decode(value, StandardCharsets.UTF_8));
		}
		return values;
	}

	private static String contentType(Path file) {
		String name = file.getFileName().toString().toLowerCase(java.util.Locale.ROOT);
		if (name.endsWith(".html")) {
			return "text/html; charset=utf-8";
		}
		if (name.endsWith(".js")) {
			return "application/javascript; charset=utf-8";
		}
		if (name.endsWith(".csv")) {
			return "text/plain; charset=utf-8";
		}
		if (name.endsWith(".kml") || name.endsWith(".xml")) {
			return "application/xml; charset=utf-8";
		}
		return "application/octet-stream";
	}

	private static String jsonString(String value) {
		StringBuilder out = new StringBuilder("\"");
		for (int i = 0; i < value.length(); i++) {
			char c = value.charAt(i);
			switch (c) {
			case '"': out.append("\\\""); break;
			case '\\': out.append("\\\\"); break;
			case '\n': out.append("\\n"); break;
			case '\r': out.append("\\r"); break;
			case '\t': out.append("\\t"); break;
			default:
				if (c < 0x20) {
					out.append(String.format(java.util.Locale.ROOT, "\\u%04x", (int) c));
				} else {
					out.append(c);
				}
			}
		}
		return out.append('"').toString();
	}

	private static void sendJson(HttpExchange exchange, int status, String json) throws IOException {
		send(exchange, status, "application/json; charset=utf-8", json.getBytes(StandardCharsets.UTF_8));
	}

	private static void send(HttpExchange exchange, int status, String type, byte[] body) throws IOException {
		exchange.getResponseHeaders().set("Content-Type", type);
		exchange.sendResponseHeaders(status, body.length);
		try (OutputStream out = exchange.getResponseBody()) {
			out.write(body);
		}
	}

	/** Unused today, kept because run folders are timestamped in the UI. */
	static String timestamp() {
		return LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
	}
}
