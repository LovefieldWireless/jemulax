package statistics;

import org.apache.commons.io.FileUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests for {@link JEStatEvalThrp}.
 *
 * <p>The two throughput columns below used to read {@code Infinity}. Overall
 * throughput is bytes-so-far over time-so-far, but the denominator was
 * measured from the <em>first evaluation call</em> while the numerator
 * accumulated from t=0 - so the first row divided by zero, and every later
 * row ran high (about 11% at 100ms intervals over 1000ms) because the first
 * interval's bytes were counted with none of its time.
 *
 * <p>Both are now measured from the start of the run, and a zero-length
 * window reports {@code 0.0}. That last choice is deliberate: there is no
 * meaningful rate over zero elapsed time, and of the three candidates
 * ({@code NaN}, {@code Infinity}, {@code 0.0}) only {@code 0.0} leaves the
 * column safe to average, sum or plot after a student loads it into MATLAB
 * or Octave.
 */
class JEStatEvalThrpTest {

    private JEStatEvalThrp eval;
    private String path;
    private String fileName;

    @BeforeEach
    void setup(@TempDir Path tempDir) {
        this.path = tempDir.toString();
        this.fileName = "test";

        eval = new JEStatEvalThrp(path, fileName);
    }

    @Test
    void parent_folder_not_exists(@TempDir Path tempDir) {
        assertTrue(Files.exists(tempDir));
        Path path = Paths.get(tempDir.toString(), "childDir");
        assertTrue(path.toString().startsWith(tempDir.toString()));
        assertTrue(Files.exists(tempDir));
        assertFalse(Files.exists(path));

        eval = new JEStatEvalThrp(path.toString(),"test.txt");
        assertTrue(Files.exists(path));

    }

    @Test
    void sampleNoDuplicate_noDuplicate() {
        boolean sampled = eval.sampleNoDuplicate(0.0, 1, 2,3);
        assertTrue(sampled);
    }

    @Test
    void sampleNoDuplicate_duplicate() {
        eval.sampleNoDuplicate(0.0, 1, 2,3);
        boolean sampled = eval.sampleNoDuplicate(0.0, 1, 2,3);
        assertFalse(sampled);
    }

    @Test
    void evaluation_m() throws Exception {
        Path file = Paths.get(this.path, this.fileName+".m");
        // Evaluated at t=0: no time has elapsed, so neither rate is
        // defined and both report 0.0 rather than Infinity.
        String formatSpecific="0.0\t6\t6\t3.0\t18.0\t0.0\t0.0";
        evaluation(file, formatSpecific);
    }

    @Test
    void evaluation_csv() throws Exception {
        Path file = Paths.get(this.path, this.fileName+".csv");
        // Same first row as evaluation_m, in CSV form.
        String formatSpecific = "0.0,6,6,3.0,18.0,0.0,0.0";
        evaluation(file, formatSpecific);
    }

    @Test
    @DisplayName("a non-zero evaluation start time is subtracted from the elapsed time")
    void the_denominator_is_measured_from_when_sampling_began() {
        // Overall throughput is bytes-so-far over time-so-far, and sampling
        // only begins once the scenario's EvaluationStarttime_ms has passed -
        // so the elapsed time has to be measured from there, not from t=0.
        //
        // Only one scenario in the repository sets a non-zero start, and it
        // is in the harness's EXPECTED_TO_FAIL list, so no golden-master
        // baseline covers this path. That is exactly why it needs a unit
        // test: an unexercised path cannot be checked by a whole-simulation
        // diff.
        //
        // 18 bytes over the 1000ms that have actually elapsed since sampling
        // began at 2000ms: 18 * 8 / 1e6 Mb over 1 s = 0.000144 Mb/s. Measuring
        // from zero instead would divide by 3000ms and report a third of it.
        eval.setEvaluationStartTime_ms(2000.0);
        doSomeSampling();

        eval.evaluation(3000.0);

        double overallMbps = (Double) eval.getEvalList7().get(0);
        assertEquals(18 * 8 / 1e6 / 1.0, overallMbps, 1e-12,
            "elapsed time must be measured from the evaluation start, not from t=0");
    }

    void evaluation(Path file, String formatSpecific) throws Exception {
        doSomeSampling();
        eval.evaluation(0.0);
        String s = FileUtils.readFileToString(file.toFile(), Charset.defaultCharset());
        assertTrue(s.contains(formatSpecific));

    }

    private void doSomeSampling() {
        doSomeSampling(1000);
    }

    private void doSomeSampling(int howMany) {
        double[] time = {0.0,1.0,2.0,3.0,4.0,5.0};
        int[] value1 = {0,1,2,3,4,5};
        long[] value2 = {0,10,20,30,40,50};
        double[] value3 = {0.5,1.5,2.5,3.5,4.5,5.5};
        howMany = Math.max(0,Math.min(howMany, time.length));
        for(int i = 0; i < howMany; i++) {
            eval.sample(time[i], value1[i], value2[i], value3[i]);
        }
    }
}