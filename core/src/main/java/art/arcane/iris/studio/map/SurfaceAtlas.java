package art.arcane.iris.studio.map;

import art.arcane.iris.studio.map.BlockTextures.BlockTexture;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;

import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Shared immutable face pixels. Only the Studio sampling and preview workers resolve assets. */
public final class SurfaceAtlas {
    private final BlockTextures textures;
    private final Map<String, Material> materials = new ConcurrentHashMap<>();

    private SurfaceAtlas(BlockTextures textures) {
        this.textures = textures;
    }

    private static SurfaceAtlas shared;
    private static final Material ROCK = new Material("minecraft:stone", null, null, 0x827F79);

    static synchronized void reset() {
        shared = null;
    }

    public static synchronized SurfaceAtlas shared() {
        if (shared == null) shared = new SurfaceAtlas(BlockTextures.shared().join());
        return shared;
    }

    public Material material(NativeBlockState block) {
        if (block == null || block.key() == null) return ROCK;
        return materials.computeIfAbsent(block.key(), key -> {
            BlockTexture top = textures.topTexture(block).orElse(null);
            BlockTexture side = tint(textures.sideTexture(key).orElse(top));
            // The raised grass fringe is a separate, cut-out face over the dirt.
            if (side != null && (key.equals("minecraft:grass_block") || key.startsWith("minecraft:grass_block["))) {
                var base = textures.faceTexture(BlockTextures.BlockStateId.parse(key), "minecraft:block/grass_block_side", -1);
                if (base.isPresent()) side = over(side, base.get());
            }
            int fallback = key.startsWith("minecraft:water") ? 0x3F76E4
                    : key.startsWith("minecraft:lava") ? 0xF56616 : 0x827F79;
            return new Material(key, tint(top), side, fallback);
        });
    }

    private static BlockTexture over(BlockTexture front, BlockTexture base) {
        var image = front.toImage();
        for (int y = 0; y < front.height(); y++) {
            for (int x = 0; x < front.width(); x++) {
                if (!front.opaque()[y * front.width() + x]) {
                    image.setRGB(x, y, base.texelAt((double) x / front.width(), (double) y / front.height()));
                }
            }
        }
        return BlockTexture.fromImage(image, 0xffffff, null);
    }

    private BlockTexture tint(BlockTexture texture) {
        if (texture == null || texture.biomeTint() == null) return texture;
        return texture.tinted(textures.biomeColors().vanilla("plains").colorAt(texture.biomeTint(), 0, 0));
    }

    public static final class Material {
        private final String key;
        private final BlockTexture top;
        private final BlockTexture side;
        private final int fallback;
        private BufferedImage topImage;

        Material(String key, BlockTexture top, BlockTexture side, int fallback) {
            this.key = key;
            this.top = top;
            this.side = side;
            this.fallback = fallback;
        }

        public String key() {
            return key;
        }

        // Only the Swing paint thread needs a sprite image.
        public void paintTop(Graphics2D canvas, int left, int upper, int right, int bottom) {
            if (top == null) return;
            if (topImage == null) {
                topImage = new BufferedImage(top.width(), top.height(), BufferedImage.TYPE_INT_RGB);
                topImage.setRGB(0, 0, top.width(), top.height(), top.pixels(), 0, top.width());
            }
            canvas.drawImage(topImage, left, upper, right - left, bottom - upper, null);
        }

        public int average() {
            return top == null ? fallback : top.averageColor();
        }

        public int pixel(boolean horizontal, double u, double v, boolean detail) {
            BlockTexture texture = horizontal ? top : side;
            if (texture == null) return fallback;
            return detail ? texture.texelAt(u, v) : texture.averageColor();
        }
    }
}
