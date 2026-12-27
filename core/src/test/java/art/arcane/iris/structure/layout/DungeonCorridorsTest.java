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
package art.arcane.iris.structure.layout;

import art.arcane.iris.generation.procedural.part.PartNoise;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.structure.layout.DungeonLink.Kind;
import art.arcane.iris.structure.layout.DungeonSamples.Dug;
import art.arcane.iris.structure.layout.DugWorld.Spot;
import art.arcane.volmlib.util.math.RNG;
import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Function;

import static art.arcane.iris.structure.layout.DungeonSamples.FURNITURE;
import static art.arcane.iris.structure.layout.DungeonSamples.LOOT;
import static art.arcane.iris.structure.layout.DungeonSamples.dig;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** Dungeons with corridors of every style, width and height side by side, half of them in rock full of caves. */
public class DungeonCorridorsTest {
    private static final long SEEDS = 120;
    private static final long BIG = 24;
    private static final String PLANS = """
            77b29fe0 bf059710 364e8b0f 1e04dffb 7210c5f6 31186d29 b40457b8 a9632365 7b0eabaa 14881f5d fd13c354 97ebfe0f 7ec1a2c5 80c60bf5 434b5e0e 365c2d25
            84ea3ce9 2b4181b3 e5507067 a178565b 7b5f233c 6de0f44d 9e73f52c e67a291a e913af3d 2eb68938 2b9411c7 80a01710 73416d84 f0eaf253 98566074 d2e3d4f6
            2a8c0fa3 15f403a8 b4158166 f7d8e696 e9262ce0 d1fc513b a3cb4251 4f763466 f4ec2477 1b2a0d96 7aee9343 52a2f250 3d40efb5 28f7c8cf 057251e0 3e4808a5
            0c693208 aa205a94 bc31afbe 6948272f 5b88a7e1 fe505d77 20ada519 7bc4004c cccbf2aa 56d425c0 1c3c1c31 8f1d92d7 738b87ae 4ffbadcd 02d19eee 1b5f81c8
            cea65b9e b5c95454 71968059 5808794a 7087ef1c d6475c2d fd185003 86bbfafb c0c5067d ecb9a32f 61e2e5cc 5347df1f 68d4f5f5 9d6b9794 508faba9 ee7e1acf
            7d90be8c 096ef031 2d2bee1d 1b52e65e 7dd49c94 700d60fa d71862a3 70882007 9a262feb 7533ed61 dff75efb 696ca78a 619ccb87 b020c25a 1fbf0256 90c106c7
            22bb614e cbc60162 b5aea26b 019fbaed b75b3a47 b89b2aee 4c16cb93 79b902f7 46bddacb 45d28063 6900ea8e 22e893ac e3570fca a4051c3f c6061e67 8b987eba
            4ccd304e 6c467244 af71ef20 84fd36f7 51270ece ba0dacd2 3f39e7cf fc45985b 98d6cff5 1569ac64 1486f1f8 3217f704 8c1eaa27 7acb422b cabcbd45 d29f249e
            d6375187 3110228e cf56e8a7 f23c7e28 7275bc4d 1eb9d727 fdbfd5ec bcf3a7a6 0d09d428 a9ca5f6d 5fa8fb43 97cb074c b64826e9 none bef82cbd 753df6fd""";
    private static final List<Dug> DUNGEONS = new ArrayList<>();

    @BeforeClass
    public static void readPack() {
        DungeonSamples.bind();
        int fits = 0;
        for (long seed = 0; seed < SEEDS; seed++) {
            long caves = seed;
            SampleLand land = seed % 3 == 0 ? SampleLand.hills(seed) : SampleLand.flat();
            Dug dug = dig(hasCaves(seed) ? "caves" : "corridors", random(seed), land,
                    (x, y, z) -> hasCaves(caves) && y < land.ground(x, z) - 8 && PartNoise.patches(x, y, z, 6, caves) > 0.62D ? "" : null, seed, seed % 4 / 3D);
            if (dug != null) {
                DUNGEONS.add(dug);
                fits++;
            }
        }
        assertTrue("dungeons that fit " + fits, fits >= 0.9 * SEEDS);
    }

    private static boolean hasCaves(long seed) {
        return seed % 8 < 4;
    }

    @AfterClass
    public static void unbindPlatform() {
        DUNGEONS.clear();
        IrisPlatforms.unbind();
    }

    private static String random(long seed) {
        return random(seed, "[7,12]", "0.5");
    }

    private static String random(long seed, String count, String loops) {
        RNG rng = new RNG(seed * 5_477L + 3);
        List<String> corridors = new ArrayList<>();
        for (DungeonCorridorStyle style : DungeonCorridorStyle.values()) {
            int width = 1 + rng.nextInt(5);
            int height = 3 + rng.nextInt(3);
            String fluid = style == DungeonCorridorStyle.CHASM && rng.nextInt(3) == 0 || style == DungeonCorridorStyle.CANAL && rng.nextBoolean()
                    ? ",\"fluid\":\"minecraft:" + (rng.nextBoolean() ? "water" : "lava") + "\"" : "";
            corridors.add("{\"style\":\"" + style + "\",\"weight\":" + (1 + rng.nextInt(4)) + ",\"width\":[" + width + "," + (width + rng.nextInt(3)) + "],\"height\":[" + height + "," + (height + 2)
                    + "],\"supports\":" + rng.nextInt(6) + ",\"doors\":" + rng.nextDouble() + ",\"rails\":" + rng.nextDouble() + ",\"wander\":" + (rng.nextBoolean() ? rng.nextDouble() : 0) + fluid + "}");
        }
        return "{\"count\":" + count + ",\"levels\":[1,2],\"loops\":" + loops + ",\"spacing\":[6," + (10 + rng.nextInt(8)) + "],\"depth\":[20,26],\"cover\":" + DungeonSamples.COVER + ",\"lights\":1,"
                + "\"entrance\":{\"way\":\"" + (rng.nextBoolean() ? "STAIRS" : "SHAFT") + "\"},\"corridors\":[" + String.join(",", corridors) + "],"
                + "\"chambers\":[{\"width\":[9,13],\"length\":[9,13],\"height\":[5,7]},{\"shape\":\"CAVERN\",\"width\":15,\"length\":15,\"height\":7}],"
                + "\"endChamber\":{\"width\":13,\"length\":15,\"height\":7},\"contents\":[{\"area\":\"CORRIDORS\",\"furniture\":[" + FURNITURE + "," + LOOT + "]}]}";
    }

    private static void assertNone(Function<Dug, List<String>> flaws) {
        List<String> found = new ArrayList<>();
        DUNGEONS.forEach(dug -> found.addAll(flaws.apply(dug)));
        assertEquals(found.size() + " flaws:\n" + String.join("\n", found.subList(0, Math.min(25, found.size()))), 0, found.size());
    }

    private static List<DungeonLink> corridors(DungeonCorridorStyle style) {
        return DUNGEONS.stream().flatMap(dug -> dug.map().links().stream()).filter(link -> link.kind() != Kind.ENTRANCE && link.corridor().style() == style).toList();
    }

    /** Planning may get faster, but a seed keeps its rooms, its doors and every step of its corridors. */
    @Test
    public void aSeedKeepsItsDungeon() {
        List<String> plans = new ArrayList<>(DUNGEONS.stream().map(dug -> digest(dug.map())).toList());
        for (long seed = 0; seed < BIG; seed++) {
            LayoutPlan plan = DungeonSamples.layout(random(seed, "40", "0.9")).plan(DungeonSamples.context(new HollowRock(SampleLand.foothills(seed), seed), seed, 0, 110));
            plans.add(plan == null ? "none" : digest(((DungeonDrawing) plan.drawing()).map()));
        }
        assertEquals(List.of(PLANS.split("\\s")), plans);
    }

    private static String digest(DungeonMap map) {
        StringBuilder all = new StringBuilder();
        map.rooms().forEach(room -> all.append(room.box()).append(room.floor()).append(room.doors().keySet().stream().map(RoomDoor::toString).sorted().toList()));
        map.links().forEach(link -> all.append(link.kind()).append(link.steps()).append(link.boxes()));
        return String.format("%08x", all.toString().hashCode());
    }

    /** Land with caves in it that a corridor has to go around. */
    private record HollowRock(SampleLand land, long seed) implements LayoutTerrain {
        private static final int CELL = 40;

        @Override
        public int ground(int x, int z) {
            return land.ground(x, z);
        }

        @Override
        public int waterSurface(int x, int z) {
            return land.waterSurface(x, z);
        }

        @Override
        public int minY() {
            return land.minY();
        }

        @Override
        public int maxY() {
            return land.maxY();
        }

        @Override
        public boolean isTaken(LayoutBounds columns, int minY, int maxY) {
            for (int x = Math.floorDiv(columns.minX(), CELL) - 1; x <= Math.floorDiv(columns.maxX(), CELL) + 1; x++) {
                for (int z = Math.floorDiv(columns.minZ(), CELL) - 1; z <= Math.floorDiv(columns.maxZ(), CELL) + 1; z++) {
                    RNG rng = new RNG(seed + x * 7_919L + z * 104_729L);
                    int middleX = x * CELL + rng.nextInt(CELL);
                    int middleZ = z * CELL + rng.nextInt(CELL);
                    int reach = 4 + rng.nextInt(8);
                    if (rng.nextInt(3) == 0 && columns.intersects(new LayoutBounds(middleX - reach, middleZ - reach, middleX + reach, middleZ + reach), 0)) {
                        return true;
                    }
                }
            }
            return false;
        }
    }

    @Test
    public void everyRoomIsReachedOnFoot() {
        assertNone(DungeonSamples::cutOff);
    }

    @Test
    public void noFluidRunsOut() {
        assertNone(DungeonSamples::leaks);
        assertTrue("there are fluids", DUNGEONS.stream().anyMatch(dug -> dug.world().written.values().stream().anyMatch(DungeonSamples::isFluid)));
    }

    @Test
    public void nothingHangsInTheAir() {
        assertNone(dug -> dug.name().startsWith("corridors") ? DungeonSamples.floating(dug) : List.of());
    }

    @Test
    public void everythingStaysInReachWithRockAbove() {
        DUNGEONS.forEach(DungeonSamples::assertInReach);
    }

    @Test
    public void everyStyleIsDugInManyWidthsAndHeights() {
        for (DungeonCorridorStyle style : DungeonCorridorStyle.values()) {
            assertTrue(style + " is dug " + corridors(style).size() + " times", corridors(style).size() > 40);
            assertTrue(style + " widths", corridors(style).stream().map(link -> link.spread().width()).distinct().count() >= 4);
            assertTrue(style + " heights", corridors(style).stream().map(DungeonLink::height).distinct().count() >= 4);
        }
        int clefts = (int) corridors(DungeonCorridorStyle.CHASM).stream().filter(link -> link.chasm() != null).count();
        assertTrue("clefts " + clefts, clefts > 25);
    }

    @Test
    public void whoFallsIntoACleftClimbsOut() {
        assertNone(dug -> {
            Set<Spot> walked = dug.walked();
            List<String> stuck = new ArrayList<>();
            for (DungeonLink link : dug.map().links()) {
                Chasm chasm = link.chasm();
                if (chasm == null || link.corridor().design().getFluid() != null) {
                    continue;
                }
                int height = 2 * (chasm.floor() - chasm.depth()) + 2;
                int floor = 0;
                int reached = 0;
                for (int[] column : DungeonSamples.columns(chasm.box().columns())) {
                    if (dug.world().isDug(column[0], height / 2, column[1]) && dug.world().isStandable(column[0], height, column[1])) {
                        floor++;
                        reached += walked.contains(new Spot(column[0], height, column[1])) ? 1 : 0;
                    }
                }
                if (floor < 30 || reached < 0.9 * floor) {
                    stuck.add(dug.name() + ": " + reached + " of " + floor + " at the bottom of the cleft at " + chasm.box());
                }
            }
            return stuck;
        });
    }

    @Test
    public void corridorsThatStrayStillArrive() {
        int bent = 0;
        for (long seed = 0; seed < 40; seed++) {
            Dug dug = dig("wander", "{\"count\":8,\"loops\":0.5,\"spacing\":[10,18],\"depth\":20,\"corridors\":[{\"style\":\"BURROW\",\"width\":[2,4],\"height\":3,\"wander\":1}],"
                    + "\"chambers\":[{\"shape\":\"CAVERN\",\"width\":13,\"length\":13,\"height\":6}],\"endChamber\":{\"width\":11,\"length\":11,\"height\":6}}", SampleLand.flat(), seed, 0);
            assertEquals(List.of(), DungeonSamples.cutOff(dug));
            bent += (int) dug.map().links().stream().filter(DungeonLink::isFlat).filter(link -> link.steps().stream().map(link.steps().getFirst().ahead().stepX() == 0
                    ? DungeonLink.Step::x : DungeonLink.Step::z).distinct().count() > 2).count();
        }
        assertTrue("corridors that stray " + bent, bent > 100);
    }
}
