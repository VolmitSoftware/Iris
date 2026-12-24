package art.arcane.iris.studio.view;

import art.arcane.iris.generation.chunk.ColumnExtent;
import art.arcane.iris.studio.map.SurfaceAtlas;
import art.arcane.iris.studio.map.SurfaceAtlas.Material;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.hunk.Hunk;

import java.awt.Graphics2D;
import java.awt.geom.AffineTransform;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.util.LinkedHashMap;
import java.util.Map;

/** Copy the top states before the engine releases its buffer. Resolve textures on the preview worker. */
final class PregenBlockMap {
    private final PregenMapState state;
    private final PregenRenderSnapshot.Bounds bounds;
    private final BufferedImage overview;
    private final Map<Long, NativeBlockState[]> pending = bounded(1024);
    private final Map<Long, Tile> recent = bounded(4096);
    private volatile long revision;
    private int cursor;

    PregenBlockMap(PregenMapState state) {
        this.state = state;
        bounds = state.bounds();
        overview = new BufferedImage(state.width(), state.height(), BufferedImage.TYPE_INT_ARGB);
    }

    private static <T> Map<Long, T> bounded(int capacity) {
        return new LinkedHashMap<>() {
            @Override protected boolean removeEldestEntry(Map.Entry<Long, T> entry) {
                return size() > capacity;
            }
        };
    }

    private static long key(int x, int z) {
        return ((long) x << 32) | (z & 0xffffffffL);
    }

    void capture(int x, int z, Hunk<NativeBlockState> blocks) {
        if (!bounds.contains(x, z) || blocks.getWidth() != 16 || blocks.getDepth() != 16) return;
        NativeBlockState[] tops = new NativeBlockState[256];
        for (int dz = 0; dz < 16; dz++) {
            for (int dx = 0; dx < 16; dx++) {
                for (int y = ColumnExtent.highestStoredY(blocks, dx, dz); y >= 0; y--) {
                    var block = blocks.getRaw(dx, y, dz);
                    if (block != null && !block.isAir()) {
                        tops[dz * 16 + dx] = block;
                        break;
                    }
                }
            }
        }
        synchronized (pending) {
            pending.put(key(x, z), tops);
        }
    }

    void completed(int x, int z) {
        NativeBlockState[] tops;
        synchronized (pending) {
            tops = pending.remove(key(x, z));
        }
        if (tops != null) paintTops(x, z, tops);
    }

    /**
     * Paints finished chunks nobody captured: those from before the map was open and those that were there already.
     * Chunks the server has not saved yet stay open for the next call.
     *
     * @param saved      the blocks of a saved chunk, or null
     * @param limitNanos how long to go on
     * @return how many chunks were painted
     */
    int paintSaved(SavedTops saved, long limitNanos) {
        long began = System.nanoTime();
        int start = cursor;
        int count = 0;
        for (int half = 0; half < 2; half++) {
            int end = half == 0 ? Integer.MAX_VALUE : start;
            for (int index = state.nextUnpainted(half == 0 ? start : 0); index >= 0 && index < end; index = state.nextUnpainted(index + 1)) {
                if (System.nanoTime() - began > limitNanos) {
                    cursor = index;
                    return count;
                }
                int x = state.chunkX(index);
                int z = state.chunkZ(index);
                NativeBlockState[] tops = saved.read(x, z);
                if (tops != null) {
                    paintTops(x, z, tops);
                    state.painted(index);
                    count++;
                }
            }
        }
        cursor = 0;
        return count;
    }

    private void paintTops(int x, int z, NativeBlockState[] tops) {
        var atlas = SurfaceAtlas.shared();
        var tile = new Tile(new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB), new Material[256]);
        int red = 0, green = 0, blue = 0, count = 0;
        for (int i = 0; i < 256; i++) {
            if (tops[i] == null) continue;
            Material material = atlas.material(tops[i]);
            tile.blocks[i] = material;
            int color = material.average();
            tile.image.setRGB(i & 15, i >> 4, 0xff000000 | color);
            red += color >> 16 & 255;
            green += color >> 8 & 255;
            blue += color & 255;
            count++;
        }
        if (count == 0) return;
        int col = (int) (((long) x - bounds.minX()) * overview.getWidth() / bounds.width());
        int row = (int) (((long) z - bounds.minZ()) * overview.getHeight() / bounds.height());
        synchronized (this) {
            overview.setRGB(col, row, 0xff000000 | red / count << 16 | green / count << 8 | blue / count);
            recent.put(key(x, z), tile);
            revision++;
        }
        state.painted(row * overview.getWidth() + col);
    }

    long revision() {
        return revision;
    }

    synchronized void paint(Graphics2D canvas, Rectangle2D.Double area, int width, int height) {
        var transform = AffineTransform.getTranslateInstance(area.x, area.y);
        transform.scale(area.width / overview.getWidth(), area.height / overview.getHeight());
        canvas.drawImage(overview, transform, null);
        double dx = area.width / bounds.width(), dz = area.height / bounds.height();
        if (dx < 6 || dz < 6) return;
        int x0 = Math.max(0, (int) Math.floor(-area.x / dx));
        int z0 = Math.max(0, (int) Math.floor(-area.y / dz));
        int x1 = (int) Math.min(bounds.width(), Math.ceil((width - area.x) / dx));
        int z1 = (int) Math.min(bounds.height(), Math.ceil((height - area.y) / dz));
        for (int z = z0; z < z1; z++) {
            for (int x = x0; x < x1; x++) {
                Tile tile = recent.get(key(bounds.minX() + x, bounds.minZ() + z));
                if (tile == null) continue;
                int left = (int) Math.round(area.x + x * dx);
                int top = (int) Math.round(area.y + z * dz);
                int right = (int) Math.round(area.x + (x + 1) * dx);
                int bottom = (int) Math.round(area.y + (z + 1) * dz);
                canvas.drawImage(tile.image, left, top, right - left, bottom - top, null);
                if (dx < 80) continue;
                for (int i = 0; i < 256; i++) {
                    Material block = tile.blocks[i];
                    if (block == null) continue;
                    int bx = i & 15, bz = i >> 4;
                    block.paintTop(canvas, left + (right - left) * bx / 16, top + (bottom - top) * bz / 16,
                            left + (right - left) * (bx + 1) / 16, top + (bottom - top) * (bz + 1) / 16);
                }
            }
        }
    }

    @FunctionalInterface
    interface SavedTops {
        NativeBlockState[] read(int x, int z);
    }

    private record Tile(BufferedImage image, Material[] blocks) {}
}
