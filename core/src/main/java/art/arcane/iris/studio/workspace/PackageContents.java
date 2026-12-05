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

package art.arcane.iris.studio.workspace;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.block.IrisBlockData;
import art.arcane.iris.generation.noise.IrisExpression;
import art.arcane.iris.generation.noise.IrisGenerator;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.pack.PackExportClosure;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.structure.object.IrisObjectPlacement;
import art.arcane.iris.structure.object.IrisStaticObject;
import art.arcane.iris.structure.placement.IrisStructurePlacement;
import art.arcane.iris.world.entity.IrisEntity;
import art.arcane.iris.world.entity.IrisMarker;
import art.arcane.iris.world.entity.IrisSpawner;
import art.arcane.iris.world.loot.IrisLootTable;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.collection.KSet;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Every resource a dimension package ships: the dimension and the dimensions it stacks, and everything they reach.
 * KSet is ConcurrentHashMap-backed: both add(null) and remove(null) throw NPE, so a failed loader lookup is
 * filtered where it is added, never stripped afterwards.
 */
final class PackageContents {
    private final IrisData data;
    private final KList<IrisDimension> dimensions = new KList<>();
    private final KSet<IrisRegion> regions = new KSet<>();
    private final KSet<IrisBiome> biomes = new KSet<>();
    private final KSet<IrisEntity> entities = new KSet<>();
    private final KSet<IrisSpawner> spawners = new KSet<>();
    private final KSet<IrisGenerator> generators = new KSet<>();
    private final KSet<IrisExpression> expressions = new KSet<>();
    private final KSet<IrisLootTable> loot = new KSet<>();
    private final KSet<IrisBlockData> blocks = new KSet<>();
    private final KSet<IrisMarker> markers = new KSet<>();
    private final KList<IrisObjectPlacement> placements = new KList<>();
    private final Set<String> structureKeys = new LinkedHashSet<>();

    private PackageContents(IrisData data) {
        this.data = data;
    }

    static PackageContents collect(IrisData data, IrisDimension dimension) {
        PackageContents contents = new PackageContents(data);
        contents.loadDimensions(dimension);
        contents.loadBlocksAndExpressions();
        contents.collectFromDimensions();
        contents.collectFromRegionsAndBiomes();
        contents.collectPlacements();
        contents.collectMarkers();
        contents.collectEntities();
        contents.collectStructureKeys();
        return contents;
    }

    KList<IrisDimension> dimensions() {
        return dimensions;
    }

    KSet<IrisRegion> regions() {
        return regions;
    }

    KSet<IrisBiome> biomes() {
        return biomes;
    }

    KSet<IrisEntity> entities() {
        return entities;
    }

    KSet<IrisSpawner> spawners() {
        return spawners;
    }

    KSet<IrisGenerator> generators() {
        return generators;
    }

    KSet<IrisExpression> expressions() {
        return expressions;
    }

    KSet<IrisLootTable> loot() {
        return loot;
    }

    KSet<IrisBlockData> blocks() {
        return blocks;
    }

    KSet<IrisMarker> markers() {
        return markers;
    }

    /** Every object placement, the dimensions' static objects included, in the order their names are assigned. */
    KList<IrisObjectPlacement> placements() {
        return placements;
    }

    Set<String> structureKeys() {
        return structureKeys;
    }

    private void loadDimensions(IrisDimension dimension) {
        for (String dimensionKey : PackExportClosure.collectDimensionKeys(dimension).stream().sorted().toList()) {
            IrisDimension exportedDimension = data.getDimensionLoader().load(dimensionKey);
            if (exportedDimension != null) {
                dimensions.add(exportedDimension);
            }
        }
    }

    private void loadBlocksAndExpressions() {
        for (String key : data.getBlockLoader().getPossibleKeys()) {
            addIfPresent(blocks, data.getBlockLoader().load(key));
        }
        for (String key : data.getExpressionLoader().getPossibleKeys()) {
            addIfPresent(expressions, data.getExpressionLoader().load(key));
        }
    }

    private void collectFromDimensions() {
        for (IrisDimension dimension : dimensions) {
            dimension.getAllRegions(() -> data).forEach((region) -> addIfPresent(regions, region));
            addLootTables(dimension.getLoot().getTables());
            dimension.getReachableBiomes(() -> data).forEach((biome) -> addIfPresent(biomes, biome));
            addSpawners(dimension.getEntitySpawners());
        }
    }

    private void collectFromRegionsAndBiomes() {
        regions.forEach((region) -> addLootTables(region.getLoot().getTables()));
        regions.forEach((region) -> addSpawners(region.getEntitySpawners()));
        biomes.forEach((biome) -> biome.getGenerators()
                .forEach((generator) -> addIfPresent(generators, generator.getCachedGenerator(() -> data))));
        biomes.forEach((biome) -> addLootTables(biome.getLoot().getTables()));
        biomes.forEach((biome) -> addSpawners(biome.getEntitySpawners()));
    }

    private void collectPlacements() {
        regions.forEach((region) -> placements.addAll(region.getObjects()));
        biomes.forEach((biome) -> placements.addAll(biome.getObjects()));
        for (IrisDimension dimension : dimensions) {
            for (IrisStaticObject staticObject : dimension.getStaticObjects()) {
                placements.add(staticObject.toPlacement());
            }
        }
    }

    private void collectMarkers() {
        for (String markerKey : PackExportClosure.collectMarkerKeys(placements)) {
            IrisMarker marker = data.getMarkerLoader().load(markerKey);
            if (marker == null) {
                continue;
            }
            markers.add(marker);
            addSpawners(marker.getSpawners());
        }
    }

    private void collectEntities() {
        collectSpawnerEntityKeys(spawners).forEach((key) -> addIfPresent(entities, data.getEntityLoader().load(key)));
        entities.forEach((entity) -> addLootTables(entity.getLoot().getTables()));
    }

    private void collectStructureKeys() {
        for (IrisDimension dimension : dimensions) {
            collectStructureKeys(structureKeys, dimension.getStructures());
        }
        regions.forEach((region) -> collectStructureKeys(structureKeys, region.getStructures()));
        biomes.forEach((biome) -> collectStructureKeys(structureKeys, biome.getStructures()));
    }

    private void addLootTables(KList<String> tableKeys) {
        tableKeys.forEach((key) -> addIfPresent(loot, data.getLootLoader().load(key)));
    }

    private void addSpawners(KList<String> spawnerKeys) {
        spawnerKeys.forEach((key) -> addIfPresent(spawners, data.getSpawnerLoader().load(key)));
    }

    static KSet<String> collectSpawnerEntityKeys(KSet<IrisSpawner> spawners) {
        KSet<String> entityKeys = new KSet<>();
        for (IrisSpawner spawner : spawners) {
            spawner.getSpawns().forEach((spawn) -> entityKeys.add(spawn.getEntity()));
            spawner.getInitialSpawns().forEach((spawn) -> entityKeys.add(spawn.getEntity()));
        }
        return entityKeys;
    }

    private static void collectStructureKeys(Set<String> keys, KList<IrisStructurePlacement> placements) {
        if (placements == null) {
            return;
        }
        for (IrisStructurePlacement placement : placements) {
            if (placement == null || placement.getStructures() == null) {
                continue;
            }
            keys.addAll(placement.getStructures());
        }
    }

    private static <T> void addIfPresent(KSet<T> set, T value) {
        if (value != null) {
            set.add(value);
        }
    }
}
