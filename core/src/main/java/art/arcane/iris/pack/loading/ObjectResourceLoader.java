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

package art.arcane.iris.pack.loading;

import art.arcane.iris.generation.procedural.ProceduralObjectCatalog;
import art.arcane.iris.generation.runtime.GenerationMeter;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.structure.layout.IrisObjectDoors;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.collection.KSet;
import art.arcane.volmlib.util.data.KCache;
import art.arcane.volmlib.util.math.RNG;
import art.arcane.volmlib.util.scheduling.PrecisionStopwatch;

import java.io.File;
import java.io.IOException;
import java.util.HashSet;
import java.util.Optional;

public class ObjectResourceLoader extends ResourceLoader<IrisObject> {
    private final ProceduralObjectCatalog procedural;

    public ObjectResourceLoader(File root, IrisData idm, String folderName, String resourceTypeName, Options options) {
        super(root, idm, folderName, resourceTypeName, IrisObject.class, options);
        procedural = new ProceduralObjectCatalog(idm);
        loadCache = new KCache<>(this::loadRaw, IrisSettings.get().getPerformance().getObjectLoaderCacheSize());
    }

    /** The procedural objects this loader bakes and places, forgotten whenever its cache is cleared. */
    public ProceduralObjectCatalog procedural() {
        return procedural;
    }

    @Override
    public String fileExtension() {
        return ".iob";
    }

    public boolean supportsSchemas() {
        return false;
    }

    public long getSize() {
        return loadCache.getSize();
    }

    protected IrisObject loadFile(File j, String name) {
        try {
            PrecisionStopwatch p = PrecisionStopwatch.start();
            IrisObject t = new IrisObject(0, 0, 0);
            t.setLoadKey(name);
            t.setLoader(manager);
            t.setLoadFile(j);
            t.read(j);
            IrisObjectDoors listed = manager.getDoorsLoader() == null ? null : manager.getDoorsLoader().load(name, false);
            if (listed != null) {
                listed.mark(t);
            }
            logLoad(j, t);
            tlt.addAndGet(p.getMilliseconds());
            return t;
        } catch (Throwable e) {
            String message = e.getMessage();
            String reason = e.getClass().getSimpleName();
            if (message != null && !message.isBlank()) {
                reason = reason + ": " + message;
            }
            warnReadFailureOnce(j, "Couldn't read " + resourceTypeName + " file: " + j.getPath() + " (" + reason + ")", e);
            return null;
        }
    }

    public String[] getPossibleKeys() {
        if (possibleKeys != null) {
            return possibleKeys;
        }
        IrisLogging.debug("Building " + resourceTypeName + " Possibility Lists");
        KSet<String> m = new KSet<>();
        HashSet<String> visitedDirectories = new HashSet<>();
        for (File i : getFolders()) {
            m.addAll(getFiles(i, fileExtension(), true, visitedDirectories));
        }
        m.addAll(procedural.definitionKeys());
        possibleKeys = m.toArray(new String[0]);
        return possibleKeys;
    }

    @Override
    public void clearCache() {
        super.clearCache();
        procedural.invalidate();
    }

    private KList<String> getFiles(File dir, String ext, boolean skipDirName, HashSet<String> visitedDirectories) {
        KList<String> paths = new KList<>();
        if (dir == null || !dir.exists()) {
            return paths;
        }

        if (dir.isDirectory()) {
            String canonicalDirectory = toCanonicalPath(dir);
            if (canonicalDirectory != null && !visitedDirectories.add(canonicalDirectory)) {
                return paths;
            }
        }

        File[] listedFiles = dir.listFiles();
        if (listedFiles == null) {
            return paths;
        }

        String name = skipDirName ? "" : dir.getName() + "/";
        for (File f : listedFiles) {
            if (f.isFile() && f.getName().endsWith(ext)) {
                paths.add(name + f.getName().substring(0, f.getName().length() - ext.length()));
            } else if (f.isDirectory()) {
                getFiles(f, ext, false, visitedDirectories).forEach(e -> paths.add(name + e));
            }
        }
        return paths;
    }

    private String toCanonicalPath(File file) {
        try {
            return file.getCanonicalPath();
        } catch (IOException ignored) {
            return null;
        }
    }

    public IrisObject load(String name) {
        return load(name, true);
    }

    private IrisObject loadRaw(String name) {
        File file = resolveFile(name, fileExtension());
        return file == null ? null : GenerationMeter.loading(() -> loadFile(file, name));
    }

    /** The object {@code name} names; a procedural pool key gives the variant {@code rng} picks. */
    public IrisObject load(String name, RNG rng) {
        if (!ProceduralObjectCatalog.isProceduralKey(name)) {
            return load(name);
        }
        return procedural.object(name, rng).orElseGet(() -> load(name));
    }

    /** The same for a cave room of this height in blocks, where a recipe with a room param gives an object grown to suit it. */
    public IrisObject load(String name, int roomHeight, RNG rng) {
        return procedural.takesRoom(name) ? procedural.objectForRoom(name, roomHeight, rng).orElse(null) : load(name, rng);
    }

    public IrisObject load(String name, boolean warn) {
        if (name == null || name.trim().isEmpty()) {
            return null;
        }
        if (name.equals("null") && warn) {
            warnLiteralNullOnce("load");
            return null;
        }
        if (ProceduralObjectCatalog.isProceduralKey(name)) {
            Optional<IrisObject> baked = procedural.object(name);
            if (baked.isPresent()) {
                return baked.get();
            }
        }
        IrisObject result = loadCache.get(name);
        if (result == null && warn) {
            warnMissingOnce(name);
        }
        return result;
    }
}
