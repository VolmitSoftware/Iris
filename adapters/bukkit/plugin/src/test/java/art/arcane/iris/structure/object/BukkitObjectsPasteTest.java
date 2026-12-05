package art.arcane.iris.structure.object;

import art.arcane.iris.testsupport.RegisteredService;
import art.arcane.iris.integration.Identifier;
import art.arcane.iris.integration.ExternalDataService;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.iris.generation.block.IrisCustomData;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.junit.Test;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class BukkitObjectsPasteTest {
    @Test
    public void bothDirectPlacementMethodsUseProviderWithoutPassingProxyToBukkit() {
        BlockData base = mock(BlockData.class);
        Identifier id = new Identifier("craftengine", "test/lamp[lit=true]");
        IrisCustomData custom = IrisCustomData.of(base, id);
        IrisObject object = object(custom);
        World world = mock(World.class);
        Block block = mock(Block.class);
        when(world.getBlockAt(any(Location.class))).thenReturn(block);
        ExternalDataService external = mock(ExternalDataService.class);
        when(external.placeBlock(block, id)).thenReturn(true);
        try (RegisteredService<ExternalDataService> _ = RegisteredService.of(ExternalDataService.class, external)) {
            BukkitObjects.paste(object, new Location(world, 7, 80, -9));
            BukkitObjects.pasteCentered(object, new Location(world, 7, 80, -9));

            verify(external, times(2)).placeBlock(block, id);
            verify(block, times(0)).setBlockData(any(BlockData.class), anyBoolean());
        }
    }

    @Test
    public void unsupportedProviderPlacesOnlyBaseDataAndVanillaStillPlacesNormally() {
        BlockData base = mock(BlockData.class);
        Identifier id = new Identifier("craftengine", "test/chair[variant=alpha]");
        World world = mock(World.class);
        Block block = mock(Block.class);
        when(world.getBlockAt(any(Location.class))).thenReturn(block);
        ExternalDataService external = mock(ExternalDataService.class);
        try (RegisteredService<ExternalDataService> _ = RegisteredService.of(ExternalDataService.class, external)) {
            BukkitObjects.paste(object(IrisCustomData.of(base, id)), new Location(world, 7, 80, -9));
            BukkitObjects.pasteCentered(object(base), new Location(world, 7, 80, -9));

            verify(external).placeBlock(block, id);
            verify(block, times(2)).setBlockData(base, false);
        }
    }

    private static IrisObject object(BlockData data) {
        IrisObject object = new IrisObject(1, 1, 1);
        NativeBlockState state = mock(NativeBlockState.class);
        when(state.nativeHandle()).thenReturn(data);
        object.setUnsigned(0, 0, 0, state);
        return object;
    }
}
