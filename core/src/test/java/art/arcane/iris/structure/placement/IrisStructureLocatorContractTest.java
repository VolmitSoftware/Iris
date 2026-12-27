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

package art.arcane.iris.structure.placement;

import art.arcane.iris.testsupport.MockPackData;


import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.SeedManager;

import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.generation.hydrology.raster.WaterRole;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.structure.layout.IrisStructureLayout;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.structure.nativegen.IrisNativeStructure;
import art.arcane.iris.pack.value.IrisPosition;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.structure.nativegen.NativeStructureSuppression;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.math.RNG;
import art.arcane.volmlib.util.stream.ProceduralStream;
import org.junit.Test;

import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockingDetails;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class IrisStructureLocatorContractTest {
    @Test
    public void placedKeysIsEmptyForNullEngine() {
        assertTrue(IrisStructureLocator.placedKeys(null).isEmpty());
    }

    @Test
    public void isPlacedIsFalseForNullEngine() {
        assertFalse(IrisStructureLocator.isPlaced(null, "minecraft:ancient_city"));
    }

    @Test
    public void isPlacedIsFalseForNullOrEmptyKey() {
        Engine engine = mock(Engine.class);
        assertFalse(IrisStructureLocator.isPlaced(engine, null));
        assertFalse(IrisStructureLocator.isPlaced(engine, ""));
    }

    @Test
    public void locatablePlacementsExcludeDisabledDensityConfigurations() {
        Engine disabled = densityEngine(0.0, false, -64, 384, -2032, 2032);
        Engine active = densityEngine(0.01, false, -64, 384, -2032, 2032);

        assertTrue(IrisStructureLocator.isPlaced(disabled, "test:density"));
        assertFalse(IrisStructureLocator.hasLocatablePlacement(disabled, "test:density"));
        assertTrue(IrisStructureLocator.locatableKeys(disabled).isEmpty());
        assertTrue(IrisStructureLocator.hasLocatablePlacement(active, "test:density"));
        assertTrue(IrisStructureLocator.locatableKeys(active).contains("test:density"));
        assertFalse(IrisStructureLocator.hasLocatablePlacement(null, "test:density"));
        assertTrue(IrisStructureLocator.locatableKeys(null).isEmpty());
    }

    @Test
    public void locatablePlacementsExcludeEveryDistributionOutsideWorldHeight() {
        Engine randomSpread = densityEngine(1.0, false, -64, 384, 400, 500);
        randomSpread.getDimension().getStructures().get(0)
                .setDistribution(StructureDistribution.RANDOM_SPREAD);
        Engine concentricRings = densityEngine(1.0, false, -64, 384, 400, 500);
        concentricRings.getDimension().getStructures().get(0)
                .setDistribution(StructureDistribution.CONCENTRIC_RINGS);

        assertFalse(IrisStructureLocator.hasLocatablePlacement(randomSpread, "test:density"));
        assertFalse(IrisStructureLocator.hasLocatablePlacement(concentricRings, "test:density"));
    }

    @Test
    public void locatableIndexIncludesAliasesAndSeparatesEditableFromNativePlacements() {
        IrisData data = MockPackData.create();
        IrisStructure structure = new IrisStructure().setLayout(new IrisStructureLayout());
        structure.setLoadKey("test:city");
        structure.getStandsInFor().add("source:city");
        when(data.load(IrisStructure.class, "test:city_definition", false)).thenReturn(structure);

        IrisStructurePlacement editable = new IrisStructurePlacement();
        editable.getStructures().add("test:city_definition");
        IrisStructurePlacement nativePlacement = new IrisStructurePlacement();
        nativePlacement.getNativeStructures().add(new IrisNativeStructure()
                .setStructure("source:native_city"));
        IrisDimension dimension = mock(IrisDimension.class);
        KList<IrisStructurePlacement> placements = new KList<>();
        placements.add(editable);
        placements.add(nativePlacement);
        Engine engine = mock(Engine.class);
        when(engine.getData()).thenReturn(data);
        when(engine.getDimension()).thenReturn(dimension);
        when(engine.getMinHeight()).thenReturn(-64);
        when(engine.getHeight()).thenReturn(384);
        when(dimension.getStructures()).thenReturn(placements);
        when(dimension.getAllRegions(engine)).thenReturn(new KList<>());
        when(dimension.getReachableBiomes(engine)).thenReturn(new KList<>());

        assertEquals(Set.of("test:city_definition", "test:city", "source:city", "source:native_city"),
                IrisStructureLocator.locatableKeys(engine));
        assertEquals(Set.of("test:city_definition", "test:city", "source:city"),
                IrisStructureLocator.locatableEditableKeys(engine));
        assertEquals(Set.of("source:native_city"), IrisStructureLocator.locatableNativeKeys(engine));
        assertTrue(IrisStructureLocator.hasLocatableEditablePlacement(engine, "SOURCE:CITY"));
        assertFalse(IrisStructureLocator.hasLocatableEditablePlacement(engine, "source:native_city"));
        assertTrue(IrisStructureLocator.hasLocatableNativePlacement(engine, "SOURCE:NATIVE_CITY"));
        assertFalse(IrisStructureLocator.hasLocatableNativePlacement(engine, "source:city"));
    }

    @Test
    public void suppressesVanillaIsFalseForNullEngine() {
        assertFalse(IrisStructureLocator.suppressesVanilla(null, "minecraft:ancient_city"));
    }

    @Test
    public void nativeStructureReplacementSuppressesOnlyItsRegisteredSource() {
        IrisData data = MockPackData.create();
        Engine engine = mock(Engine.class);
        IrisDimension dimension = mock(IrisDimension.class);
        IrisStructurePlacement placement = new IrisStructurePlacement()
                .setNativeSuppression(NativeStructureSuppression.REPLACE_SOURCE);
        placement.getNativeStructures().add(new IrisNativeStructure()
                .setStructure("minecraft:ancient_city"));
        KList<IrisStructurePlacement> placements = new KList<>();
        placements.add(placement);
        when(engine.getData()).thenReturn(data);
        when(engine.getDimension()).thenReturn(dimension);
        when(dimension.getStructures()).thenReturn(placements);
        when(dimension.getAllRegions(engine)).thenReturn(new KList<>());
        when(dimension.getReachableBiomes(engine)).thenReturn(new KList<>());

        assertTrue(IrisStructureLocator.isPlaced(engine, "minecraft:ancient_city"));
        assertTrue(IrisStructureLocator.suppressesVanilla(engine, "minecraft:ancient_city"));
        assertFalse(IrisStructureLocator.suppressesVanilla(engine, "minecraft:village"));
    }

    @Test
    public void suppressesVanillaIsFalseForNullOrEmptyKey() {
        Engine engine = mock(Engine.class);
        assertFalse(IrisStructureLocator.suppressesVanilla(engine, null));
        assertFalse(IrisStructureLocator.suppressesVanilla(engine, ""));
    }

    @Test
    public void aStandInTurnsTheOriginalOffOnlyWhereTheDimensionSaysSo() {
        IrisData data = MockPackData.create();
        IrisStructure structure = new IrisStructure().setLayout(new IrisStructureLayout());
        structure.setLoadKey("test:city");
        structure.getStandsInFor().add("minecraft:ancient_city");
        when(data.load(IrisStructure.class, "test:city", false)).thenReturn(structure);

        IrisStructurePlacement placement = new IrisStructurePlacement();
        placement.getStructures().add("test:city");
        IrisDimension dimension = mock(IrisDimension.class);
        KList<IrisStructurePlacement> placements = new KList<>();
        placements.add(placement);
        when(dimension.getStructures()).thenReturn(placements);
        when(dimension.getAllRegions(any())).thenReturn(new KList<>());
        when(dimension.getReachableBiomes(any())).thenReturn(new KList<>());

        Engine engine = mock(Engine.class);
        when(engine.getData()).thenReturn(data);
        when(engine.getDimension()).thenReturn(dimension);

        assertTrue(IrisStructureLocator.isPlaced(engine, "minecraft:ancient_city"));
        assertFalse(IrisStructureLocator.suppressesVanilla(engine, "minecraft:ancient_city"));
        placement.setNativeSuppression(NativeStructureSuppression.REPLACE_SOURCE);
        IrisStructureLocator.invalidate(engine);
        assertTrue(IrisStructureLocator.suppressesVanilla(engine, "minecraft:ancient_city"));
    }

    @Test
    public void theLandOfAnOlderPackAnswersWithTheStructuresOfThatPack() {
        IrisData older = MockPackData.create();
        when(older.load(IrisStructure.class, "keep", false)).thenReturn(new IrisStructure());
        IrisData newer = MockPackData.create();
        IrisStructure keep = new IrisStructure();
        keep.getStandsInFor().add("minecraft:stronghold");
        when(newer.load(IrisStructure.class, "keep", false)).thenReturn(keep);
        IrisStructurePlacement placement = new IrisStructurePlacement();
        placement.getStructures().add("keep");
        IrisDimension dimension = mock(IrisDimension.class);
        when(dimension.getStructures()).thenReturn(new KList<IrisStructurePlacement>().qadd(placement));
        when(dimension.getAllRegions(any())).thenReturn(new KList<>());
        when(dimension.getReachableBiomes(any())).thenReturn(new KList<>());
        Engine engine = mock(Engine.class);
        when(engine.getDimension()).thenReturn(dimension);

        when(engine.getCacheID()).thenReturn(1);
        when(engine.getData()).thenReturn(older);
        assertFalse(IrisStructureLocator.isPlaced(engine, "minecraft:stronghold"));
        when(engine.getCacheID()).thenReturn(2);
        when(engine.getData()).thenReturn(newer);
        assertTrue(IrisStructureLocator.isPlaced(engine, "minecraft:stronghold"));
        assertEquals(Set.of("keep"), IrisStructureLocator.standInsFor(engine, List.of("minecraft:mineshaft", "MINECRAFT:STRONGHOLD")));
        when(engine.getCacheID()).thenReturn(1);
        assertFalse(IrisStructureLocator.isPlaced(engine, "minecraft:stronghold"));
    }

    @Test
    public void aStandInMayNameTheOriginalInEverySpellingThePackCheckTakes() {
        IrisData data = MockPackData.create();
        IrisStructure keep = new IrisStructure().setLayout(new IrisStructureLayout());
        keep.getStandsInFor().addAll(List.of("stronghold", "Minecraft:Mansion"));
        when(data.load(IrisStructure.class, "keep", false)).thenReturn(keep);
        IrisStructurePlacement placement = new IrisStructurePlacement();
        placement.getStructures().add("keep");
        IrisDimension dimension = mock(IrisDimension.class);
        when(dimension.getStructures()).thenReturn(new KList<IrisStructurePlacement>().qadd(placement));
        when(dimension.getAllRegions(any())).thenReturn(new KList<>());
        when(dimension.getReachableBiomes(any())).thenReturn(new KList<>());
        Engine engine = mock(Engine.class);
        when(engine.getDimension()).thenReturn(dimension);
        when(engine.getData()).thenReturn(data);
        when(engine.getMinHeight()).thenReturn(-64);
        when(engine.getHeight()).thenReturn(384);

        assertEquals(Set.of("keep"), IrisStructureLocator.standInsFor(engine, List.of("minecraft:stronghold")));
        assertEquals(Set.of("keep"), IrisStructureLocator.standInsFor(engine, List.of("minecraft:mansion")));
        assertEquals(Set.of("keep", "minecraft:stronghold", "minecraft:mansion"), IrisStructureLocator.locatableEditableKeys(engine));
    }

    @Test
    public void regionReplacementFailsInsteadOfFallingBackToNative() {
        IrisData data = MockPackData.create();
        IrisStructure structure = new IrisStructure().setLayout(new IrisStructureLayout());
        structure.setLoadKey("test:city");
        structure.getStandsInFor().add("minecraft:ancient_city");
        when(data.load(IrisStructure.class, "test:city", false)).thenReturn(structure);

        IrisStructurePlacement placement = new IrisStructurePlacement();
        placement.getStructures().add("test:city");
        placement.setNativeSuppression(NativeStructureSuppression.REPLACE_SOURCE);
        IrisRegion region = mock(IrisRegion.class);
        when(region.getStructures()).thenReturn(new KList<IrisStructurePlacement>().qadd(placement));
        IrisDimension dimension = mock(IrisDimension.class);
        when(dimension.getStructures()).thenReturn(new KList<>());
        when(dimension.getAllRegions(any())).thenReturn(new KList<IrisRegion>().qadd(region));
        when(dimension.getReachableBiomes(any())).thenReturn(new KList<>());

        Engine engine = mock(Engine.class);
        when(engine.getData()).thenReturn(data);
        when(engine.getDimension()).thenReturn(dimension);

        assertReplacementFailure(
                () -> IrisStructureLocator.suppressesVanilla(engine, "minecraft:ancient_city"),
                "dimension-level");
    }

    @Test
    public void aReplacementThatStandsInForNothingFailsInsteadOfFallingBackToNative() {
        IrisData data = MockPackData.create();
        IrisStructure structure = new IrisStructure().setLayout(new IrisStructureLayout());
        structure.setLoadKey("test:city");
        when(data.load(IrisStructure.class, "test:city", false)).thenReturn(structure);
        IrisStructurePlacement placement = new IrisStructurePlacement()
                .setNativeSuppression(NativeStructureSuppression.REPLACE_SOURCE);
        placement.getStructures().add("test:city");
        IrisDimension dimension = mock(IrisDimension.class);
        when(dimension.getStructures()).thenReturn(new KList<IrisStructurePlacement>().qadd(placement));
        when(dimension.getAllRegions(any())).thenReturn(new KList<>());
        when(dimension.getReachableBiomes(any())).thenReturn(new KList<>());
        Engine engine = mock(Engine.class);
        when(engine.getData()).thenReturn(data);
        when(engine.getDimension()).thenReturn(dimension);

        assertReplacementFailure(
                () -> IrisStructureLocator.suppressesVanilla(engine, "minecraft:ancient_city"),
                "stand in for a valid namespaced structure");
    }

    @Test
    public void missingNonReplacementStructureFailsInsteadOfBeingSkipped() {
        IrisData data = MockPackData.create();
        IrisStructurePlacement placement = new IrisStructurePlacement();
        placement.getStructures().add("test:missing");
        IrisDimension dimension = mock(IrisDimension.class);
        when(dimension.getStructures()).thenReturn(new KList<IrisStructurePlacement>().qadd(placement));
        when(dimension.getAllRegions(any())).thenReturn(new KList<>());
        when(dimension.getReachableBiomes(any())).thenReturn(new KList<>());
        Engine engine = mock(Engine.class);
        when(engine.getData()).thenReturn(data);
        when(engine.getDimension()).thenReturn(dimension);

        assertReplacementFailure(
                () -> IrisStructureLocator.isPlaced(engine, "test:missing"),
                "references missing structure 'test:missing'");
    }

    @Test
    public void placementResolutionRejectsAnUnboundEngine() {
        assertReplacementFailure(
                () -> IrisStructureLocator.resolvePlacement(null, new IrisStructurePlacement(), 0, 0),
                "fully bound engine");
    }

    @Test
    public void replacementOutputAbsenceIsSkippedInsteadOfStoppingTheChunk() {
        IrisStructurePlacement placement = new IrisStructurePlacement()
                .setNativeSuppression(NativeStructureSuppression.REPLACE_SOURCE);
        placement.getStructures().add("test:city");

        assertFalse(IrisStructureLocator.placementOutput(
                placement, "test:city", 12, -7, false, "no pieces", null));
        assertTrue(IrisStructureLocator.placementOutput(
                placement, "test:city", 12, -7, true, "no pieces", null));
    }

    @Test
    public void nonReplacementOutputAbsenceRemainsSkippable() {
        IrisStructurePlacement placement = new IrisStructurePlacement();
        placement.getStructures().add("test:city");

        assertFalse(IrisStructureLocator.placementOutput(
                placement, "test:city", 12, -7, false, "no pieces", null));
        assertTrue(IrisStructureLocator.placementOutput(
                placement, "test:city", 12, -7, true, "no pieces", null));
    }

    @Test
    public void startsInChunkIsFalseForNullEngine() {
        assertFalse(IrisStructureLocator.startsInChunk(null, "minecraft:ancient_city", 0, 0));
    }

    @Test
    public void locateReturnsNotFoundForNullEngine() {
        assertEquals(IrisStructureLocator.LocateStatus.NOT_FOUND,
                IrisStructureLocator.locate(null, "minecraft:village_taiga", 0, 0, 100, (chunkX, chunkZ) -> true, 60_000).status());
    }

    @Test
    public void locateReturnsNotFoundForNullOrEmptyKey() {
        Engine engine = mock(Engine.class);
        assertEquals(IrisStructureLocator.LocateStatus.NOT_FOUND,
                IrisStructureLocator.locate(engine, null, 0, 0, 100, (chunkX, chunkZ) -> true, 60_000).status());
        assertEquals(IrisStructureLocator.LocateStatus.NOT_FOUND,
                IrisStructureLocator.locate(engine, "", 0, 0, 100, (chunkX, chunkZ) -> true, 60_000).status());
    }

    @Test
    public void zeroDensityLocateReturnsWithoutScanningPlacementGraphs() {
        Engine engine = densityEngine(0.0, false, -64, 384, -2032, 2032);

        IrisStructureLocator.LocateResult result =
                IrisStructureLocator.locate(engine, "test:density", 0, 0, 100, (chunkX, chunkZ) -> true, 60_000);

        assertEquals(IrisStructureLocator.LocateStatus.NOT_FOUND, result.status());
        verify(engine, never()).getComplex();
    }

    @Test
    public void impossibleDensityHeightBandReturnsWithoutScanningPlacementGraphs() {
        Engine engine = densityEngine(1.0, true, -64, 384, 500, 600);

        IrisStructureLocator.LocateResult result =
                IrisStructureLocator.locate(engine, "test:density", 0, 0, 100, (chunkX, chunkZ) -> true, 60_000);

        assertEquals(IrisStructureLocator.LocateStatus.NOT_FOUND, result.status());
        verify(engine, never()).getComplex();
    }

    @Test
    public void densityLocateReportsSafetyLimitAfterFixedCandidateBudget() {
        assertEquals(callsUntilSafetyLimit(64), callsUntilSafetyLimit(2048));
    }

    private int callsUntilSafetyLimit(int radius) {
        Engine engine = densityEngine(1.0, false, -64, 384, -2032, 2032);

        IrisStructureLocator.LocateResult result =
                IrisStructureLocator.locate(engine, "test:density", 0, 0, radius, (chunkX, chunkZ) -> true, 60_000);

        assertEquals(IrisStructureLocator.LocateStatus.SEARCH_LIMIT_REACHED, result.status());
        assertFalse(result.found());
        return mockingDetails(engine).getInvocations().size();
    }

    @Test
    public void densityLocateDoesNotReturnPartialRingWinnerAtSafetyLimit() {
        Engine engine = densityEngine(1.0, false, -64, 384, -2032, 2032);

        IrisStructureLocator.LocateResult result = IrisStructureLocator.locate(
                engine, "test:density", 0, 0, 2048,
                (chunkX, chunkZ) -> chunkX == 31 && chunkZ == 31
                        || chunkX == 0 && chunkZ == 32, 60_000);

        assertEquals(IrisStructureLocator.LocateStatus.SEARCH_LIMIT_REACHED, result.status());
        assertFalse(result.found());
    }

    @Test
    public void zeroRadiusDoesNotSearchAdjacentDensityChunks() {
        Engine engine = densityEngine(1.0, false, -64, 384, -2032, 2032);

        IrisStructureLocator.LocateResult result = IrisStructureLocator.locate(
                engine, "test:density", 0, 0, 0,
                (chunkX, chunkZ) -> chunkX == 1 && chunkZ == 0, 60_000);

        assertEquals(IrisStructureLocator.LocateStatus.NOT_FOUND, result.status());
    }

    @Test
    public void aStartWithoutItsStructureOrLayoutThrows() {
        Engine engine = densityEngine(1.0, true, -64, 384, -40, -20);
        IrisStructurePlacement placement = engine.getDimension().getStructures().get(0);
        engine.getData().load(IrisStructure.class, "test:density", false).setLayout(null);
        assertThrows(IllegalStateException.class, () -> IrisStructureLocator.resolvePlacement(engine, placement, 3, 4));

        placement.getStructures().clear();
        placement.getStructures().add("test:missing-structure");
        assertThrows(IllegalStateException.class, () -> IrisStructureLocator.resolvePlacement(engine, placement, 3, 4));
    }

    @Test
    public void aMissingStructureOnASubmergedStartReturnsNull() {
        Engine engine = submergedEngine(WaterRole.NONE, false, -2032, 2032);
        IrisStructurePlacement placement = engine.getDimension().getStructures().get(0);
        placement.getStructures().clear();
        placement.getStructures().add("test:missing-structure");

        assertNull(IrisStructureLocator.resolvePlacement(engine, placement, 3, 4));
    }

    private Engine submergedEngine(WaterRole role, boolean underground, int placementMin, int placementMax) {
        Engine engine = densityEngine(1.0, underground, -64, 384, placementMin, placementMax);
        IrisComplex complex = mock(IrisComplex.class);
        when(engine.getComplex()).thenReturn(complex);
        when(complex.allowsNewGenerationFootprint(anyInt(), anyInt(), anyInt(), anyInt())).thenReturn(true);
        @SuppressWarnings("unchecked")
        ProceduralStream<Double> waterHead = mock(ProceduralStream.class);
        when(complex.getWaterHeadStream()).thenReturn(waterHead);
        when(waterHead.get(anyDouble(), anyDouble())).thenReturn(124D);
        when(waterHead.getDouble(anyDouble(), anyDouble())).thenReturn(124D);
        @SuppressWarnings("unchecked")
        ProceduralStream<WaterRole> roles = mock(ProceduralStream.class);
        when(complex.getWaterRoleStream()).thenReturn(roles);
        when(roles.get(anyDouble(), anyDouble())).thenReturn(role);
        @SuppressWarnings("unchecked")
        ProceduralStream<Integer> beds = mock(ProceduralStream.class);
        when(beds.get(anyDouble(), anyDouble())).thenReturn(120);
        when(complex.getRoundedHeighteightStream()).thenReturn(beds);
        when(engine.getHeight(anyInt(), anyInt(), eq(true))).thenReturn(120);
        when(engine.getDimension().getFluidHeight()).thenReturn(63);
        return engine;
    }

    @Test
    public void diagonalRadiusBoundaryUsesVanillaChebyshevSemantics() {
        assertTrue(IrisStructureLocator.withinRadius(1, 1, 0, 0, 1));
        assertTrue(IrisStructureLocator.withinRadius(-1, -1, 0, 0, 1));
        assertFalse(IrisStructureLocator.withinRadius(2, 1, 0, 0, 1));
        assertFalse(IrisStructureLocator.withinRadius(1, 1, 0, 0, 0));
    }

    @Test
    public void searchableDensityRequiresPositiveProbabilityAndWorldHeightOverlap() {
        Engine engine = mock(Engine.class);
        when(engine.getMinHeight()).thenReturn(-64);
        when(engine.getHeight()).thenReturn(384);
        IrisStructurePlacement placement = new IrisStructurePlacement();
        placement.setDistribution(StructureDistribution.DENSITY);
        placement.setMinHeight(-32);
        placement.setMaxHeight(128);

        placement.setDensity(Double.NaN);
        assertFalse(IrisStructureLocator.isSearchableDensityPlacement(engine, placement));
        placement.setDensity(0.0);
        assertFalse(IrisStructureLocator.isSearchableDensityPlacement(engine, placement));
        placement.setDensity(0.01);
        assertTrue(IrisStructureLocator.isSearchableDensityPlacement(engine, placement));
        placement.setMinHeight(400);
        placement.setMaxHeight(500);
        assertFalse(IrisStructureLocator.isSearchableDensityPlacement(engine, placement));
    }

    @Test
    public void invalidateIsNullSafe() {
        IrisStructureLocator.invalidate(null);
    }

    @Test
    public void placementIndexIsScopedAndInvalidatedPerEngine() {
        IrisData sharedData = MockPackData.create();
        Engine firstEngine = emptyEngine(sharedData);
        Engine secondEngine = emptyEngine(sharedData);
        Set<String> firstIndex = IrisStructureLocator.placedKeys(firstEngine);
        Set<String> secondIndex = IrisStructureLocator.placedKeys(secondEngine);
        assertNotSame(firstIndex, secondIndex);

        IrisStructureLocator.invalidate(firstEngine);
        assertNotSame(firstIndex, IrisStructureLocator.placedKeys(firstEngine));
    }

    @Test
    public void selectedStructureKeyDoesNotMatchUnselectedPlacementMember() {
        IrisStructurePlacement placement = new IrisStructurePlacement();
        placement.getStructures().add("test:first");
        placement.getStructures().add("test:second");
        RNG selectsLast = new RNG(1L) {
            @Override
            public int nextInt(int bound) {
                return bound - 1;
            }
        };
        String selectedKey = IrisStructureLocator.selectStructureKey(placement, selectsLast);
        assertEquals("test:second", selectedKey);

        IrisStructure selected = new IrisStructure();
        selected.setLoadKey("test:second");
        IrisStructureLocator.ResolvedPlacement resolved = new IrisStructureLocator.ResolvedPlacement(
                placement, selectedKey, selected, null, selectsLast, new IrisPosition(0, 64, 0));
        assertFalse(IrisStructureLocator.matchesResolved(resolved, Set.of("test:first")));
        assertTrue(IrisStructureLocator.matchesResolved(resolved, Set.of("test:second", "test:third")));
    }

    @Test
    public void randomSpreadCellRingStopUsesGeometricLowerBound() {
        assertEquals(0L, IrisStructureLocator.cellRingDistanceLowerBound(0, 32, 31, 8, 0, 0));
        assertEquals(1L, IrisStructureLocator.cellRingDistanceLowerBound(1, 32, 31, 8, 0, 0));
        assertEquals(33L, IrisStructureLocator.cellRingDistanceLowerBound(2, 32, 31, 8, 0, 0));
        assertEquals(1L, IrisStructureLocator.cellRingDistanceLowerBound(1, 32, 0, 0, 0, 0));
    }

    @Test
    public void chunkBlockLowerBoundSaturatesAtExtremeCoordinates() {
        assertEquals(Long.MAX_VALUE, IrisStructureLocator.chunkBlockDistanceSquaredLowerBound(
                Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE));
        assertEquals(1L, IrisStructureLocator.chunkBlockDistanceSquaredLowerBound(1, 0, 15, 8));
        assertEquals(0L, IrisStructureLocator.chunkBlockDistanceSquaredLowerBound(0, 0, 15, 8));
    }

    private Engine emptyEngine(IrisData data) {
        Engine engine = mock(Engine.class);
        IrisDimension dimension = mock(IrisDimension.class);
        when(engine.getData()).thenReturn(data);
        when(engine.getDimension()).thenReturn(dimension);
        when(dimension.getStructures()).thenReturn(new KList<>());
        when(dimension.getAllRegions(engine)).thenReturn(new KList<>());
        when(dimension.getReachableBiomes(engine)).thenReturn(new KList<>());
        return engine;
    }

    private Engine densityEngine(double density, boolean underground, int worldMin, int worldHeight,
                                 int placementMin, int placementMax) {
        IrisData data = MockPackData.create();
        IrisStructure structure = new IrisStructure().setLayout(new IrisStructureLayout());
        structure.setLoadKey("test:density");
        when(data.load(IrisStructure.class, "test:density", false)).thenReturn(structure);

        IrisStructurePlacement placement = new IrisStructurePlacement();
        placement.getStructures().add("test:density");
        placement.setDistribution(StructureDistribution.DENSITY);
        placement.setDensity(density);
        placement.setAnchor(underground ? IrisStructureAnchorMode.HEIGHT_BAND : IrisStructureAnchorMode.SURFACE);
        placement.setMinHeight(placementMin);
        placement.setMaxHeight(placementMax);

        Engine engine = mock(Engine.class);
        IrisDimension dimension = mock(IrisDimension.class);
        KList<IrisStructurePlacement> placements = new KList<>();
        placements.add(placement);
        when(engine.getData()).thenReturn(data);
        when(engine.getDimension()).thenReturn(dimension);
        when(engine.getSeedManager()).thenReturn(new SeedManager(77L));
        when(engine.getMinHeight()).thenReturn(worldMin);
        when(engine.getHeight()).thenReturn(worldHeight);
        when(dimension.getStructures()).thenReturn(placements);
        when(dimension.getAllRegions(engine)).thenReturn(new KList<>());
        when(dimension.getReachableBiomes(engine)).thenReturn(new KList<>());
        return engine;
    }

    private void assertReplacementFailure(Runnable operation, String expectedMessage) {
        try {
            operation.run();
        } catch (IllegalStateException e) {
            assertTrue(e.getMessage(), e.getMessage().contains(expectedMessage));
            return;
        }
        throw new AssertionError("Expected strict native replacement failure containing '" + expectedMessage + "'");
    }
}
