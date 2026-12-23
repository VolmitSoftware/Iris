package art.arcane.iris.generation.decoration;

import com.google.gson.Gson;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class IrisWallBandTest {
    @Test
    public void theDefaultCoversTheWholeWall() {
        IrisWallBand band = new IrisWallBand();
        for (int above = 0; above < 12; above++) {
            assertTrue(band.allows(above, 12));
        }
        assertTrue(band.allows(0, 1));
    }

    @Test
    public void fractionsPickAPartOfTheWall() {
        IrisWallBand lowerThird = new IrisWallBand().setTo(1D / 3D);
        assertEquals("0,1,2,3", allowed(lowerThird, 12));
        IrisWallBand upperHalf = new IrisWallBand().setFrom(0.5D);
        assertEquals("6,7,8,9,10,11", allowed(upperHalf, 12));
        assertEquals("the middle block of an odd wall sits at one half", "2,3,4", allowed(upperHalf, 5));
    }

    @Test
    public void gapsKeepTheFloorAndTheCeilingClear() {
        IrisWallBand band = new IrisWallBand().setFloorGap(2).setCeilingGap(3);
        assertEquals("2,3,4", allowed(band, 8));
        assertEquals("", allowed(band, 5));
    }

    @Test
    public void decoratorsReadTheBandFromJson() {
        Gson gson = new Gson();
        assertEquals(new IrisWallBand(), gson.fromJson("{}", IrisDecorator.class).getWallBand());
        IrisDecorator decorator = gson.fromJson(
                "{\"partOf\":\"WALL\",\"wallBand\":{\"from\":0.25,\"to\":0.5,\"floorGap\":2,\"ceilingGap\":1}}", IrisDecorator.class);
        assertEquals(IrisDecorationPart.WALL, decorator.getPartOf());
        assertEquals(new IrisWallBand(0.25D, 0.5D, 2, 1), decorator.getWallBand());
        assertFalse(new IrisWallBand().equals(decorator.getWallBand()));
    }

    private static String allowed(IrisWallBand band, int height) {
        StringBuilder allowed = new StringBuilder();
        for (int above = 0; above < height; above++) {
            if (band.allows(above, height)) {
                allowed.append(allowed.isEmpty() ? "" : ",").append(above);
            }
        }
        return allowed.toString();
    }
}
