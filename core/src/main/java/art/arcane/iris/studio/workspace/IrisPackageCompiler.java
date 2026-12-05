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

import com.google.gson.Gson;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.loading.IrisRegistrant;
import art.arcane.iris.localization.BukkitRuntimeMessages;
import art.arcane.iris.localization.IrisLanguage;
import art.arcane.iris.pack.ImageMapPackageClosure;
import art.arcane.iris.pack.PackValidationResult;
import art.arcane.iris.pack.PackValidator;
import art.arcane.iris.pack.StructurePackageClosure;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.structure.object.IrisObjectPlacement;
import art.arcane.iris.structure.object.IrisStaticObject;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.platform.bukkit.plugin.VolmitSender;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.collection.KMap;
import art.arcane.volmlib.util.io.IO;
import art.arcane.volmlib.util.json.JSONObject;
import art.arcane.volmlib.util.localization.MessageArgument;
import art.arcane.volmlib.util.math.M;
import art.arcane.volmlib.util.scheduling.ChronoLatch;
import org.zeroturnaround.zip.ZipUtil;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

@SuppressWarnings("ALL")
public class IrisPackageCompiler {
    private static final long PROGRESS_INTERVAL_MS = 1000L;
    private static final int ZIP_COMPRESSION_LEVEL = 9;
    private static final int PRETTY_JSON_INDENT = 4;
    private static final int MINIFIED_JSON_INDENT = 0;

    private final IrisProject project;

    public IrisPackageCompiler(IrisProject project) {
        this.project = project;
    }

    public File compilePackage(VolmitSender sender, boolean obfuscate, boolean minify) {
        PackValidationResult validation = PackValidator.validateForPackaging(project.getPath());
        if (!validation.isLoadable()) {
            IllegalStateException error = new IllegalStateException("Pack validation failed before packaging: "
                    + String.join("; ", validation.getBlockingErrors()));
            IrisLogging.reportError("Package validation failed for '" + project.getName() + "'.", error);
            sender.sendMessage(IrisLanguage.text(BukkitRuntimeMessages.IRIS_PROJECT_FAILED));
            return null;
        }
        // Detached loader on purpose: obfuscation rewrites the placement 'place' lists on the
        // loaded resources, which must never leak into the shared cached pack state — a second
        // export against a mutated cache produced archives with an empty objects/ directory.
        IrisData dm = IrisData.openRuntime(project.getPath());
        try {
            return compilePackage(dm, sender, obfuscate, minify);
        } finally {
            dm.close();
        }
    }

    private File compilePackage(IrisData dm, VolmitSender sender, boolean obfuscate, boolean minify) {
        IrisDimension dimension = dm.getDimensionLoader().load(project.getName());
        File folder = prepareStagingFolder(dimension);
        IrisLogging.info("Packaging Dimension " + dimension.getName() + " " + (obfuscate ? "(Obfuscated)" : ""));
        PackageContents contents = PackageContents.collect(dm, dimension);
        sender.sendMessage(IrisLanguage.text(BukkitRuntimeMessages.IRIS_PROJECT_SERIALIZING_OBJECTS));
        PackageHash hash = new PackageHash();
        KMap<String, String> objectNames = assignObjectNames(contents, obfuscate, hash);
        hash.add(IO.hash(copyObjects(dm, contents.placements(), objectNames.flip(), folder, sender)));
        hash.closeSection();
        IrisLogging.info("Writing Dimensional Scaffold");
        try {
            PackageStaging staging = new PackageStaging(folder, minify, hash);
            writeScaffold(dm, contents, staging);
            writeResources(contents, staging);
            File archive = archive(dimension, staging);
            sender.sendMessage(IrisLanguage.text(BukkitRuntimeMessages.IRIS_PROJECT_PACKAGE_COMPILED));
            return archive;
        } catch (Exception e) {
            IrisLogging.reportError(e);
        }
        sender.sendMessage(IrisLanguage.text(BukkitRuntimeMessages.IRIS_PROJECT_FAILED));
        return null;
    }

    private static File prepareStagingFolder(IrisDimension dimension) {
        File folder = new File(IrisPlatforms.get().dataFolder(), "exports/" + dimension.getLoadKey());
        IO.delete(folder);
        if (folder.exists()) {
            throw new IllegalStateException("Failed to clear structure package staging folder " + folder.getAbsolutePath());
        }
        if (!folder.mkdirs() && !folder.isDirectory()) {
            throw new IllegalStateException("Failed to create structure package staging folder " + folder.getAbsolutePath());
        }
        return folder;
    }

    /**
     * Gives every placed object its packaged name, its own key or a random one when obfuscating, and points the
     * placements and the dimensions' static objects at it. Returns the packaged name of each object key.
     */
    private static KMap<String, String> assignObjectNames(PackageContents contents, boolean obfuscate, PackageHash hash) {
        KMap<String, String> packagedNames = new KMap<>();
        for (IrisObjectPlacement placement : contents.placements()) {
            hash.add(String.valueOf(placement.hashCode()));
            KList<String> renamedPlace = new KList<>();
            for (String objectKey : placement.getPlace()) {
                if (packagedNames.containsKey(objectKey)) {
                    renamedPlace.add(packagedNames.get(objectKey));
                    continue;
                }
                String packagedName = obfuscate ? UUID.randomUUID().toString().replaceAll("-", "") : objectKey;
                hash.add(packagedName);
                renamedPlace.add(packagedName);
                packagedNames.put(objectKey, packagedName);
            }
            placement.setPlace(renamedPlace);
        }
        for (IrisDimension dimension : contents.dimensions()) {
            for (IrisStaticObject staticObject : dimension.getStaticObjects()) {
                staticObject.setObject(packagedNames.get(staticObject.getObject()));
            }
        }
        return packagedNames;
    }

    /** Copies every placed object into the package and returns the concatenated hashes of the copied files. */
    private String copyObjects(
            IrisData dm,
            KList<IrisObjectPlacement> placements,
            KMap<String, KList<String>> sourceKeysByName,
            File folder,
            VolmitSender sender
    ) {
        StringBuilder objectHashes = new StringBuilder();
        ChronoLatch progressLatch = new ChronoLatch(PROGRESS_INTERVAL_MS);
        int copiedSinceProgress = 0;
        int missingObjects = 0;
        for (String packagedName : placedNames(placements)) {
            try {
                if (!copyObject(dm, sourceKeysByName.get(packagedName), packagedName, folder, objectHashes)) {
                    missingObjects++;
                    continue;
                }
                copiedSinceProgress++;
                if (progressLatch.flip()) {
                    int copied = copiedSinceProgress;
                    copiedSinceProgress = 0;
                    sender.sendMessage(IrisLanguage.text(BukkitRuntimeMessages.IRIS_PROJECT_WROTE_ANOTHER_OBJECTS,
                            MessageArgument.untrusted("g", String.valueOf(copied))));
                }
            } catch (Exception e) {
                missingObjects++;
                IrisLogging.reportError(e);
            }
        }
        if (missingObjects > 0) {
            // A package missing objects must fail loudly, not ship as a clean "compiled".
            throw new IllegalStateException(missingObjects
                    + " object(s) could not be exported for pack '" + project.getName() + "'; package compile aborted.");
        }
        return objectHashes.toString();
    }

    /** Every name each placement places, in placement order and repeated as often as it is placed. */
    private static List<String> placedNames(KList<IrisObjectPlacement> placements) {
        List<String> names = new ArrayList<>();
        placements.forEach((placement) -> names.addAll(placement.getPlace()));
        return names;
    }

    /** Copies one placed object into the package, reporting false when its source file is missing. */
    private static boolean copyObject(
            IrisData dm,
            KList<String> sourceKeys,
            String packagedName,
            File folder,
            StringBuilder objectHashes
    ) throws IOException {
        File source = sourceKeys == null || sourceKeys.isEmpty() ? null : dm.getObjectLoader().findFile(sourceKeys.get(0));
        if (source == null) {
            IrisLogging.error("Missing object for placement key " + packagedName);
            return false;
        }
        IO.copyFile(source, new File(folder, "objects/" + packagedName + ".iob"));
        objectHashes.append(IO.hash(source));
        return true;
    }

    private void writeScaffold(IrisData dm, PackageContents contents, PackageStaging staging) throws IOException {
        StructurePackageClosure structureClosure = StructurePackageClosure.collect(project.getPath(), contents.structureKeys());
        if (!structureClosure.isValid()) {
            throw new IOException("Structure package closure is invalid: " + String.join("; ", structureClosure.errors()));
        }
        staging.hash().add(structureClosure.writeTo(staging.folder(), staging.minify()));
        staging.hash().add(ImageMapPackageClosure.writeAll(dm, staging.folder(), staging.minify()));
        staging.writeAll("dimensions", byLoadKey(contents.dimensions()));
        staging.writeAll("generators", contents.generators());
        staging.writeAll("expressions", byLoadKey(contents.expressions()));
        staging.hash().closeSection();
    }

    private static void writeResources(PackageContents contents, PackageStaging staging) throws IOException {
        staging.writeAll("regions", contents.regions());
        staging.writeAll("blocks", contents.blocks());
        staging.writeAll("biomes", contents.biomes());
        staging.writeAll("entities", contents.entities());
        staging.writeAll("loot", contents.loot());
        // Sorted so package.json.hash stays stable across runs.
        staging.writeAll("spawners", byLoadKey(contents.spawners()));
        staging.writeAll("markers", byLoadKey(contents.markers()));
        staging.hash().closeSection();
    }

    private static File archive(IrisDimension dimension, PackageStaging staging) throws IOException {
        JSONObject meta = new JSONObject();
        meta.put("hash", staging.hash().finish());
        meta.put("time", M.ms());
        meta.put("version", dimension.getVersion());
        IO.writeAll(new File(staging.folder(), "package.json"), meta.toString(jsonIndent(staging.minify())));
        File archive = new File(IrisPlatforms.get().dataFolder(), "exports/" + dimension.getLoadKey() + ".iris");
        IrisLogging.info("Compressing Package");
        ZipUtil.pack(staging.folder(), archive, ZIP_COMPRESSION_LEVEL);
        IO.delete(staging.folder());
        return archive;
    }

    private static <T extends IrisRegistrant> List<T> byLoadKey(Collection<T> resources) {
        return resources.stream().sorted(Comparator.comparing(IrisRegistrant::getLoadKey)).toList();
    }

    private static int jsonIndent(boolean minify) {
        return minify ? MINIFIED_JSON_INDENT : PRETTY_JSON_INDENT;
    }

    /**
     * The package hash is the hash of the section hashes, and each section hash covers the names and hashes
     * appended to it in order: the placed objects, then the scaffold, then the remaining resources.
     */
    private static final class PackageHash {
        private final StringBuilder sectionHashes = new StringBuilder();
        private StringBuilder section = new StringBuilder();

        void add(String value) {
            section.append(value);
        }

        void closeSection() {
            sectionHashes.append(IO.hash(section.toString()));
            section = new StringBuilder();
        }

        String finish() {
            return IO.hash(sectionHashes.toString());
        }
    }

    private record PackageStaging(File folder, boolean minify, PackageHash hash) {
        void writeAll(String directory, Iterable<? extends IrisRegistrant> resources) throws IOException {
            for (IrisRegistrant resource : resources) {
                String json = new JSONObject(new Gson().toJson(resource)).toString(jsonIndent(minify));
                IO.writeAll(new File(folder, directory + "/" + resource.getLoadKey() + ".json"), json);
                hash.add(IO.hash(json));
            }
        }
    }
}
