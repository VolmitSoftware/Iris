package art.arcane.iris.world.entity;

import org.bukkit.SoundCategory;
import org.junit.Test;

import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

public class BukkitEffectsSoundCategoryTest {
    private static final Map<String, SoundCategory> VANILLA_CATEGORIES = Map.ofEntries(
            Map.entry("master", SoundCategory.MASTER),
            Map.entry("music", SoundCategory.MUSIC),
            Map.entry("record", SoundCategory.RECORDS),
            Map.entry("weather", SoundCategory.WEATHER),
            Map.entry("block", SoundCategory.BLOCKS),
            Map.entry("hostile", SoundCategory.HOSTILE),
            Map.entry("neutral", SoundCategory.NEUTRAL),
            Map.entry("player", SoundCategory.PLAYERS),
            Map.entry("ambient", SoundCategory.AMBIENT),
            Map.entry("voice", SoundCategory.VOICE),
            Map.entry("ui", SoundCategory.UI));

    @Test
    public void everyVanillaCategoryNameResolvesToItsBukkitCategory() {
        for (Map.Entry<String, SoundCategory> entry : VANILLA_CATEGORIES.entrySet()) {
            assertSame(entry.getKey(), entry.getValue(), BukkitEffects.bukkitSoundCategory(entry.getKey()));
        }
        assertEquals(SoundCategory.values().length, VANILLA_CATEGORIES.size());
    }

    @Test
    public void unknownCategoryNamesDoNotResolve() {
        assertNull(BukkitEffects.bukkitSoundCategory("ambiant"));
        assertNull(BukkitEffects.bukkitSoundCategory("records"));
        assertNull(BukkitEffects.bukkitSoundCategory("players"));
    }
}
