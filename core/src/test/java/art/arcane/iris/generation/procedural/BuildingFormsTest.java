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
import com.google.gson.Gson;
import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** Bakes buildings that differ in one setting and compares their forms. */
public class BuildingFormsTest {
    private static final int STOREY = 5;
    private static final String TOWER = "\"width\":17,\"depth\":17,\"storeys\":3,\"storeyHeight\":5,\"windows\":[{\"chance\":0}],\"roofs\":[{\"shape\":\"FLAT\",\"parapet\":0}]";

    private static ProceduralFixture fixture;

    @BeforeClass
    public static void bindPlatform() throws Exception {
        fixture = ProceduralFixture.bind();
    }

    @AfterClass
    public static void unbindPlatform() {
        ProceduralFixture.unbind();
    }

    private static ProceduralVariants variants(String building, int variants) {
        return fixture.written("{\"variants\":" + variants + ",\"seed\":9," + BuildingWalkTest.MATERIALS + ",\"parts\":[{\"building\":{" + building + "}}]}");
    }

    private static BlockWalk tower(String settings) {
        IrisObject baked = variants(TOWER + settings, 1).bake(ProceduralInputs.NONE, 1).orElseThrow();
        return new BlockWalk(baked);
    }

    /** The wall columns {@code height} blocks above the ground, as packed positions. */
    private static Set<Long> wallsAt(BlockWalk building, int height) {
        Set<Long> walls = new HashSet<>();
        for (Map.Entry<Long, String> block : building.blocks().entrySet()) {
            if (BlockWalk.y(block.getKey()) == building.groundY() + height && block.getValue().contains("wall_block")) {
                walls.add(BlockWalk.key(BlockWalk.x(block.getKey()), 0, BlockWalk.z(block.getKey())));
            }
        }
        return walls;
    }


    private static int width(Set<Long> columns) {
        return columns.stream().mapToInt(BlockWalk::x).max().orElseThrow() - columns.stream().mapToInt(BlockWalk::x).min().orElseThrow() + 1;
    }

    @Test
    public void aHostsThemeGivesMaterialsToRolesTheRecipeLeavesOut() {
        ProceduralTheme theme = new Gson().fromJson("""
                {"materials":[{"role":"trim","block":"minecraft:dark_prismarine"}]}""", ProceduralTheme.class);
        IrisObject baked = fixture.written("{\"materials\":[{\"role\":\"wall\",\"block\":\"minecraft:stone\"}],\"parts\":[{\"building\":{" + TOWER + "}}]}")
                .bake(new ProceduralInputs(Map.of(), theme, OptionalDouble.empty()), 1).orElseThrow();
        assertTrue(BakedBlocks.of(baked).values().stream().anyMatch(block -> block.startsWith("minecraft:dark_prismarine")));
    }

    @Test
    public void taperNarrowsEveryFloorAndACrownWidensTheTopOne() {
        for (String footprint : List.of("RECTANGLE", "OCTAGON", "ROUND")) {
            String shape = ",\"footprints\":[\"" + footprint + "\"]";
            BlockWalk tapered = tower(shape + ",\"taper\":1");
            BlockWalk crowned = tower(shape + ",\"crown\":1");
            int ground = width(wallsAt(tapered, 2));

            assertEquals(footprint, ground - 2, width(wallsAt(tapered, 2 + STOREY)));
            assertEquals(footprint, ground - 4, width(wallsAt(tapered, 2 + 2 * STOREY)));
            assertEquals(footprint, width(wallsAt(crowned, 2)), width(wallsAt(crowned, 2 + STOREY)));
            assertEquals(footprint, width(wallsAt(crowned, 2)) + 2, width(wallsAt(crowned, 2 + 2 * STOREY)));
        }
    }

    @Test
    public void aTurretStandsAFloorTallerAndALeanToOnTheGroundFloorOnly() {
        for (String footprint : List.of("RECTANGLE", "OCTAGON", "ROUND")) {
            String shape = ",\"footprints\":[\"" + footprint + "\"]";
            BlockWalk plain = tower(shape);
            BlockWalk turret = tower(shape + ",\"turret\":1");
            BlockWalk leanTo = tower(shape + ",\"leanTo\":1");
            Set<Long> top = wallsAt(turret, 2 + 3 * STOREY);

            assertTrue(footprint, wallsAt(plain, 2 + 3 * STOREY).isEmpty());
            assertTrue(footprint, !top.isEmpty() && width(top) <= 5);
            assertEquals(footprint, plain.height() + STOREY, turret.height());
            assertEquals(footprint, plain.height(), leanTo.height());
            assertTrue(footprint, wallsAt(leanTo, 2).size() > wallsAt(leanTo, 2 + STOREY + 1).size());
        }
    }

    private static boolean isBeforeGlass(String state, BlockFace side) {
        return state.contains("glass_pane") && side.stepY() == 0 && !state.contains(side.key() + "=true");
    }

    @Test
    public void dormersStandClearOfTheChimney() {
        ProceduralVariants houses = variants("\"width\":[11,19],\"depth\":[9,13],\"dormers\":1,\"roofs\":[{\"pitch\":1}],\"rooms\":[{\"least\":1,\"hearth\":true}]", 1);
        for (int seed = 0; seed < 60; seed++) {
            BlockWalk house = new BlockWalk(houses.bake(ProceduralInputs.NONE, seed).orElseThrow());
            for (Map.Entry<Long, String> block : house.blocks().entrySet()) {
                for (BlockFace side : BlockFace.values()) {
                    for (int away = 1; away <= 2 && isBeforeGlass(block.getValue(), side); away++) {
                        String before = house.blocks().getOrDefault(BlockWalk.key(BlockWalk.x(block.getKey()) + away * side.stepX(), BlockWalk.y(block.getKey()),
                                BlockWalk.z(block.getKey()) + away * side.stepZ()), "");
                        assertFalse("House " + seed + " has its chimney before " + block, before.contains("chimney"));
                    }
                }
            }
        }
    }

    @Test
    public void aChimneyLeavesRoomForTheFrontDoorWithItsHoodAndLights() {
        List<String> crowded = new ArrayList<>();
        int beside = 0;
        for (String porch : List.of("NONE", "CANOPY", "PORCH")) {
            for (int seed = 0; seed < 60; seed++) {
                int width = 1 + seed % 3;
                IrisObject baked = variants("\"width\":[13,21],\"depth\":[11,17],\"storeys\":[1,2],\"footprints\":[\"L\",\"T\",\"U\"],\"roofs\":[{\"pitch\":1}],\"rooms\":[{\"least\":1,\"hearth\":true}],"
                        + "\"doors\":[{\"width\":" + width + ",\"porch\":\"" + porch + "\"}]", 1).bake(ProceduralInputs.NONE, seed).orElseThrow();
                BlockWalk house = new BlockWalk(baked);
                ObjectAnchor entrance = baked.getDetails().anchor(ObjectAnchor.ENTRANCE);
                int hood = porch.equals("PORCH") || width > 2 ? 2 : 1;
                int from = entrance.position().getBlockX() - (width - 1) / 2 - hood - 2;
                int to = from + width - 1 + 2 * (hood + 2);
                int wallZ = entrance.position().getBlockZ() - 1 - (porch.equals("PORCH") ? 2 : 0);
                List<Long> before = house.blocks().entrySet().stream().filter(block -> block.getValue().contains("chimney_") && BlockWalk.z(block.getKey()) > wallZ).map(Map.Entry::getKey).toList();
                beside += before.isEmpty() ? 0 : 1;
                if (before.stream().anyMatch(key -> BlockWalk.x(key) >= from && BlockWalk.x(key) <= to)) {
                    crowded.add(porch + " " + seed + " has a chimney between " + from + " and " + to);
                }
            }
        }
        assertTrue("only " + beside + " chimneys beside the way in", beside > 5);
        assertEquals(List.of(), crowded);
    }

    @Test
    public void theRoofOfAPorchIsFlatWhereTheBuildingsIs() {
        String house = "\"width\":13,\"depth\":11,\"doors\":[{\"porch\":\"PORCH\"}],\"roofs\":[{\"shape\":\"%s\"}]";
        BlockWalk flat = new BlockWalk(variants(house.formatted("FLAT"), 1).bake(ProceduralInputs.NONE, 1).orElseThrow());

        assertTrue(flat.blocks().values().stream().anyMatch(block -> block.contains("roof_slab")));
        assertTrue(flat.blocks().values().stream().noneMatch(block -> block.contains("roof_stairs")));
        assertEquals(List.of(), flat.unheld());
    }

    @Test
    public void aBalconyReachesEquallyFarOnBothSidesOfItsDoor() {
        List<String> lopsided = new ArrayList<>();
        int balconies = 0;
        for (String frame : List.of("NONE", "TIMBER", "PILASTERS", "COURSES", "BUTTRESSES")) {
            for (int seed = 0; seed < 36; seed++) {
                BlockWalk house = new BlockWalk(variants("\"width\":[9,19],\"depth\":[9,15],\"storeys\":[2,3],\"footprints\":[\"RECTANGLE\",\"L\",\"T\",\"U\"],\"balcony\":1,\"jetty\":[0,1],\"frames\":[\"" + frame
                        + "\"],\"doors\":[{\"width\":" + (1 + seed % 3) + ",\"porch\":\"NONE\"}]", 1).bake(ProceduralInputs.NONE, seed).orElseThrow());
                for (Map.Entry<Long, String> block : house.blocks().entrySet()) {
                    long door = block.getKey();
                    if (!block.getValue().contains("_door[") || !block.getValue().contains("half=lower") || !block.getValue().matches(".*facing=(north|south).*") || isBalcony(house, beside(door, -1, 0, 0)) || !isBalcony(house, door)) {
                        continue;
                    }
                    int width = 1;
                    while (house.blocks().getOrDefault(beside(door, width, 0, 0), "").contains("_door[")) {
                        width++;
                    }
                    int west = 0;
                    while (isDeck(house, beside(door, -west - 1, -1, 2))) {
                        west++;
                    }
                    int east = 0;
                    while (isDeck(house, beside(door, width + east, -1, 2))) {
                        east++;
                    }
                    balconies++;
                    if (west != east || west < 1) {
                        lopsided.add(frame + " " + seed + " reaches " + west + " west and " + east + " east of a door " + width + " wide at " + BlockWalk.x(door) + " " + (BlockWalk.y(door) - house.groundY()) + " " + BlockWalk.z(door));
                    }
                }
            }
        }
        assertTrue("only " + balconies + " balconies", balconies > 60);
        assertEquals(List.of(), lopsided);
    }

    /** Whether the lower half of a door leads out onto a balcony. */
    private static boolean isBalcony(BlockWalk house, long door) {
        return house.blocks().getOrDefault(door, "").contains("_door[") && isDeck(house, beside(door, 0, -1, 2));
    }

    private static boolean isDeck(BlockWalk house, long key) {
        return house.blocks().getOrDefault(key, "").contains("floor_slab");
    }

    private static long beside(long key, int x, int y, int z) {
        return BlockWalk.key(BlockWalk.x(key) + x, BlockWalk.y(key) + y, BlockWalk.z(key) + z);
    }

    /** Without a frame, ledges and a roof with edges the only slabs of trim on the walls are window sills. */
    @Test
    public void everySillLiesUnderItsGlassAndEveryFlowerBoxBeforeIt() {
        List<String> aside = new ArrayList<>();
        int sills = 0;
        for (String footprint : List.of("RECTANGLE", "L", "T", "U", "OCTAGON", "ROUND")) {
            for (int seed = 0; seed < 24; seed++) {
                IrisObject baked = variants("\"width\":[9,19],\"depth\":[9,15],\"storeys\":[1,3],\"footprints\":[\"" + footprint + "\"],\"balcony\":0.5,\"jetty\":[0,1],\"frames\":[\"NONE\"],\"roofs\":[{\"shape\":\"FLAT\",\"parapet\":0}],"
                        + "\"windows\":[{\"sills\":true,\"boxes\":0.5,\"width\":[1,2]}],\"doors\":[{\"width\":" + (1 + seed / 2 % 2) + ",\"porch\":\"" + (seed % 2 == 0 ? "NONE" : "CANOPY") + "\"}]", 1).bake(ProceduralInputs.NONE, seed).orElse(null);
                if (baked == null) {
                    continue;
                }
                BlockWalk house = new BlockWalk(baked);
                for (Map.Entry<Long, String> block : house.blocks().entrySet()) {
                    boolean sill = block.getValue().contains("trim_slab");
                    if (!sill && !block.getValue().contains("potted_")) {
                        continue;
                    }
                    sills++;
                    if (Arrays.stream(BlockFace.values()).filter(side -> side.stepY() == 0)
                            .noneMatch(side -> house.blocks().getOrDefault(beside(block.getKey(), side.stepX(), sill ? 1 : 0, side.stepZ()), "").contains("glass_pane"))) {
                        aside.add(footprint + " " + seed + ": " + block.getValue() + " at " + BlockWalk.x(block.getKey()) + " " + (BlockWalk.y(block.getKey()) - house.groundY()) + " " + BlockWalk.z(block.getKey()));
                    }
                }
            }
        }
        assertTrue("only " + sills + " sills", sills > 200);
        assertEquals(List.of(), aside);
    }

    /** What reaches out over a front door spans all of it and as far to one side as to the other. */
    @Test
    public void whatShadesADoorIsRightOverIt() {
        List<String> aside = new ArrayList<>();
        int hoods = 0;
        for (String porch : List.of("CANOPY", "NONE")) {
            for (int seed = 0; seed < 40; seed++) {
                BlockWalk house = new BlockWalk(variants("\"width\":[9,15],\"depth\":[9,13],\"storeys\":2,\"frames\":[\"NONE\"],\"windows\":[{\"chance\":0}],\"roofs\":[{\"shape\":\"HIP\",\"overhang\":0}],\"doors\":[{\"width\":" + (1 + seed % 3) + ",\"light\":true,\"porch\":\"" + porch
                        + "\"}]", 1).bake(ProceduralInputs.NONE, seed).orElseThrow());
                List<Long> before = house.blocks().entrySet().stream().filter(block -> BlockWalk.z(block.getKey()) == house.lastZ() && BlockWalk.y(block.getKey()) > house.groundY() + 1 && block.getValue().contains("_stairs"))
                        .map(Map.Entry::getKey).toList();
                List<Integer> doors = house.blocks().entrySet().stream().filter(block -> BlockWalk.z(block.getKey()) == house.lastZ() - 1 && block.getValue().contains("_door[")).map(block -> BlockWalk.x(block.getKey())).distinct().sorted().toList();
                if (before.isEmpty() || doors.isEmpty()) {
                    continue;
                }
                hoods++;
                List<Integer> columns = before.stream().map(BlockWalk::x).distinct().sorted().toList();
                if (!columns.containsAll(doors) || doors.getFirst() - columns.getFirst() != columns.getLast() - doors.getLast()) {
                    aside.add(porch + " " + seed + " has its door at " + doors + " and stairs over it at " + columns);
                }
            }
        }
        assertTrue("only " + hoods + " hoods", hoods > 10);
        assertEquals(List.of(), aside);
    }

    @Test
    public void whereTwoRoofsMeetTheirSlopesRunOn() {
        for (String footprint : List.of("L", "T", "U")) {
            for (int seed = 1; seed <= 6; seed++) {
                BlockWalk house = new BlockWalk(variants("\"width\":[17,20],\"depth\":[13,17],\"wingStoreys\":1,\"footprints\":[\"" + footprint + "\"],\"roofs\":[{\"shape\":\"HIP\"}]", 1)
                        .bake(ProceduralInputs.NONE, seed).orElseThrow());
                for (Map.Entry<Long, String> block : house.blocks().entrySet()) {
                    if (block.getValue().contains("roof_stairs") && block.getValue().contains("shape=outer")) {
                        BlockFace low = BlockFace.valueOf(block.getValue().replaceAll(".*facing=(\\w+).*", "$1").toUpperCase(Locale.ROOT)).opposite();
                        String below = house.blocks().getOrDefault(BlockWalk.key(BlockWalk.x(block.getKey()) + low.stepX(), BlockWalk.y(block.getKey()), BlockWalk.z(block.getKey()) + low.stepZ()), "");
                        assertFalse(footprint + " " + seed + " has a notch in a slope: " + block, below.contains("roof_stairs"));
                    }
                }
            }
        }
    }

    @Test
    public void dormersShowTheirWindow() {
        int windows = 0;
        for (String shape : List.of("GABLE\",\"ridge\":\"SIDEWAYS", "HIP", "GAMBREL\",\"ridge\":\"SIDEWAYS")) {
            for (int seed = 1; seed <= 6; seed++) {
                BlockWalk house = new BlockWalk(variants("\"width\":[17,21],\"depth\":[11,16],\"dormers\":1,\"doors\":[{\"porch\":\"NONE\"}],\"windows\":[{\"chance\":0}],\"roofs\":[{\"shape\":\"" + shape + "\",\"pitch\":[1,2]}]", 1)
                        .bake(ProceduralInputs.NONE, seed).orElseThrow());
                for (Map.Entry<Long, String> block : house.blocks().entrySet()) {
                    if (block.getValue().contains("glass_pane")) {
                        int x = BlockWalk.x(block.getKey());
                        int y = BlockWalk.y(block.getKey());
                        int z = BlockWalk.z(block.getKey());
                        int out = z > house.middleZ() ? 1 : -1;
                        windows++;
                        assertFalse(shape + " " + seed + " has something before the window at " + x + " " + y + " " + z,
                                house.blocks().containsKey(BlockWalk.key(x, y, z + out)) || house.blocks().containsKey(BlockWalk.key(x, y + 1, z + out)));
                    }
                }
            }
        }
        assertTrue("only " + windows + " windows", windows > 18);
    }

    /** Stairs and slabs of the roof under the sides of a dormer leave half a block open between the attic and the sky. */
    @Test
    public void dormersStandOnWholeBlocks() {
        List<String> gaps = new ArrayList<>();
        for (String pitch : List.of("0.5", "0.75", "1", "1.5")) {
            for (int seed = 1; seed <= 6; seed++) {
                BlockWalk house = new BlockWalk(variants("\"width\":17,\"depth\":[13,17],\"dormers\":1,\"openRoof\":true,\"doors\":[{\"porch\":\"NONE\"}],\"windows\":[{\"chance\":0}],"
                        + "\"roofs\":[{\"shape\":\"GABLE\",\"ridge\":\"SIDEWAYS\",\"pitch\":" + pitch + "}]", 1).bake(ProceduralInputs.NONE, seed).orElseThrow());
                for (Map.Entry<Long, String> block : house.blocks().entrySet()) {
                    String above = house.blocks().get(BlockWalk.key(BlockWalk.x(block.getKey()), BlockWalk.y(block.getKey()) + 1, BlockWalk.z(block.getKey())));
                    if (above != null && !above.contains("trim") && block.getValue().contains("roof_slab") && block.getValue().contains("type=bottom")) {
                        gaps.add(pitch + " " + seed + ": " + above + " on " + block.getValue());
                    }
                }
            }
        }
        assertTrue(gaps.size() + " gaps\n" + String.join("\n", gaps), gaps.isEmpty());
    }

    /** The notch of a stair is open to its sides, where the roof of a wing starts at the gable of a wider house. */
    @Test
    public void nothingIsOpenBesideTheStairsOfALowerRoof() {
        List<String> gaps = new ArrayList<>();
        for (String shape : List.of("\"GAMBREL\"", "\"GABLE\",\"pitch\":1", "\"GABLE\",\"pitch\":0.75")) {
            for (int seed = 1; seed <= 6; seed++) {
                Map<Long, String> house = new BlockWalk(variants("\"width\":[15,21],\"depth\":[15,21],\"storeys\":2,\"footprints\":[\"L\",\"T\"],\"frames\":[\"NONE\"],\"openRoof\":true,"
                        + "\"doors\":[{\"porch\":\"NONE\"}],\"windows\":[{\"chance\":0}],\"roofs\":[{\"shape\":" + shape + ",\"ridge\":\"FRONT_TO_BACK\",\"sag\":1}]", 1).bake(ProceduralInputs.NONE, seed).orElseThrow()).blocks();
                for (Map.Entry<Long, String> block : house.entrySet()) {
                    int x = BlockWalk.x(block.getKey());
                    int y = BlockWalk.y(block.getKey());
                    int z = BlockWalk.z(block.getKey());
                    if (!block.getValue().matches(".*(roof|trim)_stairs.*half=bottom.*") || house.containsKey(BlockWalk.key(x, y + 1, z))) {
                        continue;
                    }
                    boolean alongX = block.getValue().contains("facing=east") || block.getValue().contains("facing=west");
                    for (int side = -1; side <= 1; side += 2) {
                        int besideX = alongX ? x : x + side;
                        int besideZ = alongX ? z + side : z;
                        if (isUnderRoof(house, besideX, y, besideZ)) {
                            gaps.add(shape + " " + seed + ": " + block.getValue() + " at " + x + " " + y + " " + z);
                        }
                    }
                }
            }
        }
        assertTrue(gaps.size() + " gaps\n" + String.join("\n", gaps), gaps.isEmpty());
    }

    /** Whether the block is free and in the house: over a floor, with the roof only above it. */
    private static boolean isUnderRoof(Map<Long, String> house, int x, int y, int z) {
        if (house.containsKey(BlockWalk.key(x, y, z)) || !house.containsKey(BlockWalk.key(x, 0, z))) {
            return false;
        }
        boolean covered = false;
        for (int above = y + 1; above < 60; above++) {
            covered |= house.containsKey(BlockWalk.key(x, above, z));
        }
        for (int below = y - 1; below >= 0; below--) {
            String state = house.get(BlockWalk.key(x, below, z));
            if (state != null) {
                return covered && !state.matches(".*(roof|trim)_(stairs|slab).*");
            }
        }
        return false;
    }

    @Test
    public void postsOnASteepRoofStandApart() {
        int posts = 0;
        for (int seed = 1; seed <= 30; seed++) {
            BlockWalk hall = new BlockWalk(variants("\"width\":[13,22],\"depth\":[11,18],\"footprints\":[\"L\"],\"storeys\":1,\"windows\":[{\"chance\":0}],\"roofs\":[{\"shape\":\"HIP\",\"pitch\":[1.5,2]}]", 1)
                    .bake(ProceduralInputs.NONE, seed).orElseThrow());
            List<Long> tops = hall.blocks().entrySet().stream().filter(block -> block.getValue().contains("trim_wall")).map(Map.Entry::getKey).toList();
            posts += tops.size();
            for (long post : tops) {
                for (long other : tops) {
                    int apart = Math.max(Math.abs(BlockWalk.x(post) - BlockWalk.x(other)), Math.abs(BlockWalk.z(post) - BlockWalk.z(other)));
                    assertTrue("posts " + apart + " apart on seed " + seed, post == other || apart > 3);
                }
            }
        }
        assertTrue("no posts", posts > 0);
    }

    @Test
    public void aRoomEveryBuildingHasGetsTheLargerSpace() {
        ProceduralVariants churches = variants("\"width\":17,\"depth\":21,\"footprints\":[\"T\"],\"wingStoreys\":2,\"storeyHeight\":6,\"roomSize\":400,\"rooms\":[{\"name\":\"nave\",\"least\":1,\"most\":1,"
                + "\"furniture\":[{\"at\":\"MIDDLE\",\"blocks\":[{\"fixture\":{\"block\":\"minecraft:bookshelf\"}}]}]},{\"name\":\"aisle\"}]", 6);
        for (int variant = 1; variant <= 6; variant++) {
            IrisObject church = churches.bake(ProceduralInputs.NONE, variant).orElseThrow();
            int doorZ = church.getDetails().anchor(ObjectAnchor.ENTRANCE).position().getBlockZ();
            int shelfZ = new BlockWalk(church).blocks().entrySet().stream().filter(block -> block.getValue().contains("bookshelf"))
                    .mapToInt(block -> BlockWalk.z(block.getKey())).findFirst().orElseThrow();

            assertTrue("variant " + variant + " has it " + (doorZ - shelfZ) + " blocks behind the door", doorZ - shelfZ > 7);
        }
    }

    @Test
    public void aRoomEveryBuildingHasIsCutOffWhereThereIsNoneLeft() {
        for (String footprint : List.of("RECTANGLE", "OCTAGON", "L")) {
            ProceduralVariants chapels = variants("\"width\":[13,19],\"depth\":[17,25],\"footprints\":[\"" + footprint + "\"],\"storeyHeight\":[6,7],\"roomSize\":400,\"rooms\":["
                    + "{\"least\":1,\"most\":1,\"smallest\":26,\"furniture\":[{\"at\":\"MIDDLE\",\"blocks\":[{\"fixture\":{\"block\":\"minecraft:bookshelf\"}}]}]},"
                    + "{\"least\":1,\"most\":1,\"entrance\":false,\"furniture\":[{\"at\":\"WALL\",\"blocks\":[{\"fixture\":{\"block\":\"minecraft:red_bed\"}}]}]}]", 10);
            for (int variant = 0; variant < 10; variant++) {
                IrisObject baked = chapels.bake(ProceduralInputs.NONE, variant).orElseThrow();
                BlockWalk chapel = new BlockWalk(baked).fromOutside(baked.getDetails().anchor(ObjectAnchor.ENTRANCE));
                String at = footprint + " " + variant;
                assertTrue(at + " has no bed", chapel.blocks().values().stream().anyMatch(block -> block.contains("part=head")));
                assertTrue(at + " has no shelf", chapel.blocks().values().stream().anyMatch(block -> block.contains("bookshelf")));
                assertEquals(at, List.of(), chapel.outOfReach());
            }
        }
    }

    @Test
    public void aDirectionWrittenOnFurnitureTurnsWithItsWall() {
        String cellar = "\"width\":[13,17],\"depth\":[13,17],\"rooms\":[{\"furniture\":[{\"at\":\"WALL\",\"count\":6,\"blocks\":[{\"fixture\":{\"block\":\"minecraft:barrel\"}},"
                + "{\"up\":1,\"fixture\":{\"block\":\"minecraft:stripped_oak_log[axis=z]\"}}]},{\"at\":\"WALL\",\"count\":2,\"blocks\":[{\"fixture\":{\"block\":\"minecraft:%s\"}}]}]}]";
        Set<String> axes = new HashSet<>();
        for (int seed = 1; seed <= 6; seed++) {
            Map<Long, String> written = new BlockWalk(variants(cellar.formatted("red_bed[facing=north]"), 1).bake(ProceduralInputs.NONE, seed).orElseThrow()).blocks();
            Map<Long, String> plain = new BlockWalk(variants(cellar.formatted("red_bed"), 1).bake(ProceduralInputs.NONE, seed).orElseThrow()).blocks();
            assertEquals("a bed written with its head to the wall stands like any bed", plain, written);
            for (Map.Entry<Long, String> block : written.entrySet()) {
                if (block.getValue().contains("stripped_oak_log")) {
                    String barrel = written.get(BlockWalk.key(BlockWalk.x(block.getKey()), BlockWalk.y(block.getKey()) - 1, BlockWalk.z(block.getKey())));
                    String axis = barrel.contains("facing=east") || barrel.contains("facing=west") ? "x" : "z";
                    assertEquals(barrel, "minecraft:stripped_oak_log[axis=" + axis + "]", block.getValue());
                    axes.add(axis);
                }
            }
        }
        assertEquals("casks at walls of both ways", Set.of("x", "z"), axes);
    }

    @Test
    public void oneRecipeWithChoicesMakesBuildingsOfDifferentForms() {
        int count = 12;
        ProceduralVariants towers = variants("\"width\":[13,19],\"depth\":[13,19],\"footprints\":[\"ROUND\",\"RECTANGLE\",\"OCTAGON\"],\"storeys\":[2,5],\"taper\":[0,1],"
                + "\"crown\":[0,1],\"turret\":0.4,\"leanTo\":0.5,\"roofs\":[{\"shape\":\"CONE\"},{\"shape\":\"FLAT\"},{\"shape\":\"HIP\"}]", count);
        Set<List<Object>> forms = new HashSet<>();
        for (int variant = 1; variant <= count; variant++) {
            BlockWalk tower = new BlockWalk(towers.bake(ProceduralInputs.NONE, variant).orElseThrow());
            forms.add(List.of(wallsAt(tower, 2).size() / 4, tower.height() / 4));
        }

        assertTrue("only " + forms.size() + " forms among " + count, forms.size() >= count * 2 / 3);
    }
}
