/*
 * Iris is a World Generator for Minecraft Bukkit Servers
 * Copyright (c) 2022 Arcane Arts (Volmit Software)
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

package art.arcane.iris.structure.object;


import art.arcane.volmlib.util.documentation.Description;

import java.util.function.Supplier;

@Description("Object Place modes are useful for positioning objects just right. The default value is CENTER_HEIGHT.")
public enum ObjectPlaceMode {
    @Description("The default place mode. This mode picks a center point (where the center of the object will be) and takes the height. That height is used for the whole object. An object of a recipe rests on the ground under its own lowest blocks instead, and copies of a cluster that stand on the ground each rest on their own, so nothing hangs over a slope.")

    CENTER_HEIGHT(PlacementModuleCenterHeight::new),

    @Description("Samples a lot of points where the object will cover (horizontally) and picks the highest height, that height is then used to place the object. This mode is useful for preventing any part of your object from being buried though it will float off of cliffs.")

    MAX_HEIGHT(() -> new PlacementModuleHeight(PlacementModuleHeight.Mode.MAX, false)),

    @Description("Samples only 4 points where the object will cover (horizontally) and picks the highest height, that height is then used to place the object. This mode is useful for preventing any part of your object from being buried though it will float off of cliffs.\"")

    FAST_MAX_HEIGHT(() -> new PlacementModuleHeight(PlacementModuleHeight.Mode.MAX, true)),

    @Description("Samples a lot of points where the object will cover (horizontally) and picks the lowest height, that height is then used to place the object. This mode is useful for preventing any part of your object from overhanging a cliff though it gets buried a lot")
    MIN_HEIGHT(() -> new PlacementModuleHeight(PlacementModuleHeight.Mode.MIN, false)),

    @Description("Samples only 4 points where the object will cover (horizontally) and picks the lowest height, that height is then used to place the object. This mode is useful for preventing any part of your object from overhanging a cliff though it gets buried a lot")

    FAST_MIN_HEIGHT(() -> new PlacementModuleHeight(PlacementModuleHeight.Mode.MIN, true)),

    @Description("Stilting is MAX_HEIGHT but it repeats the bottom most block of your object until it hits the surface. This is expensive because it has to first sample every height value for each x,z position of your object. Avoid using this unless its structures for performance reasons.")

    STILT(() -> new PlacementModuleStilt(PlacementModuleStilt.Mode.DEFAULT, false)),

    @Description("Just like stilting but very inaccurate. Useful for stilting a lot of objects without too much care on accuracy (you can use the over-stilt value to force stilts under ground further)")

    FAST_STILT(() -> new PlacementModuleStilt(PlacementModuleStilt.Mode.DEFAULT,  true)),

    @Description("Stilting is MIN_HEIGHT but it repeats the bottom most block of your object until it hits the surface. This is expensive because it has to first sample every height value for each x,z position of your object. Avoid using this unless its structures for performance reasons.")

    MIN_STILT(() -> new PlacementModuleStilt(PlacementModuleStilt.Mode.MIN,  false)),

    @Description("Just like MIN_STILT but very inaccurate. Useful for stilting a lot of objects without too much care on accuracy (you can use the over-stilt value to force stilts under ground further)")

    FAST_MIN_STILT(() -> new PlacementModuleStilt(PlacementModuleStilt.Mode.MIN,  true)),

    @Description("Stilting is CENTER_HEIGHT but it repeats the bottom most block of your object until it hits the surface. This is expensive because it has to first sample every height value for each x,z position of your object. Avoid using this unless its structures for performance reasons.")

    CENTER_STILT(() -> new PlacementModuleStilt(PlacementModuleStilt.Mode.CENTER,  false)),

    @Description("Erode stilting tapers columns downward like an ice cream cone. Blocks near the center extend deepest while edge blocks drop off first. Blocks are randomly skipped in the lower portion for a rough organic eroded texture.")

    ERODE_STILT(() -> new PlacementModuleStilt(PlacementModuleStilt.Mode.ERODE, false)),

    @Description("In caves, moves the object down until it rests on the carved floor at its authored size, seating on the stem or trunk when the bottom layer has one. Gaps of up to 8 blocks under rock and soil bottoms are closed with rock, longer drops get a short ragged root, and ore, mushroom, log and leaf blocks are never repeated. A placement with no floor in reach is dropped. Outside caves it extends the bottom block toward solid ground. Tune with stilt-settings (organicMaxScan, organicJitter, organicScratch).")

    ORGANIC_STILT(() -> new PlacementModuleStilt(PlacementModuleStilt.Mode.ORGANIC,  false)),

    @Description("Hangs the object upside-down from a cave ceiling. The object is flipped vertically (its tip points down like a stalactite), stairs, slabs, buds and dripstone in it are turned over with it, and it is moved up until it touches the carved roof. Gaps follow the same rock rules as ORGANIC_STILT, and a placement with no roof in reach is dropped. Use inside caves; tune with stilt-settings (organicMaxScan, organicJitter, organicScratch).")

    CEILING_HANG(() -> new PlacementModuleStilt(PlacementModuleStilt.Mode.CEILING, false)),

    @Description("Anchors the object at the terrain surface (plus translate.y) like CENTER_HEIGHT, then bends the surrounding terrain to be flush with the object's base. Columns inside the object footprint are raised (or lowered) to meet the base, and the deformation falls off parabolically out to a radius so the terrain smoothly blends back to its natural height. Use this to seat a floating/translated object on the ground without a flat stilt disc, e.g. a cube translated up 10 on a mountain pulls the terrain up to meet it. Tune with vacuum-settings (radius, falloff).")

    VACUUM(PlacementModuleCenterHeight::new),

    @Description("VACUUM with a larger radius and finer per-column sampling for the smoothest terrain blend. More expensive.")

    VACUUM_HIGH(PlacementModuleCenterHeight::new),

    @Description("VACUUM with a smaller radius and coarser sampling for performance. Use when seating many objects.")

    VACUUM_FAST(PlacementModuleCenterHeight::new),

    @Description("VACUUM whose falloff radius is perturbed by noise per column, so the terrain meets the object with an irregular organic edge rather than a clean parabolic bowl.")

    VACUUM_ORGANIC(PlacementModuleCenterHeight::new),

    @Description("VACUUM whose terrain bend is bent by smooth coherent simplex noise so the surface meets the object with a gently rolling, wavy slope instead of the ragged white-noise edge of VACUUM_ORGANIC or a clean parabolic bowl. The object itself still seats flush; the waves fade to zero under the object and at the outer rim, peaking across the mid-slope. Tune with vacuum-settings (waveAmplitude, waveScale).")

    VACUUM_WAVY(PlacementModuleCenterHeight::new),

    @Description("Samples the height of the terrain at every x,z position of your object and pushes it down to the surface. It's pretty much like a melt function over the terrain.")

    PAINT(PlacementModulePaint::new),

    @Description("Places the object in pure air at an absolute Y driven entirely by translate.y (plus optional translate.yRandom). Terrain height, underwater, and carving anchor checks are skipped. Use this for floating islands, sky structures, clouds, or blimps where the object must not be translated to the ground.")

    FLOATING(PlacementModuleFloating::new),

    @Description("Raw stamp at the caller-supplied (x, y, z). No terrain sampling, no stilting, no Y recomputation, no underwater or carving anchor guards. Used internally to route native Minecraft structure pieces (villages etc.) through the Iris object placer.")

    STRUCTURE_PIECE(() -> lifecycle -> PlacementModuleAnchor.install(lifecycle,
            (context, state, ignored) -> state.y = context.yv));


    private final Supplier<? extends PlacementModule> factory;

    ObjectPlaceMode(Supplier<? extends PlacementModule> factory) {
        this.factory = factory;
    }

    PlacementLifecycle createLifecycle() {
        PlacementLifecycleBuilder lifecycle = new PlacementLifecycleBuilder();
        install(lifecycle);
        return lifecycle.build();
    }

    void install(PlacementLifecycleBuilder lifecycle) {
        new PlacementModulePreparation().install(lifecycle);
        new PlacementModuleSlope().install(lifecycle);
        factory.get().install(lifecycle);
        new PlacementModuleAnchor().install(lifecycle);
        PlacementModulePaint.installProjection(lifecycle);
        new PlacementModuleGroundFilter(this == ORGANIC_STILT || this == CEILING_HANG
                ? PlacementModuleStilt.SEAT : PlacementModuleAnchor.FINAL_HEIGHT).install(lifecycle);
        new PlacementModuleSurfaceSupport().install(lifecycle);
        new PlacementModuleLimits().install(lifecycle);
        new PlacementModuleNativeStructureProtection().install(lifecycle);
        new PlacementModuleBounds().install(lifecycle);
        new PlacementModuleCollision().install(lifecycle);
        new PlacementModuleTreeGrounding().install(lifecycle);
        new PlacementModuleBore().install(lifecycle);
        new PlacementModuleBlocks().install(lifecycle);
        PlacementLifecycleDependency finish = switch (this) {
            case STILT, FAST_STILT, MIN_STILT, FAST_MIN_STILT, CENTER_STILT, ERODE_STILT, ORGANIC_STILT, CEILING_HANG ->
                    PlacementModuleStilt.FILL;
            case VACUUM, VACUUM_HIGH, VACUUM_FAST, VACUUM_ORGANIC, VACUUM_WAVY -> {
                new PlacementModuleVacuum().install(lifecycle);
                yield PlacementModuleVacuum.FINISH;
            }
            default -> PlacementModuleBlocks.COMPLETE;
        };
        new PlacementModuleSnow(finish).install(lifecycle);
    }


}
