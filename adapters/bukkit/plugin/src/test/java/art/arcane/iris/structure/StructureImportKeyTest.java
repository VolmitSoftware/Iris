package art.arcane.iris.structure;

import org.bukkit.NamespacedKey;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;

public class StructureImportKeyTest {
    private static final List<String> KEYS = List.of(
            "minecraft:village/plains",
            "minecraft:village/test",
            "nova_structures:temple/large",
            "my-pack.v2:ruins/a_b-c.d",
            "Upper:Case/Path",
            "village/plains",
            ":village",
            "minecraft:",
            ":",
            "",
            "a:b:c",
            "bad key",
            "ns:bad key",
            "na/me:path",
            "ns:p\u00e4th");

    private final BukkitStructureTemplates templates = new BukkitStructureTemplates();

    @Test
    public void templatePicksKeepTheSeedNamespacedKeysGave() {
        for (String key : List.of("minecraft:village/plains", "nova_structures:temple/large", "my-pack.v2:ruins/a_b-c.d")) {
            assertEquals(key, NamespacedKey.fromString(key).hashCode(), templates.templatePickSeed(key));
        }
    }

    @Test
    public void registryKeysParseLikeNamespacedKeys() {
        for (String key : KEYS) {
            NamespacedKey expected = NamespacedKey.fromString(key.toLowerCase());
            assertEquals(key, expected == null ? null : expected.toString(), templates.registryKey(key));
        }
    }
}
