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

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;

import static art.arcane.iris.structure.layout.DungeonSamples.FURNITURE;
import static art.arcane.iris.structure.layout.DungeonSamples.LOOT;
import static art.arcane.iris.structure.layout.DungeonSamples.dig;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** Dungeons with rooms that are walled up, at the end of corridors of every style, a third of them in rock full of caves. */
public class DungeonSecretTest {
    private static final long SEEDS = 120;
    private static final List<Dug> DUNGEONS = new ArrayList<>();

    @BeforeClass
    public static void readPack() {
        DungeonSamples.bind();
        for (long seed = 0; seed < SEEDS; seed++) {
            long caves = seed;
            SampleLand land = seed % 3 == 0 ? SampleLand.hills(seed) : SampleLand.flat();
            Dug dug = dig(hasCaves(seed) ? "caves" : "secrets", random(seed), land,
                    (x, y, z) -> hasCaves(caves) && y < land.ground(x, z) - 8 && PartNoise.patches(x, y, z, 6, caves) > 0.62D ? "" : null, seed, seed % 4 / 3D);
            if (dug != null) {
                DUNGEONS.add(dug);
            }
        }
        assertTrue("dungeons that fit " + DUNGEONS.size(), DUNGEONS.size() >= 0.9 * SEEDS);
    }

    private static boolean hasCaves(long seed) {
        return seed % 6 < 2;
    }

    @AfterClass
    public static void unbindPlatform() {
        DUNGEONS.clear();
        IrisPlatforms.unbind();
    }

    private static String room(RNG rng, DungeonRoomShape shape, String secret) {
        int size = 7 + rng.nextInt(7);
        String basin = rng.nextInt(3) > 0 ? "" : ",\"basin\":{\"depth\":[2,6]" + (rng.nextBoolean() ? ",\"fluid\":\"minecraft:water\"" : "") + "}";
        return "{\"shape\":\"" + shape + "\",\"width\":[" + size + "," + (size + 4) + "],\"length\":[" + size + "," + (size + 6) + "],\"height\":[4,8]" + basin + secret
                + (rng.nextInt(4) == 0 ? ",\"gallery\":true" : "") + (rng.nextInt(3) == 0 ? ",\"rough\":true" : "") + ",\"furniture\":[" + FURNITURE + "]}";
    }

    private static String random(long seed) {
        RNG rng = new RNG(seed * 6_329L + 11);
        List<String> rooms = new ArrayList<>();
        for (DungeonRoomShape shape : DungeonRoomShape.values()) {
            rooms.add(room(rng, shape, ""));
            rooms.add(room(rng, shape, ",\"secret\":" + (rng.nextBoolean() ? 1 : 0.5)));
        }
        List<String> corridors = new ArrayList<>();
        for (DungeonCorridorStyle style : DungeonCorridorStyle.values()) {
            corridors.add("{\"style\":\"" + style + "\",\"width\":" + (1 + rng.nextInt(5)) + ",\"height\":" + (3 + rng.nextInt(2)) + ",\"doors\":0.5}");
        }
        return "{\"count\":[8,13],\"levels\":[1,2],\"branches\":0.6,\"loops\":0.5,\"spacing\":[5,10],\"depth\":[16,24],\"cover\":" + DungeonSamples.COVER + ",\"lights\":1,\"entrance\":{\"way\":\"STAIRS\"},"
                + "\"corridors\":[" + String.join(",", corridors) + "],\"chambers\":[" + String.join(",", rooms) + "],\"endChamber\":" + room(rng, DungeonRoomShape.RECTANGLE, ",\"secret\":1")
                + ",\"contents\":[{\"area\":\"ROOMS\",\"furniture\":[" + LOOT + "]}]}";
    }

    private static void assertNone(Function<Dug, List<String>> flaws) {
        List<String> found = new ArrayList<>();
        DUNGEONS.forEach(dug -> found.addAll(flaws.apply(dug)));
        assertEquals(found.size() + " flaws:\n" + String.join("\n", found.subList(0, Math.min(25, found.size()))), 0, found.size());
    }

    private static List<DungeonRoom> secrets(Dug dug) {
        return dug.map().rooms().stream().filter(DungeonRoom::isSecret).toList();
    }

    @Test
    public void everythingElseIsReachedOnFoot() {
        assertNone(DungeonSamples::cutOff);
    }

    @Test
    public void nobodyWalksIntoASecretRoom() {
        assertNone(dug -> {
            Set<Spot> walked = dug.walked();
            return secrets(dug).stream().filter(room -> walked.stream().anyMatch(spot -> room.walls().contains(spot.x(), spot.z())
                    && spot.height() > 2 * room.floor() && spot.height() < 2 * (room.floor() + room.height()))).map(room -> dug.name() + ": one gets into " + room.box()).toList();
        });
    }

    @Test
    public void noGapLeadsIntoASecretRoom() {
        assertNone(dug -> {
            List<String> gaps = new ArrayList<>();
            for (DungeonRoom room : hasOpenRock(dug) ? List.<DungeonRoom>of() : secrets(dug)) {
                LayoutBounds inside = room.plan(dug.set()).inside();
                for (long at : air(dug, inside, room)) {
                    if (!room.box().columns().contains(DugWorld.x(at), DugWorld.z(at))) {
                        gaps.add(dug.name() + ": " + room.design().getShape() + " rough " + room.isRough() + " at " + room.box() + " opens at " + DugWorld.x(at) + "," + DugWorld.y(at) + "," + DugWorld.z(at));
                        break;
                    }
                }
            }
            return gaps;
        });
    }

    private static boolean hasOpenRock(Dug dug) {
        return dug.name().startsWith("caves");
    }

    /** The air of a room, and wherever it leads. */
    private static Set<Long> air(Dug dug, LayoutBounds inside, DungeonRoom room) {
        Set<Long> air = new HashSet<>();
        Deque<Long> next = new ArrayDeque<>();
        for (int[] column : DungeonSamples.columns(inside)) {
            long at = DugWorld.key(column[0], room.floor() + 2, column[1]);
            if (dug.world().isDug(column[0], room.floor() + 2, column[1]) && dug.world().written.get(at).isEmpty() && air.add(at)) {
                next.add(at);
            }
        }
        while (!next.isEmpty()) {
            long at = next.poll();
            for (int[] step : Excavation.AROUND) {
                long beside = DugWorld.key(DugWorld.x(at) + step[0], DugWorld.y(at) + step[1], DugWorld.z(at) + step[2]);
                if (dug.world().written.getOrDefault(beside, "rock").isEmpty() && air.add(beside)) {
                    next.add(beside);
                }
            }
        }
        return air;
    }

    @Test
    public void rubbleShowsWhereToDig() {
        assertNone(dug -> secrets(dug).stream().filter(room -> {
            int[] patch = DungeonSamples.patch(room);
            return !dug.world().material(patch[0], room.floor() + 1, patch[1]).endsWith("cobblestone") || !dug.world().material(patch[0], room.floor() + 2, patch[1]).endsWith("cobblestone");
        }).map(room -> dug.name() + ": no rubble before " + room.box()).toList());
    }

    @Test
    public void noFluidRunsOut() {
        assertNone(DungeonSamples::leaks);
    }

    @Test
    public void nothingHangsInTheAir() {
        assertNone(dug -> hasOpenRock(dug) ? List.of() : DungeonSamples.floating(dug));
    }

    @Test
    public void everythingStaysInReachWithRockAbove() {
        DUNGEONS.forEach(DungeonSamples::assertInReach);
    }

    @Test
    public void wallsOpenOnlyAtDoors() {
        DUNGEONS.stream().filter(dug -> dug.set().decay == 0).forEach(dug -> dug.map().rooms().forEach(room -> DungeonSamples.assertOpensOnlyAtDoors(dug, room)));
    }

    @Test
    public void onlyRoomsThatLeadNowhereAreSecret() {
        int hidden = 0;
        int open = 0;
        for (Dug dug : DUNGEONS) {
            for (DungeonRoom room : dug.map().rooms()) {
                double chance = room.isEnd() ? 0 : room.design().getSecret();
                List<DungeonLink> links = dug.map().links().stream().filter(link -> link.from() == room || link.to() == room).toList();
                assertFalse(dug.name() + " end " + room.box(), room.isEnd() && room.isSecret());
                assertFalse(dug.name() + " " + room.box(), room.isSecret() && (chance == 0 || links.size() != 1 || links.getFirst().kind() != Kind.WAY || links.getFirst().to() != room));
                assertTrue(dug.name() + " always walled up " + room.box(), chance < 1 || room.isSecret());
                hidden += room.isSecret() ? 1 : 0;
                open += chance == 0.5 && !room.isSecret() ? 1 : 0;
            }
        }
        assertTrue("secret rooms " + hidden + ", left open " + open, hidden > 150 && open > 50);
    }

    @Test
    public void whoDigsThroughTheRubbleGetsIn() {
        for (long seed = 0; seed < 12; seed++) {
            Dug dug = dig("dug through", random(seed), SampleLand.flat(), seed, seed % 3 / 2D);
            for (DungeonRoom room : secrets(dug)) {
                int[] patch = DungeonSamples.patch(room);
                dug.world().dig(patch[0], room.floor() + 1, patch[1]);
                dug.world().dig(patch[0], room.floor() + 2, patch[1]);
                assertFalse(DungeonSamples.isWalledUp(dug, room));
            }
            assertEquals(List.of(), DungeonSamples.cutOff(dug));
        }
    }
}
