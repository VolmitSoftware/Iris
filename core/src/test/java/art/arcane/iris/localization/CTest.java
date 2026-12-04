package art.arcane.iris.localization;

import org.junit.Test;

import java.util.EnumSet;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class CTest {
    private static final int RANDOM_DRAWS = 5_000;

    /** Legacy text is normalised through Bungee first, which opens every line with white. */
    @Test
    public void legacyCodesBecomeMiniMessageTags() {
        assertEquals("<white><red>Red", C.mini("§cRed"));
        assertEquals("<white><white><bold>Bold<reset><red>Red", C.mini("§lBold§cRed"));
    }

    @Test
    public void auraWithoutRadiusIsPlainMarkup() {
        assertEquals(C.mini("§cRed"), C.aura("§cRed", 0, 0, 0));
    }

    @Test
    public void auraSpreadsEachColorIntoAGradient() {
        assertEquals("<gradient:#ffffff:#ffffff><gradient:#ffaa55:#ff55aa>Red", C.aura("§cRed", 30, 0, 0, 0D));
        assertTrue(C.aura("§cRed", 30, 0, 0).contains("<gradient:#ffaa55:#ff55aa:"));
        assertSpreadsBothWays(C.aura("§cRed", 0, 30, 0, 0D));
        assertSpreadsBothWays(C.aura("§cRed", 0, 0, 30, 0D));
        assertSpreadsBothWays(C.aura("§cRed", 0, 30, 0));
        assertSpreadsBothWays(C.aura("§cRed", 0, 0, 30));
    }

    @Test
    public void hueSpinWrapsAroundTheColorWheelBothWays() {
        assertEquals("#ff5555", C.spinToHex(C.RED, 0, 0, 0));
        assertEquals("#ffaa55", C.spinToHex(C.RED, 30, 0, 0));
        assertEquals("#ff55aa", C.spinToHex(C.RED, -30, 0, 0));
        assertEquals("#ff5555", C.spinToHex(C.RED, 360, 0, 0));
        assertEquals("#fffb00", C.spinToHex(C.GOLD, 20, 0, 0));
    }

    /** The red gradient's two ends: one spun forward, one spun back by the same radius. */
    private static void assertSpreadsBothWays(String aura) {
        int start = aura.lastIndexOf("<gradient:") + "<gradient:".length();
        String[] colors = aura.substring(start, aura.indexOf('>', start)).split(":");
        assertTrue(aura, !colors[0].equals(colors[1]));
    }

    @Test
    public void saturationAndBrightnessSpinStayInRange() {
        assertEquals("#ff0000", C.spinToHex(C.RED, 0, 255, 0));
        assertEquals("#ffffff", C.spinToHex(C.RED, 0, -255, 0));
        assertEquals("#000000", C.spinToHex(C.RED, 0, 0, -255));
    }

    @Test
    public void stripRemovesLegacyCodesAndTags() {
        assertEquals("Red Bold", C.stripColor("§cRed §LBold"));
        assertEquals("Hi there", C.strip("<red>Hi</red> §cthere"));
        assertNull(C.stripColor(null));
        assertNull(C.strip(null));
    }

    @Test
    public void escapedTagsAreNotParsed() {
        assertEquals("\\<red>", C.escapeTags("<red>"));
    }

    @Test
    public void alternateCodesTranslateOnlyBeforeAValidCode() {
        assertEquals("§cRed §lBold &xNo &", C.translateAlternateColorCodes('&', "&cRed &LBold &xNo &"));
        assertNull(C.translateAlternateColorCodes('&', null));
    }

    @Test
    public void randomColorReachesEveryChatColor() {
        Set<C> seen = EnumSet.noneOf(C.class);
        for (int draw = 0; draw < RANDOM_DRAWS; draw++) {
            seen.add(C.randomColor());
        }

        assertEquals(EnumSet.complementOf(EnumSet.of(C.IRIS, C.MAGIC, C.BOLD, C.STRIKETHROUGH, C.UNDERLINE, C.ITALIC, C.RESET)), seen);
    }

    @Test
    public void unknownCodeFallsBackToWhite() {
        assertEquals(C.RED, C.getByChar('c'));
        assertEquals(C.WHITE, C.getByChar('z'));
    }

    @Test
    public void colorsKnowTheirHexAndLegacyCode() {
        assertEquals("#FF5555", C.RED.hex());
        assertEquals("#000000", C.BOLD.hex());
        assertEquals("§c", C.RED.toString());
    }
}
