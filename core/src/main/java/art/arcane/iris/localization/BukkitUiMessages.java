package art.arcane.iris.localization;

import art.arcane.volmlib.util.localization.MessageKey;
import art.arcane.volmlib.util.localization.TextKey;

import java.util.List;

public final class BukkitUiMessages {
    public static final TextKey SCOREBOARD_TITLE = TextKey.of(
            "iris.bukkit.scoreboard.title",
            LegacyChatColor.GREEN + "Iris"
    );
    public static final TextKey SCOREBOARD_SPEED = TextKey.of(
            "iris.bukkit.scoreboard.speed",
            LegacyChatColor.GREEN + "Speed" + LegacyChatColor.GRAY + ":  {speed}/s {duration}"
    );
    public static final TextKey SCOREBOARD_CACHE = TextKey.of(
            "iris.bukkit.scoreboard.cache",
            LegacyChatColor.AQUA + "Cache" + LegacyChatColor.GRAY + ": {count}"
    );
    public static final TextKey SCOREBOARD_MANTLE = TextKey.of(
            "iris.bukkit.scoreboard.mantle",
            LegacyChatColor.AQUA + "Mantle" + LegacyChatColor.GRAY + ": {count}"
    );
    public static final TextKey SCOREBOARD_CARVING = TextKey.of(
            "iris.bukkit.scoreboard.carving",
            LegacyChatColor.LIGHT_PURPLE + "Carving" + LegacyChatColor.GRAY + ": {state}"
    );
    public static final TextKey SCOREBOARD_REGION = TextKey.of(
            "iris.bukkit.scoreboard.region",
            LegacyChatColor.AQUA + "Region" + LegacyChatColor.GRAY + ": {region}"
    );
    public static final TextKey SCOREBOARD_BIOME = TextKey.of(
            "iris.bukkit.scoreboard.biome",
            LegacyChatColor.AQUA + "Biome" + LegacyChatColor.GRAY + ":  {biome}"
    );
    public static final TextKey SCOREBOARD_BIOME_LOADING = TextKey.of(
            "iris.bukkit.scoreboard.biome_loading",
            "Loading"
    );
    public static final TextKey SCOREBOARD_BIOME_UNAVAILABLE = TextKey.of(
            "iris.bukkit.scoreboard.biome_unavailable",
            "Unavailable"
    );
    public static final TextKey SCOREBOARD_HEIGHT = TextKey.of(
            "iris.bukkit.scoreboard.height",
            LegacyChatColor.AQUA + "Height" + LegacyChatColor.GRAY + ": {height}"
    );
    public static final TextKey SCOREBOARD_SLOPE = TextKey.of(
            "iris.bukkit.scoreboard.slope",
            LegacyChatColor.AQUA + "Slope" + LegacyChatColor.GRAY + ":  {slope}"
    );
    public static final TextKey SCOREBOARD_BLOCK_UPDATES = TextKey.of(
            "iris.bukkit.scoreboard.block_updates",
            LegacyChatColor.AQUA + "BUD/s" + LegacyChatColor.GRAY + ": {updates}"
    );

    private static final List<MessageKey> KEYS = List.of(
            SCOREBOARD_TITLE,
            SCOREBOARD_SPEED,
            SCOREBOARD_CACHE,
            SCOREBOARD_MANTLE,
            SCOREBOARD_CARVING,
            SCOREBOARD_REGION,
            SCOREBOARD_BIOME,
            SCOREBOARD_BIOME_LOADING,
            SCOREBOARD_BIOME_UNAVAILABLE,
            SCOREBOARD_HEIGHT,
            SCOREBOARD_SLOPE,
            SCOREBOARD_BLOCK_UPDATES
    );

    private BukkitUiMessages() {
    }

    public static List<MessageKey> keys() {
        return KEYS;
    }
}
