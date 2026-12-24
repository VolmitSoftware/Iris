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
import art.arcane.iris.generation.procedural.part.ProceduralValue;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.stream.IntStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class WallCornersTest {
    private static final int RADIUS = 128;
    private static final int SEEDS = 60;

    /** A loop of the shape the outlines of forts, castles and towns have, and the wall that is led around it. */
    private record Site(String name, IrisLayoutWall settings, WallTrace trace) {
    }

    @Test
    public void everyCornerThatSticksOutHasATower() {
        for (Site site : sites()) {
            assertEquals(site.name(), List.of(), bare(site));
        }
    }

    @Test
    public void noTowerStandsInANotchBesideABareCorner() {
        for (Site site : sites()) {
            WallLine line = site.trace().line();
            for (WallTrace.TowerSpot spot : site.trace().towers()) {
                WallTower tower = spot.tower();
                boolean isNotched = corners(line, false).stream().anyMatch(corner -> tower.contains(corner.x(), corner.z()))
                        && corners(line, true).stream().noneMatch(corner -> tower.contains(corner.x(), corner.z()));
                boolean isBareBeside = corners(line, true).stream().anyMatch(corner -> !isCovered(site, corner)
                        && Math.hypot(corner.x() - tower.x(), corner.z() - tower.z()) <= site.settings().getTowers().getSpacing());
                assertFalse(site.name() + " has " + tower, isNotched && isBareBeside);
            }
        }
    }

    @Test
    public void aSmallOutlineIsSquaredOff() {
        for (Site site : sites()) {
            if (site.name().startsWith("fort") || site.name().startsWith("stockade")) {
                assertEquals(site.name(), 4, site.trace().line().corners().size());
            }
        }
    }

    @Test
    public void towersNeverCostAWallItsPlace() {
        for (double slope : new double[]{0.2, 0.4, 0.6, 0.8}) {
            for (int seed = 0; seed < SEEDS; seed++) {
                for (IrisLayoutWall settings : List.of(wall(7, 28, 5), wall(9, 30, 5), wall(5, 40, 3).setKind(WallKind.PALISADE))) {
                    WallPlanner wall = planned(settings, around(8, 28 + seed % 14, 30 + seed % 10), bumpy(slope, seed), seed);

                    assertTrue("a wall with towers of " + settings.getTowers().widestRadius() + " on a slope of " + slope + ", seed " + seed, wall.settle());
                    assertFalse(wall.isTooTall());
                }
            }
        }
    }

    @Test
    public void aCornerIsNotSquaredOffOverFallingGround() {
        SampleLand land = new SampleLand((x, z) -> 90 - 2 * Math.max(0, x + z - 48), SampleLand.DRY_LEVEL);
        WallPlanner wall = planned(wall(7, 28, 5), around(8, 30, 30), land, 1);

        assertTrue(wall.isTooTall());
        assertTrue(wall.settle());
        assertTrue(wall.isBehind(16, 16));
        assertFalse(wall.isBehind(27, 27));
    }

    private static WallPlanner planned(IrisLayoutWall settings, List<WallCorner> loop, SampleLand land, int seed) {
        LayoutContext context = new LayoutContext(null, 0, 90, 0, RADIUS, seed, false, ProceduralInputs.NONE, land, new SamplePieces());
        return new WallPlanner(context, new LayoutDraft(context), settings, loop, List.of(), (x, z) -> false);
    }

    /** A hillside with bumps and hollows, falling a different way for every seed. */
    private static SampleLand bumpy(double slope, int seed) {
        double turn = seed * 0.7D;
        return new SampleLand((x, z) -> 90 + (int) Math.round(slope * (x * Math.cos(turn) + z * Math.sin(turn))
                + 2.5D * Math.sin((x + seed * 7) / 9D) + 2 * Math.cos((z - seed * 5) / 7D)), SampleLand.DRY_LEVEL).uneven(seed);
    }

    /** The corners that stick out with more bare wall on both sides than a tower is wide, and with no tower. */
    private static List<WallCorner> bare(Site site) {
        WallLine line = site.trace().line();
        int width = 2 * site.settings().getTowers().widestRadius() + 1;
        List<WallCorner> bare = new ArrayList<>();
        for (int side = 0; side < line.corners().size(); side++) {
            int corner = line.firstStep(side);
            boolean isBare = line.sticksOut(side) && line.shorter(side) > width;
            for (int away = -width; away <= width; away++) {
                isBare &= !isCovered(site, new WallCorner(line.x(corner + away), line.z(corner + away)));
            }
            if (isBare) {
                bare.add(line.corners().get(side));
            }
        }
        return bare;
    }

    /** The corners that stick out, or the notches. */
    private static List<WallCorner> corners(WallLine line, boolean out) {
        return IntStream.range(0, line.corners().size()).filter(side -> line.sticksOut(side) == out).mapToObj(line.corners()::get).toList();
    }

    private static boolean isCovered(Site site, WallCorner corner) {
        int radius = site.settings().getTowers().widestRadius();
        return site.trace().towers().stream().anyMatch(spot -> spot.tower().contains(corner.x(), corner.z()))
                || site.trace().gates().stream().anyMatch(spot -> Math.abs(spot.gate().sideways(corner.x(), corner.z())) <= spot.reach() + 2 * radius
                && Math.abs(spot.gate().ahead(corner.x(), corner.z())) <= spot.front() + 2 * radius);
    }

    private static List<Site> sites() {
        List<Site> sites = new ArrayList<>();
        for (int seed = 0; seed < SEEDS; seed++) {
            IrisLayoutWall town = wall(7, 28, 5);
            IrisLayoutWall castle = wall(9, 30, 5).setMoat(new IrisWallMoat());
            IrisLayoutWall fort = wall(7, 28, 5);
            IrisLayoutWall stockade = wall(5, 40, 3).setKind(WallKind.PALISADE);
            sites.add(site("town " + seed, town, uneven(seed, 9, 45, 30), seed));
            sites.add(site("castle " + seed, castle, around(8, 28 + seed % 14, 32 + seed % 10), seed));
            sites.add(site("fort " + seed, fort, around(8, 24 + seed % 17, 24 + seed % 13), seed));
            sites.add(site("stockade " + seed, stockade, around(8, 20 + seed % 15, 24 + seed % 11), seed));
            sites.add(site("uneven castle " + seed, castle, uneven(seed, 5, 30, 25), seed));
        }
        return sites;
    }

    private static Site site(String name, IrisLayoutWall settings, List<WallCorner> loop, int seed) {
        LayoutContext context = new LayoutContext(null, 0, 71, 0, RADIUS, seed, false, ProceduralInputs.NONE, SampleLand.flat(), new SamplePieces());
        WallLine line = new WallLine(loop);
        int north = 0;
        for (int side = 0; side < line.corners().size(); side++) {
            north = line.outZ(side) < line.outZ(north) ? side : north;
        }
        WallCorner from = line.corners().get(north);
        WallCorner to = line.corners().get((north + 1) % line.corners().size());
        WallGate gate = new WallGate((from.x() + to.x()) / 2, (from.z() + to.z()) / 2, BlockFace.NORTH);
        return new Site(name, settings, new WallTrace(context, settings, loop, List.of(gate), (x, z) -> false, new LongOpenHashSet(), WallPlaces.Lead.SQUARE));
    }

    private static IrisLayoutWall wall(int width, int spacing, int thickness) {
        IrisLayoutWall settings = new IrisLayoutWall().setThickness(thickness);
        settings.getTowers().setWidth(ProceduralValue.constant(width)).setSpacing(spacing);
        return settings;
    }

    private static List<WallCorner> around(int corners, int reachX, int reachZ) {
        List<WallCorner> loop = new ArrayList<>();
        for (int corner = 0; corner < corners; corner++) {
            double angle = 2 * Math.PI * (corner + 0.5D) / corners;
            loop.add(new WallCorner((int) Math.round(Math.sin(angle) * reachX), -(int) Math.round(Math.cos(angle) * reachZ)));
        }
        return WallLoop.straightened(loop, (x, z) -> false);
    }

    private static List<WallCorner> uneven(int seed, int least, int reach, int more) {
        Random random = new Random(seed);
        int corners = least + random.nextInt(6);
        List<WallCorner> loop = new ArrayList<>();
        for (int corner = 0; corner < corners; corner++) {
            double angle = 2 * Math.PI * (corner + 0.6D * random.nextDouble()) / corners;
            double away = reach + more * random.nextDouble();
            loop.add(new WallCorner((int) Math.round(Math.sin(angle) * away), -(int) Math.round(Math.cos(angle) * away)));
        }
        return WallLoop.straightened(loop, (x, z) -> false);
    }
}
