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
        return "{\"count\":[7,12],\"levels\":[1,2],\"loops\":0.5,\"spacing\":[6," + (10 + rng.nextInt(8)) + "],\"depth\":[20,26],\"cover\":" + DungeonSamples.COVER + ",\"lights\":1,"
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
