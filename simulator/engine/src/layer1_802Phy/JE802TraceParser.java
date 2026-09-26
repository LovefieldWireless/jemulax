package layer1_802Phy;

import java.util.List;

/**
 * Reads a mobility trace file into a list of timestamped positions.
 *
 * <p>One implementation per trace format. There is currently exactly one,
 * {@link JE802MobilitySimTraceParser}, and {@code JE802Mobility} constructs
 * it by name - so the seam this interface describes is not actually a choice
 * anything can make. It is kept because it names the contract a second format
 * would have to satisfy, and because the mobility model reads traces through
 * it rather than through a concrete type. If you add a format, add the
 * selection too (a scenario attribute beside {@code traceFile}), or the new
 * parser will be as unreachable as the last one was.
 */
public interface JE802TraceParser {

	List<JE802LocationInfo> parseFile();

}
