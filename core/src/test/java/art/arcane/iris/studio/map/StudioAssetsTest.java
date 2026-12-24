package art.arcane.iris.studio.map;

import art.arcane.iris.testsupport.AtlasRegistries;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.BeforeClass;
import org.junit.Test;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Transparency;
import java.awt.color.ColorSpace;
import java.awt.image.BufferedImage;
import java.awt.image.ColorModel;
import java.awt.image.ComponentColorModel;
import java.awt.image.DataBuffer;
import java.awt.image.Raster;
import java.awt.image.WritableRaster;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class StudioAssetsTest {
    // Real Mojang downloads, cached between test runs.
    private static final Path CACHE = Path.of("build/mojang-assets");
    private static final Map<String, BlockTextures> BY_VERSION = new LinkedHashMap<>();
    private static BlockTextures textures;

    @BeforeClass
    public static void loadVanillaTextures() throws Exception {
        for (String version : AtlasRegistries.read().keySet()) {
            BY_VERSION.put(version, new BlockTextures(new StudioAssets(Map.of(), () -> StudioAssets.vanilla(version, CACHE))));
        }
        textures = BY_VERSION.values().stream().reduce((first, last) -> last).orElseThrow();
    }

    @Test
    public void coversEveryBlockInEverySupportedRegistry() throws IOException {
        var registries = AtlasRegistries.read();
        try (var input = getClass().getResourceAsStream("/studio-assets/mod-targets.json")) {
            assertNotNull(input);
            var targets = JsonParser.parseReader(new InputStreamReader(input, StandardCharsets.UTF_8));
            assertEquals("Update the Studio registry snapshots for all mod targets",
                    targets.getAsJsonObject().keySet(), registries.keySet());
        }
        Set<String> decoded = new HashSet<>();
        Set<String> invisible = Set.of("air", "cave_air", "void_air", "barrier", "light", "structure_void", "moving_piston");
        assertEquals(invisible, StudioAssets.INVISIBLE);
        for (var registry : registries.entrySet()) {
            assertFalse(registry.getKey(), registry.getValue().isEmpty());
            BlockTextures textures = BY_VERSION.get(registry.getKey());
            decoded.clear();
            for (String name : registry.getValue()) {
                String label = registry.getKey() + " minecraft:" + name;
                NativeBlockState block = block(name);
                if (invisible.contains(name)) {
                    assertTrue(label, textures.model(block).orElseThrow().isEmpty());
                    assertTrue(label, textures.topTexture(block).isEmpty());
                    continue;
                }
                // The marker for unknown mods must never satisfy vanilla coverage.
                var state = textures.readJson("assets/minecraft/blockstates/" + name + ".json");
                assertNotNull(label + " has no Studio blockstate", state);
                if (state.has("variants")) {
                    for (var variant : state.getAsJsonObject("variants").entrySet()) {
                        verifyPlacement(textures, label + "[" + variant.getKey() + "]", variant.getValue(), decoded);
                    }
                } else {
                    for (var part : state.getAsJsonArray("multipart")) {
                        verifyPlacement(textures, label, part.getAsJsonObject().get("apply"), decoded);
                    }
                }
                assertTrue(label + " has no top preview", textures.topTexture(block).isPresent());
                assertTrue(label + " has no model faces", textures.model(block).filter(m -> !m.isEmpty()).isPresent());
            }
        }
    }

    private static void verifyPlacement(BlockTextures textures, String label, JsonElement placement, Set<String> decoded) throws IOException {
        if (placement.isJsonArray()) {
            assertFalse(label, placement.getAsJsonArray().isEmpty());
            for (var option : placement.getAsJsonArray()) {
                verifyPlacement(textures, label, option, decoded);
            }
            return;
        }
        String model = placement.getAsJsonObject().get("model").getAsString();
        var definition = textures.readModel(model);
        assertNotNull(label + " missing " + model, definition.elements());
        assertFalse(label + " empty " + model, definition.elements().isEmpty());
        for (var element : definition.elements()) {
            JsonObject faces = element.getAsJsonObject().getAsJsonObject("faces");
            assertFalse(label + " has no faces in " + model, faces.entrySet().isEmpty());
            for (var face : faces.entrySet()) {
                String ref = face.getValue().getAsJsonObject().get("texture").getAsString();
                String texture = BlockTextures.dereference(ref, definition.textures());
                assertNotNull(label + " unresolved " + ref, texture);
                if (decoded.add(texture)) {
                    var image = textures.readImage(BlockTextures.assetPath(texture, "textures", ".png"));
                    assertNotNull(label + " missing " + texture, image);
                    // Animation strips contain square frames.
                    int width = image.getWidth();
                    assertTrue(label + " invalid frame size " + texture, image.getHeight() % width == 0);
                    // The same decoder as the preview rejects a fully transparent first frame.
                    BlockTextures.BlockTexture.fromImage(image, MinecraftBlockTints.NO_TINT, null);
                }
            }
        }
    }

    @Test
    public void unknownNamespacesUseOnlyTheDebugMarker() throws Exception {
        assertNotNull(getClass().getResource("/assets/iris_test/models/preview.json"));
        assertNull(textures.readJson("assets/iris_test/models/preview.json"));
        assertNull(textures.readImage("assets/example/textures/block/stone.png"));
        assertNull(textures.readJson("data/minecraft/blockstates/stone.json"));
        NativeBlockState custom = mock(NativeBlockState.class);
        when(custom.key()).thenReturn("example:stone");
        var marker = textures.readImage("assets/minecraft/textures/block/debug.png");
        var expected = BlockTextures.BlockTexture.fromImage(marker, MinecraftBlockTints.NO_TINT, null);
        assertArrayEquals(expected.pixels(), textures.topTexture(custom).orElseThrow().pixels());
        assertEquals(6, textures.model(custom).orElseThrow().faces().size());
    }

    @Test
    public void greyPicturesKeepTheirBrightness() throws IOException {
        for (int bands = 1; bands <= 2; bands++) {
            int[] sample = bands == 1 ? new int[]{125} : new int[]{125, 64};
            WritableRaster raster = Raster.createInterleavedRaster(DataBuffer.TYPE_BYTE, 1, 1, bands, null);
            raster.setPixel(0, 0, sample);
            ColorModel grey = new ComponentColorModel(ColorSpace.getInstance(ColorSpace.CS_GRAY), bands == 2, false,
                    bands == 2 ? Transparency.TRANSLUCENT : Transparency.OPAQUE, DataBuffer.TYPE_BYTE);
            ByteArrayOutputStream file = new ByteArrayOutputStream();
            assertTrue(ImageIO.write(new BufferedImage(grey, raster, false, null), "png", file));
            String path = StudioAssets.BLOCKS + "grey.png";

            BufferedImage read = new StudioAssets(Map.of(path, file.toByteArray()), Map::of).readImage(path);

            assertEquals(Integer.toHexString((bands == 1 ? 0xFF : 64) << 24 | 0x7D7D7D), Integer.toHexString(read.getRGB(0, 0)));
        }
    }

    @Test
    public void resolvesTintsRotationsAndGeometry() {
        assertEquals(BiomeTint.GRASS, textures.topTexture(block("grass_block")).orElseThrow().biomeTint());
        assertEquals(BiomeTint.WATER, textures.topTexture(block("water")).orElseThrow().biomeTint());
        assertNotEquals(textures.topTexture(block("oak_log[axis=y]")).orElseThrow().averageColor(),
                textures.topTexture(block("oak_log[axis=x]")).orElseThrow().averageColor());
        assertEquals(12, textures.model(block("oak_stairs[half=top,facing=east]")).orElseThrow().faces().size());
        assertEquals(18, textures.model(block("oak_fence[north=true]")).orElseThrow().faces().size());
        assertEquals(4, textures.model(block("poppy")).orElseThrow().faces().size());
    }

    @Test
    public void flatGrowthIsDrawnOnTheSidesItsStateNames() {
        Map<String, String> sides = Map.of("up", "0 1 0", "down", "0 -1 0", "north", "0 0 -1", "south", "0 0 1", "west", "-1 0 0", "east", "1 0 0");
        for (String name : List.of("vine", "glow_lichen", "sculk_vein", "resin_clump")) {
            Set<String> drawnAlone = new TreeSet<>();
            for (Map.Entry<String, String> side : sides.entrySet()) {
                if (name.equals("vine") && side.getKey().equals("down")) {
                    continue;
                }
                assertEquals(name + " " + side.getKey(), Set.of(side.getValue()), sheets(name + "[" + side.getKey() + "=true]"));
                drawnAlone.add(side.getValue());
            }
            assertEquals(name + " on two sides", Set.of("0 1 0", "-1 0 0"), sheets(name + "[up=true,west=true,north=false]"));
            assertEquals(name + " on no side is drawn on all", drawnAlone, sheets(name));
        }
    }

    /** The sides of the block its sheets lie against. */
    private static Set<String> sheets(String block) {
        Set<String> sheets = new TreeSet<>();
        for (BlockModel.Face face : textures.model(block(block)).orElseThrow().faces()) {
            Vec3 middle = face.origin().plus(face.edgeU().times(0.5D)).plus(face.edgeV().times(0.5D));
            sheets.add(sideOf(middle.x()) + " " + sideOf(middle.y()) + " " + sideOf(middle.z()));
        }
        return sheets;
    }

    private static int sideOf(double middle) {
        return middle < 0.1D ? -1 : middle > 0.9D ? 1 : 0;
    }

    @Test
    public void stairsShowTheirCorners() {
        assertSteps("facing=north,half=bottom,shape=straight", 1D, "11", "00");
        assertSteps("facing=north,half=bottom,shape=outer_left", 1D, "10", "00");
        assertSteps("facing=north,half=bottom,shape=outer_right", 1D, "01", "00");
        assertSteps("facing=east,half=top,shape=outer_right", 0D, "00", "01");
        assertSteps("facing=north,half=bottom,shape=inner_left", 1D, "11", "10");
        assertSteps("facing=south,half=top,shape=inner_left", 0D, "01", "11");
    }

    /** Checks which quarters of the block, north row first, the step of the stairs fills. */
    private static void assertSteps(String properties, double height, String north, String south) {
        for (int quarter = 0; quarter < 4; quarter++) {
            double x = 0.25D + 0.5D * (quarter % 2);
            double z = 0.25D + 0.5D * (quarter / 2);
            boolean filled = textures.model(block("oak_stairs[" + properties + "]")).orElseThrow().faces().stream()
                    .anyMatch(face -> Math.abs(face.normal().y()) > 0.5D && face.origin().y() == height
                            && isBetween(x, face.origin().x(), face.origin().x() + face.edgeU().x() + face.edgeV().x())
                            && isBetween(z, face.origin().z(), face.origin().z() + face.edgeU().z() + face.edgeV().z()));
            assertEquals(properties + " quarter " + quarter, (quarter < 2 ? north : south).charAt(quarter % 2) == '1', filled);
        }
    }

    private static boolean isBetween(double value, double first, double second) {
        return value > Math.min(first, second) && value < Math.max(first, second);
    }

    @Test
    public void iciclesPointTheWayTheirStateSays() {
        List<BlockModel.Face> hanging = textures.model(block("icicle[attached=false,thickness=tip,vertical_direction=down]")).orElseThrow().faces();
        List<BlockModel.Face> standing = textures.model(block("icicle[attached=false,thickness=tip,vertical_direction=up]")).orElseThrow().faces();
        assertEquals(hanging.size(), standing.size());
        for (int face = 0; face < hanging.size(); face++) {
            double down = hanging.get(face).edgeV().y();
            assertNotEquals(0D, down, 0.1D);
            assertEquals(-down, standing.get(face).edgeV().y(), 1.0E-6D);
        }
    }

    private static final List<String> COMPASS = List.of("north", "east", "south", "west");
    private static final double AGAINST_SIDE = 0.9D / 16D;

    @Test
    public void shapesTouchTheSidesTheirStateNames() {
        Map<String, String> facingNorth = new LinkedHashMap<>();
        for (String torch : List.of("wall_torch", "soul_wall_torch", "copper_wall_torch", "redstone_wall_torch")) {
            facingNorth.put(torch + "[facing=north]", "south");
        }
        for (String lantern : List.of("lantern", "soul_lantern", "copper_lantern", "waxed_oxidized_copper_lantern")) {
            facingNorth.put(lantern + "[hanging=false]", "down");
            facingNorth.put(lantern + "[hanging=true]", "up");
        }
        for (String chain : List.of("chain", "iron_chain", "copper_chain", "waxed_weathered_copper_chain")) {
            facingNorth.put(chain + "[axis=y]", "up down");
            facingNorth.put(chain + "[axis=x]", "west east");
            facingNorth.put(chain + "[axis=z]", "north south");
        }
        for (String button : List.of("oak_button", "stone_button")) {
            facingNorth.put(button + "[face=floor,facing=north,powered=false]", "down");
            facingNorth.put(button + "[face=wall,facing=north,powered=true]", "south");
            facingNorth.put(button + "[face=ceiling,facing=north,powered=false]", "up");
        }
        facingNorth.put("lever[face=floor,facing=north,powered=false]", "down south");
        facingNorth.put("lever[face=wall,facing=north,powered=false]", "up south");
        facingNorth.put("lever[face=wall,facing=north,powered=true]", "down south");
        facingNorth.put("lever[face=ceiling,facing=north,powered=false]", "up south");
        facingNorth.put("grindstone[face=floor,facing=north]", "up down");
        facingNorth.put("grindstone[face=wall,facing=north]", "north south");
        facingNorth.put("bell[attachment=floor,facing=north]", "up down west east");
        facingNorth.put("bell[attachment=ceiling,facing=north]", "up");
        facingNorth.put("bell[attachment=single_wall,facing=north]", "north");
        facingNorth.put("bell[attachment=double_wall,facing=north]", "north south");
        facingNorth.put("ladder[facing=north]", "up down south west east");
        facingNorth.put("tripwire_hook[attached=false,facing=north,powered=false]", "south");
        facingNorth.put("cocoa[age=2,facing=north]", "up north");
        facingNorth.put("oak_wall_sign[facing=north]", "south west east");
        facingNorth.put("skeleton_skull[rotation=0]", "down");
        facingNorth.put("skeleton_wall_skull[facing=north]", "south");
        facingNorth.put("oak_door[facing=north,half=lower,hinge=left,open=false]", "up down south west east");
        facingNorth.put("oak_door[facing=north,half=lower,hinge=left,open=true]", "up down north south west");
        facingNorth.put("oak_door[facing=north,half=upper,hinge=right,open=true]", "up down north south east");
        facingNorth.put("big_dripleaf[facing=north,tilt=none]", "down north south west east");
        facingNorth.put("spore_blossom", "up north south west east");
        facingNorth.put("nether_portal[axis=x]", "up down west east");
        for (Map.Entry<String, String> row : facingNorth.entrySet()) {
            for (int turn = 0; turn < 4; turn++) {
                String block = turned(row.getKey(), turn);
                assertEquals(block, new TreeSet<>(List.of(turned(row.getValue(), turn).split(" "))), touchedSides(block));
            }
        }
    }

    /** The name with every compass direction, and the x and z axes, turned clockwise by quarter turns. */
    private static String turned(String text, int quarterTurns) {
        StringBuilder turned = new StringBuilder();
        for (String word : text.split("(?<=[ =,\\]])|(?=[,\\]])")) {
            String name = word.strip();
            int compass = COMPASS.indexOf(name);
            boolean swapsAxis = quarterTurns % 2 == 1 && text.contains("axis=");
            if (compass >= 0) {
                name = COMPASS.get((compass + quarterTurns) % 4);
            } else if (swapsAxis && (name.equals("x") || name.equals("z"))) {
                name = name.equals("x") ? "z" : "x";
            }
            turned.append(name).append(word.endsWith(" ") ? " " : "");
        }
        return turned.toString();
    }

    private static Set<String> touchedSides(String block) {
        double[] low = {1D, 1D, 1D};
        double[] high = {0D, 0D, 0D};
        for (BlockModel.Face face : textures.model(block(block)).orElseThrow().faces()) {
            for (int corner = 0; corner < 4; corner++) {
                Vec3 point = face.origin().plus(face.edgeU().times(corner % 2)).plus(face.edgeV().times(corner / 2));
                for (int axis = 0; axis < 3; axis++) {
                    low[axis] = Math.min(low[axis], point.component(axis));
                    high[axis] = Math.max(high[axis], point.component(axis));
                }
            }
        }
        Set<String> sides = new TreeSet<>();
        for (CubeFace side : CubeFace.values()) {
            double gap = side.pointsPositive() ? 1D - high[side.axis()] : low[side.axis()];
            if (gap <= AGAINST_SIDE) {
                sides.add(side.modelName());
            }
        }
        return sides;
    }

    @Test
    public void shapesPointTheWayTheyFace() {
        for (CubeFace side : CubeFace.values()) {
            String facing = "[facing=" + side.modelName() + "]";
            for (String crystal : List.of("amethyst_cluster", "large_amethyst_bud", "medium_amethyst_bud", "small_amethyst_bud", "ice_crystal")) {
                for (BlockModel.Face face : textures.model(block(crystal + facing)).orElseThrow().faces()) {
                    assertEquals(crystal + facing + " grows from the other side", side.opposite(), CubeFace.nearest(face.edgeV()));
                }
            }
            assertEquals("end_rod" + facing + " stands on its plate", side.opposite(), broadEnd("end_rod" + facing));
            assertEquals("lightning_rod" + facing + " ends in its head", side, broadEnd("lightning_rod" + facing));
        }
    }

    /** The side of the block the largest flat end lies on. */
    private static CubeFace broadEnd(String block) {
        CubeFace broadest = null;
        double largest = 0D;
        for (BlockModel.Face face : textures.model(block(block)).orElseThrow().faces()) {
            CubeFace side = CubeFace.nearest(face.normal());
            double plane = face.origin().component(side.axis());
            double area = length(face.edgeU()) * length(face.edgeV());
            if (Math.abs(plane - (side.pointsPositive() ? 1D : 0D)) < 1.0E-6D && area > largest) {
                broadest = side;
                largest = area;
            }
        }
        return broadest;
    }

    private static double length(Vec3 edge) {
        return Math.sqrt(edge.x() * edge.x() + edge.y() * edge.y() + edge.z() * edge.z());
    }

    @Test
    public void statesPickTheirOwnTexture() {
        assertNotEquals(textureColors("cave_vines[age=0,berries=false]"), textureColors("cave_vines[age=0,berries=true]"));
        assertNotEquals(textureColors("cave_vines_plant[berries=false]"), textureColors("cave_vines_plant[berries=true]"));
        assertNotEquals(textureColors("copper_bulb[lit=false,powered=false]"), textureColors("copper_bulb[lit=true,powered=false]"));
        assertNotEquals(textureColors("redstone_torch[lit=false]"), textureColors("redstone_torch[lit=true]"));
        assertNotEquals(textureColors("campfire[facing=north,lit=false,signal_fire=false,waterlogged=false]"),
                textureColors("campfire[facing=north,lit=true,signal_fire=false,waterlogged=false]"));
    }

    @Test
    public void dustIsRedAndBrightensWithItsPower() {
        Color off = new Color(textures.topTexture(block("redstone_wire[east=none,north=none,power=0,south=none,west=none]")).orElseThrow().averageColor());
        Color on = new Color(textures.topTexture(block("redstone_wire[east=none,north=none,power=15,south=none,west=none]")).orElseThrow().averageColor());

        assertEquals(off.toString(), 0, off.getGreen() + off.getBlue());
        assertTrue(off.toString(), off.getRed() > 0);
        assertTrue(on + " " + off, on.getRed() > 2 * off.getRed());
        assertTrue(on.toString(), on.getRed() > 3 * on.getGreen());
    }

    private static Set<Integer> textureColors(String block) {
        Set<Integer> colors = new TreeSet<>();
        textures.model(block(block)).orElseThrow().faces().forEach(face -> colors.add(face.texture().averageColor()));
        return colors;
    }

    private static final String STONE = "assets/minecraft/textures/block/stone.png";
    private static final String DIRT = "assets/minecraft/textures/block/dirt.png";

    private static byte[] png(int argb) throws IOException {
        var image = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        image.setRGB(0, 0, argb);
        var output = new ByteArrayOutputStream();
        ImageIO.write(image, "png", output);
        return output.toByteArray();
    }

    @Test
    public void primaryTopAndModelNeverFetchVanilla() throws IOException {
        var local = new BlockTextures(new StudioAssets(Map.of(STONE, png(0xff123456)), () -> {
            throw new AssertionError("A complete primary preview must not fetch Minecraft textures");
        }));
        var stone = block("stone");
        assertEquals(0x123456, local.topTexture(stone).orElseThrow().pixels()[0]);
        var faces = local.model(stone).orElseThrow().faces();
        assertEquals(6, faces.size());
        faces.forEach(face -> assertEquals(0x123456, face.texture().pixels()[0]));
    }

    @Test
    public void vanillaFetchesOnceWithoutReplacingPrimaryTextures() throws IOException {
        var calls = new AtomicInteger();
        byte[] dirt = png(0xff654321);
        var assets = new StudioAssets(Map.of(STONE, png(0xff123456)), () -> {
            calls.incrementAndGet();
            return Map.of(DIRT, dirt, STONE, png(0xff000000));
        });
        assertEquals(0xff123456, assets.readImage(STONE).getRGB(0, 0));
        assertEquals(0xff654321, assets.readImage(DIRT).getRGB(0, 0));
        assertNull(assets.readImage("assets/minecraft/textures/block/water_still.png"));
        assertEquals(1, calls.get());
        assertEquals(0xff123456, assets.readImage(STONE).getRGB(0, 0));
    }

    @Test
    public void unavailableVanillaDoesNotDisablePrimaryTexturesOrRetryEveryFace() throws IOException {
        var calls = new AtomicInteger();
        var assets = new StudioAssets(Map.of(STONE, png(0xff123456)), () -> {
            calls.incrementAndGet();
            throw new IOException("Offline");
        });
        assertNull(assets.readImage(DIRT));
        assertNull(assets.readImage(DIRT));
        assertEquals(1, calls.get());
        assertEquals(0xff123456, assets.readImage(STONE).getRGB(0, 0));
        assertThrows(IOException.class, () -> new StudioAssets(Map.of(), () -> { throw new IOException("Offline"); }));
    }

    @Test
    public void unlistedServerVersionKeepsLatestReleaseTextures() throws IOException {
        var textures = StudioAssets.vanilla("0.0-unlisted", CACHE);
        assertNotNull(textures.get(STONE));
    }

    @Test
    public void unknownServerVersionUsesLatestReleaseTextures() throws IOException {
        assertNotNull(StudioAssets.vanilla(null, CACHE).get(STONE));
    }

    private static NativeBlockState block(String key) {
        NativeBlockState state = mock(NativeBlockState.class);
        when(state.key()).thenReturn("minecraft:" + key);
        return state;
    }
}
