package net.ucucraft.weather.util;

import static org.junit.jupiter.api.Assertions.*;

import java.util.LinkedHashMap;
import java.util.List;
import org.junit.jupiter.api.Test;

class JsonTest {
    @Test void writesNestedMapData() {
        var m = new LinkedHashMap<String, Object>();
        m.put("key", "volcanic_eruption");
        m.put("x", 2640.0);
        m.put("strength", 0.4567);
        m.put("erupting", true);
        m.put("track", List.of(new double[]{1.5, -2}, new double[]{3, 4}));
        m.put("none", null);
        assertEquals("{\"key\":\"volcanic_eruption\",\"x\":2640,\"strength\":0.457,\"erupting\":true,"
            + "\"track\":[[1.500,-2],[3,4]],\"none\":null}", Json.write(m));
    }

    @Test void escapesStringsAndDropsNonFiniteNumbers() {
        assertEquals("\"a\\\"b\\\\c\\u000a\"", Json.write("a\"b\\c\n"));
        assertEquals("[null,null,1]", Json.write(List.of(Double.NaN, Double.POSITIVE_INFINITY, 1L)));
    }
}
