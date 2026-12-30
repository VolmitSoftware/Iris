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

import art.arcane.iris.generation.procedural.ProceduralInputs;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.structure.placement.IrisStructure;
import art.arcane.iris.structure.placement.PlacedStructurePiece;
import art.arcane.volmlib.util.collection.KList;

import java.lang.ref.SoftReference;
import java.util.List;

/**
 * One planned site of a structure. Finding it only takes the plan; its objects are baked when they are first asked for,
 * once for every thread that asks.
 */
public final class LayoutSite {
    /** How many blocks stay between a dungeon and what stands above it. */
    private static final int ROOF = 4;

    private final IrisData data;
    private final String structure;
    private final LayoutPlan plan;
    /** What planning baked, until the site is baked itself. */
    private final SoftReference<SiteObjects> objects;
    private SoftReference<PieceBaker.BakedSite> baked = new SoftReference<>(null);

    private LayoutSite(IrisData data, String structure, LayoutPlan plan, SiteObjects objects) {
        this.data = data;
        this.structure = structure;
        this.plan = plan;
        this.objects = new SoftReference<>(objects);
    }

    /**
     * Plans the structure's layout around a position.
     *
     * @param y           the ground for a surface site, the start room's floor for an underground one
     * @param fixedHeight whether the placement gives the site that height, wherever the ground lies
     * @param entersWater whether objects may stand in water
     */
    public static LayoutAttempt plan(IrisData data, IrisStructure structure, PieceCatalog pieces, LayoutTerrain terrain,
                                     int x, int y, int z, boolean fixedHeight, long seed, boolean entersWater) {
        return plan(data, structure, pieces, terrain, x, y, z, fixedHeight, radius(structure), seed, entersWater, structure.requireLayout().style(seed), JoinLog.NONE);
    }

    /**
     * Like the other one for a site on the ground, with {@code style} instead of the theme and decay the layout would roll.
     *
     * @param log takes down how hand-built pieces are joined
     */
    public static LayoutAttempt plan(IrisData data, IrisStructure structure, PieceCatalog pieces, LayoutTerrain terrain,
                                     int x, int y, int z, long seed, boolean entersWater, ProceduralInputs style, JoinLog log) {
        return plan(data, structure, pieces, terrain, x, y, z, false, radius(structure), seed, entersWater, style, log);
    }

    /** How far from its center a site of the structure may reach, in blocks. */
    static int radius(IrisStructure structure) {
        return radius(structure.getMaxSizeChunks());
    }

    public static int radius(int maxSizeChunks) {
        return Math.max(1, maxSizeChunks) * 16;
    }

    static LayoutAttempt plan(IrisData data, IrisStructure structure, PieceCatalog pieces, LayoutTerrain terrain,
                           int x, int y, int z, boolean fixedHeight, int radius, long seed, boolean entersWater, ProceduralInputs style, JoinLog log) {
        LayoutPlanner planner = structure.requireLayout().planner();
        if (planner == null) {
            throw new IllegalStateException("The layout sets none of town, compound, site, dungeon or assembly");
        }
        style = IrisLayoutField.apply(structure.requireLayout().getEnvironment(), style, data, x, z);
        LayoutContext context = new LayoutContext(data, x, y, z, fixedHeight, radius, seed, entersWater, style, terrain, pieces, new SiteObjects(data), new LayoutObjections(), log);
        LayoutPlan plan = planner.plan(context);
        if (plan == null) {
            return LayoutAttempt.refused(context.objections().most());
        }
        if (plan.minY() < terrain.minY() || plan.maxY() > terrain.maxY()) {
            return LayoutAttempt.refused(LayoutRefusal.OUTSIDE_WORLD);
        }
        if (!context.reach().contains(plan.bounds())) {
            throw new IllegalStateException("The layout planned " + plan.bounds() + ", outside " + context.reach());
        }
        return new LayoutAttempt(new LayoutSite(data, structure.getLoadKey(), plan, context.objects()), null);
    }

    public LayoutPlan plan() {
        return plan;
    }

    /** The site's objects at their places. Kept only while memory allows, and the same whenever they are baked again. */
    public KList<PlacedStructurePiece> pieces() {
        return baked().pieces();
    }

    /** The plan's ground works, with paths led up to the entrances of its objects. */
    public GroundWorks ground() {
        return baked().ground();
    }

    /** What is left to do where caves meet the site, after its pieces are written. */
    public CaveWorks caves() {
        return baked().caves();
    }

    private synchronized PieceBaker.BakedSite baked() {
        PieceBaker.BakedSite site = baked.get();
        if (site == null) {
            SiteObjects known = objects.get();
            site = PieceBaker.bake(known == null ? new SiteObjects(data) : known, structure, plan);
            objects.clear();
            baked = new SoftReference<>(site);
        }
        return site;
    }

    /** Whether the two sites take the same space. A dungeon leaves the ground above its rooms to others, though not to another dungeon. */
    public boolean overlaps(LayoutSite other) {
        if (!plan.space().intersects(other.plan.space(), 0)) {
            return false;
        }
        List<LayoutBox> dug = plan.dug();
        List<LayoutBox> otherDug = other.plan.dug();
        if (dug.isEmpty() == otherDug.isEmpty()) {
            return true;
        }
        LayoutBox above = dug.isEmpty() ? plan.space() : other.plan.space();
        return (dug.isEmpty() ? otherDug : dug).stream().anyMatch(room -> room.intersects(above, ROOF));
    }
}
