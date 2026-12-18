package net.ucucraft.weather.fx;

import static org.junit.jupiter.api.Assertions.*;

import java.io.ByteArrayInputStream;
import java.util.HashMap;
import java.util.zip.ZipInputStream;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

class SeasonPackTest {
    @Test void everySeasonRepaintsTheThreeMaps() throws Exception {
        var seen = new HashMap<String, String>();
        for (String season : new String[]{"spring", "summer", "autumn", "winter"}) {
            byte[] zip = PackBuilder.seasonZip(season);
            assertNotNull(zip, season);
            int maps = 0;
            boolean meta = false;
            try (var in = new ZipInputStream(new ByteArrayInputStream(zip))) {
                for (var e = in.getNextEntry(); e != null; e = in.getNextEntry()) {
                    byte[] data = in.readAllBytes();
                    if (e.getName().equals("pack.mcmeta")) meta = true;
                    else if (e.getName().startsWith("assets/minecraft/textures/colormap/")) {
                        var image = ImageIO.read(new ByteArrayInputStream(data));
                        assertEquals(256, image.getWidth(), e.getName());
                        assertEquals(256, image.getHeight(), e.getName());
                        maps++;
                    }
                }
            }
            assertTrue(meta, season);
            assertEquals(3, maps, season);
            // Each season is a different pack, so a change of season resends it.
            assertNull(seen.put(PackHost.sha1(zip), season), season);
        }
        assertNull(PackBuilder.seasonZip("monsoon"));
    }
}
