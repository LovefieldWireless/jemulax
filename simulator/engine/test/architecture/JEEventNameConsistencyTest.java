package architecture;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Every event this simulator sends must have somewhere to arrive.
 *
 * <p>Jemula's event bus is string-keyed: an event is created as
 * {@code new JEEvent("name", ...)} and dispatched by a chain of
 * {@code eventName.equals("name")}. Nothing connects the two sides - not the
 * compiler, not a shared constant, not an enum. A name that is sent and
 * handled nowhere reaches a handler's final {@code else}, which in this
 * codebase calls {@code error()} and aborts the run mid-simulation.
 *
 * <p>This is not hypothetical. The sweep that this test automates found, on
 * 2026-09-15, a four-link broken chain that no scenario could reveal:
 * {@code JE802_11Mlme} answered {@code increase_phy_mode_request} and
 * {@code decrease_phy_mode_request} (which nothing sent) by forwarding
 * {@code increase_phy_mode} / {@code decrease_phy_mode} to a backoff entity
 * (which handled neither, so would have aborted) - aimed at per-access-category
 * rate control that the model does not represent anyway. Alongside it,
 * {@code JE802_11BackoffEntity} dispatched any name containing {@code "MLME"}
 * to a method whose only non-error branch tested for the string
 * {@code "undefinded"}, which cannot contain {@code "MLME"}: a guard that was
 * false by construction. All of it is deleted; this test is what stops the
 * next one appearing.
 *
 * <p>Only one direction is asserted. "Sent but never handled" is a defect with
 * no legitimate instances. "Handled but never sent" is not: several event names
 * are supplied as constructor arguments to timers
 * ({@code new JE802_11TimerNav(..., "nav_expired_ind", ...)}) rather than
 * written at a {@code new JEEvent} call, so a scan of construction sites cannot
 * see them and would report false positives.
 */
@DisplayName("Event-name consistency across the string-keyed bus")
class JEEventNameConsistencyTest {

  /** {@code new JEEvent("name"} - where an event name enters the system. */
  private static final Pattern CONSTRUCTED =
      Pattern.compile("new\\s+JEEvent\\(\\s*\"([^\"]+)\"");

  /** {@code x.equals("name")} - an exact dispatch arm. */
  private static final Pattern DISPATCH_EXACT =
      Pattern.compile("\\.equals(?:IgnoreCase)?\\(\\s*\"([^\"]+)\"");

  /** {@code x.contains("name")} - a dispatch arm matching a family of names. */
  private static final Pattern DISPATCH_SUBSTRING =
      Pattern.compile("\\.contains\\(\\s*\"([^\"]+)\"");

  /**
   * The source trees - engine, kernel and the project's my-simulations/algorithms/ - found
   * by walking up from the working directory to the project folder.
   *
   * <p>Fails rather than skips if they are not there. A check that quietly
   * stops running is the failure mode this project has already paid for once,
   * in the golden-master harness: an instrument that reports success and
   * failure identically tells you nothing, and nobody goes looking.
   */
  private static List<Path> sourceRoots() {
    Path dir = Path.of("").toAbsolutePath();
    for (int up = 0; up < 5 && dir != null; up++, dir = dir.getParent()) {
      Path engine = dir.resolve("simulator").resolve("engine").resolve("src");
      Path kernel = dir.resolve("simulator").resolve("kernel").resolve("src");
      Path algorithms = dir.resolve("my-simulations").resolve("algorithms");
      if (Files.isDirectory(engine) && Files.isDirectory(kernel) && Files.isDirectory(algorithms)) {
        return List.of(engine, kernel, algorithms);
      }
    }
    throw new IllegalStateException(
        "Could not locate simulator/engine/src, simulator/kernel/src and my-simulations/algorithms/ from "
            + Path.of("").toAbsolutePath()
            + ". This test reads the source tree; it cannot run without it.");
  }

  private static List<Path> javaFiles() {
    List<Path> files = new ArrayList<>();
    for (Path root : sourceRoots()) {
      try (Stream<Path> walk = Files.walk(root)) {
        walk.filter(p -> p.toString().endsWith(".java")).forEach(files::add);
      } catch (IOException e) {
        throw new UncheckedIOException(e);
      }
    }
    return files;
  }

  private static void collect(Pattern pattern, String text, Set<String> into) {
    Matcher m = pattern.matcher(text);
    while (m.find()) {
      into.add(m.group(1));
    }
  }

  @Test
  void every_event_name_that_is_sent_is_also_dispatched_somewhere() {
    List<Path> files = javaFiles();

    // name -> files that construct it, so a failure says where to look
    Map<String, Set<String>> constructed = new LinkedHashMap<>();
    Set<String> dispatchExact = new LinkedHashSet<>();
    Set<String> dispatchSubstring = new LinkedHashSet<>();

    for (Path file : files) {
      String text;
      try {
        text = Files.readString(file);
      } catch (IOException e) {
        throw new UncheckedIOException(e);
      }
      Matcher m = CONSTRUCTED.matcher(text);
      while (m.find()) {
        constructed.computeIfAbsent(m.group(1), k -> new LinkedHashSet<>())
            .add(file.getFileName().toString());
      }
      collect(DISPATCH_EXACT, text, dispatchExact);
      collect(DISPATCH_SUBSTRING, text, dispatchSubstring);
    }

    // Guard against passing vacuously. If a refactor changed how events are
    // constructed - a factory method, a constant, a different class name -
    // every regex above would quietly match nothing and this test would go
    // green while checking nothing at all. That is the exact shape of the
    // three tests this project has already caught doing precisely that.
    assertTrue(files.size() > 80,
        "expected to scan the whole source tree, found only " + files.size() + " files");
    assertTrue(constructed.size() > 40,
        "expected to find the simulator's event names, found only "
            + constructed.size() + " - has `new JEEvent(\"...\")` stopped being how "
            + "events are built? If so, fix the pattern rather than this bound.");
    assertTrue(dispatchExact.size() > 40,
        "expected to find the dispatch arms, found only " + dispatchExact.size());

    List<String> undispatched = new ArrayList<>();
    for (Map.Entry<String, Set<String>> entry : constructed.entrySet()) {
      String name = entry.getKey();
      boolean handled = dispatchExact.contains(name)
          || dispatchSubstring.stream().anyMatch(name::contains);
      if (!handled) {
        undispatched.add(name + "  (constructed in " + String.join(", ", entry.getValue()) + ")");
      }
    }

    assertTrue(undispatched.isEmpty(),
        "These event names are sent but no handler dispatches on them. Each one"
            + " reaches a handler's final else, which calls error() and aborts the"
            + " simulation:\n  " + String.join("\n  ", undispatched));
  }
}
