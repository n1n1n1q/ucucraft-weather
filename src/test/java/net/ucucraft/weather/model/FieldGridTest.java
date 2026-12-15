package net.ucucraft.weather.model;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Base64;
import java.util.List;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

class FieldGridTest {
    private static final Atmosphere.Bounds MAP = new Atmosphere.Bounds(-5472, -4096, 8192, 4096);

    private static String field(String json, String key) {
        var m = Pattern.compile("\"" + key + "\":\"([^\"]*)\"").matcher(json);
        assertTrue(m.find(), key);
        return m.group(1);
    }

    @Test void coversTheBoundsWithCellCentres() {
        var grid = new FieldGrid(MAP, 80);
        assertEquals(171, grid.nx);
        assertEquals(103, grid.nz);
        assertEquals(-5432, grid.cellX(0));
        assertEquals(-4056, grid.cellZ(0));
        assertTrue(grid.cellX(grid.nx - 1) < MAP.maxX() + grid.step);
    }

    @Test void encodesWindAsSignedBytesAndFogAsUnsignedBytes() {
        var grid = new FieldGrid(new Atmosphere.Bounds(0, 0, 160, 80), 80);
        grid.set(0, new FieldGrid.Cell(0.5, -1.0, 0.25, 2));
        grid.set(1, new FieldGrid.Cell(9, -9, 3, 1));
        String json = grid.toJson("world \"x\"", 1234, 0.65, List.of(new String[]{"none", "#000000"},
            new String[]{"mist", "#C4CDD5"}, new String[]{"ash", "#3A302B"}));
        assertTrue(json.contains("\"world\":\"world \\\"x\\\"\""));
        assertTrue(json.contains("\"nx\":2,\"nz\":1"));
        assertTrue(json.contains("[\"ash\",\"#3A302B\"]"));
        byte[] u = Base64.getDecoder().decode(field(json, "u")), v = Base64.getDecoder().decode(field(json, "v"));
        byte[] fog = Base64.getDecoder().decode(field(json, "fog")), kind = Base64.getDecoder().decode(field(json, "kind"));
        assertEquals(25, u[0]);
        assertEquals(-50, v[0]);
        assertEquals(64, fog[0] & 0xFF);
        assertEquals(2, kind[0]);
        // Out-of-range values clamp instead of wrapping around.
        assertEquals(127, u[1]);
        assertEquals(-127, v[1]);
        assertEquals(255, fog[1] & 0xFF);
    }

    @Test void extraMembersCloseTheObject() {
        var grid = new FieldGrid(new Atmosphere.Bounds(0, 0, 80, 80), 80);
        grid.set(0, new FieldGrid.Cell(0, 0, 0, 0));
        String json = grid.toJson("w", 1, 0.65, List.<String[]>of(new String[]{"none", "#000000"}),
            ",\"cyclones\":[],\"fogThreshold\":0.450");
        assertTrue(json.endsWith(",\"cyclones\":[],\"fogThreshold\":0.450}"), json);
        assertEquals(1, json.chars().filter(c -> c == '{').count());
    }

    @Test void smoothingSoftensAnEdgeAndKeepsTheMean() {
        var grid = new FieldGrid(new Atmosphere.Bounds(0, 0, 400, 80), 80);
        for (int i = 0; i < grid.size(); i++) grid.set(i, new FieldGrid.Cell(i < 2 ? 1 : -1, 0, i < 2 ? 1 : 0, 0));
        grid.smooth(1);
        assertTrue(grid.windX(1) < 1 && grid.windX(1) > 0, "edge cell blends");
        assertTrue(grid.windX(2) > -1 && grid.windX(2) < 0);
        assertEquals(1, grid.windX(0), 1e-6, "interior of a uniform run is unchanged");
        assertEquals(0, grid.fog(4), 1e-6);
    }

    @Test void cycloneSwirlSurvivesSampling() {
        // A spin around (0, 0): opposite sides of the centre blow opposite ways.
        var grid = new FieldGrid(new Atmosphere.Bounds(-400, -400, 400, 400), 80);
        for (int k = 0; k < grid.nz; k++)
            for (int i = 0; i < grid.nx; i++) {
                double x = grid.cellX(i), z = grid.cellZ(k), d = Math.max(1, Math.hypot(x, z));
                grid.set(k * grid.nx + i, new FieldGrid.Cell(z / d, -x / d, 0, 0));
            }
        grid.smooth(2);
        int west = 5 * grid.nx, east = 5 * grid.nx + grid.nx - 1;
        assertTrue(grid.windZ(west) > 0.3 && grid.windZ(east) < -0.3);
    }
}
