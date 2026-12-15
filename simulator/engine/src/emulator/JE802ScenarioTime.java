package emulator;

import java.time.Instant;
import org.w3c.dom.Element;

/** Calendar origin for relative trace times. Synthetic positions are unchanged. */
public final class JE802ScenarioTime {
    private JE802ScenarioTime() { }

    /** Prefer the global start, retaining the legacy animation epoch for older files. */
    public static Instant start(Element animation) {
        Element control = (Element) animation.getParentNode();
        String global = control.getAttribute("startDateTime");
        String legacy = animation.getAttribute("trajectoryEpoch");
        return Instant.parse(!global.isBlank() ? global : !legacy.isBlank() ? legacy : "2000-01-01T00:00:00Z");
    }

    /** Validate the global date even when animation export is disabled. */
    public static void validate(Element root) {
        Element control = (Element) root.getElementsByTagName("JE802Control").item(0);
        if (control.hasAttribute("startDateTime")) Instant.parse(control.getAttribute("startDateTime"));
    }
}
