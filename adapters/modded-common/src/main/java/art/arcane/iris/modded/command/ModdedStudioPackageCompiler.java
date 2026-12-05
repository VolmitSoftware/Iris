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
import art.arcane.iris.modded.ModdedEngineBootstrap;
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

    static File compilePackage(File packFolder, String dimKey) throws IOException {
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
        File exports = ModdedEngineBootstrap.loader().configDir().resolve("irisworldgen").resolve("exports").toFile();
        File folder = new File(exports, dimension.getLoadKey());
        IO.delete(folder);
        folder.mkdirs();

        LinkedHashSet<String> regionKeys = new LinkedHashSet<>();
        LinkedHashSet<String> biomeKeys = new LinkedHashSet<>();
        LinkedHashSet<String> entityKeys = new LinkedHashSet<>();
        LinkedHashSet<String> spawnerKeys = new LinkedHashSet<>();
        LinkedHashSet<String> generatorKeys = new LinkedHashSet<>();
        LinkedHashSet<String> lootKeys = new LinkedHashSet<>();
        LinkedHashSet<String> objectKeys = new LinkedHashSet<>();
        LinkedHashSet<String> markerKeys = new LinkedHashSet<>();
        LinkedHashSet<String> structureKeys = new LinkedHashSet<>();
        List<IrisDimension> dimensions = new ArrayList<>();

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
        for (String markerKey : markerKeys) {
            IrisMarker marker = dm.getMarkerLoader().load(markerKey);
            if (marker == null) {
                continue;
            }
            spawnerKeys.addAll(marker.getSpawners());
        }
        for (String spawnerKey : spawnerKeys) {
            IrisSpawner spawner = dm.getSpawnerLoader().load(spawnerKey);
            if (spawner == null) {
                continue;
            }
            spawner.getSpawns().forEach((IrisEntitySpawn spawn) -> entityKeys.add(spawn.getEntity()));
            spawner.getInitialSpawns().forEach((IrisEntitySpawn spawn) -> entityKeys.add(spawn.getEntity()));
        }
        for (String entityKey : entityKeys) {
            IrisEntity entity = dm.getEntityLoader().load(entityKey);
            if (entity == null) {
                continue;
            }
            lootKeys.addAll(entity.getLoot().getTables());
        }

        StringBuilder hashes = new StringBuilder();
        StructurePackageClosure structureClosure = StructurePackageClosure.collect(packFolder, structureKeys);
        if (!structureClosure.isValid()) {
            throw new IOException("Structure package closure is invalid: " + String.join("; ", structureClosure.errors()));
        }
        hashes.append(structureClosure.writeTo(folder, true));
        hashes.append(ImageMapPackageClosure.writeAll(dm, folder, true));
        for (String objectKey : objectKeys) {
            try {
                File objectFile = dm.getObjectLoader().findFile(objectKey);
                IO.copyFile(objectFile, new File(folder, "objects/" + objectKey + ".iob"));
                hashes.append(IO.hash(objectFile));
            } catch (Exception e) {
                ModdedIrisLog.error("Iris package failed to copy object {}", objectKey, e);
            }
        }

        for (IrisDimension exportedDimension : dimensions) {
            String key = exportedDimension.getLoadKey();
            hashes.append(copyJson(folder, "dimensions", key, dm.getDimensionLoader().findFile(key)));
        }
        for (String key : generatorKeys) {
            hashes.append(copyJson(folder, "generators", key, dm.getGeneratorLoader().findFile(key)));
        }
        for (String key : Stream.of(dm.getExpressionLoader().getPossibleKeys()).sorted().toList()) {
            hashes.append(copyJson(folder, "expressions", key, dm.getExpressionLoader().findFile(key)));
        }
        hashes.append(PackExportClosure.copySnippets(packFolder, folder));
        for (String key : regionKeys) {
            hashes.append(copyJson(folder, "regions", key, dm.getRegionLoader().findFile(key)));
        }
        for (String key : dm.getBlockLoader().getPossibleKeys()) {
            hashes.append(copyJson(folder, "blocks", key, dm.getBlockLoader().findFile(key)));
        }
        for (String key : biomeKeys) {
            hashes.append(copyJson(folder, "biomes", key, dm.getBiomeLoader().findFile(key)));
        }
        for (String key : entityKeys) {
            hashes.append(copyJson(folder, "entities", key, dm.getEntityLoader().findFile(key)));
        }
        for (String key : lootKeys) {
            hashes.append(copyJson(folder, "loot", key, dm.getLootLoader().findFile(key)));
        }
        for (String key : spawnerKeys) {
            hashes.append(copyJson(folder, "spawners", key, dm.getSpawnerLoader().findFile(key)));
        }
        for (String key : markerKeys) {
            hashes.append(copyJson(folder, "markers", key, dm.getMarkerLoader().findFile(key)));
        }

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
