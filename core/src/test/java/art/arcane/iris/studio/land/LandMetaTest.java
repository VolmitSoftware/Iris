package art.arcane.iris.studio.land;

import art.arcane.volmlib.nativelib.terrain.land.LandFormat;
import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class LandMetaTest {
    @Test
    public void json_newFormat_isARange() {
        LandFormat format = new LandFormat(129, 1);
        assertEquals("{\"pack\":{\"description\":\"Land of a running server\",\"min_format\":[129,1],\"max_format\":[129,1]}}",
                LandMeta.json(format).toString());
        assertEquals("[129,1]", LandMeta.format(format).toString());
        assertEquals("129", LandMeta.format(new LandFormat(129, 0)).toString());
    }

    @Test
    public void json_oldFormat_isOneNumber() {
        LandFormat format = new LandFormat(48, 0);
        assertEquals("{\"pack\":{\"description\":\"Land of a running server\",\"pack_format\":48}}", LandMeta.json(format).toString());
        assertEquals("48", LandMeta.format(format).toString());
    }
}
