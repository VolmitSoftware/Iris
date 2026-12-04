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
import art.arcane.iris.generation.cave.CarvingMode;
import art.arcane.iris.generation.runtime.GenerationFailures;
import art.arcane.iris.generation.runtime.PackRuntime;
import art.arcane.iris.generation.runtime.UpperDimensionContext;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.structure.object.IrisAxisRotationClamp;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.object.IrisObjectPlacement;
import art.arcane.iris.structure.object.IrisObjectRotation;
import art.arcane.iris.structure.object.ObjectPlaceMode;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.math.RNG;

/**
 * Hangs the upper dimension's surface objects upside down from its underside, so an inverted world above the
 * terrain grows its trees and rocks downward.
 */
final class UpperObjectPlacer {
    private static final String MARKER_CONTEXT = "upper";
    private static final int CEILING_CLEARANCE_BLOCKS = 2;
    private static final int MINIMUM_ANCHOR_Y = 1;
    private static final double UPSIDE_DOWN_DEGREES = 180D;
    private static final double ROTATION_INTERVAL_DEGREES = 90D;

    private final EngineMantle engineMantle;

    UpperObjectPlacer(EngineMantle engineMantle) {
        this.engineMantle = engineMantle;
    }

    private record Run(ObjectOrigin origin, IrisObjectPlacement placement, UpperDimensionContext upper, boolean forcePlace, String scope) {
    }

    /** The placement an upper object is placed with: centred on its anchor, flipped and allowed anywhere. */
    static IrisObjectPlacement invertedPlacement(IrisObjectPlacement source, String... objectKeys) {
        IrisObjectPlacement inverted = source.toPlacement(objectKeys);
        inverted.setMode(ObjectPlaceMode.CENTER_HEIGHT);
        inverted.setRotation(upsideDownRotation());
        inverted.setCarvingSupport(CarvingMode.ANYWHERE);
        return inverted;
    }

    void place(ObjectOrigin origin, int centerX, int centerZ, UpperDimensionContext upper, IrisDimension dimension) {
        IrisBiome upperBiome = upper.getUpperBiome(centerX, centerZ);
        IrisRegion upperRegion = upper.getUpperRegion(centerX, centerZ);
        if (upperBiome == null && upperRegion == null) {
            return;
        }
        boolean forcePlace = dimension.isUpperObjectsForcePlace();
        if (upperBiome != null) {
            placeAll(origin, upperBiome.getSurfaceObjects(), upper, forcePlace, "upper-biome-surface", upperBiome.getLoadKey());
        }
        if (upperRegion != null) {
            placeAll(origin, upperRegion.getSurfaceObjects(), upper, forcePlace, "upper-region-surface", upperRegion.getLoadKey());
        }
    }

    private void placeAll(
            ObjectOrigin origin,
            KList<IrisObjectPlacement> placements,
            UpperDimensionContext upper,
            boolean forcePlace,
            String scope,
            String ownerKey
    ) {
        for (IrisObjectPlacement placement : placements) {
            if (!ObjectPlacementChance.rollsSurface(origin.rng(), placement) || placement.isCompatExcluded(engineMantle.getData())) {
                continue;
            }
            try {
                placeObjects(new Run(origin, placement, upper, forcePlace, scope));
            } catch (Exception e) {
                GenerationFailures.skipPlacement(e, "upper object", placement.getPlace().toString(", "),
                        origin.minBlockX(), -1, origin.minBlockZ(), ownerKey);
            }
        }
    }

    private void placeObjects(Run run) {
        int worldHeight = engineMantle.getEngine().getHeight();
        ObjectOrigin origin = run.origin();
        int density = run.placement().getDensity(origin.rng(), origin.minBlockX(), origin.minBlockZ(),
                PackRuntime.of(engineMantle.getEngine(), engineMantle.getData()));
        for (int densityIndex = 0; densityIndex < density; densityIndex++) {
            attempt(run, worldHeight);
        }
    }

    private void attempt(Run run, int worldHeight) {
        ObjectOrigin origin = run.origin();
        RNG rng = origin.rng();
        IrisObject object = run.placement().scaleObject(rng, run.placement().getObject(run.upper(), rng), run.upper().getDimension());
        if (object == null) {
            return;
        }
        int x = origin.randomBlockX();
        int z = origin.randomBlockZ();
        int upperSurfaceY = run.upper().getEffectiveSurfaceY(x, z);
        if (upperSurfaceY >= worldHeight - CEILING_CLEARANCE_BLOCKS) {
            return;
        }
        int anchorY = upperSurfaceY - 1 - Math.floorDiv(object.getH(), 2);
        if (anchorY <= MINIMUM_ANCHOR_Y) {
            return;
        }
        int id = origin.placementId();
        IrisObjectPlacement placement = invertedPlacement(run.placement(), object.getLoadKey());
        if (run.forcePlace()) {
            placement.setForcePlace(true);
        }
        if (!ObjectTransitionGuard.allowsObjectPlacement(origin.complex(), object, placement, x, z)) {
            return;
        }
        int result = placeInverted(run, object, placement, x, anchorY, z, id);
        traceResult(run, object, anchorY, upperSurfaceY, result);
    }

    private int placeInverted(Run run, IrisObject object, IrisObjectPlacement placement, int x, int anchorY, int z, int id) {
        ObjectPassPlacer writer = run.origin().writer();
        boolean treePlacement = ObjectPlacementMarkers.isTreePlacement(object, run.placement());
        String marker = ObjectPlacementMarkers.placementMarker(object, id, MARKER_CONTEXT);
        int continuation = writer.beginObjectPlacement(placement.waterRule());
        try {
            int result = object.place(x, anchorY, z, writer, placement, run.origin().rng(),
                    ObjectPlacementMarkers.markingWithTreasure(writer, marker, treePlacement, placement),
                    null, engineMantle.getData());
            if (result >= 0) {
                writer.recordObjectPlacement(continuation);
            }
            return result;
        } finally {
            writer.endObjectPlacement();
        }
    }

    private static void traceResult(Run run, IrisObject object, int anchorY, int upperSurfaceY, int result) {
        ObjectOrigin origin = run.origin();
        if (!origin.traceRegen()) {
            return;
        }
        IrisLogging.debug("Upper object placement: chunk=" + origin.chunkX() + "," + origin.chunkZ()
                + " scope=" + run.scope()
                + " object=" + object.getLoadKey()
                + " anchorY=" + anchorY
                + " upperSurfaceY=" + upperSurfaceY
                + " resultY=" + result
                + " forcePlace=" + run.forcePlace());
    }

    private static IrisObjectRotation upsideDownRotation() {
        IrisObjectRotation rotation = new IrisObjectRotation();
        rotation.setEnabled(true);
        rotation.setXAxis(new IrisAxisRotationClamp(true, true, UPSIDE_DOWN_DEGREES, UPSIDE_DOWN_DEGREES, ROTATION_INTERVAL_DEGREES));
        rotation.setYAxis(new IrisAxisRotationClamp(true, false, 0D, 0D, ROTATION_INTERVAL_DEGREES));
        rotation.setZAxis(new IrisAxisRotationClamp());
        return rotation;
    }
}
