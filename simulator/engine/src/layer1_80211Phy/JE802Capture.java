package layer1_80211Phy;

import layer1_802Phy.JE802Reception;

/** Bounded acquisition and capture, independent of the event queue and packet-error draw. */
final class JE802Capture {
    private final double detectionPower;
    private final double minimumSinr;
    private final double captureRatio;
    private final long window;
    private JE802Reception selected;
    private long captureEnd;
    private boolean synchronizedHeader;

    JE802Capture(double detectionDbm, double sinrDb, double marginDb, long window) {
        if (!Double.isFinite(detectionDbm) || !Double.isFinite(sinrDb)
                || !Double.isFinite(marginDb) || marginDb < 0 || window < 0) {
            throw new IllegalArgumentException("Invalid power reception thresholds or capture window");
        }
        detectionPower = Math.pow(10, detectionDbm / 10);
        minimumSinr = Math.pow(10, sinrDb / 10);
        captureRatio = Math.pow(10, marginDb / 10);
        this.window = window;
    }

    /** An arriving preamble is the only opportunity to select this signal. */
    boolean arrive(JE802Reception signal, double sinr, long now, boolean transmitting) {
        if (transmitting || signal.power() < detectionPower || sinr < minimumSinr) return false;
        if (selected != null && (synchronizedHeader || now >= captureEnd
                || signal.power() <= selected.power() || signal.power() < selected.power() * captureRatio)) {
            return false;
        }
        if (selected == null) captureEnd = now + window;
        selected = signal;
        synchronizedHeader = false;
        return true;
    }

    boolean owns(JE802Reception signal) { return selected == signal; }

    /** Stale synchronization events from an abandoned candidate cannot acquire the MAC. */
    boolean synchronize(JE802Reception signal) {
        if (!owns(signal)) return false;
        synchronizedHeader = signal.minimumHeaderSinr() >= minimumSinr;
        return synchronizedHeader;
    }

    boolean synchronizedHeader() { return synchronizedHeader; }
    void clear() { selected = null; synchronizedHeader = false; }
}
