package layer1_802Phy;

/** Receiver-local energy history for one arriving signal, including signals never decoded. */
public final class JE802Reception {
    /** Shared radio phases. The kernel itself only knows their numeric ordering. */
    public static final int ENERGY_PHASE = 0;
    public static final int END_PHASE = 1;
    public static final int ACQUIRE_PHASE = 2;
    public static final int HEADER_PHASE = 3;

    private final double power;
    private final long headerEnd;
    private long accountedUntil;
    private double minimumSinr = Double.POSITIVE_INFINITY;
    private double minimumHeaderSinr = Double.POSITIVE_INFINITY;

    public JE802Reception(double power, long start, long headerDuration) {
        this.power = power;
        this.accountedUntil = start;
        this.headerEnd = start + headerDuration;
    }

    /** Account only positive-duration intervals. Boundary-touching frames do not interfere. */
    public void observeUntil(long now, double sinr) {
        if (now > accountedUntil) {
            minimumSinr = Math.min(minimumSinr, sinr);
            if (accountedUntil < headerEnd) minimumHeaderSinr = Math.min(minimumHeaderSinr, sinr);
            accountedUntil = now;
        }
    }

    public double power() { return power; }
    public double minimumSinr() { return minimumSinr; }
    public double minimumHeaderSinr() { return minimumHeaderSinr; }
}
