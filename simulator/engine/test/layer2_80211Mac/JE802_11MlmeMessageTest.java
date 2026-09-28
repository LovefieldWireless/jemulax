package layer2_80211Mac;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The message a student sees when a scenario names a MAC algorithm class
 * that does not exist.
 *
 * <p>Testing the wording of an error string looks like over-testing until
 * you notice which error this is. {@code WNMC_Resource_Sharing.xml} ships
 * pointing at {@code MYALG} deliberately - writing that class is the
 * assignment - so this message is, for a good fraction of the course's
 * students, the very first output Jemula ever shows them. It is the one
 * string in the codebase with a guaranteed audience.
 *
 * <p>The old wording ("Check NameOfAlgorithm in the scenario XML") sent that
 * reader to edit the scenario, which is the one file the assignment does not
 * want them to change. These tests pin the two things that stop it drifting
 * back: the message has to name the class to create, and it has to offer
 * writing it as a remedy rather than only renaming.
 */
@DisplayName("Missing MAC algorithm message")
class JE802_11MlmeMessageTest {

  private static final String MSG = JE802_11Mlme.missingAlgorithmMessage("MYALG");

  @Test
  void names_the_algorithm_the_scenario_asked_for() {
    assertTrue(MSG.contains("MYALG"), MSG);
  }

  @Test
  void names_the_fully_qualified_class_the_loader_looked_for() {
    // Without this the reader cannot tell whether the lookup was
    // "MYALG" or "layer2_802Algorithms.MYALG", and so cannot tell
    // whether a file they already wrote is in the wrong package.
    assertTrue(MSG.contains("layer2_802Algorithms.MYALG"), MSG);
  }

  @Test
  void says_where_to_put_the_file() {
    assertTrue(MSG.contains("my-simulations/algorithms/layer2_802Algorithms/MYALG.java"), MSG);
  }

  @Test
  void names_the_base_class_and_the_constructor_signature() {
    // The two ways to get this wrong after creating the file, both of which
    // land in a different catch block with a different message. Naming them
    // here saves the second failed run.
    assertTrue(MSG.contains(JE802_11MacAlgorithm.class.getName()), MSG);
    assertTrue(MSG.contains("(String, JE802_11Mac)"), MSG);
  }

  @Test
  void offers_writing_the_class_before_renaming_it() {
    // Order matters, not just presence. For the assignment scenarios -
    // the common case - writing the class is the correct action and
    // renaming is the wrong one, so the correct action has to come first.
    int write = MSG.indexOf("Either write it");
    int rename = MSG.indexOf("point NameOfAlgorithm");
    assertTrue(write >= 0, MSG);
    assertTrue(rename > write, "renaming must not be offered first: " + MSG);
  }

  @Test
  void does_not_tell_the_reader_to_edit_the_scenario_and_nothing_else() {
    // The exact regression this guards: the message used to end
    // "Check NameOfAlgorithm in the scenario XML." and say nothing else.
    assertFalse(MSG.endsWith("Check NameOfAlgorithm in the scenario XML."), MSG);
  }
}
