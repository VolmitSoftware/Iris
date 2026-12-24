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

package art.arcane.iris.generation.procedural;

import art.arcane.iris.generation.procedural.part.ProceduralTheme;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.object.ObjectAnchor;
import art.arcane.iris.testsupport.AtlasRegistries;
import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.ClassRule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.junit.Assert.assertTrue;

/** Every building the overworld pack ships, in all of its themes. */
public class PackBuildingsTest {
    /** The pack's buildings with their rooms, parts and themes, by their keys. */
    private static final String RESOURCE = "/procedural-buildings.json";
    private static final String RECIPES = "procedural/buildings/";
    private static final String THEMES = "snippet/procedural-theme/buildings/";
    /** People may live in a building up to the last of these. */
    private static final double[] DECAYS = {0, 0.1, 0.2};
    /** When whole, worn, and in ruins. */
    private static final double[] STAGES = {0, 0.3, 0.6};
    /** How deep the floor of a cellar lies at least, in half blocks. */
    private static final int CELLAR = -4;
    /** The fewest blocks of its sail that make a windmill. */
    private static final int LEAST_SAIL = 6;
    /** Fewer steps in a row are seats, eaves or a doorstep. */
    private static final int SHORTEST_FLIGHT = 3;

    @ClassRule
    public static final TemporaryFolder PACK = new TemporaryFolder();

    private static ProceduralFixture fixture;
    private static final Map<String, JsonElement> FILES = new TreeMap<>();

    @BeforeClass
    public static void bindPlatform() throws Exception {
        try (Reader reader = new InputStreamReader(PackBuildingsTest.class.getResourceAsStream(RESOURCE), StandardCharsets.UTF_8)) {
            JsonObject files = JsonParser.parseReader(reader).getAsJsonObject();
            for (Map.Entry<String, JsonElement> file : files.entrySet()) {
                Path path = PACK.getRoot().toPath().resolve(file.getKey() + ".json");
                Files.createDirectories(path.getParent());
                Files.writeString(path, file.getValue().toString());
                FILES.put(file.getKey(), file.getValue());
            }
        }
        Set<String> blocks = AtlasRegistries.read().values().stream().flatMap(Set::stream).collect(Collectors.toSet());
        fixture = ProceduralFixture.bind(PACK.getRoot().toPath(), new GameLikeBlocks(blocks));
    }

    @AfterClass
    public static void unbindPlatform() {
        ProceduralFixture.unbind();
    }

    @Test
    public void everyFlightOfStairsIsWalkedToTheTopWhilePeopleLiveThere() throws Exception {
        List<String> missed = new ArrayList<>();
        int climbed = 0;
        List<ProceduralTheme> themes = themes();
        for (String key : FILES.keySet()) {
            if (!key.startsWith(RECIPES)) {
                continue;
            }
            ProceduralVariants recipe = fixture.resolved(key.substring("procedural/".length()));
            for (int index = 0; index < themes.size(); index++) {
                Set<Long> steps = Set.of();
                for (double decay : DECAYS) {
                    IrisObject building = recipe.bake(new ProceduralInputs(Map.of(), themes.get(index), OptionalDouble.of(decay)), recipe.variantSeed(index)).orElseThrow();
                    ObjectAnchor entrance = building.getDetails().anchor(ObjectAnchor.ENTRANCE);
                    if (entrance == null) {
                        break;
                    }
                    BlockWalk walk = new BlockWalk(building).from(entrance);
                    steps = decay == 0 ? steps(walk, entrance) : steps;
                    climbed += steps.size();
                    Set<Long> reached = walk.reached().stream().filter(surface -> surface.height() % 2 == 0)
                            .map(surface -> from(entrance, surface.x(), surface.height() / 2 - 1, surface.z())).collect(Collectors.toSet());
                    for (long step : steps) {
                        if (!reached.contains(step)) {
                            missed.add(key + " " + themes.get(index).name() + " at " + decay + ": step " + BlockWalk.x(step) + " " + BlockWalk.y(step) + " " + BlockWalk.z(step)
                                    + " from the door, now " + column(walk, entrance, step));
                        }
                    }
                }
            }
        }
        assertTrue("Only " + climbed + " steps", climbed > 1500);
        assertTrue(missed.size() + " steps missed\n" + String.join("\n", missed), missed.isEmpty());
    }

    @Test
    public void whatHangsAndStandsHasAWholeBlockToHoldOnTo() throws Exception {
        assertNone(BlockWalk::unheld, STAGES);
    }

    @Test
    public void noWindowLooksAtAWall() throws Exception {
        assertNone(BlockWalk::blockedPanes, STAGES);
    }

    @Test
    public void noDoorIsBlocked() throws Exception {
        assertNone(BlockWalk::blockedDoors, STAGES);
    }

    @Test
    public void theWayFromTheDoorDownToACellarHolds() throws Exception {
        List<String> lost = new ArrayList<>();
        int cellars = 0;
        List<ProceduralTheme> themes = themes();
        for (Map.Entry<String, JsonElement> file : FILES.entrySet()) {
            if (!file.getKey().startsWith(RECIPES) || !file.getValue().toString().contains("\"basement\"")) {
                continue;
            }
            ProceduralVariants recipe = fixture.resolved(file.getKey().substring("procedural/".length()));
            for (int variant = 0; variant < recipe.variantCount(); variant++) {
                ProceduralTheme theme = themes.get(variant % themes.size());
                int whole = deepest(recipe, theme, 0, variant);
                if (whole > CELLAR) {
                    continue;
                }
                cellars++;
                for (double decay : new double[]{0.2, 0.35, 0.5, 0.7}) {
                    int worn = deepest(recipe, theme, decay, variant);
                    if (worn != whole) {
                        lost.add(file.getKey() + " " + variant + " " + theme.name() + " at " + decay + ": " + worn + " half blocks deep instead of " + whole);
                    }
                }
            }
        }
        assertTrue("Only " + cellars + " cellars", cellars > 10);
        assertTrue(lost.size() + " cellars\n" + String.join("\n", lost), lost.isEmpty());
    }

    /** How far down someone gets who walks in at the front door, in half blocks from the ground. */
    private static int deepest(ProceduralVariants recipe, ProceduralTheme theme, double decay, int variant) {
        IrisObject building = recipe.bake(new ProceduralInputs(Map.of(), theme, OptionalDouble.of(decay)), recipe.variantSeed(variant)).orElseThrow();
        BlockWalk walk = new BlockWalk(building).fromOutside(building.getDetails().anchor(ObjectAnchor.ENTRANCE));
        return walk.reached().stream().mapToInt(BlockWalk.Surface::height).min().orElse(0) - 2 * walk.groundY();
    }

    private static void assertNone(Function<BlockWalk, List<String>> flaws, double... decays) throws Exception {
        List<String> found = new ArrayList<>();
        List<ProceduralTheme> themes = themes();
        for (String key : FILES.keySet()) {
            if (!key.startsWith(RECIPES)) {
                continue;
            }
            ProceduralVariants recipe = fixture.resolved(key.substring("procedural/".length()));
            for (int index = 0; index < themes.size(); index++) {
                for (double decay : decays) {
                    String name = key + " " + themes.get(index).name() + " at " + decay + ": ";
                    recipe.bake(new ProceduralInputs(Map.of(), themes.get(index), OptionalDouble.of(decay)), recipe.variantSeed(index))
                            .ifPresent(building -> flaws.apply(new BlockWalk(building)).forEach(flaw -> found.add(name + flaw)));
                }
            }
        }
        assertTrue(found.size() + " flaws\n" + String.join("\n", found), found.isEmpty());
    }

    @Test
    public void aRuinedWindmillKeepsItsAxleAndSpars() throws Exception {
        List<String> bare = new ArrayList<>();
        ProceduralVariants recipe = fixture.resolved("buildings/windmill");
        for (ProceduralTheme theme : themes()) {
            for (int variant = 0; variant < 2 * recipe.variantCount(); variant++) {
                BlockWalk mill = new BlockWalk(recipe.bake(new ProceduralInputs(Map.of(), theme, OptionalDouble.of(0.5)), recipe.variantSeed(variant)).orElseThrow());
                Map<Integer, Integer> sails = new TreeMap<>();
                mill.blocks().forEach((position, state) -> {
                    if (BlockWalk.nameOf(state).endsWith("_fence") && BlockWalk.y(position) > mill.groundY() + 2) {
                        sails.merge(BlockWalk.z(position), 1, Integer::sum);
                    }
                });
                int spars = sails.values().stream().mapToInt(Integer::intValue).max().orElse(0);
                boolean axle = mill.blocks().values().stream().anyMatch(state -> state.startsWith("minecraft:stripped_spruce_log[axis=z"));
                if (!axle || spars < LEAST_SAIL) {
                    bare.add(theme.name() + " " + variant + " keeps " + spars + " blocks of its spars" + (axle ? "" : " and no axle"));
                }
            }
        }
        assertTrue(bare.size() + " mills\n" + String.join("\n", bare), bare.isEmpty());
    }

    /** The spot as seen from the entrance, as wear may move the middle of a building. */
    private static long from(ObjectAnchor entrance, int x, int y, int z) {
        return BlockWalk.key(x - entrance.position().getBlockX(), y - entrance.position().getBlockY(), z - entrance.position().getBlockZ());
    }

    /** What stands at a step and in the two blocks over it. */
    private static List<String> column(BlockWalk building, ObjectAnchor entrance, long step) {
        List<String> column = new ArrayList<>();
        for (int up = 0; up <= 2; up++) {
            column.add(building.blocks().getOrDefault(BlockWalk.key(BlockWalk.x(step) + entrance.position().getBlockX(),
                    BlockWalk.y(step) + entrance.position().getBlockY() + up, BlockWalk.z(step) + entrance.position().getBlockZ()), "air"));
        }
        return column;
    }

    /** The steps of every flight inside a building: stairs that climb one behind the other with room over them. */
    private static Set<Long> steps(BlockWalk building, ObjectAnchor entrance) {
        Set<Long> steps = new HashSet<>();
        for (long key : building.blocks().keySet()) {
            List<Long> flight = new ArrayList<>();
            for (long step = key; isStep(building, step, key); step = above(building, step)) {
                flight.add(from(entrance, BlockWalk.x(step), BlockWalk.y(step), BlockWalk.z(step)));
            }
            if (flight.size() >= SHORTEST_FLIGHT) {
                steps.addAll(flight);
            }
        }
        return steps;
    }

    private static boolean isStep(BlockWalk building, long key, long first) {
        String state = building.blocks().getOrDefault(key, "");
        return BlockWalk.nameOf(state).endsWith("_stairs") && state.contains("half=bottom") && building.isCleared(BlockWalk.key(BlockWalk.x(key), BlockWalk.y(key) + 1, BlockWalk.z(key)))
                && BlockWalk.facing(state).equals(BlockWalk.facing(building.blocks().get(first)));
    }

    /** The spot one up and one on in the direction a step climbs. */
    private static long above(BlockWalk building, long step) {
        String facing = BlockWalk.facing(building.blocks().get(step));
        BlockFace ahead = Arrays.stream(BlockFace.values()).filter(face -> face.key().equals(facing)).findFirst().orElseThrow();
        return BlockWalk.key(BlockWalk.x(step) + ahead.stepX(), BlockWalk.y(step) + 1, BlockWalk.z(step) + ahead.stepZ());
    }

    private static List<ProceduralTheme> themes() {
        Gson gson = fixture.data().getGson();
        return FILES.keySet().stream().filter(key -> key.startsWith(THEMES)).map(key -> gson.fromJson(FILES.get(key), ProceduralTheme.class)).toList();
    }
}
