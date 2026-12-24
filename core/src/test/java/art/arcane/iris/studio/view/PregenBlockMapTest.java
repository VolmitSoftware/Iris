package art.arcane.iris.studio.view;

import art.arcane.iris.spi.IrisPlatform;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.studio.map.SurfaceAtlas;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.hunk.Hunk;
import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.Test;

import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

public class PregenBlockMapTest {
    private static IrisPlatform previous;

    @BeforeClass
    public static void bindVanillaPlatform() {
        previous = IrisPlatforms.getOrNull();
        IrisPlatform platform = mock(IrisPlatform.class);
        when(platform.minecraftVersion()).thenReturn("26.4.1");
        // Real Mojang downloads, cached between test runs.
        when(platform.dataFolder()).thenReturn(new File("build/mojang-test-data"));
        IrisPlatforms.unbind();
        IrisPlatforms.bind(platform);
    }

    @AfterClass
    public static void restorePlatform() {
        IrisPlatforms.unbind();
        if (previous != null) {
            IrisPlatforms.bind(previous);
        }
    }

    @Test
    public void negativeChunksKeepTheHighestNonAirStateUntilCompletion() {
        var state = new PregenMapState(new PregenRenderSnapshot.Bounds(-2, -1, -1, -1));
        assertNull(state.blocks());
        state.enableBlocks();
        var map = state.blocks();
        Hunk<NativeBlockState> blocks = Hunk.newArrayHunk(16, 4, 16);
        var ice = block("blue_ice");
        var air = block("air");
        when(air.isAir()).thenReturn(true);
        blocks.setRaw(2, 0, 4, block("stone"));
        blocks.setRaw(2, 2, 4, ice);
        blocks.setRaw(2, 3, 4, air);
        map.capture(0, -1, blocks);
        map.completed(0, -1);
        map.capture(-1, -1, blocks);
        blocks.setRaw(2, 2, 4, null);
        assertEquals(0, map.revision());
        map.completed(-1, -1);
        map.completed(-1, -1);
        assertEquals(1, map.revision());
        var image = new BufferedImage(32, 16, BufferedImage.TYPE_INT_ARGB);
        var graphics = image.createGraphics();
        map.paint(graphics, new Rectangle2D.Double(0, 0, 32, 16), 32, 16);
        graphics.dispose();
        assertEquals(0, image.getRGB(2, 4));
        assertEquals(0xff000000 | SurfaceAtlas.shared().material(ice).average(), image.getRGB(18, 4));
    }

    @Test
    public void finishedChunksWithoutCapturedBlocksArePaintedFromTheirSavedCopy() {
        var state = new PregenMapState(new PregenRenderSnapshot.Bounds(-2, -1, 1, -1));
        state.submit(-2, -1, PregenRenderer.EXISTS);
        state.submit(-1, -1, PregenRenderer.GENERATED);
        state.submit(0, -1, PregenRenderer.GENERATING);
        state.enableBlocks();
        var map = state.blocks();
        var ice = block("blue_ice");
        NativeBlockState[] tops = new NativeBlockState[256];
        Arrays.fill(tops, ice);
        List<Integer> asked = new ArrayList<>();
        // The second chunk is not on disk yet.
        assertEquals(1, map.paintSaved((x, z) -> {
            asked.add(x);
            return x == -2 ? tops : null;
        }, Long.MAX_VALUE));
        assertEquals(List.of(-2, -1), asked);
        assertEquals(1, map.revision());

        asked.clear();
        assertEquals(1, map.paintSaved((x, z) -> {
            asked.add(x);
            return tops;
        }, Long.MAX_VALUE));
        assertEquals(List.of(-1), asked);
        assertEquals(0, map.paintSaved((x, z) -> tops, Long.MAX_VALUE));

        var image = new BufferedImage(4, 1, BufferedImage.TYPE_INT_ARGB);
        var graphics = image.createGraphics();
        map.paint(graphics, new Rectangle2D.Double(0, 0, 4, 1), 4, 1);
        graphics.dispose();
        int color = 0xff000000 | SurfaceAtlas.shared().material(ice).average();
        assertArrayEquals(new int[]{color, color, 0, 0}, image.getRGB(0, 0, 4, 1, null, 0, 4));
    }

    @Test
    public void capturedChunksAreNotReadFromDisk() {
        var state = new PregenMapState(new PregenRenderSnapshot.Bounds(0, 0, 0, 0));
        state.enableBlocks();
        Hunk<NativeBlockState> blocks = Hunk.newArrayHunk(16, 1, 16);
        blocks.setRaw(2, 0, 4, block("stone"));
        state.blocks().capture(0, 0, blocks);
        state.submit(0, 0, PregenRenderer.GENERATED);
        state.blocks().completed(0, 0);
        assertEquals(0, state.blocks().paintSaved((x, z) -> {
            throw new AssertionError("Read " + x + "," + z);
        }, Long.MAX_VALUE));
    }

    private static NativeBlockState block(String id) {
        var state = mock(NativeBlockState.class);
        when(state.key()).thenReturn("minecraft:" + id);
        return state;
    }
}
