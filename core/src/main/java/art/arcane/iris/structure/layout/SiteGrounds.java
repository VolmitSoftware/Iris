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
import art.arcane.volmlib.util.math.RNG;

import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.PriorityQueue;

/** Finds the ground a site stands on: where it was asked to be, or beside that when a river or a cliff is in the way. */
final class SiteGrounds {
    private static final BlockFace[] SIDES = {BlockFace.NORTH, BlockFace.EAST, BlockFace.SOUTH, BlockFace.WEST};
    private static final long FRONT_SALT = 211L;
    private static final double MAX_WATER = 0.1D;
    private static final int SAMPLES = 12;
    /** Bumps that never count as a slope, in blocks. */
    private static final int UNEVEN = 2;
    /** Objects up to this long stand on any bump of a site that is level enough as a whole. */
    private static final int SMALL = 5;
    private static final int APPROACH = 8;
    private static final int DOWNHILL_DROP = 3;
    /** What a site under water costs. */
    private static final double WATER_COST = 40D;
    private static final double MOVE_COST = 0.02D;
    private static final double SLOPE_COST = 1D;
    /** What a site costs that can not stand any of its objects. */
    private static final double EMPTY_COST = 2D;
    private static final double MAX_EMPTY = 0.25D;
    /** What a LEVEL site costs for every block of land it digs away or builds up. */
    private static final double CUT_COST = 0.12D;
    private static final double BLOCKED_APPROACH = 100D;
    /** How far apart the columns of a site are looked at for caves under them or water on them. */
    private static final int COLUMN_STEP = 2;
    /** How far the land may not drop from one of those to the next where a fence stands, in blocks. */
    private static final int CLIFF = 4;

    private final IrisSiteLayout settings;
    private final LayoutContext context;
    private final LayoutTerrain terrain;
    private final SiteArrangement arrangement;
    private final BlockFace preferred;
    private final boolean level;
    private final boolean kept;
    /** How the center stands in land that is kept; null on other land and without a center. */
    private final Foothold foothold;
    /** Whether ground that was good otherwise had a cave under it. */
    private boolean hollow;

    SiteGrounds(IrisSiteLayout settings, LayoutContext context, SiteArrangement arrangement, Foothold foothold) {
        this.settings = settings;
        this.context = context;
        this.terrain = context.terrain();
        this.arrangement = arrangement;
        this.preferred = SIDES[new RNG(context.seed() + FRONT_SALT).nextInt(SIDES.length)];
        this.level = settings.getGround() == SiteGround.LEVEL;
        this.kept = settings.getGround() == SiteGround.KEEP;
        this.foothold = foothold;
    }

    /** How much room the slopes around a site take, in blocks. */
    static int margin(IrisSiteLayout settings) {
        return settings.getGround() == SiteGround.KEEP ? 0 : LayoutDraft.SOFTEN_REACH;
    }

    /** The arrangement's outline moved and turned to the best ground in reach; null when none will do. */
    Ground settle() {
        SiteArea outline = arrangement.area();
        if (outline == null) {
            return context.refuse(LayoutRefusal.NO_ROOM);
        }
        int extent = Math.max(outline.across(), outline.along());
        int step = Math.max(2, 2 * extent / SAMPLES);
        PriorityQueue<Ground> candidates = new PriorityQueue<>(Comparator.comparingDouble(Ground::cost));
        add(candidates, turned(outline, 0, 0, step));
        int room = context.radius() - margin(settings) - extent;
        for (int away = step; away <= room; away += step) {
            Ground found = firm(candidates, MOVE_COST * away);
            if (found != null) {
                return entered(found);
            }
            for (int along = -away; along < away; along += step) {
                add(candidates, turned(outline, along, -away, step));
                add(candidates, turned(outline, away, along, step));
                add(candidates, turned(outline, -along, away, step));
                add(candidates, turned(outline, -away, -along, step));
            }
        }
        Ground found = firm(candidates, Double.MAX_VALUE);
        if (found == null) {
            return hollow ? context.refuse(LayoutRefusal.HOLLOW_GROUND) : null;
        }
        return entered(found);
    }

    private static void add(PriorityQueue<Ground> candidates, Ground ground) {
        if (ground != null) {
            candidates.add(ground);
        }
    }

    /** The best ground that costs no more than {@code most}, has no cave under it and nothing that breaks its fence or wets the one object it is for; null when there is none. Caves are slow to find, so they come last. */
    private Ground firm(PriorityQueue<Ground> candidates, double most) {
        while (!candidates.isEmpty() && candidates.peek().cost() <= most) {
            Ground ground = candidates.poll();
            LayoutRefusal broken = kept || settings.getFence() == null && !settings.getObjects().isEmpty() || context.entersWater() ? null : broken(ground.area());
            if (broken != null) {
                context.skip(broken);
                continue;
            }
            if (isFirm(ground)) {
                return ground;
            }
            hollow = true;
        }
        return null;
    }

    /** What spoils the area for a fence or a lone object: water, or a cliff on a site that is not LEVEL. */
    private LayoutRefusal broken(SiteArea area) {
        LayoutBounds bounds = area.bounds();
        boolean lone = settings.getObjects().isEmpty();
        if (lone && isByWater(bounds.grown(settings.getShore() - SiteArrangement.LONE_EDGE))) {
            return LayoutRefusal.WATER;
        }
        for (int x = bounds.minX(); x <= bounds.maxX(); x += COLUMN_STEP) {
            for (int z = bounds.minZ(); z <= bounds.maxZ(); z += COLUMN_STEP) {
                if (!area.contains(x, z)) {
                    continue;
                }
                if (!lone && terrain.isWater(x, z)) {
                    return LayoutRefusal.WATER;
                }
                int ground = terrain.ground(x, z);
                if (!level && (Math.abs(ground - terrain.ground(x + COLUMN_STEP, z)) >= CLIFF || Math.abs(ground - terrain.ground(x, z + COLUMN_STEP)) >= CLIFF)) {
                    return LayoutRefusal.TOO_STEEP;
                }
            }
        }
        return null;
    }

    private boolean isByWater(LayoutBounds bounds) {
        for (int x = bounds.minX(); x <= bounds.maxX(); x += COLUMN_STEP) {
            for (int z = bounds.minZ(); z <= bounds.maxZ(); z += COLUMN_STEP) {
                if (terrain.isWater(x, z)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static Ground better(Ground one, Ground other) {
        return one == null || other != null && other.cost() < one.cost() ? other : one;
    }

    private boolean isFirm(Ground ground) {
        SiteArea area = ground.area();
        boolean fenced = settings.getFence() != null;
        if (!level && !fenced) {
            List<LayoutBounds> plots = plots(area);
            terrain.expectCavesUnder(plots);
            return (foothold == null || !foothold.isHollow(centerX(area), centerZ(area), area.front())) && plots.stream().noneMatch(plot -> terrain.isHollow(plot, terrain.ground(plot.minX(), plot.minZ())));
        }
        LayoutBounds bounds = area.bounds().grown(fenced ? COLUMN_STEP : 0);
        terrain.expectCavesUnder(List.of(bounds));
        for (int x = bounds.minX(); x <= bounds.maxX(); x += COLUMN_STEP) {
            for (int z = bounds.minZ(); z <= bounds.maxZ(); z += COLUMN_STEP) {
                if ((fenced || area.contains(x, z)) && terrain.hole(x, level ? ground.terraces().level(area.ahead(x, z)) : terrain.ground(x, z), z) > LayoutTerrain.MAX_HOLE) {
                    return false;
                }
            }
        }
        return true;
    }

    /** The best way round for the outline this far from the start; null when it cannot stand there. */
    private Ground turned(SiteArea outline, int movedX, int movedZ, int step) {
        int ways = level && settings.getTerraces() > 1 ? SIDES.length : !outline.round() && outline.across() != outline.along() ? 2 : 1;
        Ground best = null;
        for (int turn = 0; turn < ways; turn++) {
            SiteArea area = outline.moved(context.x() + movedX, context.z() + movedZ, preferred.turned(turn));
            if (!isSuited(area)) {
                return context.skip(LayoutRefusal.WRONG_BIOME);
            }
            if (foothold == null && !terrain.allows(terrain.ground(area.x(), area.z()))) {
                return context.skip(LayoutRefusal.OUTSIDE_WORLD);
            }
            best = better(best, level ? levelled(area, step) : kept ? kept(area) : followed(area, step));
        }
        return best == null ? null : new Ground(best.area(), best.terraces(), best.cost() + MOVE_COST * Math.hypot(movedX, movedZ));
    }

    /** Whether the biome in the middle of the area is one the site belongs in, and those at its sides ones it may reach over. */
    private boolean isSuited(SiteArea area) {
        if (foothold != null && settings.getObjects().isEmpty()) {
            return foothold.suits(centerX(area), centerZ(area), area.front());
        }
        if (!terrain.suits(area.x(), area.z())) {
            return false;
        }
        int across = area.across();
        int along = area.along();
        for (int[] at : new int[][]{{-across, 0}, {across, 0}, {0, -along}, {0, along}}) {
            if (!terrain.suitsEdge(area.worldX(at[0], at[1]), area.worldZ(at[0], at[1]))) {
                return false;
            }
        }
        return true;
    }

    private Ground followed(SiteArea area, int step) {
        LayoutBounds bounds = area.bounds();
        int[] heights = new int[(bounds.width() / step + 1) * (bounds.depth() / step + 1)];
        int columns = 0;
        int wet = 0;
        for (int x = Math.ceilDiv(bounds.minX(), step) * step; x <= bounds.maxX(); x += step) {
            for (int z = Math.ceilDiv(bounds.minZ(), step) * step; z <= bounds.maxZ(); z += step) {
                if (area.contains(x, z)) {
                    heights[columns++] = terrain.ground(x, z);
                    wet += terrain.isWater(x, z) ? 1 : 0;
                }
            }
        }
        if (isTooWet(wet, columns)) {
            return context.skip(LayoutRefusal.WATER);
        }
        Arrays.sort(heights, 0, columns);
        int rise = heights[columns - 1 - columns / 20] - heights[columns / 20];
        int length = Math.max(bounds.width(), bounds.depth());
        double empty = rise > UNEVEN + settings.getMaxSlope() * length ? 1 : empty(area);
        return empty > MAX_EMPTY ? context.skip(LayoutRefusal.TOO_STEEP)
                : new Ground(area, null, water(wet, columns) + SLOPE_COST * Math.max(0, rise - UNEVEN) / length + EMPTY_COST * empty);
    }

    /** Land that stays as it is, judged where the objects stand in it. */
    private Ground kept(SiteArea area) {
        double slope = 0;
        if (foothold != null) {
            Foothold.Ground found = foothold.at(centerX(area), centerZ(area), area.front());
            if (found.refusal() != null) {
                return context.skip(found.refusal());
            }
            slope = (double) Math.max(0, found.rise() - UNEVEN) / found.length();
        }
        double empty = empty(area);
        return empty > MAX_EMPTY ? context.skip(LayoutRefusal.TOO_STEEP) : new Ground(area, null, SLOPE_COST * slope + EMPTY_COST * empty);
    }

    private int centerX(SiteArea area) {
        SiteArrangement.Spot spot = arrangement.spotOfCenter(area);
        return area.worldX(spot.sideways(), spot.ahead());
    }

    private int centerZ(SiteArea area) {
        SiteArrangement.Spot spot = arrangement.spotOfCenter(area);
        return area.worldZ(spot.sideways(), spot.ahead());
    }

    /** The plots of the objects, without that of a center whose foothold is known. */
    private List<LayoutBounds> plots(SiteArea area) {
        List<LayoutBounds> plots = arrangement.plots(area);
        return foothold == null ? plots : plots.subList(1, plots.size());
    }

    private Ground levelled(SiteArea area, int step) {
        LayoutBounds bounds = area.bounds();
        SiteTerraces.Rows rows = new SiteTerraces.Rows(area.along());
        int columns = 0;
        int wet = 0;
        for (int x = Math.ceilDiv(bounds.minX(), step) * step; x <= bounds.maxX(); x += step) {
            for (int z = Math.ceilDiv(bounds.minZ(), step) * step; z <= bounds.maxZ(); z += step) {
                if (area.contains(x, z)) {
                    columns++;
                    if (terrain.isWater(x, z)) {
                        wet++;
                        rows.water(area.ahead(x, z), terrain.waterSurface(x, z));
                    } else {
                        rows.land(area.ahead(x, z), terrain.ground(x, z));
                    }
                    if (context.entersWater()) {
                        rows.land(area.ahead(x, z), terrain.ground(x, z));
                    }
                }
            }
        }
        if (isTooWet(wet, columns)) {
            return context.skip(LayoutRefusal.WATER);
        }
        SiteTerraces terraces = SiteTerraces.of(rows, arrangement.breaks(), settings.getTerraces());
        if (terraces == null || terraces.cut() > settings.getMaxCut()) {
            return context.skip(LayoutRefusal.TOO_STEEP);
        }
        double facing = terraces.edges().length > 0 && approach(area) < 0 ? BLOCKED_APPROACH : 0;
        return new Ground(area, terraces, water(wet, columns) + CUT_COST * terraces.cost() + facing);
    }

    private boolean isTooWet(int wet, int columns) {
        return columns == 0 || !context.entersWater() && !settings.getObjects().isEmpty() && wet > columns * MAX_WATER;
    }

    private double water(int wet, int columns) {
        return context.entersWater() ? 0 : WATER_COST * wet / columns;
    }

    /** The share of the objects the ground is too uneven for; all of them when it is so for the one in the middle. */
    private double empty(SiteArea area) {
        List<LayoutBounds> plots = plots(area);
        int uneven = 0;
        for (LayoutBounds plot : plots) {
            if (rise(plot) > allowedRise(settings, plot)) {
                if (uneven++ == 0 && plot == plots.getFirst() && foothold == null && !settings.getCenter().isEmpty()) {
                    return 1;
                }
            }
        }
        return (double) uneven / Math.max(1, plots.size());
    }

    /** The most the ground of a plot may rise for an object to stand on it. */
    static int allowedRise(IrisSiteLayout settings, LayoutBounds plot) {
        int length = Math.max(plot.width(), plot.depth());
        return UNEVEN + (int) Math.ceil((length <= SMALL ? Math.max(1, settings.getMaxSlope()) : settings.getMaxSlope()) * length);
    }

    private int rise(LayoutBounds plot) {
        int lowest = Integer.MAX_VALUE;
        int highest = Integer.MIN_VALUE;
        for (int x = plot.minX(); x <= plot.maxX(); x++) {
            for (int z = plot.minZ(); z <= plot.maxZ(); z++) {
                int height = terrain.ground(x, z);
                lowest = Math.min(lowest, height);
                highest = Math.max(highest, height);
            }
        }
        return highest - lowest;
    }

    private Ground entered(Ground ground) {
        return kept || ground.terraces() != null && ground.terraces().edges().length > 0 ? ground
                : new Ground(entered(ground.area()), ground.terraces(), ground.cost());
    }

    /** Turns the entrance to the low side where the land falls away, and never to water or a cliff. */
    private SiteArea entered(SiteArea area) {
        boolean turns = area.round() || area.across() == area.along();
        SiteArea best = area;
        double bestScore = Double.NEGATIVE_INFINITY;
        for (int turn = 0; turn < SIDES.length; turn += turns ? 1 : 2) {
            SiteArea turned = area.moved(area.x(), area.z(), area.front().turned(turn));
            double score = approach(turned);
            if (score > bestScore) {
                best = turned;
                bestScore = score;
            }
        }
        return best;
    }

    private double approach(SiteArea area) {
        int middle = terrain.ground(area.x(), area.z());
        int drop = middle - terrain.ground(area.worldX(0, area.along()), area.worldZ(0, area.along()));
        double score = drop >= DOWNHILL_DROP ? drop : 0;
        for (int ahead = 0; ahead <= area.along() + APPROACH; ahead += COLUMN_STEP) {
            int x = area.worldX(0, ahead);
            int z = area.worldZ(0, ahead);
            boolean cliff = ahead >= area.along() && Math.abs(terrain.ground(x, z) - terrain.ground(area.worldX(0, ahead + COLUMN_STEP), area.worldZ(0, ahead + COLUMN_STEP))) >= CLIFF;
            if (cliff || terrain.isWater(x, z)) {
                score -= BLOCKED_APPROACH;
            }
        }
        return score;
    }

    /**
     * @param terraces the heights of a LEVEL site; null for the others
     * @param cost     how much is wrong with the ground, 0 for level dry land where the site was asked to be
     */
    record Ground(SiteArea area, SiteTerraces terraces, double cost) {
    }
}
