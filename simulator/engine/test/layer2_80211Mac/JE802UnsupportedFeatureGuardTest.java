package layer2_80211Mac;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * Scenarios may not ask for two 802.11 features this simulator does not have.
 *
 * <p>Both were configured by every scenario in the tree and implemented by
 * nothing: {@code dot11FragmentationThreshold="512"} against 1500-byte data
 * frames, and {@code dot11EDCATXOPLimit="3008"}. Parsed, stored, exposed by
 * getters, and never read. Every visible sign said they worked.
 *
 * <p>The fix has two halves and neither works alone. The scenarios now declare
 * what the model actually does - no fragmentation, no transmission opportunity
 * - and asking for anything else stops the run. Changing only the values would
 * leave the next author free to set 512 again and get silence; adding only the
 * guard would reject all twenty shipped scenarios.
 *
 * <p>This is the same trade already made for a missing algorithm class, an
 * unknown traffic type and an inconsistent PHY-mode table: a scenario that
 * cannot be simulated as written should fail rather than produce plausible
 * numbers for a different configuration.
 */
@DisplayName("Guards on unimplemented 802.11 features")
class JE802UnsupportedFeatureGuardTest {

  @Nested
  @DisplayName("Fragmentation")
  class Fragmentation {

    @Test
    void the_do_not_fragment_value_is_accepted() {
      // What every scenario declares after this change, and what the model
      // does. If this ever fails, the shipped scenarios stop running.
      assertNull(JE802_11Mac.fragmentationProblem(JE802_11Mac.NO_FRAGMENTATION));
    }

    @Test
    void a_larger_value_is_accepted_too() {
      // The threshold is an upper bound on unfragmented frame size, so
      // anything at or above the "off" value also means "never fragment".
      assertNull(JE802_11Mac.fragmentationProblem(JE802_11Mac.NO_FRAGMENTATION + 1000));
    }

    @Test
    void the_value_every_scenario_used_to_ship_is_rejected() {
      // 512 with 1500-byte frames: three fragments expected, one frame sent.
      String problem = JE802_11Mac.fragmentationProblem(512);

      assertNotNull(problem);
      assertTrue(problem.contains("512"), problem);
    }

    @Test
    void the_message_says_what_to_set_instead() {
      // An error that only says "no" costs the reader a search through the
      // source for a value that works. This one names it.
      String problem = JE802_11Mac.fragmentationProblem(512);

      assertTrue(problem.contains(String.valueOf(JE802_11Mac.NO_FRAGMENTATION)), problem);
    }

    @Test
    void the_message_says_why_it_matters_rather_than_only_that_it_is_unsupported() {
      // The consequence is the part that stops someone working around the
      // guard by looking for a flag to turn it off: the numbers would
      // describe a different configuration from the one written down.
      String problem = JE802_11Mac.fragmentationProblem(256);

      assertTrue(problem.contains("airtime"), problem);
    }

    @Test
    void the_boundary_is_the_standard_no_fragmentation_value() {
      // Pinned exactly: one below is a request to fragment, the value itself
      // is not. An off-by-one here would reject every shipped scenario or
      // accept a genuine fragmentation request.
      assertNotNull(JE802_11Mac.fragmentationProblem(JE802_11Mac.NO_FRAGMENTATION - 1));
      assertNull(JE802_11Mac.fragmentationProblem(JE802_11Mac.NO_FRAGMENTATION));
    }
  }

  @Nested
  @DisplayName("Transmission opportunity")
  class Txop {

    @Test
    void zero_is_accepted_because_that_is_what_the_model_does() {
      assertNull(JE802_11BackoffEntity.txopProblem(0));
    }

    @Test
    void the_value_every_scenario_used_to_ship_is_rejected() {
      String problem = JE802_11BackoffEntity.txopProblem(3008);

      assertNotNull(problem);
      assertTrue(problem.contains("3008"), problem);
      assertTrue(problem.contains("Set it to 0"), problem);
    }

    @Test
    void any_non_zero_limit_is_rejected_not_just_the_shipped_one() {
      // The guard is about the feature, not about one number.
      assertNotNull(JE802_11BackoffEntity.txopProblem(1));
      assertNotNull(JE802_11BackoffEntity.txopProblem(32767));
    }
  }
}
