package art.arcane.iris.generation.decoration;

import art.arcane.iris.generation.runtime.PackRuntime;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.platform.bukkit.BukkitDecoratorHooks;
import art.arcane.iris.testsupport.MockPackData;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.hunk.Hunk;
import art.arcane.volmlib.util.math.RNG;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockSupport;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.MultipleFacing;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.EnumSet;
import java.util.Locale;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Pins how the Bukkit platform reattaches vines and lichen while core decorates: the sides it keeps, the faces it
 * adds back and the ceiling it hangs from.
 */
public class BukkitVineFacesTest {
    private static final String VINE = "minecraft:vine";
    private static final String GLOW_LICHEN = "minecraft:glow_lichen";
    private static final Set<BlockFace> VINE_FACES = EnumSet.of(BlockFace.NORTH, BlockFace.EAST, BlockFace.SOUTH,
            BlockFace.WEST, BlockFace.UP);
    private static final Set<BlockFace> LICHEN_FACES = EnumSet.of(BlockFace.NORTH, BlockFace.EAST, BlockFace.SOUTH,
            BlockFace.WEST, BlockFace.UP, BlockFace.DOWN);

    private DecoratorPlatformHooks.Bindings previous;

    @Before
    public void bindTheBukkitHooks() {
        BukkitDecoratorHooks hooks = new BukkitDecoratorHooks();
        previous = DecoratorPlatformHooks.bind(hooks, hooks);
    }

    @After
    public void restoreTheHooks() {
        DecoratorPlatformHooks.restore(previous);
    }

    @Test
    public void stackedVineCurtainHangsFromTheWallItsTopStrandFaces() {
        IrisDecorator decorator = mock(IrisDecorator.class);
        IrisData data = MockPackData.create();
        PackRuntime runtime = data.standalonePackRuntime();
        NativeBlockState vine = facingState(VINE, VINE_FACES, EnumSet.of(BlockFace.NORTH));
        when(decorator.getHeight(any(RNG.class), anyDouble(), anyDouble(), eq(runtime))).thenReturn(3);
        when(decorator.getTopThreshold()).thenReturn(1.0);
        when(decorator.pickBlockData(any(RNG.class), eq(runtime), anyDouble(), anyDouble())).thenReturn(vine);
        when(decorator.pickBlockDataTop(any(RNG.class), eq(runtime), anyDouble(), anyDouble())).thenReturn(vine);
        Hunk<NativeBlockState> output = Hunk.newArrayHunk(16, 8, 16);
        output.set(8, 6, 8, sturdyState());
        output.set(8, 5, 7, sturdyState());
        output.set(9, 4, 8, sturdyState());

        DecoratorCore.placeStackDown(decorator, column(output, 8, 8), 5, 3, new RNG(1L), runtime, new DecoratorCore.PlaceOpts());

        assertEquals(EnumSet.of(BlockFace.NORTH, BlockFace.UP), faces(output.get(8, 5, 8)));
        assertEquals(EnumSet.of(BlockFace.NORTH), faces(output.get(8, 4, 8)));
        assertEquals(EnumSet.of(BlockFace.NORTH), faces(output.get(8, 3, 8)));
    }

    @Test
    public void stackedVineCurtainHangsUnderAnOpenCeiling() {
        IrisDecorator decorator = mock(IrisDecorator.class);
        IrisData data = MockPackData.create();
        PackRuntime runtime = data.standalonePackRuntime();
        NativeBlockState vine = facingState(VINE, VINE_FACES, EnumSet.of(BlockFace.NORTH));
        when(decorator.getHeight(any(RNG.class), anyDouble(), anyDouble(), eq(runtime))).thenReturn(3);
        when(decorator.getTopThreshold()).thenReturn(1.0);
        when(decorator.pickBlockData(any(RNG.class), eq(runtime), anyDouble(), anyDouble())).thenReturn(vine);
        when(decorator.pickBlockDataTop(any(RNG.class), eq(runtime), anyDouble(), anyDouble())).thenReturn(vine);
        Hunk<NativeBlockState> output = Hunk.newArrayHunk(16, 8, 16);
        output.set(8, 6, 8, sturdyState());

        DecoratorCore.placeStackDown(decorator, column(output, 8, 8), 5, 3, new RNG(1L), runtime, new DecoratorCore.PlaceOpts());

        assertEquals(EnumSet.of(BlockFace.NORTH, BlockFace.UP), faces(output.get(8, 5, 8)));
        assertEquals(EnumSet.of(BlockFace.NORTH), faces(output.get(8, 4, 8)));
        assertEquals(EnumSet.of(BlockFace.NORTH), faces(output.get(8, 3, 8)));
    }

    @Test
    public void unsupportedAuthoredSideFaceOnALoneVineIsDroppedAndReattached() {
        NativeBlockState vine = facingState(VINE, VINE_FACES, EnumSet.of(BlockFace.NORTH));
        Hunk<NativeBlockState> walled = Hunk.newArrayHunk(16, 8, 16);
        walled.set(9, 3, 8, sturdyState());

        assertEquals(EnumSet.of(BlockFace.EAST), faces(DecoratorCore.fixFacesForHunk(vine, column(walled, 8, 8), 3, null)));
        assertEquals(EnumSet.of(BlockFace.UP),
                faces(DecoratorCore.fixFacesForHunk(vine, column(Hunk.newArrayHunk(16, 8, 16), 8, 8), 3, null)));
    }

    @Test
    public void glowLichenSideFaceIsNotHeldByTheLichenAboveIt() {
        NativeBlockState lichen = facingState(GLOW_LICHEN, LICHEN_FACES, EnumSet.of(BlockFace.NORTH));
        Hunk<NativeBlockState> output = Hunk.newArrayHunk(16, 8, 16);
        output.set(8, 2, 8, sturdyState());
        output.set(8, 4, 8, facingState(GLOW_LICHEN, LICHEN_FACES, EnumSet.of(BlockFace.NORTH)));

        assertEquals(EnumSet.of(BlockFace.DOWN), faces(DecoratorCore.fixFacesForHunk(lichen, column(output, 8, 8), 3, null)));
    }

    @Test
    public void supportedAuthoredSideFaceKeepsItsDirection() {
        NativeBlockState vine = facingState(VINE, VINE_FACES, EnumSet.of(BlockFace.NORTH));
        Hunk<NativeBlockState> output = Hunk.newArrayHunk(16, 8, 16);
        output.set(8, 3, 7, sturdyState());
        output.set(9, 3, 8, sturdyState());

        assertEquals(EnumSet.of(BlockFace.NORTH), faces(DecoratorCore.fixFacesForHunk(vine, column(output, 8, 8), 3, null)));
    }

    @Test
    public void vineWithoutAuthoredSideFaceReattachesToEverySturdyNeighbour() {
        NativeBlockState vine = facingState(VINE, VINE_FACES, EnumSet.of(BlockFace.UP));
        Hunk<NativeBlockState> output = Hunk.newArrayHunk(16, 8, 16);
        output.set(7, 3, 8, sturdyState());
        output.set(8, 3, 9, sturdyState());
        output.set(8, 4, 8, sturdyState());

        assertEquals(EnumSet.of(BlockFace.SOUTH, BlockFace.WEST, BlockFace.UP),
                faces(DecoratorCore.fixFacesForHunk(vine, column(output, 8, 8), 3, null)));
    }

    @Test
    public void ceilingVineNeverAsksForAFaceItDoesNotAllow() {
        NativeBlockState lone = facingState(VINE, VINE_FACES, EnumSet.of(BlockFace.UP));
        Hunk<NativeBlockState> ceiling = Hunk.newArrayHunk(16, 8, 16);
        ceiling.set(8, 4, 8, sturdyState());
        assertEquals(EnumSet.of(BlockFace.UP), faces(DecoratorCore.fixFacesForHunk(lone, column(ceiling, 8, 8), 3, null)));

        NativeBlockState sided = facingState(VINE, VINE_FACES, EnumSet.of(BlockFace.NORTH));
        ceiling.set(8, 3, 7, sturdyState());
        assertEquals(EnumSet.of(BlockFace.NORTH, BlockFace.UP),
                faces(DecoratorCore.fixFacesForHunk(sided, column(ceiling, 8, 8), 3, null)));
    }

    private NativeBlockState facingState(String material, Set<BlockFace> allowed, Set<BlockFace> faces) {
        MultipleFacing handle = facing(material, allowed, faces);
        String key = handle.getAsString();
        NativeBlockState state = mock(NativeBlockState.class);
        when(state.isVineBlock()).thenReturn(true);
        when(state.materialKey()).thenReturn(material);
        when(state.key()).thenReturn(key);
        when(state.nativeHandle()).thenReturn(handle);
        return state;
    }

    private static MultipleFacing facing(String material, Set<BlockFace> allowed, Set<BlockFace> faces) {
        EnumSet<BlockFace> current = EnumSet.noneOf(BlockFace.class);
        current.addAll(faces);
        MultipleFacing data = mock(MultipleFacing.class);
        when(data.getAllowedFaces()).thenReturn(allowed);
        when(data.getFaces()).thenAnswer(invocation -> EnumSet.copyOf(current));
        when(data.hasFace(any(BlockFace.class))).thenAnswer(invocation -> {
            BlockFace face = invocation.getArgument(0);
            if (!allowed.contains(face)) {
                throw new IllegalArgumentException("Invalid blockFace, only " + allowed + " are allowed.");
            }
            return current.contains(face);
        });
        doAnswer(invocation -> {
            BlockFace face = invocation.getArgument(0);
            if (!allowed.contains(face)) {
                throw new IllegalArgumentException(face + " is not allowed on " + material);
            }
            if (invocation.<Boolean>getArgument(1)) {
                current.add(face);
            } else {
                current.remove(face);
            }
            return null;
        }).when(data).setFace(any(BlockFace.class), anyBoolean());
        when(data.clone()).thenAnswer(invocation -> facing(material, allowed, current));
        when(data.getAsString()).thenAnswer(invocation -> {
            StringBuilder key = new StringBuilder(material).append('[');
            for (BlockFace face : allowed) {
                if (key.charAt(key.length() - 1) != '[') {
                    key.append(',');
                }
                key.append(face.name().toLowerCase(Locale.ROOT)).append('=').append(current.contains(face));
            }
            return key.append(']').toString();
        });
        return data;
    }

    private static Set<BlockFace> faces(NativeBlockState state) {
        EnumSet<BlockFace> faces = EnumSet.noneOf(BlockFace.class);
        faces.addAll(((MultipleFacing) state.nativeHandle()).getFaces());
        return faces;
    }

    private NativeBlockState sturdyState() {
        NativeBlockState support = mock(NativeBlockState.class);
        BlockData blockData = mock(BlockData.class);
        when(support.isSolid()).thenReturn(true);
        when(support.nativeHandle()).thenReturn(blockData);
        when(blockData.isFaceSturdy(any(), eq(BlockSupport.FULL))).thenReturn(true);
        return support;
    }

    private static DecorationColumn column(Hunk<NativeBlockState> output, int x, int z) {
        return new DecorationColumn(output).moveTo(x, z, x, z);
    }
}
