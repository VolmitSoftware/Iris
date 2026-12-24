/*
 * Iris is a World Generator for Minecraft Servers
 * Copyright (c) 2026 Arcane Arts (Volmit Software)
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package art.arcane.iris.probe;

import art.arcane.iris.generation.procedural.ProceduralInputs;
import art.arcane.iris.generation.procedural.ProceduralVariants;
import art.arcane.iris.generation.runtime.PreservationRegistry;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.loading.ObjectResourceLoader;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.spi.IrisServices;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.testsupport.PlatformLeakGuard;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.ClassRule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.TreeSet;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * Bakes buildings out of many block families and checks every state against the game's registries, read from the file
 * that {@code -Diris.studio.registries} names. Gradle passes it.
 */
public final class BuildingStatesProbeTest {
    private static final String REGISTRIES = "iris.studio.registries";
    private static final List<List<String>> FAMILIES = List.of(
            List.of("stone_bricks", "oak_planks", "oak_log", "deepslate_tiles"), List.of("sandstone", "birch_planks", "stripped_birch_log", "cut_sandstone"),
            List.of("bricks", "polished_andesite", "stone_bricks", "dark_oak_planks"), List.of("cut_copper", "quartz_block", "quartz_pillar", "prismarine"),
            List.of("bamboo_planks", "bamboo_block", "stripped_bamboo_block", "bamboo_mosaic"), List.of("nether_bricks", "crimson_planks", "crimson_stem", "blackstone"),
            List.of("white_terracotta", "gray_concrete", "polished_deepslate", "purpur_block"), List.of("mud_bricks", "cherry_planks", "cherry_log", "red_nether_bricks"));
    private static final List<String> FOOTPRINTS = List.of("RECTANGLE", "L", "T", "U", "COURTYARD", "ROUND", "OCTAGON");
    private static final List<String> ROOFS = List.of("GABLE", "HIP", "GAMBREL", "FLAT", "SHED", "CONE", "DOME");
    private static final List<String> FRAMES = List.of("NONE", "TIMBER", "CORNERS", "QUOINS", "PILASTERS", "BUTTRESSES", "COURSES");
    private static final List<String> SHAPES = List.of("SQUARE", "ARCHED", "POINTED", "ROUND");

    /** A house of tall storeys that is too narrow for stairs, so it has ladders. */
    private static final int NARROW = 8;

    @ClassRule
    public static final PlatformLeakGuard LEAK_GUARD = PlatformLeakGuard.clean();
    @ClassRule
    public static final TemporaryFolder PACK = new TemporaryFolder();

    private static BlockTable game;

    @BeforeClass
    public static void bindPlatform() throws Exception {
        String registries = System.getProperty(REGISTRIES);
        assertNotNull("Set -D" + REGISTRIES + ", or run it with ./gradlew :probe:test", registries);
        game = BlockTable.read(Path.of(registries));
        StubPlatform.bindGenerationStateHandlers();
        StubPlatform.blocks(game);
        IrisPlatforms.bind(new StubPlatform(PACK.newFolder("platform")));
        IrisServices.register(PreservationRegistry.class, new InertPreservation());
    }

    @AfterClass
    public static void unbindPlatform() {
        StubPlatform.blocks(null);
        IrisServices.remove(PreservationRegistry.class);
        IrisPlatforms.unbind();
    }

    @Test
    public void everyBlockOfABuildingIsAStateTheGameHas() throws Exception {
        Path pack = PACK.newFolder("pack").toPath();
        Files.createDirectories(pack.resolve("procedural"));
        for (int index = 0; index < FAMILIES.size() * 3; index++) {
            Files.writeString(pack.resolve("procedural/house" + index + ".json"), recipe(index));
        }
        IrisData data = IrisData.get(pack.toFile());
        TreeSet<String> wrong = new TreeSet<>();
        TreeSet<String> used = new TreeSet<>();
        for (int index = 0; index < FAMILIES.size() * 3; index++) {
            ProceduralVariants variants = ((ObjectResourceLoader) data.getObjectLoader()).procedural().variants("procedural/house" + index).orElseThrow();
            for (double decay : new double[]{0, 0.2, 0.5}) {
                IrisObject building = variants.bake(new ProceduralInputs(Map.of(), null, OptionalDouble.of(decay)), 1).orElseThrow();
                building.getBlocks().forEach((position, state) -> check(state, used, wrong));
            }
        }

        assertEquals("", String.join("\n", wrong));
        for (String form : List.of("_stairs", "_slab", "_fence", "_wall", "_pane", "_door", "_trapdoor", "_bed", "ladder")) {
            assertTrue("no " + form + " among " + used, used.stream().anyMatch(name -> name.endsWith(form)));
        }
    }

    private static void check(NativeBlockState state, TreeSet<String> used, TreeSet<String> wrong) {
        String key = state.key();
        int bracket = key.indexOf('[');
        String name = bracket < 0 ? key : key.substring(0, bracket);
        used.add(name);
        if (!game.has(name)) {
            wrong.add("no block " + name);
            return;
        }
        TreeSet<String> missing = new TreeSet<>(game.defaults(name).keySet());
        for (String property : bracket < 0 ? new String[0] : key.substring(bracket + 1, key.length() - 1).split(",")) {
            String[] parts = property.split("=");
            missing.remove(parts[0]);
            if (!game.accepts(name, parts[0], parts[1])) {
                wrong.add(name + " has no " + property);
            }
        }
        if (!missing.isEmpty()) {
            wrong.add(name + " does not say " + missing);
        }
    }

    private static String recipe(int index) {
        List<String> family = FAMILIES.get(index % FAMILIES.size());
        return "{\"variants\":1,\"seed\":" + index + ",\"wear\":{\"overgrowth\":[]},\"materials\":[" + material("wall", family.get(0)) + "," + material("trim", family.get(1)) + ","
                + material("frame", family.get(2)) + "," + material("roof", family.get(3)) + "," + material("furniture", family.get(1)) + "],\"parts\":[{\"building\":{"
                + "\"width\":" + (index == NARROW ? 5 : 11 + index % 7) + ",\"depth\":" + (index == NARROW ? 5 : 11 + index % 9) + ",\"footprints\":[\"" + FOOTPRINTS.get(index % FOOTPRINTS.size())
                + "\"],\"storeys\":" + (1 + index % 3) + ",\"storeyHeight\":" + (index == NARROW ? 8 : 5) + ",\"basement\":" + index % 2 + ",\"raised\":1,\"jetty\":" + index / 2 % 2 + ",\"frames\":[\"" + FRAMES.get(index % FRAMES.size())
                + "\"],\"taper\":" + index % 2 + ",\"crown\":" + index / 2 % 2 + ",\"turret\":" + index / 3 % 2 + ",\"leanTo\":" + index / 2 % 2
                + ",\"lean\":" + index / 3 % 2 + ",\"foot\":" + index % 3 + ",\"skirt\":" + index / 5 % 2 + ",\"oriels\":" + index / 2 % 2 + ",\"galleries\":" + index / 7 % 2 + ",\"mixedWindows\":" + (index % 4 == 3)
                + ",\"slantedWindows\":1,\"attic\":" + index % 2 + ",\"chimneys\":[{\"width\":" + (1 + index % 3) + ",\"crooked\":" + (index % 2 == 1) + ",\"pots\":" + (index % 3 == 1) + "}]"
                + ",\"roofs\":[{\"shape\":\"" + ROOFS.get(index % ROOFS.size()) + "\",\"battlements\":true}],\"wingRoofs\":[{\"shape\":\"CONE\"}]"
                + ",\"balcony\":1,\"dormers\":1,\"beamEnds\":true,\"windows\":[{\"shutters\":1,\"boxes\":1,\"width\":" + (1 + index % 3) + ",\"height\":3,\"shape\":\"" + SHAPES.get(index % SHAPES.size()) + "\"}],\"doors\":[{\"width\":" + (1 + index % 3) + ",\"shape\":\"" + SHAPES.get(index / 3 % SHAPES.size())
                + "\",\"porch\":\"" + List.of("PORCH", "CANOPY", "NONE").get(index / 3 % 3) + "\"}],\"rooms\":[{\"hearth\":true,\"furniture\":["
                + "{\"at\":\"WALL\",\"count\":2,\"blocks\":[{\"fixture\":{\"block\":\"minecraft:red_bed\"}}]},{\"at\":\"CORNER\",\"blocks\":[{\"fixture\":{\"block\":\"minecraft:chest\"}}]},"
                + "{\"at\":\"MIDDLE\",\"blocks\":[{\"form\":\"FENCE\"},{\"up\":1,\"form\":\"PRESSURE_PLATE\"},{\"out\":-1,\"form\":\"STAIRS\"}]},"
                + "{\"at\":\"CEILING\",\"blocks\":[{\"role\":\"light\"}]}]}]}}]}";
    }

    private static String material(String role, String block) {
        return "{\"role\":\"" + role + "\",\"block\":\"minecraft:" + block + "\"}";
    }
}
