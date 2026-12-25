package art.arcane.iris.probe;

import art.arcane.iris.pack.datapack.export.TileEntityNbt;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import org.junit.BeforeClass;
import org.junit.ClassRule;
import org.junit.Test;

import java.util.Map;
import java.util.TreeMap;

import static org.junit.Assert.assertEquals;

public final class ExportedBlockEntityTest {
    @ClassRule
    public static final PaperRegistryIsolation registryIsolation = new PaperRegistryIsolation();

    @BeforeClass
    public static void bootstrap() {
        HeadlessNativeBootstrap.initialize();
    }

    @Test
    public void everyBlockOfTheGameHasItsBlockEntity() {
        Map<String, String> expected = new TreeMap<>();
        Map<String, String> found = new TreeMap<>();
        for (Block block : BuiltInRegistries.BLOCK) {
            String key = BuiltInRegistries.BLOCK.getKey(block).toString();
            for (BlockEntityType<?> type : BuiltInRegistries.BLOCK_ENTITY_TYPE) {
                if (type.isValid(block.defaultBlockState())) {
                    expected.put(key, BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(type).toString());
                }
            }
            TileEntityNbt.blockEntityId(key).ifPresent(type -> found.put(key, type));
        }
        // It exists only while a piston moves. Beds had a block entity without data up to an earlier version.
        expected.remove("minecraft:moving_piston");

        assertEquals(expected, found);
    }
}
