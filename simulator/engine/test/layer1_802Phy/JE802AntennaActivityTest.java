package layer1_802Phy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import org.junit.jupiter.api.Test;

class JE802AntennaActivityTest {
  @Test void activityUsesAnimationSamplesAndLeavesSilentSamplesEmpty() {
    var activity = new JE802AntennaActivity(1000, 0);
    assertEquals("[]", activity.toJson());
    activity.record(1200);
    activity.record(1999.999);
    assertEquals("[[1000.0,2000.0]]", activity.toJson());
    activity.record(3000);
    activity.record(4200);
    assertEquals("[[1000.0,2000.0],[3000.0,5000.0]]", activity.toJson());
  }

  @Test void resolutionAndOriginMatchTheAnimationRatherThanTransmissionTime() {
    var activity = new JE802AntennaActivity(5000, 125);
    activity.record(5124.999);
    assertEquals("[[125.0,5125.0]]", activity.toJson());
    activity.record(10125);
    assertEquals("[[125.0,5125.0],[10125.0,15125.0]]", activity.toJson());
  }

  @Test void invalidIntervalsAreRejected() {
    for (double interval : new double[] {0, -1, Double.NaN, Double.POSITIVE_INFINITY}) {
      assertThrows(IllegalArgumentException.class, () -> new JE802AntennaActivity(interval, 0));
    }
  }
}
