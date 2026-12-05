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

package art.arcane.iris.modded.command;

import art.arcane.iris.modded.ModdedIrisLog;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.StructurePackageClosure;
import art.arcane.iris.pack.ImageMapPackageClosure;
import art.arcane.iris.pack.PackValidationResult;
import art.arcane.iris.pack.PackValidator;
import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.biome.IrisBiomeGeneratorLink;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.world.entity.IrisEntitySpawn;
import art.arcane.iris.pack.PackExportClosure;
import art.arcane.iris.world.entity.IrisEntity;
import art.arcane.iris.world.entity.IrisMarker;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.world.entity.IrisSpawner;
import art.arcane.iris.structure.placement.IrisStructurePlacement;
import art.arcane.volmlib.util.io.IO;
import art.arcane.volmlib.util.json.JSONObject;
import art.arcane.volmlib.util.math.M;
import org.zeroturnaround.zip.ZipUtil;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.stream.Stream;

/** Compiles a studio pack into a self-contained package folder holding only the files its dimension uses. */
final class ModdedStudioPackageCompiler {
    private ModdedStudioPackageCompiler() {
    }

    static File compilePackage(File packFolder, String dimKey, File exports) throws IOException {
        PackValidationResult validation = PackValidator.validateForPackaging(packFolder);
        if (!validation.isLoadable()) {
            throw new IOException("Pack validation failed before packaging: "
                    + String.join("; ", validation.getBlockingErrors()));
        }
        IrisData dm = IrisData.get(packFolder);
        IrisDimension dimension = dm.getDimensionLoader().load(dimKey);
        if (dimension == null) {
            throw new IOException("Pack '" + dimKey + "' has no dimensions/" + dimKey + ".json");
        }
        File folder = new File(exports, dimension.getLoadKey());
        IO.delete(folder);
        folder.mkdirs();

        PackageClosure closure = PackageClosure.collect(dm, dimension);
        StringBuilder hashes = new StringBuilder();
        copyStructuresAndObjects(dm, packFolder, folder, closure, hashes);
        copyJsonResources(dm, packFolder, folder, closure, hashes);

        JSONObject meta = new JSONObject();
        meta.put("hash", IO.hash(hashes.toString()));
        meta.put("time", M.ms());
        meta.put("version", dimension.getVersion());
        IO.writeAll(new File(folder, "package.json"), meta.toString(0));

        File output = new File(exports, dimension.getLoadKey() + ".iris");
        ZipUtil.pack(folder, output, 9);
        IO.delete(folder);
        return output;
    }

    private static void copyStructuresAndObjects(IrisData dm, File packFolder, File folder, PackageClosure closure,
                                                 StringBuilder hashes) throws IOException {
        StructurePackageClosure structureClosure = StructurePackageClosure.collect(packFolder, closure.structureKeys);
        if (!structureClosure.isValid()) {
            throw new IOException("Structure package closure is invalid: " + String.join("; ", structureClosure.errors()));
        }
        hashes.append(structureClosure.writeTo(folder, true));
        hashes.append(ImageMapPackageClosure.writeAll(dm, folder, true));
        for (String objectKey : closure.objectKeys) {
            try {
                File objectFile = dm.getObjectLoader().findFile(objectKey);
                IO.copyFile(objectFile, new File(folder, "objects/" + objectKey + ".iob"));
                hashes.append(IO.hash(objectFile));
            } catch (Exception e) {
                ModdedIrisLog.error("Iris package failed to copy object {}", objectKey, e);
            }
        }
    }

    private static void copyJsonResources(IrisData dm, File packFolder, File folder, PackageClosure closure,
                                          StringBuilder hashes) throws IOException {
        for (IrisDimension exportedDimension : closure.dimensions) {
            String key = exportedDimension.getLoadKey();
            hashes.append(copyJson(folder, "dimensions", key, dm.getDimensionLoader().findFile(key)));
        }
        for (String key : closure.generatorKeys) {
            hashes.append(copyJson(folder, "generators", key, dm.getGeneratorLoader().findFile(key)));
        }
        for (String key : Stream.of(dm.getExpressionLoader().getPossibleKeys()).sorted().toList()) {
            hashes.append(copyJson(folder, "expressions", key, dm.getExpressionLoader().findFile(key)));
        }
        hashes.append(PackExportClosure.copySnippets(packFolder, folder));
        for (String key : closure.regionKeys) {
            hashes.append(copyJson(folder, "regions", key, dm.getRegionLoader().findFile(key)));
        }
        for (String key : dm.getBlockLoader().getPossibleKeys()) {
            hashes.append(copyJson(folder, "blocks", key, dm.getBlockLoader().findFile(key)));
        }
        for (String key : closure.biomeKeys) {
            hashes.append(copyJson(folder, "biomes", key, dm.getBiomeLoader().findFile(key)));
        }
        for (String key : closure.entityKeys) {
            hashes.append(copyJson(folder, "entities", key, dm.getEntityLoader().findFile(key)));
        }
        for (String key : closure.lootKeys) {
            hashes.append(copyJson(folder, "loot", key, dm.getLootLoader().findFile(key)));
        }
        for (String key : closure.spawnerKeys) {
            hashes.append(copyJson(folder, "spawners", key, dm.getSpawnerLoader().findFile(key)));
        }
        for (String key : closure.markerKeys) {
            hashes.append(copyJson(folder, "markers", key, dm.getMarkerLoader().findFile(key)));
        }
    }

    /**
     * Every resource key the exported dimensions reach, gathered in dependency order: dimensions, then regions and
     * biomes, then the markers, spawners and entities they name.
     */
    private static final class PackageClosure {
        private final IrisData dm;
        private final LinkedHashSet<String> regionKeys = new LinkedHashSet<>();
        private final LinkedHashSet<String> biomeKeys = new LinkedHashSet<>();
        private final LinkedHashSet<String> entityKeys = new LinkedHashSet<>();
        private final LinkedHashSet<String> spawnerKeys = new LinkedHashSet<>();
        private final LinkedHashSet<String> generatorKeys = new LinkedHashSet<>();
        private final LinkedHashSet<String> lootKeys = new LinkedHashSet<>();
        private final LinkedHashSet<String> objectKeys = new LinkedHashSet<>();
        private final LinkedHashSet<String> markerKeys = new LinkedHashSet<>();
        private final LinkedHashSet<String> structureKeys = new LinkedHashSet<>();
        private final List<IrisDimension> dimensions = new ArrayList<>();

        private PackageClosure(IrisData dm) {
            this.dm = dm;
        }

        static PackageClosure collect(IrisData dm, IrisDimension dimension) {
            PackageClosure closure = new PackageClosure(dm);
            closure.addDimensions(dimension);
            closure.addRegions();
            closure.addBiomes();
            closure.addMarkers();
            closure.addSpawners();
            closure.addEntities();
            return closure;
        }

        private void addDimensions(IrisDimension dimension) {
            for (String dimensionKey : PackExportClosure.collectDimensionKeys(dimension).stream().sorted().toList()) {
                IrisDimension exportedDimension = dm.getDimensionLoader().load(dimensionKey);
                if (exportedDimension != null) {
                    dimensions.add(exportedDimension);
                }
            }
            for (IrisDimension exportedDimension : dimensions) {
                exportedDimension.getAllRegions(() -> dm).forEach((IrisRegion region) -> {
                    if (region != null && region.getLoadKey() != null) {
                        regionKeys.add(region.getLoadKey());
                    }
                });
                exportedDimension.getReachableBiomes(() -> dm).forEach((IrisBiome biome) -> {
                    if (biome != null && biome.getLoadKey() != null) {
                        biomeKeys.add(biome.getLoadKey());
                    }
                });
                lootKeys.addAll(exportedDimension.getLoot().getTables());
                spawnerKeys.addAll(exportedDimension.getEntitySpawners());
                collectStructureKeys(structureKeys, exportedDimension.getStructures());
                objectKeys.addAll(PackExportClosure.collectStaticObjectKeys(exportedDimension.getStaticObjects()));
            }
        }

        private void addRegions() {
            for (String regionKey : regionKeys) {
                IrisRegion region = dm.getRegionLoader().load(regionKey);
                if (region == null) {
                    continue;
                }
                lootKeys.addAll(region.getLoot().getTables());
                spawnerKeys.addAll(region.getEntitySpawners());
                collectStructureKeys(structureKeys, region.getStructures());
                objectKeys.addAll(PackExportClosure.collectObjectKeys(region.getObjects()));
                markerKeys.addAll(PackExportClosure.collectMarkerKeys(region.getObjects()));
            }
        }

        private void addBiomes() {
            for (String biomeKey : biomeKeys) {
                IrisBiome biome = dm.getBiomeLoader().load(biomeKey);
                if (biome == null) {
                    continue;
                }
                biome.getGenerators().forEach((IrisBiomeGeneratorLink link) -> generatorKeys.add(link.getGenerator()));
                lootKeys.addAll(biome.getLoot().getTables());
                spawnerKeys.addAll(biome.getEntitySpawners());
                collectStructureKeys(structureKeys, biome.getStructures());
                objectKeys.addAll(PackExportClosure.collectObjectKeys(biome.getObjects()));
                markerKeys.addAll(PackExportClosure.collectMarkerKeys(biome.getObjects()));
            }
        }

        private void addMarkers() {
            for (String markerKey : markerKeys) {
                IrisMarker marker = dm.getMarkerLoader().load(markerKey);
                if (marker != null) {
                    spawnerKeys.addAll(marker.getSpawners());
                }
            }
        }

        private void addSpawners() {
            for (String spawnerKey : spawnerKeys) {
                IrisSpawner spawner = dm.getSpawnerLoader().load(spawnerKey);
                if (spawner == null) {
                    continue;
                }
                spawner.getSpawns().forEach((IrisEntitySpawn spawn) -> entityKeys.add(spawn.getEntity()));
                spawner.getInitialSpawns().forEach((IrisEntitySpawn spawn) -> entityKeys.add(spawn.getEntity()));
            }
        }

        private void addEntities() {
            for (String entityKey : entityKeys) {
                IrisEntity entity = dm.getEntityLoader().load(entityKey);
                if (entity != null) {
                    lootKeys.addAll(entity.getLoot().getTables());
                }
            }
        }
    }

    private static void collectStructureKeys(LinkedHashSet<String> keys, List<IrisStructurePlacement> placements) {
        if (placements == null) {
            return;
        }
        for (IrisStructurePlacement placement : placements) {
            if (placement == null || placement.getStructures() == null) {
                continue;
            }
            for (String structureKey : placement.getStructures()) {
                keys.add(structureKey);
            }
        }
    }

    private static String copyJson(File folder, String category, String key, File file) {
        if (file == null || !file.isFile()) {
            return "";
        }
        try {
            String json = new JSONObject(IO.readAll(file)).toString(0);
            IO.writeAll(new File(folder, category + "/" + key + ".json"), json);
            return IO.hash(json);
        } catch (Exception e) {
            ModdedIrisLog.error("Iris package failed to write {}/{}", category, key, e);
            return "";
        }
    }
}
