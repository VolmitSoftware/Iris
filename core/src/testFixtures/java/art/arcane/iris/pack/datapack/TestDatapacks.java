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

import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.localization.ProgressFeedback;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.platform.bukkit.nms.INMS;
import art.arcane.iris.spi.IrisPlatform;
import art.arcane.iris.spi.PlatformSource;

import java.io.File;
import java.util.List;
import java.util.function.Supplier;
import java.util.stream.Stream;

/** Datapack services over a test's own settings, platform and level instead of the process-wide ones. */
public final class TestDatapacks {
    private TestDatapacks() {
    }

    /** An environment with no bound platform, no packs and default settings, for code that only needs the state. */
    public static DatapackEnvironment unboundEnvironment() {
        return environment(() -> null, new File("."), IrisSettings::new, Stream::empty);
    }

    public static DatapackEnvironment environment(
            PlatformSource platform,
            File levelRoot,
            Supplier<IrisSettings> settings,
            Supplier<Stream<IrisData>> worldPacks
    ) {
        return new DatapackEnvironment(
                settings,
                platform,
                new DatapackLocations(platform, () -> levelRoot),
                new InstalledIrisPacks(platform, worldPacks),
                (levelName, root) -> List.of(),
                new NativeBindingWorldgenRegistry(),
                () -> null,
                () -> false,
                TestDatapacks::unhostedConsole);
    }

    public static DatapackEnvironment environment(IrisPlatform platform, File levelRoot) {
        return environment(PlatformSource.of(platform), levelRoot, IrisSettings::new, Stream::empty);
    }

    public static LoadedDatapackRuntime runtime() {
        return runtime(unboundEnvironment());
    }

    public static LoadedDatapackRuntime runtime(DatapackEnvironment environment) {
        return new LoadedDatapackRuntime(
                new DatapackCompilerInputs(environment), environment.worldgenRegistry(), environment.hostEnabled());
    }

    public static DatapackServices services(DatapackEnvironment environment, ServerRestart restart) {
        return DatapackServices.create(environment, ignored -> restart, () -> {
        });
    }

    private static ProgressFeedback unhostedConsole() {
        throw new IllegalStateException("No Iris console sender is hosted");
    }

    /** Answers registry questions through whichever native binding the test process resolves. */
    private static final class NativeBindingWorldgenRegistry implements ServerWorldgenRegistry {
        @Override
        public boolean supportsDataPacks() {
            return INMS.get().supportsDataPacks();
        }

        @Override
        public boolean supportsIrisWorldGeneration() {
            return INMS.get().supportsIrisWorldGeneration();
        }

        @Override
        public boolean hasBiome(String key) {
            return INMS.get().hasBiome(key);
        }

        @Override
        public boolean missingDimensionTypes(String... keys) {
            return INMS.get().missingDimensionTypes(keys);
        }
    }
}
