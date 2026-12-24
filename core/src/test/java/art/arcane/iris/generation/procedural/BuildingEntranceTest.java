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

import art.arcane.iris.generation.procedural.built.BuildingFootprint;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.object.ObjectAnchor;
import art.arcane.volmlib.util.math.RNG;
import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** Roads end at a building's entrance: it lies on open ground, straight in front of the door, whichever way the building is turned. */
public class BuildingEntranceTest {
    private static final int SIZES = 20;
    /** Steps to a raised floor, a porch, the wall and the first block of the floor. */
    private static final int LONGEST_WAY_IN = 7;

    private static ProceduralFixture fixture;

    @BeforeClass
    public static void bindPlatform() throws Exception {
        fixture = ProceduralFixture.bind();
    }

    @AfterClass
    public static void unbindPlatform() {
        ProceduralFixture.unbind();
    }

    @Test
    public void theEntranceLiesOnOpenGroundStraightInFrontOfTheDoor() {
        List<String> failures = new ArrayList<>();
        for (BuildingFootprint footprint : BuildingFootprint.values()) {
            for (int size = 0; size < SIZES; size++) {
                long seed = 5000L + footprint.ordinal() * 1000L + size;
                RNG rng = new RNG(seed * 31 + 7);
                String recipe = BuildingWalkTest.recipe(footprint, 9 + rng.i(17), 9 + rng.i(17), seed).replace("\"raised\":0", "\"raised\":" + size % 2);
                for (int turn = 0; turn < 360; turn += 90) {
                    IrisObject building = fixture.written(recipe.replace("{\"building\":", "{\"turn\":" + turn + ",\"building\":"))
                            .bake(ProceduralInputs.NONE, 1).orElseThrow();
                    String wrong = wrongWith(building, BlockFace.SOUTH.turned(turn / 90));
                    if (wrong != null) {
                        failures.add(footprint + " seed " + seed + " turned " + turn + ": " + wrong);
                    }
                }
            }
        }
        assertTrue(failures.size() + " entrances\n" + String.join("\n", failures), failures.isEmpty());
    }

    private static String wrongWith(IrisObject building, BlockFace front) {
        assertEquals(1, building.getDetails().anchors().stream().filter(anchor -> anchor.name().equals(ObjectAnchor.ENTRANCE)).count());
        ObjectAnchor entrance = building.getDetails().anchor(ObjectAnchor.ENTRANCE);
        BlockWalk walk = new BlockWalk(building).from(entrance);
        int x = entrance.position().getBlockX();
        int z = entrance.position().getBlockZ();
        if (entrance.facing() != front) {
            return "faces " + entrance.facing();
        }
        if (entrance.position().getBlockY() != walk.groundY()) {
            return "is not on the ground";
        }
        for (int out = 0; Math.abs(x + front.stepX() * out) <= building.getW() && Math.abs(z + front.stepZ() * out) <= building.getD(); out++) {
            for (int up = 0; up < 2; up++) {
                String inTheWay = walk.name(x + front.stepX() * out, walk.groundY() + up, z + front.stepZ() * out);
                if (!inTheWay.isEmpty()) {
                    return inTheWay + " " + out + " in front of it and " + up + " up";
                }
            }
        }
        Set<Long> reached = walk.reached().stream().map(surface -> BlockWalk.key(surface.x(), 0, surface.z())).collect(Collectors.toSet());
        for (int in = 1; in <= LONGEST_WAY_IN; in++) {
            int stepX = x - front.stepX() * in;
            int stepZ = z - front.stepZ() * in;
            if (!reached.contains(BlockWalk.key(stepX, 0, stepZ))) {
                return "no way on after " + in + " blocks";
            }
            if (walk.isRoom(stepX, stepZ)) {
                return null;
            }
        }
        return "no room behind the door";
    }
}
