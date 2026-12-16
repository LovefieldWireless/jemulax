package layer1_80211Phy;

import static org.junit.jupiter.api.Assertions.*;
import layer1_802Phy.JE802Reception;
import org.junit.jupiter.api.Test;

class JE802CaptureTest {
    private JE802Reception signal(double dbm, long start) {
        return new JE802Reception(Math.pow(10, dbm / 10), start, 20);
    }

    @Test void noiseCannotOccupyAcquisitionAndStrongArrivalCanSynchronize() {
        var model = new JE802Capture(-82, 4, 5, 16);
        assertFalse(model.arrive(signal(-100, 0), 100, 0, false));
        var strong = signal(-60, 1);
        assertTrue(model.arrive(strong, 100, 1, false));
        strong.observeUntil(21, 100);
        assertTrue(model.synchronize(strong));
    }

    @Test void strongerCandidateReplacesWithinWindowAndStaleHeaderIsIgnored() {
        var model = new JE802Capture(-82, 4, 5, 16);
        var first = signal(-70, 0);
        var second = signal(-60, 10);
        assertTrue(model.arrive(first, 100, 0, false));
        assertTrue(model.arrive(second, 9, 10, false));
        assertFalse(model.synchronize(first));
        second.observeUntil(30, 9);
        assertTrue(model.synchronize(second));
        assertTrue(model.owns(second));
    }

    @Test void replacementDoesNotExtendOriginalWindowAndExactBoundaryIsClosed() {
        var model = new JE802Capture(-82, 4, 5, 16);
        assertTrue(model.arrive(signal(-75, 0), 100, 0, false));
        assertTrue(model.arrive(signal(-65, 15), 9, 15, false));
        assertFalse(model.arrive(signal(-50, 16), 30, 16, false));
    }

    @Test void equalPowersFailHeaderInsteadOfDecodingFirstByEventOrder() {
        var model = new JE802Capture(-82, 4, 5, 16);
        var first = signal(-60, 0);
        assertTrue(model.arrive(first, 100, 0, false));
        assertFalse(model.arrive(signal(-60, 1), 1, 1, false));
        first.observeUntil(1, 100);
        first.observeUntil(20, 1);
        assertFalse(model.synchronize(first));
    }

    @Test void absolutePowerAloneIsInsufficientAndTransmittingCannotAcquire() {
        var model = new JE802Capture(-82, 4, 5, 16);
        assertFalse(model.arrive(signal(-40, 0), 1, 0, false));
        assertFalse(model.arrive(signal(-40, 0), 1000, 0, true));
    }

    @Test void marginAndLockedHeaderPreventSwitching() {
        var model = new JE802Capture(-82, 0, 5, 40);
        var first = signal(-70, 0);
        assertTrue(model.arrive(first, 100, 0, false));
        assertFalse(model.arrive(signal(-66, 1), 2, 1, false));
        first.observeUntil(20, 100);
        assertTrue(model.synchronize(first));
        assertFalse(model.arrive(signal(-40, 21), 100, 21, false));
    }

    @Test void clearingDoesNotAcquireAlreadyArrivingSignalsRetroactively() {
        var model = new JE802Capture(-82, 4, 5, 16);
        var first = signal(-60, 0);
        assertTrue(model.arrive(first, 100, 0, false));
        model.clear();
        assertFalse(model.owns(first));
        assertFalse(model.synchronize(first));
        assertTrue(model.arrive(signal(-60, 100), 100, 100, false));
    }

    @Test void headerAndPayloadHistoriesAreDistinctAndZeroDurationOverlapIsIgnored() {
        var signal = signal(-60, 0);
        signal.observeUntil(0, 0.01);
        signal.observeUntil(20, 10);
        signal.observeUntil(100, 0.5);
        assertEquals(10, signal.minimumHeaderSinr());
        assertEquals(0.5, signal.minimumSinr());
    }

    @Test void invalidParametersAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> new JE802Capture(Double.NaN, 4, 5, 16));
        assertThrows(IllegalArgumentException.class, () -> new JE802Capture(-82, 4, -1, 16));
        assertThrows(IllegalArgumentException.class, () -> new JE802Capture(-82, 4, 5, -1));
    }
}
