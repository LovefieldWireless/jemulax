package statistics;

import kernel.JEmulaFatalException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.internal.verification.VerificationModeFactory.times;

class JERandomVarTest {

    private Random random;
    @BeforeEach
    void setUp() {
        random = mock(Random.class);
        when(random.nextDouble()).thenReturn(0.34).thenReturn(0.50).thenReturn(0.0);
    }

    @Test
    void JERandomVar1_unknownDistribution__throws_fatal_exception() {
        assertThrows(JEmulaFatalException.class, () -> new JERandomVar(random, "unknown", 0, 5));
    }
    @Test
    void JERandomVar2_unknownDistribution__throws_fatal_exception() {
        assertThrows(JEmulaFatalException.class, () -> new JERandomVar("unknown", 5));
    }

    @Test
    void nextvalueExp() {
        JERandomVar negExp = new JERandomVar(random, "NegExp", 0, 5);
        assertEquals(2.0775772198083295,negExp.nextvalue());
        assertEquals(3.4657359027997265,negExp.nextvalue());
        assertEquals(0.0,negExp.nextvalue() + 0.0); // need to add 0.0 as -0.0 is return if random returns 0.0
        verify(random, times(3)).nextDouble();
    }

    @Test
    void nextvalueExp_negative_minValue() {
        JERandomVar negExp = new JERandomVar(random, "NegExp",-10, 5);
        assertEquals(2.0775772198083295,negExp.nextvalue());
        assertEquals(3.4657359027997265,negExp.nextvalue());
        assertEquals(0.0,negExp.nextvalue() + 0.0); // need to add 0.0 as -0.0 is return if random returns 0.0
        verify(random, times(3)).nextDouble();
    }

    @Test
    void nextvalueExp_negative_meanValue__throws_fatal_exception() {
        // A negative mean inverts the range: theMax is derived from the mean
        // (mean * 1000 here), so it lands below theMin and nextvalue() draws
        // from a span that runs backwards.
        //
        // This used to be asserted as working - three draws all returning
        // 1000 * mean, i.e. -5000. Negative interarrival times do not fail
        // where they are produced; they surface much later as a negative
        // transmission duration tripping the scheduler's "time already ahead
        // of event time" guard, with nothing pointing back at the scenario
        // attribute that caused it. The original author's TODO on this asked
        // whether it needed changing. It did.
        assertThrows(JEmulaFatalException.class,
                () -> new JERandomVar(random, "NegExp", 0, -5.0));
    }

    @Test
    void nextvalueExp_minvalue_and_meanValue_zero() {
        JERandomVar negExp = new JERandomVar(random, "NegExp",0, 0);
        assertEquals(0.0,negExp.nextvalue());
        assertEquals(0.0,negExp.nextvalue());
        assertEquals(0.0,negExp.nextvalue() + 0.0); // need to add 0.0 as -0.0 is return if random returns 0.0
        verify(random, times(3)).nextDouble();
    }


    @Test
    void nextvalueUnifrom() {
        JERandomVar uniform = new JERandomVar(random, "Uniform", 0, 5);
        assertEquals(3.4,uniform.nextvalue(),0.00001); // delta to assert up to certain accuracy
        assertEquals(5.0,uniform.nextvalue());
        assertEquals(0.0,uniform.nextvalue());
        verify(random, times(3)).nextDouble();
    }

    @Test
    // A negative MINIMUM is a legitimate range - [-10, 10] is samplable - and
    // must keep working. Only a mean below the minimum is rejected.
    void nextvalueUnifrom_negative_minValue() {
        JERandomVar uniform = new JERandomVar(random, "Uniform", -10, 5);
        assertEquals(-3.1999999999,uniform.nextvalue(),0.00001); // delta to assert up to certain accuracy
        assertEquals(0.0,uniform.nextvalue());
        assertEquals(-10.0,uniform.nextvalue());
        verify(random, times(3)).nextDouble();
    }

    @Test
    void nextvalueUnifrom_negative_meanValue__throws_fatal_exception() {
        // Same inverted range as the NegExp case, via theMax = mean * 2.
        assertThrows(JEmulaFatalException.class,
                () -> new JERandomVar(random, "Uniform", 0, -5));
    }

    @Test
    void nextvalueUnifrom_minValue_and_meanValue_zero() {
        JERandomVar uniform = new JERandomVar(random, "Uniform", 0, 0);
        assertEquals(0,uniform.nextvalue(),0.00001); // delta to assert up to certain accuracy
        assertEquals(0,uniform.nextvalue());
        assertEquals(0,uniform.nextvalue());
        verify(random, times(3)).nextDouble();
    }

    @Test
    void nextvalueUniformInt() {
        JERandomVar uniformInt = new JERandomVar(random, "UniformInt", 0, 5);
        assertEquals(3,uniformInt.nextvalue());
        assertEquals(5,uniformInt.nextvalue());
        assertEquals(0,uniformInt.nextvalue());
        verify(random, times(3)).nextDouble();
    }

    @Test
    void nextvalueUniformInt_negative_minValue() {
        JERandomVar uniformInt = new JERandomVar(random, "UniformInt", -10, 5);
        assertEquals(-3,uniformInt.nextvalue());
        assertEquals(0,uniformInt.nextvalue());
        assertEquals(-10,uniformInt.nextvalue());
        verify(random, times(3)).nextDouble();
    }

    @Test
    void nextvalueUniformInt_negative_meanValue__throws_fatal_exception() {
        // A negative packet size is the concrete thing this prevents.
        assertThrows(JEmulaFatalException.class,
                () -> new JERandomVar(random, "UniformInt", 0, -5));
    }

    @Test
    void nextvalueUniformInt_minValue_and_meanValue_zero() {
        JERandomVar uniformInt = new JERandomVar(random, "UniformInt", 0, 0);
        assertEquals(0,uniformInt.nextvalue());
        assertEquals(0,uniformInt.nextvalue());
        assertEquals(0,uniformInt.nextvalue());
        verify(random, times(3)).nextDouble();
    }

    @Test
    void nextvalueCBR() {
        JERandomVar cbr = new JERandomVar("cbr", 5);
        assertEquals(5,cbr.nextvalue());
        assertEquals(5,cbr.nextvalue());
        assertEquals(5,cbr.nextvalue());
        verify(random, times(0)).nextDouble();
    }

}