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

import art.arcane.iris.generation.procedural.BlockFace;
import art.arcane.iris.generation.procedural.ProceduralInputs;
import art.arcane.iris.generation.procedural.built.PartRoof;
import art.arcane.iris.generation.procedural.part.ProceduralTheme;
import art.arcane.iris.generation.procedural.part.ProceduralValue;
import com.google.gson.Gson;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import org.junit.Test;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** Raises walls whose towers draw their own size and have roofs, and walls with every kind of battlements. */
public class TowerRoofTest {
    private static final int RADIUS = 72;
    private static final int GROUND = 70;
    private static final int[][] SIDES = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};
    private static final List<WallCorner> CORNERS = List.of(new WallCorner(-34, -30), new WallCorner(34, -30), new WallCorner(34, 30), new WallCorner(-34, 30));
    private static final WallGate GATE = new WallGate(-8, -30, BlockFace.NORTH);
    private static final List<String> SHAPES = List.of(
            "{\"shape\":\"WITCH_HAT\",\"pitch\":2.5,\"overhang\":2,\"bend\":3,\"finial\":2,\"turrets\":[0,4]}", "{\"shape\":\"CONE\",\"pitch\":1.6}", "{\"shape\":\"ONION\",\"bulge\":1}",
            "{\"shape\":\"MUSHROOM\",\"overhang\":1,\"bulge\":2,\"spots\":0.3}", "{\"shape\":\"HIP\",\"overhang\":2,\"sweep\":2,\"lanterns\":true}",
            "{\"shape\":\"MANSARD\",\"overhang\":2,\"crest\":true}", "{\"shape\":\"GABLE\",\"pitch\":1.5}", "{\"shape\":\"DOME\"}");
    private static final Gson GSON = new Gson();

    static IrisLayoutWall roofed(String... roofs) {
        IrisLayoutWall settings = new IrisLayoutWall();
        settings.getTowers().setWidth(ProceduralValue.range(5, 9)).setRise(ProceduralValue.range(4, 9));
        for (String roof : roofs) {
            settings.getTowers().getRoofs().add(GSON.fromJson(roof, PartRoof.class));
        }
        return settings;
    }

    @Test
    public void everyTowerDrawsItsOwnSizeAndThoseBesideTheGateTheMost() {
        IrisLayoutWall settings = roofed();
        Set<Integer> radii = new HashSet<>();
        Set<Integer> rises = new HashSet<>();
        for (int seed = 0; seed < 12; seed++) {
            for (WallTrace.TowerSpot spot : trace(settings, seed).towers()) {
                radii.add(spot.tower().radius());
                rises.add(spot.tower().rise());
            }
        }
        assertEquals(Set.of(2, 3, 4), radii);
        assertEquals(Set.of(4, 5, 6, 7, 8, 9), rises);
        for (WallTower flank : GateDrawing.flanks(settings, GATE)) {
            assertEquals(3, flank.radius());
            assertEquals(8, flank.rise());
        }
    }

    @Test
    public void aRoofCoversItsTowerAndHoldsOnToIt() {
        for (WallTowerShape shape : List.of(WallTowerShape.ROUND, WallTowerShape.SQUARE)) {
            for (String roof : SHAPES) {
                IrisLayoutWall settings = roofed(roof);
                settings.getTowers().setShape(shape);
                for (int seed = 0; seed < 4; seed++) {
                    LayoutPlan plan = raise(settings, seed, ProceduralInputs.NONE);
                    BuiltPlan built = new BuiltPlan(plan, SampleLand.flat());
                    WallTrace trace = trace(settings, seed);
                    List<WallTower> towers = new ArrayList<>(trace.towers().stream().map(WallTrace.TowerSpot::tower).toList());
                    towers.addAll(List.of(GateDrawing.flanks(settings, trace.gates().getFirst().gate())));
                    for (WallTower tower : towers) {
                        String name = shape + " " + roof + " " + tower;
                        int top = GROUND + settings.getHeight() + tower.rise();
                        assertTrue(name + " has no roof", built.top(tower.x(), tower.z()) > top);
                        assertFalse(name + " is open", isOpen(built, tower, top));
                    }
                    assertEquals(shape + " " + roof, List.of(), built.floating());
                }
            }
        }
    }

    @Test
    public void itsEavesReachAsFarAsTheySay() {
        for (String roof : SHAPES.stream().filter(roof -> !roof.contains("DOME")).toList()) {
            PartRoof written = GSON.fromJson(roof, PartRoof.class);
            for (WallTowerShape shape : List.of(WallTowerShape.ROUND, WallTowerShape.SQUARE)) {
                IrisLayoutWall settings = roofed(roof);
                settings.getTowers().setShape(shape);
                BuiltPlan built = new BuiltPlan(raise(settings, 1, ProceduralInputs.NONE), SampleLand.flat());
                for (WallTrace.TowerSpot spot : trace(settings, 1).towers()) {
                    WallTower tower = spot.tower();
                    int out = tower.radius() + written.reach();
                    BlockFace outside = tower.inward().opposite();
                    int top = built.top(tower.x() + outside.stepX() * out, tower.z() + outside.stepZ() * out);
                    assertTrue(shape + " " + roof + " " + tower, written.reach() == 0 || top >= GROUND + settings.getHeight() + tower.rise() - 3);
                }
            }
        }
    }

    @Test
    public void nothingHangsInTheWayOfTheWalk() {
        for (String roof : SHAPES) {
            IrisLayoutWall settings = roofed(roof);
            for (int seed = 0; seed < 4; seed++) {
                BuiltPlan built = new BuiltPlan(raise(settings, seed, ProceduralInputs.NONE), SampleLand.flat());
                for (WallCorner column : trace(settings, seed).middle()) {
                    int walk = GROUND + settings.getHeight();
                    assertFalse(roof + " at " + column, built.isRaised(column.x(), walk + 1, column.z()) || built.isRaised(column.x(), walk + 2, column.z()));
                }
            }
        }
    }

    @Test
    public void lanternsHangUnderTheCornersOfTheEaves() {
        IrisLayoutWall settings = roofed("{\"shape\":\"HIP\",\"overhang\":2,\"sweep\":2,\"lanterns\":true}");
        settings.getTowers().setShape(WallTowerShape.SQUARE);
        LayoutPlan plan = raise(settings, 2, ProceduralInputs.NONE);
        long[] lights = {0};
        plan.ground().forEachRaised((key, runs) -> lights[0] += runs.stream().filter(run -> run.blocks().getPalette().getFirst().getBlock().contains("lantern")).count());
        assertTrue(lights[0] + " lights", lights[0] >= 3L * trace(settings, 2).towers().size());
    }

    @Test
    public void battlementsEndTheWayTheirKindSays() {
        Map<WallBattlements, Integer> heights = Map.of(WallBattlements.NONE, 1, WallBattlements.SQUARE, 2, WallBattlements.POINTED, 3, WallBattlements.SPIKED, 3);
        ProceduralTheme theme = GSON.fromJson("{\"name\":\"iron\",\"materials\":[{\"role\":\"finial\",\"block\":\"minecraft:iron_bars\"}]}", ProceduralTheme.class);
        heights.forEach((kind, height) -> {
            IrisLayoutWall settings = new IrisLayoutWall().setBattlements(kind);
            settings.getTowers().setShape(WallTowerShape.NONE);
            LayoutPlan plan = raise(settings, 3, new ProceduralInputs(Map.of(), theme, OptionalDouble.empty()));
            BuiltPlan built = new BuiltPlan(plan, SampleLand.flat());
            int highest = Integer.MIN_VALUE;
            int spikes = 0;
            for (int x = 4; x <= 24; x++) {
                highest = Math.max(highest, built.top(x, 30 + settings.getThickness() / 2 + 1));
                spikes += (int) plan.ground().raised(x, 30 + settings.getThickness() / 2 + 1).stream().filter(run -> run.blocks().getPalette().getFirst().getBlock().contains("iron_bars")).count();
            }
            assertEquals(kind.name(), GROUND + settings.getHeight() + height, highest);
            assertEquals(kind.name(), kind == WallBattlements.SPIKED, spikes > 5);
        });
    }

    @Test
    public void aRoofStaysWithTheThemeItAsksFor() {
        IrisLayoutWall settings = roofed("{\"shape\":\"CONE\",\"pitch\":3,\"when\":{\"theme\":\"grand\"}}");
        ProceduralTheme grand = GSON.fromJson("{\"name\":\"grand\",\"materials\":[{\"role\":\"roof\",\"block\":\"minecraft:dark_prismarine\"}]}", ProceduralTheme.class);
        assertTrue(hasPrismarine(raise(settings, 1, new ProceduralInputs(Map.of(), grand, OptionalDouble.empty()))));
        assertFalse(hasPrismarine(raise(settings, 1, ProceduralInputs.NONE)));
        assertTrue(raise(settings, 1, new ProceduralInputs(Map.of(), grand, OptionalDouble.empty())).maxY() > raise(settings, 1, ProceduralInputs.NONE).maxY() + 6);
    }

    private static boolean hasPrismarine(LayoutPlan plan) {
        boolean[] found = {false};
        plan.ground().forEachRaised((key, runs) -> found[0] |= runs.stream().anyMatch(run -> run.blocks().getPalette().getFirst().getBlock().contains("dark_prismarine")));
        return found[0];
    }

    /** Whether air from outside gets to the space right over the middle of a tower; a dome on a square one leaves the corners of its top bare. */
    private static boolean isOpen(BuiltPlan built, WallTower tower, int top) {
        LayoutBounds near = tower.plot().grown(3);
        Deque<int[]> open = new ArrayDeque<>();
        LongOpenHashSet seen = new LongOpenHashSet();
        open.add(new int[]{near.minX(), top + 40, near.minZ()});
        while (!open.isEmpty()) {
            int[] at = open.remove();
            for (int[] side : SIDES) {
                int x = at[0] + side[0];
                int y = at[1] + side[1];
                int z = at[2] + side[2];
                if (near.contains(x, z) && y > top && y <= top + 40 && !built.isRaised(x, y, z) && seen.add(Masonry.key(x, y, z))) {
                    if (Math.abs(x - tower.x()) <= tower.radius() / 2 && Math.abs(z - tower.z()) <= tower.radius() / 2 && y == top + 1) {
                        return true;
                    }
                    open.add(new int[]{x, y, z});
                }
            }
        }
        return false;
    }

    private static LayoutContext context(int seed, ProceduralInputs style) {
        return new LayoutContext(null, 0, GROUND + 1, 0, RADIUS, seed, false, style, SampleLand.flat(), new SamplePieces().with("hut", 3, 3, 4));
    }

    private static WallTrace trace(IrisLayoutWall settings, int seed) {
        return new WallTrace(context(seed, ProceduralInputs.NONE), settings, CORNERS, List.of(GATE), (x, z) -> false, new LongOpenHashSet(), WallPlaces.Lead.SQUARE);
    }

    private static LayoutPlan raise(IrisLayoutWall settings, int seed, ProceduralInputs style) {
        LayoutContext context = context(seed, style);
        LayoutDraft draft = new LayoutDraft(context);
        draft.place("hut", context.pieces().size("hut"), 0, GROUND + 1, 0, BlockFace.SOUTH, ProceduralInputs.NONE, 1);
        new WallPlanner(context, draft, settings, CORNERS, List.of(GATE), (x, z) -> false).raise();
        return draft.finish();
    }
}
