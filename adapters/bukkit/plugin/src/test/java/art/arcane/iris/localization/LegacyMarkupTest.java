package art.arcane.iris.localization;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class LegacyMarkupTest {
    /** Legacy text is normalised through Bungee first, which opens every line with white. */
    @Test
    public void legacyCodesBecomeMiniMessageTags() {
        assertEquals("<white><red>Red", LegacyMarkup.mini("§cRed"));
        assertEquals("<white><white><bold>Bold<reset><red>Red", LegacyMarkup.mini("§lBold§cRed"));
    }

    @Test
    public void auraWithoutRadiusIsPlainMarkup() {
        assertEquals(LegacyMarkup.mini("§cRed"), LegacyMarkup.aura("§cRed", 0, 0, 0));
    }

    @Test
    public void auraSpreadsEachColorIntoAGradient() {
        assertEquals("<gradient:#ffffff:#ffffff><gradient:#ffaa55:#ff55aa>Red", LegacyMarkup.aura("§cRed", 30, 0, 0, 0D));
        assertTrue(LegacyMarkup.aura("§cRed", 30, 0, 0).contains("<gradient:#ffaa55:#ff55aa:"));
        assertSpreadsBothWays(LegacyMarkup.aura("§cRed", 0, 30, 0, 0D));
        assertSpreadsBothWays(LegacyMarkup.aura("§cRed", 0, 0, 30, 0D));
        assertSpreadsBothWays(LegacyMarkup.aura("§cRed", 0, 30, 0));
        assertSpreadsBothWays(LegacyMarkup.aura("§cRed", 0, 0, 30));
    }

    @Test
    public void boldCodesSurviveTheMarkupConversion() {
        String markup = LegacyMarkup.mini(LegacyChatColor.RED.toString() + LegacyChatColor.BOLD + "Title" + LegacyChatColor.GRAY + " rest");

        assertTrue(markup, markup.contains("<bold>Title<reset><gray> rest"));
    }

    /** The red gradient's two ends: one spun forward, one spun back by the same radius. */
    private static void assertSpreadsBothWays(String aura) {
        int start = aura.lastIndexOf("<gradient:") + "<gradient:".length();
        String[] colors = aura.substring(start, aura.indexOf('>', start)).split(":");
        assertTrue(aura, !colors[0].equals(colors[1]));
    }
}
