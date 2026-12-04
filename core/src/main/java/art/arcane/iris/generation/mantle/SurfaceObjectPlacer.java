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

import art.arcane.iris.generation.runtime.GenerationFailures;
import art.arcane.iris.generation.runtime.PackRuntime;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.structure.object.IObjectPlacer;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.object.IrisObjectPlacement;
import art.arcane.volmlib.util.math.RNG;

/** Places one biome or region surface placer's objects at random columns of its origin chunk. */
final class SurfaceObjectPlacer {
    private static final String MARKER_CONTEXT = "surface";

    private final EngineMantle engineMantle;
    private final ObjectPlacementResolver resolver;

    SurfaceObjectPlacer(EngineMantle engineMantle, ObjectPlacementResolver resolver) {
        this.engineMantle = engineMantle;
        this.resolver = resolver;
    }

    private record Run(ObjectOrigin origin, IrisObjectPlacement placement, String scope, int density) {
    }

    ObjectPlacementCounts place(ObjectOrigin origin, IrisObjectPlacement objectPlacement, String scope) {
        int density = objectPlacement.getDensity(origin.rng(), origin.minBlockX(), origin.minBlockZ(),
                PackRuntime.of(engineMantle.getEngine(), engineMantle.getData()));
        Run run = new Run(origin, objectPlacement, scope, density);
        ObjectPlacementCounts counts = new ObjectPlacementCounts();
        for (int densityIndex = 0; densityIndex < density; densityIndex++) {
            counts.attempted();
            attempt(run, densityIndex, counts);
        }
        return counts;
    }

    private void attempt(Run run, int densityIndex, ObjectPlacementCounts counts) {
        ObjectOrigin origin = run.origin();
        RNG rng = origin.rng();
        IrisObject object = run.placement().scaleObject(rng, run.placement().getObject(origin.complex(), rng),
                engineMantle.getEngine().getDimension());
        if (object == null) {
            counts.nullObject();
            traceNullObject(run, densityIndex);
            return;
        }
        int x = origin.randomBlockX();
        int z = origin.randomBlockZ();
        IrisObjectPlacement placement = resolver.resolveEffectivePlacement(run.placement(), object);
        if (!ObjectTransitionGuard.allowsObjectPlacement(origin.complex(), object, placement, x, z)) {
            counts.rejected();
            return;
        }
        boolean treePlacement = ObjectPlacementMarkers.isTreePlacement(object, placement);
        int id = origin.placementId();
        boolean golden = origin.golden();
        ObjectPassPlacer writer = origin.writer();
        IObjectPlacer placePlacer = golden ? new GoldenDebugObjectPlacer(writer, run.scope() + "/" + object.getLoadKey()) : writer;
        if (golden) {
            IrisLogging.debug("Goldendebug object attempt: chunk=" + origin.chunkX() + "," + origin.chunkZ()
                    + " scope=" + run.scope()
                    + " object=" + object.getLoadKey()
                    + " densityIndex=" + densityIndex
                    + " xx=" + x
                    + " zz=" + z
                    + " mode=" + placement.getMode());
        }
        try {
            String marker = ObjectPlacementMarkers.placementMarker(object, id, MARKER_CONTEXT);
            int continuation = writer.beginObjectPlacement(placement.waterRule());
            int result = object.place(x, z, placePlacer, placement, rng,
                    ObjectPlacementMarkers.markingWithTreasure(writer, marker, treePlacement, placement),
                    null, engineMantle.getData());
            if (result >= 0) {
                writer.recordObjectPlacement(continuation);
                counts.placed();
            } else {
                counts.rejected();
            }
            traceResult(run, object, result, x, z, densityIndex);
        } catch (Throwable e) {
            GenerationFailures.skipPlacement(e, "object", object.getLoadKey(), origin.minBlockX(), -1, origin.minBlockZ(), run.scope());
            counts.failed();
        } finally {
            writer.endObjectPlacement();
        }
    }

    private static void traceNullObject(Run run, int densityIndex) {
        ObjectOrigin origin = run.origin();
        if (!origin.traceRegen()) {
            return;
        }
        IrisLogging.debug("Regen object placement null object: chunk=" + origin.chunkX() + "," + origin.chunkZ()
                + " scope=" + run.scope()
                + " densityIndex=" + densityIndex
                + " density=" + run.density()
                + " placementKeys=" + run.placement().getPlace().toString(","));
    }

    private static void traceResult(Run run, IrisObject object, int result, int x, int z, int densityIndex) {
        ObjectOrigin origin = run.origin();
        if (origin.golden()) {
            IrisLogging.debug("Goldendebug object result: chunk=" + origin.chunkX() + "," + origin.chunkZ()
                    + " scope=" + run.scope()
                    + " object=" + object.getLoadKey()
                    + " resultY=" + result
                    + " fallback=surface");
        }
        if (origin.traceRegen()) {
            IrisLogging.debug("Regen object placement result: chunk=" + origin.chunkX() + "," + origin.chunkZ()
                    + " scope=" + run.scope()
                    + " object=" + object.getLoadKey()
                    + " resultY=" + result
                    + " px=" + x
                    + " pz=" + z
                    + " fallback=surface"
                    + " densityIndex=" + densityIndex
                    + " density=" + run.density());
        }
    }
}
