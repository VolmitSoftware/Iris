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

import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.platform.bootstrap.ServerProperties;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.world.lifecycle.BukkitWorldConfiguration;
import art.arcane.iris.world.lifecycle.BukkitWorldConfiguration.IrisGeneratorBinding;

import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * What the Iris datapack is compiled from: the pack roots, the level-stem bindings in bukkit.yml, the data fixer of
 * the running Minecraft version and the vanilla-height setting, and the fingerprint and registry entries they yield.
 */
final class DatapackCompilerInputs {
    private final DatapackEnvironment environment;

    DatapackCompilerInputs(DatapackEnvironment environment) {
        this.environment = Objects.requireNonNull(environment, "environment");
    }

    IDataFixer dataFixer() {
        IDataFixer fixer = DataVersion.forPlatform(environment.platform()).get();
        if (fixer != null) {
            return fixer;
        }
        DataVersion fallback = DataVersion.getLatest();
        IrisLogging.warn("Primary datapack fixer was null, forcing latest fixer: " + fallback.getVersion());
        return fallback.get();
    }

    boolean adjustVanillaHeight() {
        return environment.general().adjustVanillaHeight;
    }

    List<File> packRoots() throws IOException {
        DatapackLocations locations = environment.locations();
        return IrisDatapackCompiler.collectPackRoots(locations.dataFolder().toPath(), locations.levelRoot().toPath());
    }

    List<IrisGeneratorBinding> levelStemBindings() throws IOException {
        File levelRoot = environment.locations().levelRoot();
        String levelId = levelRoot.getName();
        if (levelId.isBlank()) {
            throw new IOException("Configured level root has no Paper startup level id: " + levelRoot);
        }
        return BukkitWorldConfiguration.readIrisGeneratorBindings(
                ServerProperties.BUKKIT_YML,
                levelId,
                levelRoot.toPath()
        );
    }

    String fingerprint(IDataFixer fixer) throws IOException {
        DatapackLocations locations = environment.locations();
        return IrisDatapackCompiler.computeInputFingerprint(
                IrisDatapackCompiler.collectCompilerInputRoots(
                        locations.dataFolder().toPath(),
                        locations.levelRoot().toPath()),
                levelStemBindings(),
                Objects.requireNonNull(fixer, "Datapack fixer"),
                adjustVanillaHeight());
    }

    String currentFingerprint() throws IOException {
        return fingerprint(dataFixer());
    }

    Map<String, String> registryRequirements() throws IOException {
        return IrisDatapackCompiler.computeRegistryRequirements(packRoots(), dataFixer());
    }

    Map<String, String> registryRequirements(IrisDimension dimension) throws IOException {
        return IrisDatapackCompiler.computeRegistryRequirements(dimension, dataFixer());
    }
}
