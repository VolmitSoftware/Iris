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

package art.arcane.iris.generation.noise;

import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.world.history.GenerationKernelRegistry;
import art.arcane.volmlib.util.noise.CNG;
import art.arcane.volmlib.util.noise.NoiseCacheFile;

import java.io.File;
import java.io.IOException;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

/** One style's baked noise: its size and what decides whether a file baked earlier still holds the same noise. */
public record StyleCache(int size, int styleHash, long seed, int octaveMultiplier, long sourceStamp, boolean quiet) {
    private static final ConcurrentHashMap<String, String> ACTIVE_KEYS = new ConcurrentHashMap<>();

    /** Reads the noise from the pack's cache folder, or bakes and stores it there. */
    public CNG store(CNG noise, IrisData data, Engine engine) {
        String prefix = prefix(engineStamp(engine));
        String key = prefix + Long.toUnsignedString(sourceStamp);
        clearStaleEntries(data, prefix, key);
        return NoiseCacheFile.cached(noise, size, key, data.getDataFolder(), quiet);
    }

    private String prefix(long engineStamp) {
        return "noise-" + Identity.FINGERPRINT + "-style-" + Integer.toUnsignedString(styleHash)
                + "-seed-" + Long.toUnsignedString(seed)
                + "-eng-" + Long.toUnsignedString(engineStamp)
                + "-oct-" + octaveMultiplier
                + "-sz-" + size
                + "-src-";
    }

    private static void clearStaleEntries(IrisData data, String prefix, String key) {
        File cacheFolder = new File(data.getDataFolder(), ".cache");
        String cacheFolderKey = cacheFolder.getAbsolutePath() + File.separator + prefix;
        String previousKey = ACTIVE_KEYS.put(cacheFolderKey, key);
        if (key.equals(previousKey)) {
            return;
        }
        File[] files = cacheFolder.listFiles((dir, name) -> name.endsWith(".cnm") && name.startsWith(prefix));
        if (files == null) {
            return;
        }

        String keepFile = key + ".cnm";
        for (File file : files) {
            if (keepFile.equals(file.getName())) {
                continue;
            }

            if (!file.delete()) {
                IrisLogging.debug("Unable to delete stale noise cache " + file.getName());
            }
        }
    }

    private static long engineStamp(Engine engine) {
        if (engine == null) {
            return 0L;
        }
        return Integer.toUnsignedLong(Objects.hash(
                engine.getSeedManager().getSeed(),
                engine.getMinHeight(),
                engine.getMaxHeight(),
                engine.getDimension().getLoadKey(),
                engine.getDimension().getFluidHeight()
        ));
    }

    private static final class Identity {
        private static final String FINGERPRINT = fingerprint();

        private static String fingerprint() {
            GenerationKernelRegistry registry = GenerationKernelRegistry.standard();
            try {
                return registry.requireSupported(registry.current()).implementationFingerprint();
            } catch (IOException failure) {
                throw new IllegalStateException("Cannot identify the noise cache implementation", failure);
            }
        }
    }
}
