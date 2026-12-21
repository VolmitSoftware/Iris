package art.arcane.iris.platform.bukkit;

import org.bukkit.GameRule;
import org.bukkit.GameRules;

public final class BukkitGameRules {
    public static final GameRule<Boolean> SPAWN_MOBS = spawnMobs();

    private BukkitGameRules() {
    }

    @SuppressWarnings("unchecked")
    private static GameRule<Boolean> spawnMobs() {
        // CraftBukkit declares SPAWN_MOBS on GameRule. Paper moved it to GameRules.
        try {
            return (GameRule<Boolean>) GameRule.class.getField("SPAWN_MOBS").get(null);
        } catch (NoSuchFieldException paper) {
            return GameRules.SPAWN_MOBS;
        } catch (IllegalAccessException failure) {
            throw new IllegalStateException("Cannot access GameRule.SPAWN_MOBS", failure);
        }
    }
}
