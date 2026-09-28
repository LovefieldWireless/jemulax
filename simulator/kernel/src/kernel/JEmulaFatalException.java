package kernel;

/**
 * Thrown by {@link JEmula#error(String)} when the simulator hits a state it
 * cannot recover from (e.g. an out-of-order event, an unknown distribution
 * name, a timer used illegally).
 *
 * <p>Before 2026, this path called {@code System.exit(0)} directly, which
 * (a) could not be tested without a {@code SecurityManager}-based hack that
 * modern JDKs no longer support, and (b) exited with status 0 — indistinguishable
 * from success — on every fatal error. Throwing this instead lets callers (and
 * tests) observe the failure, and an uncaught instance still terminates the
 * JVM, now with a non-zero exit status as a fatal error should.
 */
public class JEmulaFatalException extends RuntimeException {

	private static final long serialVersionUID = 1L;

	public JEmulaFatalException(String message) {
		super(message);
	}

	/**
	 * As {@link #JEmulaFatalException(String)}, but chaining the underlying
	 * failure so its stack trace survives.
	 *
	 * <p>Needed wherever the real fault is inside something the simulator
	 * called reflectively: an {@code InvocationTargetException} names the
	 * reflection machinery, and only its cause names the line that actually
	 * threw. Reporting the wrapper alone points whoever is debugging at the
	 * framework instead of at their own code.
	 */
	public JEmulaFatalException(String message, Throwable cause) {
		super(message, cause);
	}
}
