package art.arcane.iris.world.entity;

import java.util.List;
import java.util.Locale;

/** The dye colour an entity gets: the one it is set to, or the one of the block it stands on. */
public final class EntityColor {
    /** Takes the colour from the block. */
    public static final String SURFACE = "SURFACE";
    private static final List<String> DYES = List.of("white", "orange", "magenta", "light_blue", "yellow", "lime", "pink", "gray",
            "light_gray", "cyan", "purple", "blue", "brown", "green", "red", "black");

    private EntityColor() {
    }

    /**
     * The dye as the game names it; null leaves the entity the colour it comes in.
     *
     * @param setting the colour of the entity's settings; null or blank for none
     * @param blocks  the blocks {@link #SURFACE} takes it from, the first one with a colour counts
     */
    public static String of(String setting, Iterable<String> blocks) {
        if (setting == null || setting.isBlank()) {
            return null;
        }
        String color = setting.trim().toLowerCase(Locale.ROOT);
        if (!color.equals(SURFACE.toLowerCase(Locale.ROOT))) {
            return DYES.contains(color) ? color : null;
        }
        for (String block : blocks) {
            String name = block.substring(block.indexOf(':') + 1);
            for (String dye : DYES) {
                if (name.startsWith(dye + "_")) {
                    return dye;
                }
            }
        }
        return null;
    }
}
