/*
 * Iris is a World Generator for Minecraft Bukkit Servers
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

package art.arcane.iris.pack.datapack;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.biome.IrisBiomeCustom;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.loading.ResourceLoader;
import art.arcane.iris.platform.bukkit.nms.INMS;
import art.arcane.iris.platform.bukkit.nms.INMSBinding;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.world.DimensionStorageLayout;
import art.arcane.iris.world.WorldSlotKey;
import art.arcane.volmlib.util.collection.KSet;
import lombok.NonNull;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.nio.file.Path;
import java.util.Objects;
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * Checks that the server registered every custom biome and dimension type a pack needs, which only holds after the
 * server loaded the compiled Iris datapack.
 */
public final class InstalledDatapackVerifier {
    static final String POST_COMPILE_RESTART_WARNING = "Iris installed updated datapack registry entries; "
            + "restart the server before creating worlds or opening Studios.";

    private final InstalledIrisPacks packs;
    private final DatapackLocations locations;
    private final RestartNotice restartNotice;
    private final Supplier<INMSBinding> nms;

    public InstalledDatapackVerifier(InstalledIrisPacks packs, DatapackLocations locations, RestartNotice restartNotice) {
        this(packs, locations, restartNotice, INMS::get);
    }

    InstalledDatapackVerifier(InstalledIrisPacks packs, DatapackLocations locations, RestartNotice restartNotice,
                              Supplier<INMSBinding> nms) {
        this.nms = Objects.requireNonNull(nms, "nms");
        this.packs = Objects.requireNonNull(packs, "packs");
        this.locations = Objects.requireNonNull(locations, "locations");
        this.restartNotice = Objects.requireNonNull(restartNotice, "restartNotice");
    }

    public boolean verifyInstalled(IrisDimension dimension) {
        return verifyInstalled(dimension, true);
    }

    /** Whether a freshly compiled datapack added registry entries the running server has not loaded yet. */
    boolean restartRequiredAfterCompile() {
        try (Stream<IrisData> stream = packs.all()) {
            return restartRequiredAfterCompile(stream);
        }
    }

    boolean restartRequiredAfterCompile(Stream<IrisData> installedPacks) {
        boolean bad = Objects.requireNonNull(installedPacks, "Iris packs")
                .map(this::packMissesRegistryEntries)
                .toList()
                .contains(true);
        if (!bad) {
            return false;
        }
        if (nms.get().supportsDataPacks()) {
            IrisLogging.warn(POST_COMPILE_RESTART_WARNING);
            restartNotice.announceToOperators();
        }
        return true;
    }

    private boolean packMissesRegistryEntries(IrisData data) {
        IrisLogging.debug("Checking Pack: " + data.getDataFolder().getPath());
        ResourceLoader<IrisDimension> loader = data.getDimensionLoader();
        return loader.loadAll(loader.getPossibleKeys())
                .stream()
                .filter(Objects::nonNull)
                .map(dimension -> verifyInstalled(dimension, false))
                .toList()
                .contains(false);
    }

    private boolean verifyInstalled(IrisDimension dimension, boolean reportRuntimeFailure) {
        KSet<String> keys = customBiomeKeys(dimension);
        String key = packKey(dimension);

        if (!nms.get().supportsDataPacks()) {
            if (!keys.isEmpty()) {
                IrisLogging.warn("Pack " + key + " has " + keys.size() + " custom biome(s). ");
                IrisLogging.warn("Your server version does not yet support datapacks for iris.");
                IrisLogging.warn("The world will generate these biomes as backup biomes.");
            }
            return true;
        }

        boolean warn = false;
        for (String i : keys) {
            if (!nms.get().hasBiome(i)) {
                if (reportRuntimeFailure) {
                    IrisLogging.warn("The Biome " + i + " is not registered on the server.");
                }
                warn = true;
            }
        }

        if (nms.get().missingDimensionTypes(dimension.getDimensionTypeKey())) {
            if (reportRuntimeFailure) {
                IrisLogging.warn("The Dimension Type for " + dimension.getLoadFile() + " is not registered on the server.");
            }
            warn = true;
        }

        if (warn && reportRuntimeFailure) {
            IrisLogging.error("The Pack " + key + " is INCAPABLE of generating custom biomes");
            IrisLogging.error("If not done automatically, restart your server before generating with this pack!");
        }

        return !warn;
    }

    private static KSet<String> customBiomeKeys(IrisDimension dimension) {
        KSet<String> keys = new KSet<>();
        for (IrisBiome i : dimension.getAllBiomes(dimension::getLoader)) {
            if (i.isCustom()) {
                for (IrisBiomeCustom j : i.getCustomDerivitives()) {
                    keys.add(dimension.getLoader().customBiomeResourceKey(dimension, j));
                }
            }
        }
        return keys;
    }

    private String packKey(IrisDimension dimension) {
        String world = worldKey(dimension.getLoader());
        return world == null ? dimension.getLoadKey() : world + "/" + dimension.getLoadKey();
    }

    @Nullable
    private String worldKey(@NonNull IrisData data) {
        Path packPath = data.getDataFolder().toPath().toAbsolutePath().normalize();
        Path irisPath = packPath.getParent();
        if (irisPath == null || !"pack".equals(packPath.getFileName().toString()) || !"iris".equals(irisPath.getFileName().toString())) {
            return null;
        }

        Path dimensionPath = irisPath.getParent();
        if (dimensionPath == null) {
            return null;
        }
        File dimensionRoot = dimensionPath.toFile();
        return DimensionStorageLayout.keyOf(locations.levelRoot(), dimensionRoot)
                .map(WorldSlotKey::toString)
                .orElse(null);
    }

    /** Tells the operators online that the server must restart before the new datapack entries can be used. */
    @FunctionalInterface
    public interface RestartNotice {
        void announceToOperators();
    }
}
