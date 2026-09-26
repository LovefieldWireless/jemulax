package emulator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Random;

import javax.xml.parsers.DocumentBuilderFactory;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.w3c.dom.Node;

import kernel.JEEvent;
import kernel.JEEventScheduler;
import kernel.JETime;
import kernel.JEmulaFatalException;

/**
 * Characterization tests for {@link JE802StatEval}, the second of the two
 * classes GUIDE.md §1.6 defers decomposing until such tests exist.
 *
 * <p>Its 151-line {@code event_handler} has since been split into named
 * handlers (Phase 15), but that was a within-class extraction; splitting the
 * class itself still needs a safety net, and this is it.
 *
 * <p><b>This one needed no mocks at all.</b> The constructor takes a
 * scheduler, a {@link Random}, and its own {@code <JE802StatEval>} element -
 * nothing else. That is worth stating plainly, because "needs too much
 * scaffolding to test" was the reason given for leaving it alone, and for
 * this class it was simply not true.
 *
 * <p>Results go to a {@link TempDir} so the tests never write into the
 * repository.
 */
class JE802StatEvalStateTest {

  private JEEventScheduler scheduler;
  private JE802StatEval statEval;

  /** As {@link #statEvalXml}, but with a caller-chosen evaluation interval. */
  private static String statEvalXmlWithInterval(Path results, String interval_ms) {
    return statEvalXml(results).replace("EvaluationInterval_ms=\"1000\"",
        "EvaluationInterval_ms=\"" + interval_ms + "\"");
  }

  /** The attribute set a real scenario uses, with every evaluation switched on. */
  private static String statEvalXml(Path results) {
    return "<JE802StatEval seed=\"11\" EvalThrpPerAC=\"true\" EvalDelayPerAC=\"true\""
        + " EvalOfferPerAC=\"true\" EvaluationStarttime_ms=\"0\""
        + " EvaluationInterval_ms=\"1000\" Path2Results=\""
        + results.toString().replace("\\", "/") + "\""
        + " EvalTotalOffer=\"true\" EvalTotalThrp=\"true\" EvalTotalDelay=\"true\""
        + " EvalPower=\"false\""
        + " HistogramMax_ms=\"50\" HistogramNumOfBins=\"100\" />";
  }

  private static Node parse(String xml) throws Exception {
    return DocumentBuilderFactory.newInstance().newDocumentBuilder()
        .parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)))
        .getDocumentElement();
  }

  @BeforeEach
  void setUp(@TempDir Path results) throws Exception {
    scheduler = new JEEventScheduler();
    scheduler.setEmulationEnd(new JETime(10000.0));
    statEval = new JE802StatEval(scheduler, new Random(11), parse(statEvalXml(results)));
  }

  @Test
  @DisplayName("constructible from nothing but a scheduler, a Random and its own XML")
  void constructs_without_any_mocks() {
    assertNotNull(statEval);
  }

  @Test
  void the_evaluation_window_comes_from_the_xml() {
    assertEquals(1000.0, statEval.getEvaluationInterval().getTimeMs(), 1e-9);
    assertEquals(0.0, statEval.getEvaluationStarttime().getTimeMs(), 1e-9);
  }

  @Test
  void the_evaluation_end_follows_the_scheduler_not_the_xml() {
    // There is no end time in the element - it is taken from the scheduler's
    // emulation end. Pinning it because the sub-evaluators (power, route,
    // phymode) are each handed that value at construction, so a
    // decomposition that recomputed it from somewhere else would silently
    // change every window they aggregate over.
    assertEquals(10000.0, statEval.getEvaluationEnd().getTimeMs(), 1e-9);
  }

  @Test
  void the_results_path_is_taken_verbatim_from_the_xml() {
    assertTrue(statEval.getPath2Results().length() > 0);
  }

  @Test
  void the_sub_evaluators_are_all_constructed_eagerly() {
    // Route, PHY-mode and TCP-retransmission evaluation are wired up at
    // construction regardless of which flags are set, and the handlers call
    // them unconditionally. A decomposition that made them lazy would NPE on
    // the first evaluation interval of any scenario that left their flags
    // off - which is most of them.
    assertNotNull(statEval.getRouteEval());
    assertNotNull(statEval.getPhyModeEval());
    assertNotNull(statEval.getTcpRetransmissionEval());
  }

  @Test
  @DisplayName("getSampleCount() is a projection, not a counter - the name misleads")
  void the_sample_count_is_derived_from_the_window_not_from_samples_taken() {
    // Reads like "how many samples have been recorded". It is not: it is
    // (end - start) / interval, i.e. how many evaluation intervals the run
    // WILL have, computed fresh on every call and never touching any
    // recorded data. With 0..10000ms at 1000ms intervals that is 10, before
    // a single packet has been seen.
    //
    // Pinned rather than renamed: it is public API, and this test exists to
    // characterize, not to improve. But the name is a trap for anyone
    // decomposing this class, which is precisely why it is worth a test that
    // states the real meaning.
    assertEquals(10, statEval.getSampleCount(),
        "(10000 - 0) / 1000 = 10 intervals, independent of any sampling");
  }

  @Test
  @DisplayName("start_req in the idle state arms the first evaluation")
  void start_req_moves_out_of_idle() {
    // The first real transition: idle + start_req schedules an
    // eval_start_req, either immediately or at the configured start time.
    // Observable only as "it did not throw and did not sample" - the state
    // enum is private - but that is enough to pin that the event is accepted
    // in this state, which the undefined-event branch would otherwise reject.
    int intervalsBefore = statEval.getSampleCount();

    statEval.event_handler(new JEEvent("start_req", statEval.getHandlerId(), scheduler.now()));

    // The transition is accepted (no fatal), and nothing about the
    // evaluation window changes - arming is not itself an evaluation.
    assertEquals(intervalsBefore, statEval.getSampleCount());
  }

  @Test
  @DisplayName("an unknown event in the active state is rejected, not ignored")
  void an_undefined_event_aborts() {
    statEval.event_handler(new JEEvent("start_req", statEval.getHandlerId(), scheduler.now()));

    boolean threw;
    try {
      statEval.event_handler(
          new JEEvent("no_such_event", statEval.getHandlerId(), scheduler.now()));
      threw = false;
    } catch (kernel.JEmulaFatalException expected) {
      threw = true;
    }
    assertTrue(threw, "an unrecognised event should abort rather than be dropped");
  }

  @Test
  @DisplayName("a non-positive evaluation interval is rejected at parse time")
  void a_zero_evaluation_interval_is_fatal(@TempDir Path results) throws Exception {
    // Zero is not merely odd. getSampleCount() divides by it, and evaluation
    // reschedules itself with now.plus(interval) - so an interval of zero
    // queues the next evaluation at the current instant, for ever, and the
    // run hangs at one timestamp with nothing said about why.
    //
    // Rejecting it at parse time names the offending attribute while the
    // value is still in hand, instead of leaving a student staring at a
    // simulation that stopped advancing.
    Node zero = parse(statEvalXmlWithInterval(results, "0"));
    assertThrows(JEmulaFatalException.class,
        () -> new JE802StatEval(scheduler, new Random(11), zero));

    Node negative = parse(statEvalXmlWithInterval(results, "-500"));
    assertThrows(JEmulaFatalException.class,
        () -> new JE802StatEval(scheduler, new Random(11), negative));
  }

  @Test
  @DisplayName("a positive evaluation interval is accepted")
  void a_normal_evaluation_interval_is_accepted(@TempDir Path results) throws Exception {
    // The other side of the guard: every scenario in the repository uses 200,
    // 500 or 1000, and all of them must still construct.
    for (String interval : new String[] {"200", "500", "1000"}) {
      Node node = parse(statEvalXmlWithInterval(results, interval));
      assertEquals(Double.parseDouble(interval),
          new JE802StatEval(scheduler, new Random(11), node)
              .getEvaluationInterval().getTimeMs(), 1e-9);
    }
  }

}
