package art.arcane.iris.generation.runtime;

import art.arcane.iris.platform.bukkit.BukkitWorldBinding;
import art.arcane.iris.world.IrisWorld;
import art.arcane.volmlib.nativelib.terrain.NativeDragonCrystal;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Creeper;
import org.bukkit.entity.EnderCrystal;
import org.bukkit.entity.EnderDragon;
import org.bukkit.entity.Entity;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.junit.Test;
import org.mockito.MockedStatic;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

public class EngineAssignedWorldManagerExplosionTest {
    private final World world = mock(World.class);
    private final Engine engine = mock(Engine.class);
    private final List<Block> blocks = new ArrayList<>(List.of(mock(Block.class)));

    @Test
    public void theDragonBreaksNoBlockOfAGeneratedEnd() {
        verify(explode(EnderDragon.class, world, World.Environment.THE_END, 0D)).setCancelled(true);
    }

    @Test
    public void aCrystalOfThePackLeavesItsTowerStanding() {
        verify(explode(EnderCrystal.class, world, World.Environment.THE_END, 60.5D), never()).setCancelled(anyBoolean());
        assertEquals(List.of(), blocks);
    }

    @Test
    public void everythingElseExplodesAsUsual() {
        explode(EnderCrystal.class, world, World.Environment.THE_END, 61.5D);
        explode(Creeper.class, world, World.Environment.THE_END, 60.5D);
        verify(explode(EnderDragon.class, world, World.Environment.NORMAL, 60.5D), never()).setCancelled(anyBoolean());
        verify(explode(EnderDragon.class, mock(World.class), World.Environment.THE_END, 60.5D), never()).setCancelled(anyBoolean());
        assertEquals(1, blocks.size());
    }

    private EntityExplodeEvent explode(Class<? extends Entity> kind, World where, World.Environment environment, double x) {
        Entity entity = mock(kind);
        when(where.getEnvironment()).thenReturn(environment);
        when(entity.getWorld()).thenReturn(where);
        when(entity.getLocation()).thenReturn(new Location(where, x, 90D, -4.5D));
        EntityExplodeEvent event = mock(EntityExplodeEvent.class);
        when(event.getEntity()).thenReturn(entity);
        when(event.blockList()).thenReturn(blocks);

        IrisWorld own = mock(IrisWorld.class);
        EngineTarget target = mock(EngineTarget.class);
        IrisComplex complex = mock(IrisComplex.class);
        when(engine.getTarget()).thenReturn(target);
        when(engine.getComplex()).thenReturn(complex);
        when(target.getWorld()).thenReturn(own);
        when(complex.getDragonCrystals()).thenReturn(List.of(new NativeDragonCrystal(60, 90, -5, true)));
        try (MockedStatic<BukkitWorldBinding> binding = mockStatic(BukkitWorldBinding.class)) {
            binding.when(() -> BukkitWorldBinding.world(own)).thenReturn(world);
            mock(EngineAssignedWorldManager.class, withSettings().useConstructor(engine).defaultAnswer(CALLS_REAL_METHODS)).on(event);
        }
        return event;
    }
}
