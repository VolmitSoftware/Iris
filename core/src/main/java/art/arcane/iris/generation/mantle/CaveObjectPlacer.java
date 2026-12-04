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

import art.arcane.iris.generation.cave.IrisCaveProfile;
import art.arcane.iris.generation.runtime.GenerationFailures;
import art.arcane.iris.generation.runtime.PackRuntime;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.object.IrisObjectPlacement;
import art.arcane.iris.structure.object.IrisObjectPlacementAlignment;
import art.arcane.volmlib.util.math.RNG;

/** Places one biome or region carving placer's objects at cave anchors of its origin chunk. */
final class CaveObjectPlacer {
    private static final String MARKER_CONTEXT = "cave";

    private final EngineMantle engineMantle;
    private final ObjectPlacementResolver resolver;
    private final ContainedCaveObjectPlacer containedPlacer;

    CaveObjectPlacer(EngineMantle engineMantle, ObjectPlacementResolver resolver, ContainedCaveObjectPlacer containedPlacer) {
        this.engineMantle = engineMantle;
        this.resolver = resolver;
        this.containedPlacer = containedPlacer;
    }

    /** The cave a placer targets: its profile, the cave biome anchors must belong to, and the shared anchor search. */
    record Target(IrisCaveProfile caveProfile, String expectedCaveBiomeKey, CaveAnchorSearch anchors) {
    }

    private record Run(ObjectOrigin origin, IrisObjectPlacement placement, Target target, CaveRejectLog.PlacerRun rejects) {
        CaveAnchorSettings anchorSettings() {
            return rejects.anchorSettings();
        }
    }

    ObjectPlacementCounts place(ObjectOrigin origin, IrisObjectPlacement objectPlacement, String scope, Target target) {
        int density = objectPlacement.getDensity(origin.rng(), origin.minBlockX(), origin.minBlockZ(),
                PackRuntime.of(engineMantle.getEngine(), engineMantle.getData()));
        CaveAnchorSettings anchorSettings = CaveAnchorSettings.resolve(objectPlacement, target.caveProfile());
        CaveRejectLog.PlacerRun rejects = new CaveRejectLog.PlacerRun(engineMantle.getEngine().getEnvironment().settings(), scope, origin.chunkX(), origin.chunkZ(), objectPlacement, density, anchorSettings);
        Run run = new Run(origin, objectPlacement, target, rejects);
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
            run.rejects().reject(CaveRejectLog.Reason.NULL_OBJECT, null, densityIndex, null, null);
            return;
        }
        CavePlacementAnchor anchor = run.target().anchors().find(rng, origin.minBlockX(), origin.minBlockZ(),
                run.anchorSettings(), run.target().expectedCaveBiomeKey(), run.placement().isUnderwater());
        if (anchor == null) {
            counts.rejected();
            run.rejects().reject(CaveRejectLog.Reason.NO_ANCHOR, object, densityIndex, null, null);
            return;
        }
        placeAtAnchor(run, object, anchor, densityIndex, counts);
    }

    private void placeAtAnchor(Run run, IrisObject object, CavePlacementAnchor anchor, int densityIndex, ObjectPlacementCounts counts) {
        ObjectOrigin origin = run.origin();
        ObjectPassPlacer writer = origin.writer();
        int id = origin.placementId();
        IrisObjectPlacement placement = resolver.resolveCavePlacement(run.placement(), object, run.target().caveProfile());
        try {
            int continuation = writer.beginObjectPlacement(placement.waterRule());
            ContainedCaveObjectPlacer.Result contained = containedPlacer.place(
                    writer,
                    new ContainedCaveObjectPlacer.Request(object, placement, anchor, IrisObjectPlacementAlignment.CENTER,
                            run.anchorSettings().minDepthBelowSurface()),
                    new ContainedCaveObjectPlacer.Marking(id, MARKER_CONTEXT, ObjectPlacementMarkers.isTreePlacement(object, placement)),
                    origin.rng());
            if (contained.committed()) {
                writer.recordObjectPlacement(continuation);
                counts.placed();
            } else {
                counts.rejected();
                run.rejects().reject(rejectReason(contained), object, densityIndex, anchor.y(), null);
            }
            traceResult(run, object, contained, anchor, densityIndex);
        } catch (Exception e) {
            GenerationFailures.skipPlacement(e, "cave object", object.getLoadKey(), origin.minBlockX(), anchor.y(), origin.minBlockZ(), run.rejects().scope());
            counts.failed();
            run.rejects().reject(CaveRejectLog.Reason.EXCEPTION, object, densityIndex, anchor.y(), e);
        } finally {
            writer.endObjectPlacement();
        }
    }

    private static CaveRejectLog.Reason rejectReason(ContainedCaveObjectPlacer.Result contained) {
        if (contained.resultY() < 0) {
            return CaveRejectLog.Reason.PLACE_NEGATIVE;
        }
        if (contained.commitResult() == CaveObjectPlacementTransaction.CommitResult.REJECTED_BOUNDS) {
            return CaveRejectLog.Reason.CONTAINMENT;
        }
        return CaveRejectLog.Reason.NO_WRITES;
    }

    private static void traceNullObject(Run run, int densityIndex) {
        ObjectOrigin origin = run.origin();
        if (!origin.traceRegen()) {
            return;
        }
        IrisLogging.debug("Regen cave object placement null object: chunk=" + origin.chunkX() + "," + origin.chunkZ()
                + " scope=" + run.rejects().scope()
                + " densityIndex=" + densityIndex
                + " density=" + run.rejects().density()
                + " placementKeys=" + run.placement().getPlace().toString(","));
    }

    private static void traceResult(Run run, IrisObject object, ContainedCaveObjectPlacer.Result contained,
                                    CavePlacementAnchor anchor, int densityIndex) {
        ObjectOrigin origin = run.origin();
        if (!origin.traceRegen()) {
            return;
        }
        IrisLogging.debug("Regen cave object placement result: chunk=" + origin.chunkX() + "," + origin.chunkZ()
                + " scope=" + run.rejects().scope()
                + " object=" + object.getLoadKey()
                + " resultY=" + contained.resultY()
                + " anchorY=" + anchor.y()
                + " px=" + anchor.x()
                + " pz=" + anchor.z()
                + " wroteBlocks=" + contained.committed()
                + " densityIndex=" + densityIndex
                + " density=" + run.rejects().density());
    }
}
