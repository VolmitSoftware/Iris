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

import art.arcane.iris.generation.geometry.IrisBlockVector;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.object.ObjectAnchor;
import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.stream.IntStream;

import static org.junit.Assert.assertTrue;

/** Walks through buildings of the shapes and sizes the Overworld ships, to everything people use in them. */
public class BuildingReachTest {
    private static final int VARIANTS = 10;
    /** The most decay people still live at. */
    private static final double LIVED_IN = 0.2;
    private static final String WEAR = "\"wear\":{\"rubble\":0.6,\"overgrowth\":[{\"at\":\"ABOVE\",\"chance\":0.6,\"block\":\"minecraft:drift_block\",\"on\":[\"floor\"]}]}";
    private static final int HOUSES = 200;
    /** Everything that can stand out from the walls beside a front door: boxes, shutters, chimneys, porches, columns and additions. */
    private static final String OUTSIDE = """
            "windows":[{"width":[1,2],"height":[2,3],"shutters":0.7,"boxes":0.7}],"doors":[{"porch":"NONE"},{"porch":"CANOPY"},{"porch":"PORCH"},{"width":2,"porch":"PORCH"},{"width":2}],
            "frames":["TIMBER","PILASTERS","BUTTRESSES","QUOINS"],"footprints":["L","T","U"],"raised":[0,2],"leanTo":0.5,"turret":0.3,"rooms":[{"hearth":true}]""";
    private static final String ROOMS = """
            "rooms":[{"least":1,"most":1,"hearth":true,"weight":4,"furniture":[
               {"at":"WALL","blocks":[{"fixture":{"block":"minecraft:lectern"}}]},{"at":"WALL","blocks":[{"fixture":{"block":"minecraft:red_bed"}}]},
               {"at":"MIDDLE","count":2,"blocks":[{"form":"FENCE"},{"up":1,"form":"PRESSURE_PLATE"},{"out":-1,"form":"STAIRS"},{"out":1,"turn":180,"form":"STAIRS"}]},
               {"at":"CORNER","blocks":[{"fixture":{"block":"minecraft:barrel","loot":["house"]}}]},{"at":"WALL","row":[1,3],"count":4,"blocks":[{"fixture":{"block":"minecraft:bookshelf"}}]}]},
              {"weight":3,"entrance":false,"furniture":[{"at":"WALL","count":2,"blocks":[{"fixture":{"block":"minecraft:red_bed"}}]},
               {"at":"CORNER","blocks":[{"fixture":{"block":"minecraft:barrel","loot":["house"]}}]},{"at":"WALL","row":[1,3],"count":2,"blocks":[{"fixture":{"block":"minecraft:bookshelf"}}]}]},
              {"furniture":[{"at":"FAR_WALL","blocks":[{"fixture":{"block":"minecraft:lectern"}}]},{"at":"WALL","row":[1,3],"count":4,"blocks":[{"form":"FULL"}]}]}]""";

    private record Shape(String name, String building) {
    }

    private static final List<Shape> SHAPES = List.of(
            new Shape("cottage", "\"width\":[9,14],\"depth\":[9,14],\"footprints\":[\"RECTANGLE\",\"L\",\"T\",\"U\"],\"storeys\":[1,2],\"raised\":[0,1],\"jetty\":[0,1],\"bay\":3"),
            new Shape("townhouse", "\"width\":[9,13],\"depth\":[11,16],\"footprints\":[\"RECTANGLE\",\"L\",\"T\"],\"storeys\":[2,3],\"storeyHeight\":[4,5],\"jetty\":[0,1],\"bay\":[3,4],\"basement\":0.5,\"balcony\":0.5,\"turret\":0.25"),
            new Shape("farmhouse", "\"width\":[13,19],\"depth\":[11,16],\"footprints\":[\"L\",\"RECTANGLE\",\"T\",\"U\"],\"storeys\":[1,2],\"bay\":[3,4]"),
            new Shape("smithy", "\"width\":[11,16],\"depth\":[11,16],\"footprints\":[\"RECTANGLE\",\"L\",\"T\"],\"storeys\":[1,2],\"storeyHeight\":[4,5],\"bay\":[3,4],\"roomSize\":[28,40]"),
            new Shape("inn", "\"width\":[17,25],\"depth\":[15,23],\"footprints\":[\"L\",\"U\",\"T\",\"RECTANGLE\",\"COURTYARD\"],\"storeys\":[2,3],\"storeyHeight\":[4,5],\"jetty\":[0,1],\"bay\":[3,4],\"basement\":0.9,\"balcony\":0.7,\"roomSize\":22"),
            new Shape("library", "\"width\":[13,19],\"depth\":[13,19],\"footprints\":[\"RECTANGLE\",\"OCTAGON\",\"T\",\"COURTYARD\"],\"storeys\":[2,3],\"storeyHeight\":[5,6],\"bay\":[3,4],\"turret\":0.4,\"roomSize\":[40,70]"),
            new Shape("watchtower", "\"width\":[9,13],\"depth\":[9,13],\"footprints\":[\"ROUND\",\"RECTANGLE\",\"OCTAGON\"],\"storeys\":[3,6],\"storeyHeight\":[4,5],\"taper\":[0,0.5],\"crown\":[0,1],\"turret\":0.3,\"bay\":[3,5],\"basement\":0.4"),
            new Shape("keep", "\"width\":[17,27],\"depth\":[17,27],\"footprints\":[\"RECTANGLE\",\"COURTYARD\",\"U\",\"T\"],\"storeys\":[3,4],\"storeyHeight\":[5,6],\"raised\":[1,2],\"bay\":[3,5],\"basement\":0.9,\"balcony\":0.4,\"roomSize\":[45,60]"),
            new Shape("barracks", "\"width\":[17,25],\"depth\":[11,17],\"footprints\":[\"RECTANGLE\",\"L\",\"U\"],\"storeys\":[1,2],\"storeyHeight\":[4,5],\"bay\":[3,4],\"roomSize\":[36,50]"),
            new Shape("dormitory", "\"width\":[17,25],\"depth\":[11,15],\"footprints\":[\"RECTANGLE\",\"L\",\"U\"],\"storeys\":2,\"storeyHeight\":[4,5],\"bay\":3,\"roomSize\":[14,40]"));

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
    public void everyBedWorkstationAndLootContainerCanBeWalkedTo() {
        List<String> missed = new ArrayList<>();
        int beds = 0;
        for (Shape shape : SHAPES) {
            ProceduralVariants variants = furnished(shape, ROOMS);
            for (int variant = 0; variant < VARIANTS; variant++) {
                BlockWalk walk = walk(variants, variant);
                beds += beds(walk);
                for (String block : walk.outOfReach()) {
                    missed.add(shape.name() + " #" + variant + ": " + block);
                }
            }
        }
        assertTrue("Only " + beds + " beds", beds > SHAPES.size() * VARIANTS);
        assertTrue(missed.size() + " out of reach\n" + String.join("\n", missed), missed.isEmpty());
    }

    @Test
    public void bedsStayInReachWhilePeopleLiveInAWornBuilding() {
        List<String> missed = new ArrayList<>();
        int beds = 0;
        for (Shape shape : SHAPES) {
            ProceduralVariants variants = furnished(shape, ROOMS);
            for (int variant = 0; variant < VARIANTS; variant++) {
                double decay = LIVED_IN * (1 + variant % 4) / 4;
                BlockWalk walk = walk(variants.bake(new ProceduralInputs(Map.of(), null, OptionalDouble.of(decay)), variants.variantSeed(variant)).orElseThrow());
                beds += beds(walk);
                for (String block : walk.outOfReach()) {
                    if (block.contains("_bed ")) {
                        missed.add(shape.name() + " #" + variant + " at " + decay + ": " + block);
                    }
                }
            }
        }
        assertTrue("Only " + beds + " beds", beds > SHAPES.size() * VARIANTS / 2);
        assertTrue(missed.size() + " boxed in\n" + String.join("\n", missed), missed.isEmpty());
    }

    @Test
    public void stairwellsAndTheirRailsLeaveAWayAround() {
        List<String> missed = new ArrayList<>();
        for (Shape shape : SHAPES) {
            ProceduralVariants variants = furnished(shape, "\"rooms\":[{}]");
            for (int variant = 0; variant < VARIANTS; variant++) {
                int cutOff = walk(variants, variant).cutOff().size();
                if (cutOff > 0) {
                    missed.add(shape.name() + " #" + variant + ": " + cutOff);
                }
            }
        }
        assertTrue(missed.size() + " with floor out of reach\n" + String.join("\n", missed), missed.isEmpty());
    }

    @Test
    public void everyFrontDoorIsWalkedStraightThroughFromOutside() {
        List<String> blocked = new ArrayList<>();
        for (int size = 9; size < 9 + HOUSES / VARIANTS; size++) {
            ProceduralVariants variants = written("\"width\":" + size + ",\"depth\":[9,17],\"storeys\":[1,2]," + OUTSIDE);
            for (int variant = 0; variant < VARIANTS; variant++) {
                IrisObject house = variants.variant(variant, ProceduralInputs.NONE).orElseThrow();
                for (ObjectAnchor line : linesIn(house)) {
                    BlockWalk walk = new BlockWalk(house).straightIn(line);
                    if (walk.reached().stream().noneMatch(surface -> walk.isRoom(surface.x(), surface.z()))) {
                        blocked.add(size + " wide #" + variant + " at " + line.position().getBlockX());
                    }
                }
            }
        }
        assertTrue(blocked.size() + " blocked\n" + String.join("\n", blocked), blocked.isEmpty());
    }

    /** The entrance, and the spot beside it where the door is two wide. */
    private static List<ObjectAnchor> linesIn(IrisObject house) {
        ObjectAnchor entrance = house.getDetails().anchor(ObjectAnchor.ENTRANCE);
        IrisBlockVector at = entrance.position();
        BlockWalk walk = new BlockWalk(house);
        int doorZ = at.getBlockZ();
        while (doorZ > walk.firstZ() && !hasDoor(walk, at.getBlockX(), doorZ)) {
            doorZ--;
        }
        ObjectAnchor beside = new ObjectAnchor(entrance.name(), new IrisBlockVector(at.getBlockX() + 1, at.getBlockY(), at.getBlockZ()), entrance.facing());
        return hasDoor(walk, at.getBlockX() + 1, doorZ) ? List.of(entrance, beside) : List.of(entrance);
    }

    private static boolean hasDoor(BlockWalk walk, int x, int z) {
        return IntStream.rangeClosed(walk.groundY(), walk.groundY() + 2).anyMatch(y -> walk.name(x, y, z).endsWith("_door"));
    }

    private static ProceduralVariants furnished(Shape shape, String rooms) {
        return written(shape.building() + "," + rooms);
    }

    private static ProceduralVariants written(String building) {
        return fixture.written("{\"variants\":" + VARIANTS + "," + BuildingWalkTest.MATERIALS + "," + WEAR + ",\"parts\":[{\"building\":{" + building + "}}]}");
    }

    private static BlockWalk walk(ProceduralVariants variants, int variant) {
        return walk(variants.variant(variant, ProceduralInputs.NONE).orElseThrow());
    }

    private static BlockWalk walk(IrisObject building) {
        return new BlockWalk(building).fromOutside(building.getDetails().anchor(ObjectAnchor.ENTRANCE));
    }

    private static int beds(BlockWalk walk) {
        return (int) walk.blocks().values().stream().filter(state -> state.contains("part=head")).count();
    }
}
