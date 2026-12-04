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
import art.arcane.iris.generation.cave.IrisCaveAnchorMode;
import art.arcane.iris.generation.cave.IrisCaveProfile;
import art.arcane.iris.generation.decoration.IrisProceduralObjects;
import art.arcane.iris.generation.decoration.IrisProceduralPlacement;
import art.arcane.iris.generation.decoration.tree.IrisProceduralTree;
import art.arcane.iris.generation.runtime.GenerationFailures;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.generation.subterrain.SubterrainCell;
import art.arcane.iris.generation.subterrain.SubterrainPlan;
import art.arcane.iris.generation.subterrain.SubterrainPlanner;
import art.arcane.iris.generation.subterrain.SubterrainRoom;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.structure.object.DecayControlPlacer;
import art.arcane.iris.structure.object.IObjectPlacer;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.object.IrisObjectPlacement;
import art.arcane.iris.structure.object.IrisObjectPlacementAlignment;
import art.arcane.iris.structure.object.ObjectPlaceMode;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.math.RNG;

import java.util.HashSet;
import java.util.Set;

/**
 * Places the procedural objects (generated trees, rocks and the like) of the surface biome, the region, the cave
 * biome and every subterrain feature biome that reaches the origin chunk, in that order.
 */
final class ProceduralObjectPlacer {
    private static final String MARKER_CONTEXT = "procedural";
    private static final int CHUNK_MAX_OFFSET = ObjectOrigin.CHUNK_WIDTH - 1;

    private final EngineMantle engineMantle;
    private final ObjectPlacementResolver resolver;
    private final ContainedCaveObjectPlacer containedPlacer;

    ProceduralObjectPlacer(EngineMantle engineMantle, ObjectPlacementResolver resolver, ContainedCaveObjectPlacer containedPlacer) {
        this.engineMantle = engineMantle;
        this.resolver = resolver;
        this.containedPlacer = containedPlacer;
    }

    /** One owner's procedural objects in the origin chunk; the anchor search is shared by all of its placements. */
    private record Source(
            ObjectOrigin origin,
            String scope,
            IrisCaveProfile caveProfile,
            String expectedCaveBiomeKey,
            CaveAnchorSearch anchors,
            IrisComplex complex
    ) {
    }

    /** One procedural placement that passed its chance roll. */
    private record Pass(
            Source source,
            IrisProceduralPlacement procedural,
            IrisObjectPlacement placement,
            CaveAnchorSettings anchorSettings,
            IObjectPlacer placer
    ) {
        boolean carving() {
            return placement.getCarvingSupport() == CarvingMode.CARVING_ONLY;
        }

        boolean treePlacement() {
            return procedural instanceof IrisProceduralTree;
        }

        ObjectOrigin origin() {
            return source.origin();
        }
    }

    void place(ObjectOrigin origin, IrisBiome surfaceBiome, IrisBiome caveBiome, IrisRegion region) {
        placeFromBiome(origin, surfaceBiome, region);
        IrisCaveProfile regionCaveProfile = resolver.resolveCaveProfile(region.getCaveProfile(), caveBiome == null ? null : caveBiome.getCaveProfile());
        placeFrom(origin, region.getProceduralObjects(), region.getName(), regionCaveProfile, null);
        if (caveBiome != null && caveBiome != surfaceBiome) {
            placeFromBiome(origin, caveBiome, region);
        }
        placeFromSubterrainFeatures(origin, surfaceBiome, caveBiome, region);
    }

    private void placeFromSubterrainFeatures(ObjectOrigin origin, IrisBiome surfaceBiome, IrisBiome caveBiome, IrisRegion region) {
        SubterrainPlanner planner = origin.complex().getSubterrainPlanner();
        if (planner == null || planner.isEmpty()) {
            return;
        }
        Set<String> placed = new HashSet<>();
        placed.add(surfaceBiome.getLoadKey());
        if (caveBiome != null) {
            placed.add(caveBiome.getLoadKey());
        }
        int minX = origin.minBlockX();
        int minZ = origin.minBlockZ();
        for (SubterrainPlan plan : planner.plansForBounds(minX, minZ, minX + CHUNK_MAX_OFFSET, minZ + CHUNK_MAX_OFFSET)) {
            if (plan.biome().isEmpty() || !placed.add(plan.biome())) {
                continue;
            }
            IrisBiome featureBiome = engineMantle.getData().getBiomeLoader().load(plan.biome());
            if (featureBiome != null) {
                placeFromBiome(origin, featureBiome, region);
            }
        }
    }

    private void placeFromBiome(ObjectOrigin origin, IrisBiome biome, IrisRegion region) {
        IrisCaveProfile caveProfile = resolver.resolveCaveProfile(biome.getCaveProfile(), region.getCaveProfile());
        placeFrom(origin, biome.getProceduralObjects(), biome.getName(), caveProfile, biome.getLoadKey());
    }

    private void placeFrom(
            ObjectOrigin origin,
            IrisProceduralObjects proceduralObjects,
            String scope,
            IrisCaveProfile caveProfile,
            String expectedCaveBiomeKey
    ) {
        if (proceduralObjects == null || proceduralObjects.isEmpty()) {
            return;
        }
        Source source = new Source(origin, scope, caveProfile, expectedCaveBiomeKey,
                new CaveAnchorSearch(engineMantle, origin.writer()), engineMantle.getComplex());
        for (IrisProceduralPlacement procedural : proceduralObjects.getAllPlacements()) {
            if (rollsChance(source, procedural)) {
                placePlacement(source, procedural);
            }
        }
    }

    private static boolean rollsChance(Source source, IrisProceduralPlacement procedural) {
        ObjectOrigin origin = source.origin();
        boolean passed = ObjectPlacementChance.passesProceduralChance(origin.rng(), procedural.getChance());
        if (origin.golden()) {
            IrisLogging.debug("Goldendebug procedural chance: chunk=" + origin.chunkX() + "," + origin.chunkZ()
                    + " scope=" + source.scope()
                    + " placement=" + procedural.getName()
                    + " passed=" + passed);
        }
        return passed;
    }

    private void placePlacement(Source source, IrisProceduralPlacement procedural) {
        ObjectOrigin origin = source.origin();
        IrisObjectPlacement placement = procedural.asPlacement();
        CaveAnchorSettings anchorSettings = CaveAnchorSettings.resolve(placement, source.caveProfile());
        IObjectPlacer basePlacer = procedural.isPlausible() ? new DecayControlPlacer(origin.writer()) : origin.writer();
        IObjectPlacer placer = origin.golden() ? new GoldenDebugObjectPlacer(basePlacer, source.scope() + "/" + procedural.getName()) : basePlacer;
        Pass pass = new Pass(source, procedural, placement, anchorSettings, placer);
        int density = Math.max(1, procedural.getDensity());
        for (int densityIndex = 0; densityIndex < density; densityIndex++) {
            placeVariant(pass, densityIndex);
        }
    }

    private void placeVariant(Pass pass, int densityIndex) {
        ObjectOrigin origin = pass.origin();
        RNG rng = origin.rng();
        CavePlacementAnchor caveAnchor = pass.carving() ? findCaveAnchor(pass) : null;
        if (pass.carving() && caveAnchor == null) {
            traceGoldenAnchorRejected(pass);
            return;
        }
        IrisObject variant = pass.placement().scaleObject(rng,
                pass.procedural().getVariantObject(engineMantle.getData(), rng, subterrainRoom(caveAnchor)),
                engineMantle.getEngine().getDimension());
        if (variant == null) {
            traceGoldenMissingVariant(pass, densityIndex);
            return;
        }
        int x = caveAnchor == null ? origin.randomBlockX() : caveAnchor.x();
        int z = caveAnchor == null ? origin.randomBlockZ() : caveAnchor.z();
        int id = origin.placementId();
        traceGoldenPick(pass, densityIndex, variant, x, z);
        ObjectPassPlacer writer = origin.writer();
        try {
            int continuation = writer.beginObjectPlacement(pass.placement().waterRule());
            if (caveAnchor != null) {
                placeInCave(pass, variant, caveAnchor, id, continuation);
            } else {
                placeOnSurface(pass, variant, x, z, id, continuation);
            }
        } catch (Exception e) {
            GenerationFailures.skipPlacement(e, "procedural object", pass.procedural().getName(),
                    origin.minBlockX(), -1, origin.minBlockZ(), pass.source().scope());
        } finally {
            writer.endObjectPlacement();
        }
    }

    private CavePlacementAnchor findCaveAnchor(Pass pass) {
        ObjectOrigin origin = pass.origin();
        return pass.source().anchors().find(origin.rng(), origin.minBlockX(), origin.minBlockZ(), pass.anchorSettings(),
                pass.source().expectedCaveBiomeKey(), pass.placement().isUnderwater());
    }

    private void placeInCave(Pass pass, IrisObject variant, CavePlacementAnchor anchor, int id, int continuation) {
        traceGoldenCaveFloor(pass, anchor);
        IrisObjectPlacement placement = resolver.resolveCavePlacement(pass.placement(), variant, pass.source().caveProfile());
        IrisObjectPlacementAlignment alignment = pass.anchorSettings().mode() == IrisCaveAnchorMode.FLOOR
                && placement.getMode() != ObjectPlaceMode.CEILING_HANG
                ? IrisObjectPlacementAlignment.FLOOR : IrisObjectPlacementAlignment.CENTER;
        ContainedCaveObjectPlacer.Result contained = containedPlacer.place(
                pass.placer(),
                new ContainedCaveObjectPlacer.Request(variant, placement, anchor, alignment, pass.anchorSettings().minDepthBelowSurface()),
                new ContainedCaveObjectPlacer.Marking(id, MARKER_CONTEXT, pass.treePlacement()),
                pass.origin().rng());
        if (contained.committed()) {
            pass.origin().writer().recordObjectPlacement(continuation);
        }
        traceGoldenResult(pass, variant, anchor.x(), anchor.z(), contained.resultY(), contained.commitResult());
    }

    private void placeOnSurface(Pass pass, IrisObject variant, int x, int z, int id, int continuation) {
        if (!ObjectTransitionGuard.allowsObjectPlacement(pass.source().complex(), variant, pass.placement(), x, z)) {
            return;
        }
        String marker = ObjectPlacementMarkers.placementMarker(variant, id, MARKER_CONTEXT);
        int result = variant.place(x, z, pass.placer(), pass.placement(), pass.origin().rng(),
                ObjectPlacementMarkers.marking(pass.placer(), marker, pass.treePlacement()), null, engineMantle.getData());
        if (result >= 0) {
            pass.origin().writer().recordObjectPlacement(continuation);
        }
        traceGoldenResult(pass, variant, x, z, result, CaveObjectPlacementTransaction.CommitResult.EMPTY);
    }

    private SubterrainRoom subterrainRoom(CavePlacementAnchor anchor) {
        if (anchor == null) {
            return null;
        }
        SubterrainCell cell = engineMantle.getEngine().getSubterrainCell(anchor.x(), anchor.y(), anchor.z());
        return cell == null ? null : cell.room();
    }

    private static void traceGoldenAnchorRejected(Pass pass) {
        ObjectOrigin origin = pass.origin();
        if (!origin.golden()) {
            return;
        }
        IrisLogging.debug("Goldendebug procedural cave anchor rejected: chunk=" + origin.chunkX() + "," + origin.chunkZ()
                + " placement=" + pass.procedural().getName()
                + " minDepthBelowSurface=" + pass.anchorSettings().minDepthBelowSurface());
    }

    private static void traceGoldenMissingVariant(Pass pass, int densityIndex) {
        ObjectOrigin origin = pass.origin();
        if (!origin.golden()) {
            return;
        }
        IrisLogging.debug("Goldendebug procedural pick: chunk=" + origin.chunkX() + "," + origin.chunkZ()
                + " placement=" + pass.procedural().getName()
                + " densityIndex=" + densityIndex
                + " variant=null");
    }

    private void traceGoldenPick(Pass pass, int densityIndex, IrisObject variant, int x, int z) {
        ObjectOrigin origin = pass.origin();
        if (!origin.golden()) {
            return;
        }
        KList<IrisObject> pool = pass.procedural().getVariantObjects(engineMantle.getData());
        IrisLogging.debug("Goldendebug procedural pick: chunk=" + origin.chunkX() + "," + origin.chunkZ()
                + " placement=" + pass.procedural().getName()
                + " densityIndex=" + densityIndex
                + " variant=" + variant.getLoadKey()
                + " variantIndex=" + pool.indexOf(variant) + "/" + pool.size()
                + " xx=" + x
                + " zz=" + z
                + " mode=" + pass.placement().getMode()
                + " carving=" + pass.carving());
    }

    private static void traceGoldenCaveFloor(Pass pass, CavePlacementAnchor anchor) {
        ObjectOrigin origin = pass.origin();
        if (!origin.golden()) {
            return;
        }
        IrisLogging.debug("Goldendebug procedural caveFloor: chunk=" + origin.chunkX() + "," + origin.chunkZ()
                + " placement=" + pass.procedural().getName()
                + " xx=" + anchor.x()
                + " zz=" + anchor.z()
                + " caveFloorY=" + anchor.y());
    }

    private static void traceGoldenResult(Pass pass, IrisObject variant, int x, int z, int resultY,
                                          CaveObjectPlacementTransaction.CommitResult commit) {
        ObjectOrigin origin = pass.origin();
        if (!origin.golden()) {
            return;
        }
        IrisLogging.debug("Goldendebug procedural result: chunk=" + origin.chunkX() + "," + origin.chunkZ()
                + " placement=" + pass.procedural().getName()
                + " variant=" + variant.getLoadKey()
                + " xx=" + x
                + " zz=" + z
                + " resultY=" + resultY
                + " commit=" + commit);
    }
}
