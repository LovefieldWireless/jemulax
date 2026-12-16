package visualization;

import java.nio.charset.StandardCharsets;
import java.io.IOException;

/** Normalized triangles derived from the original Jemula Antenna.dae tower model. */
final class JE802CellTowerMesh {
    private static final String JSON = load();
    private static final double[] VERTICES = parse();
    private JE802CellTowerMesh() { }
    static String json() { return JSON; }
    static double[] vertices() { return VERTICES; }
    private static String load() {
        try (var input = JE802CellTowerMesh.class.getResourceAsStream("/cell-tower-mesh.json")) {
            if (input == null) throw new IOException("Missing original Jemula tower mesh");
            return new String(input.readAllBytes(), StandardCharsets.UTF_8).trim();
        } catch (IOException problem) { throw new IllegalStateException(problem); }
    }
    private static double[] parse() {
        String[] numbers = JSON.substring(1, JSON.length()-1).split(",");
        double[] result = new double[numbers.length];
        if (result.length % 12 != 0) throw new IllegalStateException("Invalid tower triangles");
        for (int i=0;i<result.length;i++) result[i]=Double.parseDouble(numbers[i]);
        return result;
    }
}
