package art.arcane.iris.nativegen.v26_4_R1;

import art.arcane.iris.world.history.TerrainNativeBlockKeys;

import art.arcane.volmlib.nativelib.v26_4_R1.terrain.NativeTransitionColumn;

import art.arcane.iris.world.history.BoundaryColumnGeometry;
import art.arcane.iris.world.history.TerrainBoundarySignature;
import art.arcane.iris.spi.IrisPlatform;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.iris.spi.PlatformRegistries;
import art.arcane.iris.testsupport.PlatformLeakGuard;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.NoiseColumn;
import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.Rule;
import org.junit.Test;
import org.mockito.MockedStatic;

import java.util.List;
import java.util.OptionalInt;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

public final class NativeTransitionColumnTest {
    @Rule
    public final PlatformLeakGuard leakGuard = PlatformLeakGuard.clean();

    @BeforeClass
    public static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        NativeBlockTags.bindHeightmapFixtures();
    }

    @AfterClass
    public static void restoreBlockTags() {
        NativeBlockTags.restoreTags();
    }

    @Test
    public void customKeysUseCarrierForNativeColumnsAndHeightmaps() {
        String key = "itemsadder:rocks/ruby_ore";
        NativeBlockState custom = mock(NativeBlockState.class);
        NativeBlockState carrier = mock(NativeBlockState.class);
        when(custom.placementBaseState()).thenReturn(carrier);
        when(carrier.key()).thenReturn("minecraft:oak_log[axis=z]");
        IrisPlatform platform = mock(IrisPlatform.class);
        PlatformRegistries registries = mock(PlatformRegistries.class);
        when(platform.registries()).thenReturn(registries);
        when(registries.blockOrNull(key)).thenReturn(custom);
        LevelHeightAccessor height = LevelHeightAccessor.create(-16, 32);
        TerrainBoundarySignature signature = signature(key);

        try (MockedStatic<IrisPlatforms> platforms = mockStatic(IrisPlatforms.class)) {
            platforms.when(IrisPlatforms::isBound).thenReturn(true);
            platforms.when(IrisPlatforms::get).thenReturn(platform);
            NoiseColumn column = NativeTransitionColumn.column(signature.geometry(), height, TerrainNativeBlockKeys::placementKey);

            assertTrue(column.isSolid(-15));
            assertEquals(-14, NativeTransitionColumn.height(signature.geometry(), Heightmap.Types.OCEAN_FLOOR_WG, height, TerrainNativeBlockKeys::placementKey));
        }
    }

    @Test
    public void preservesSolidsCavesAndFluidProperties() {
        NoiseColumn column = NativeTransitionColumn.column(signature("minecraft:oak_log[axis=x]").geometry(),
                LevelHeightAccessor.create(-16, 32), TerrainNativeBlockKeys::placementKey);
        assertTrue(column.isSolid(-15));
        assertTrue(column.isEmpty(-14));
        assertEquals(Integer.valueOf(3), column.getBlock(-13).getValue(LiquidBlock.LEVEL));
        assertTrue(column.isEmpty(0));
    }

    @Test
    public void usesNativeHeightmapPredicatesForWaterAndOpenSpace() {
        TerrainBoundarySignature signature = signature("minecraft:oak_log[axis=x]");
        LevelHeightAccessor height = LevelHeightAccessor.create(-16, 32);
        assertEquals(-12, NativeTransitionColumn.height(signature.geometry(), Heightmap.Types.WORLD_SURFACE_WG, height, TerrainNativeBlockKeys::placementKey));
        assertEquals(-14, NativeTransitionColumn.height(signature.geometry(), Heightmap.Types.OCEAN_FLOOR_WG, height, TerrainNativeBlockKeys::placementKey));
    }

    @Test
    public void rejectsUnknownSavedStatesInsteadOfReplacingTerrain() {
        assertThrows(IllegalArgumentException.class, () -> NativeTransitionColumn.column(signature("missing:removed_block").geometry(), LevelHeightAccessor.create(-16, 32), TerrainNativeBlockKeys::placementKey));
    }

    private static TerrainBoundarySignature signature(String solidState) {
        BoundaryColumnGeometry geometry = BoundaryColumnGeometry.fromVoxels(-16, List.of(
                new BoundaryColumnGeometry.Voxel("minecraft:stone", BoundaryColumnGeometry.Phase.SOLID, "", false),
                new BoundaryColumnGeometry.Voxel(solidState, BoundaryColumnGeometry.Phase.SOLID, "", false),
                new BoundaryColumnGeometry.Voxel("minecraft:cave_air", BoundaryColumnGeometry.Phase.AIR, "", false),
                new BoundaryColumnGeometry.Voxel("minecraft:water[level=3]", BoundaryColumnGeometry.Phase.FLUID,
                        "minecraft:water[level=3]", false)));
        return new TerrainBoundarySignature(
                new TerrainBoundarySignature.Column(0, 0, 3, 1, OptionalInt.of(3), OptionalInt.empty()),
                new TerrainBoundarySignature.Samples(new TerrainBoundarySignature.VerticalLayout(-16, 4, 1),
                        new TerrainBoundarySignature.BiomeEncoding(List.of("minecraft:plains"), new short[]{0})),
                geometry);
    }
}
