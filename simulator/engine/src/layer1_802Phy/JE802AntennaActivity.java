package layer1_802Phy;

import java.util.ArrayList;
import java.util.stream.Collectors;

/** Transmitting animation samples, stored as merged half-open simulation-ms windows. */
final class JE802AntennaActivity {
  private final double intervalMs;
  private final double originMs;
  private final ArrayList<double[]> windows = new ArrayList<>();

  JE802AntennaActivity(double intervalMs, double originMs) {
    if (!(intervalMs > 0) || !Double.isFinite(intervalMs)) {
      throw new IllegalArgumentException("trajectoryInterval_ms must be positive and finite");
    }
    this.intervalMs = intervalMs;
    this.originMs = originMs;
  }

  void record(double timeMs) {
    double start = originMs + Math.floor((timeMs - originMs) / intervalMs) * intervalMs;
    double end = start + intervalMs;
    if (!windows.isEmpty() && windows.get(windows.size() - 1)[1] >= start) {
      double[] last = windows.get(windows.size() - 1);
      last[1] = Math.max(last[1], end);
    } else {
      windows.add(new double[] {start, end});
    }
  }

  String toJson() {
    return windows.stream().map(window -> "[" + window[0] + "," + window[1] + "]")
        .collect(Collectors.joining(",", "[", "]"));
  }
}
