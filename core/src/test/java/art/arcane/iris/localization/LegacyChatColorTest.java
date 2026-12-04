package art.arcane.iris.localization;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class LegacyChatColorTest {
    /** Legacy text is normalised through Bungee first, which opens every line with white. */
    @Test
    public void legacyCodesBecomeMiniMessageTags() {
        assertEquals("<white><red>Red", LegacyChatColor.mini("§cRed"));
        assertEquals("<white><white><bold>Bold<reset><red>Red", LegacyChatColor.mini("§lBold§cRed"));
    }

    @Test
    public void auraWithoutRadiusIsPlainMarkup() {
        assertEquals(LegacyChatColor.mini("§cRed"), LegacyChatColor.aura("§cRed", 0, 0, 0));
    }

    @Test
    public void auraSpreadsEachColorIntoAGradient() {
        assertEquals("<gradient:#ffffff:#ffffff><gradient:#ffaa55:#ff55aa>Red", LegacyChatColor.aura("§cRed", 30, 0, 0, 0D));
        assertTrue(LegacyChatColor.aura("§cRed", 30, 0, 0).contains("<gradient:#ffaa55:#ff55aa:"));
        assertSpreadsBothWays(LegacyChatColor.aura("§cRed", 0, 30, 0, 0D));
        assertSpreadsBothWays(LegacyChatColor.aura("§cRed", 0, 0, 30, 0D));
        assertSpreadsBothWays(LegacyChatColor.aura("§cRed", 0, 30, 0));
        assertSpreadsBothWays(LegacyChatColor.aura("§cRed", 0, 0, 30));
    }

    @Test
    public void hueSpinWrapsAroundTheColorWheelBothWays() {
        assertEquals("#ff5555", LegacyChatColor.spinToHex(LegacyChatColor.RED, 0, 0, 0));
        assertEquals("#ffaa55", LegacyChatColor.spinToHex(LegacyChatColor.RED, 30, 0, 0));
        assertEquals("#ff55aa", LegacyChatColor.spinToHex(LegacyChatColor.RED, -30, 0, 0));
        assertEquals("#ff5555", LegacyChatColor.spinToHex(LegacyChatColor.RED, 360, 0, 0));
        assertEquals("#fffb00", LegacyChatColor.spinToHex(LegacyChatColor.GOLD, 20, 0, 0));
    }

    /** The red gradient's two ends: one spun forward, one spun back by the same radius. */
    private static void assertSpreadsBothWays(String aura) {
        int start = aura.lastIndexOf("<gradient:") + "<gradient:".length();
        String[] colors = aura.substring(start, aura.indexOf('>', start)).split(":");
        assertTrue(aura, !colors[0].equals(colors[1]));
    }

    @Test
    public void saturationAndBrightnessSpinStayInRange() {
        assertEquals("#ff0000", LegacyChatColor.spinToHex(LegacyChatColor.RED, 0, 255, 0));
        assertEquals("#ffffff", LegacyChatColor.spinToHex(LegacyChatColor.RED, 0, -255, 0));
        assertEquals("#000000", LegacyChatColor.spinToHex(LegacyChatColor.RED, 0, 0, -255));
        assertEquals("#ff3737", LegacyChatColor.spinToHex(LegacyChatColor.RED, 0, 30, 0));
        assertEquals("#e14b4b", LegacyChatColor.spinToHex(LegacyChatColor.RED, 0, 0, -30));
    }

    @Test
    public void stripRemovesLegacyCodesAndTags() {
        assertEquals("Red Bold", LegacyChatColor.stripColor("§cRed §LBold"));
        assertEquals("Hi there", LegacyChatColor.strip("<red>Hi</red> §cthere"));
        assertNull(LegacyChatColor.stripColor(null));
        assertNull(LegacyChatColor.strip(null));
    }

    @Test
    public void escapedTagsAreNotParsed() {
        assertEquals("\\<red>", LegacyChatColor.escapeTags("<red>"));
    }

    @Test
    public void alternateCodesTranslateOnlyBeforeAValidCode() {
        assertEquals("§cRed §lBold &xNo &", LegacyChatColor.translateAlternateColorCodes('&', "&cRed &LBold &xNo &"));
        assertNull(LegacyChatColor.translateAlternateColorCodes('&', null));
    }

    @Test
    public void unknownCodeFallsBackToWhite() {
        assertEquals(LegacyChatColor.RED, LegacyChatColor.getByChar('c'));
        assertEquals(LegacyChatColor.WHITE, LegacyChatColor.getByChar('z'));
    }

    @Test
    public void colorsKnowTheirHexAndLegacyCode() {
        assertEquals("#FF5555", LegacyChatColor.RED.hex());
        assertEquals("#000000", LegacyChatColor.BOLD.hex());
        assertEquals("§c", LegacyChatColor.RED.toString());
    }
}
