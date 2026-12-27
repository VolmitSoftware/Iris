package art.arcane.iris.generation.subterrain;

import art.arcane.iris.generation.block.B;
import org.junit.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static art.arcane.iris.generation.subterrain.IrisGalleryLayout.*;
import static art.arcane.iris.generation.subterrain.SubterrainCell.Kind.*;
import static org.junit.Assert.*;

public class GalleryPlanTest {
    private IrisSubterrainFeature feature(IrisGalleryLayout layout) {
        return new IrisSubterrainFeature().setId("study").setFamily(IrisSubterrainFamily.GALLERY)
                .setLayout(layout).setLength(96).setRadius(20).setHeight(32)
                .setBiome("cave").setChildBiome("pocket").setShapeWarp(.86).setPillarSpacing(9)
                .setFluidDepth(switch (layout) {
                    case STILLWATER, RIMSTONE, OASIS -> 2;
                    case WINDOWS -> 9;
                    default -> 0;
                });
    }

    private SubterrainPlan plan(IrisSubterrainFeature f, boolean rotated, int seed) {
        return new SubterrainPlan(new SubterrainPlan.Options(SubterrainPlanner.Definition.from(f),
                0, f.getHeight() / 2, 0, rotated, "study:" + seed));
    }

    @Test
    public void gallerySettingsRequireCompatibleRooms() {
        assertThrows(IllegalArgumentException.class, () -> plan(feature(WAVE).setRadius(8), false, 0));
        assertThrows(IllegalArgumentException.class, () -> plan(feature(ARCHES).setCrystals(true), false, 0));
        assertThrows(IllegalArgumentException.class, () -> plan(feature(GEODE).setFamily(IrisSubterrainFamily.CENOTE), false, 0));
        assertThrows(IllegalArgumentException.class, () -> plan(feature(WELLS).setChildBiome("../invalid"), false, 0));
    }

    @Test
    public void everyLayoutRotatesAndHasADryLandingAndDistinctInterior() {
        for (int seed : new int[]{317, 733}) {
            Set<Long> shapes = new HashSet<>();
            for (IrisGalleryLayout layout : IrisGalleryLayout.values()) {
                if (layout == OPEN) continue;
                var f = feature(layout);
                var p = plan(f, false, seed);
                var rotated = plan(f, true, seed);
                var a = p.anchor();
                assertEquals(layout.name(), AIR, p.sample(a.x(), a.y(), a.z()).kind());
                assertEquals(AIR, p.sample(a.x(), a.y() + 1, a.z()).kind());
                assertTrue(p.sample(a.x(), a.y() - 1, a.z()).solid());
                assertEquals(a, p.dryLandingAt(a.x(), a.z()));
                boolean child = false;
                long shape = 0;
                for (int x = -48; x <= 48; x += 3) {
                    for (int z = -20; z <= 20; z += 2) {
                        for (int y = 0; y <= 32; y++) {
                            var c = p.sample(x, y, z);
                            assertEquals(c.kind(), rotated.sample(z, y, x).kind());
                            if (c.occupied() && c.room().biome().equals("pocket")) child = true;
                            shape = shape * 31 + c.kind().ordinal();
                        }
                    }
                }
                assertTrue(layout.name(), shapes.add(shape));
                assertTrue(layout.name(), child);
            }
        }
    }

    @Test
    public void cellsDoNotDependOnWhatWasSampledInTheColumnBefore() {
        for (IrisGalleryLayout layout : IrisGalleryLayout.values()) {
            if (layout == OPEN) continue;
            IrisSubterrainFeature f = feature(layout).setAccent("minecraft:glowstone").setCrystals(layout == GEODE);
            SubterrainPlan scanned = plan(f, true, 317);
            for (int u = -48; u <= 48; u += 8) {
                for (int v = -20; v <= 20; v += 5) {
                    for (int y = 32; y >= 0; y--) {
                        assertEquals(plan(f, true, 317).sample(v, y, u), scanned.sample(v, y, u));
                    }
                }
            }
        }
    }

    @Test
    public void waterAndLavaStayBehindTheirSealsAcrossChunkEdges() {
        int[][] sides = {{1,0,0},{-1,0,0},{0,0,1},{0,0,-1},{0,-1,0}};
        for (var layout : List.of(STILLWATER, WINDOWS, OASIS, RIMSTONE, ARCHES, GORGE)) {
            for (var fluid : IrisSubterrainFluid.values()) {
                var f = feature(layout).setFluid(fluid).setProbability(1);
                if (layout == ARCHES || layout == GORGE) f.setFluidDepth(2);
                var planner = new SubterrainPlanner(new SubterrainPlanner.Options(List.of(f), 91, -64, 128, (x,z) -> "", B::getState));
                var p = planner.plansForBounds(-512, -512, 512, 512).getFirst();
                var b = p.bounds();
                int wet = 0;
                for (int x = b.minX(); x <= b.maxX(); x++) {
                    for (int z = b.minZ(); z <= b.maxZ(); z++) {
                        var chunk = planner.chunkSampler(x >> 4, z >> 4);
                        for (int y = b.minY(); y <= b.maxY(); y++) {
                            var c = chunk.sample(x, y, z);
                            if (!c.fluid()) continue;
                            wet++;
                            assertEquals(fluid == IrisSubterrainFluid.LAVA ? LAVA : WATER, c.kind());
                            for (var side : sides) {
                                var next = planner.sample(x + side[0], y + side[1], z + side[2]);
                                assertTrue(layout.name(), next.kind() == c.kind() || next.solid() && next.room().reservedSolid());
                            }
                        }
                    }
                }
                assertTrue(wet > 100);
            }
        }
    }

    @Test
    public void riversWindWithoutBreakingTheDryBankOrCuttingOffTheChannel() {
        for (var layout : List.of(ARCHES, GORGE)) {
            Set<List<Integer>> courses = new HashSet<>();
            for (int seed = 0; seed < 8; seed++) {
                var p = plan(feature(layout).setLength(184).setRadius(16).setFluidDepth(2)
                        .setSolid("minecraft:basalt").setAccent("minecraft:magma_block"), false, seed);
                List<Integer> course = new java.util.ArrayList<>();
                int previous = 0;
                for (int u = -91; u <= 91; u++) {
                    int bank = p.sample(u, 3, previous).room().pathZ();
                    if (u > -91) assertTrue(Math.abs(previous - bank) <= 1);
                    for (int y = 3; y <= 5; y++) assertEquals(AIR, p.sample(u, y, bank).kind());
                    assertTrue(p.sample(u, 2, bank).fixedMaterial());
                    assertEquals("minecraft:basalt", p.sample(u, 2, bank).material());
                    assertTrue(p.sample(u, 2, bank + 5).fluid());
                    course.add(bank);
                    previous = bank;
                }
                assertTrue(courses.add(course));
            }
        }
    }

    @Test
    public void shelfKeepsItsSightlineAndTheBridgeHasAContinuousDeck() {
        for (int seed = 0; seed < 8; seed++) {
            var shelf = plan(feature(STILLWATER).setLength(166).setHeight(8), false, seed);
            for (int x = -63; x < 68; x++) {
                for (int y = 3; y <= 5; y++) assertEquals(AIR, shelf.sample(x, y, 0).kind());
            }
            var span = plan(feature(FALLEN_COLUMN), false, seed);
            for (int x = -36; x <= 36; x++) {
                int z = (int) Math.round(x * 8. / 48);
                int deck = 16 + (int) Math.round(x * 3. / 48);
                assertTrue(span.sample(x, deck, z).solid());
                assertTrue(span.sample(x, deck, z).room().reservedSolid());
                for (int y = deck + 1; y <= deck + 3; y++) assertEquals(AIR, span.sample(x, y, z).kind());
                if (Math.abs(x) < 20) assertEquals(AIR, span.sample(x, 4, z).kind());
            }
        }
    }

    @Test
    public void crystalsFaceInwardOnAllSixSidesAndHaveSupport() {
        for (boolean rotated : new boolean[]{true, false}) {
            var p = plan(feature(GEODE).setCrystals(true), rotated, 38);
            Set<String> facings = new HashSet<>();
            for (int x = -30; x <= 30; x++) {
                for (int z = -30; z <= 30; z++) {
                    for (int y = 0; y <= 32; y++) {
                        var c = p.sample(x, y, z);
                        if (!c.material().startsWith("minecraft:amethyst_cluster")) continue;
                        assertTrue(c.fixedMaterial());
                        String facing = c.material().split("=")[1].replace("]", "");
                        facings.add(facing);
                        var support = switch (facing) {
                            case "east" -> p.sample(x - 1,y,z);
                            case "west" -> p.sample(x + 1,y,z);
                            case "north" -> p.sample(x,y,z + 1);
                            case "south" -> p.sample(x,y,z - 1);
                            case "up" -> p.sample(x,y - 1,z);
                            case "down" -> p.sample(x,y + 1,z);
                            default -> throw new AssertionError(facing);
                        };
                        assertTrue(support.solid() && support.room().reservedSolid());
                    }
                }
            }
            assertEquals(6, facings.size());
        }
    }
}
