package station;

import org.w3c.dom.Element;

/** Optional AP beacon settings. Omitted settings leave legacy station scheduling untouched. */
public record JE802BeaconConfig(boolean enabled, double intervalMs, int sizeBytes,
    int contentionWindow, double startMs, double stopMs) {
  public static JE802BeaconConfig read(Element element) {
    String role = element.getAttribute("role");
    if (!role.isEmpty() && !role.equals("ap") && !role.equals("station")) {
      throw new IllegalArgumentException("JE802SME role must be ap or station");
    }
    String enabledValue = element.getAttribute("beaconEnabled");
    if (!enabledValue.isEmpty() && !enabledValue.equals("true") && !enabledValue.equals("false")) {
      throw new IllegalArgumentException("beaconEnabled must be true or false");
    }
    boolean enabled = enabledValue.equals("true");
    if (enabled && !role.equals("ap")) throw new IllegalArgumentException("Beacons require JE802SME role=ap");
    double interval = number(element, "beaconInterval_ms", 1000);
    double size = number(element, "beaconSize_byte", 1000);
    double cw = number(element, "beaconCw", 0);
    double start = number(element, "beaconStart_ms", 0);
    double stop = number(element, "beaconStop_ms", Double.MAX_VALUE);
    if (interval < .001 || size < 1 || size > 2304 || size != Math.floor(size)
        || cw < 0 || cw > 65535 || cw != Math.floor(cw) || start < 0 || stop <= start) {
      throw new IllegalArgumentException("Invalid beacon interval, size (1–2304 bytes), CW (0–65535), or start/stop time");
    }
    return new JE802BeaconConfig(enabled, interval, (int) size, (int) cw, start, stop);
  }

  private static double number(Element element, String name, double fallback) {
    String text = element.getAttribute(name);
    double value = text.isEmpty() ? fallback : Double.parseDouble(text);
    if (!Double.isFinite(value)) throw new IllegalArgumentException(name + " must be finite");
    return value;
  }
}
