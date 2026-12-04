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

package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.cave.IrisCaveProfile;
import art.arcane.iris.generation.runtime.GenerationFailures;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.structure.object.IrisObjectPlacement;
import art.arcane.volmlib.util.collection.KList;

import java.util.function.Supplier;

/**
 * Rolls and runs the authored object placers of an origin chunk in their fixed order: surface biome, cave biome,
 * region surface, region cave. Both cave scopes share one anchor search.
 */
final class ObjectPlacerScopes {
    private final EngineMantle engineMantle;
    private final ObjectPlacementResolver resolver;
    private final SurfaceObjectPlacer surfacePlacer;
    private final CaveObjectPlacer cavePlacer;

    ObjectPlacerScopes(EngineMantle engineMantle, ObjectPlacementResolver resolver, ContainedCaveObjectPlacer containedPlacer) {
        this.engineMantle = engineMantle;
        this.resolver = resolver;
        this.surfacePlacer = new SurfaceObjectPlacer(engineMantle, resolver);
        this.cavePlacer = new CaveObjectPlacer(engineMantle, resolver, containedPlacer);
    }

    private record Pass(ObjectOrigin origin, ObjectPlacementTally tally) {
    }

    ObjectPlacementTally place(ObjectOrigin origin, IrisBiome surfaceBiome, IrisBiome caveBiome, IrisRegion region) {
        Pass pass = new Pass(origin, new ObjectPlacementTally());
        IrisCaveProfile biomeCaveProfile = resolver.resolveCaveProfile(caveBiome.getCaveProfile(), region.getCaveProfile());
        IrisCaveProfile regionCaveProfile = resolver.resolveCaveProfile(region.getCaveProfile(), caveBiome.getCaveProfile());
        CaveAnchorSearch anchors = new CaveAnchorSearch(engineMantle, origin.writer());
        placeSurface(pass, ObjectPlacementTally.Scope.BIOME_SURFACE, surfaceBiome.getSurfaceObjects(), surfaceBiome.getLoadKey());
        placeCave(pass, ObjectPlacementTally.Scope.BIOME_CAVE, caveBiome.getCarvingObjects(),
                new CaveObjectPlacer.Target(biomeCaveProfile, caveBiome.getLoadKey(), anchors), caveBiome.getLoadKey());
        placeSurface(pass, ObjectPlacementTally.Scope.REGION_SURFACE, region.getSurfaceObjects(), region.getLoadKey());
        placeCave(pass, ObjectPlacementTally.Scope.REGION_CAVE, region.getCarvingObjects(),
                new CaveObjectPlacer.Target(regionCaveProfile, null, anchors), region.getLoadKey());
        return pass.tally();
    }

    private void placeSurface(Pass pass, ObjectPlacementTally.Scope scope, KList<IrisObjectPlacement> placements, String ownerKey) {
        for (IrisObjectPlacement placement : placements) {
            boolean triggered = ObjectPlacementChance.rollsSurface(pass.origin().rng(), placement)
                    && !placement.isCompatExcluded(engineMantle.getData());
            run(pass, scope, placement, triggered, ownerKey,
                    () -> surfacePlacer.place(pass.origin(), placement, scope.key()));
        }
    }

    private void placeCave(
            Pass pass,
            ObjectPlacementTally.Scope scope,
            KList<IrisObjectPlacement> placements,
            CaveObjectPlacer.Target target,
            String ownerKey
    ) {
        for (IrisObjectPlacement placement : placements) {
            if (!placement.getCarvingSupport().supportsCarving()) {
                continue;
            }
            boolean triggered = ObjectPlacementChance.rollsCarving(pass.origin().rng(), placement)
                    && !placement.isCompatExcluded(engineMantle.getData());
            run(pass, scope, placement, triggered, ownerKey,
                    () -> cavePlacer.place(pass.origin(), placement, scope.key(), target));
        }
    }

    private static void run(
            Pass pass,
            ObjectPlacementTally.Scope scope,
            IrisObjectPlacement placement,
            boolean triggered,
            String ownerKey,
            Supplier<ObjectPlacementCounts> placer
    ) {
        ObjectOrigin origin = pass.origin();
        pass.tally().checked(scope);
        traceChance(origin, scope, placement, triggered);
        if (!triggered) {
            return;
        }
        pass.tally().triggered(scope);
        try {
            pass.tally().add(placer.get());
        } catch (Throwable e) {
            GenerationFailures.skipPlacement(e, "object", placement.getPlace().toString(", "),
                    origin.minBlockX(), -1, origin.minBlockZ(), ownerKey);
            pass.tally().failed();
        }
    }

    private static void traceChance(ObjectOrigin origin, ObjectPlacementTally.Scope scope, IrisObjectPlacement placement, boolean triggered) {
        if (!origin.traceRegen()) {
            return;
        }
        IrisLogging.debug("Regen object placer chance: chunk=" + origin.chunkX() + "," + origin.chunkZ()
                + " scope=" + scope.key()
                + " chanceResult=" + triggered
                + " chanceBase=" + placement.getChance()
                + " densityMid=" + placement.getDensity()
                + " objects=" + placement.getPlace().size());
    }
}
