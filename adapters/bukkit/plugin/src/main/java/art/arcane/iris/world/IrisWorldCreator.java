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

package art.arcane.iris.world;

import art.arcane.iris.generation.runtime.IrisWorld;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.world.history.GenerationHistory;
import art.arcane.iris.platform.bukkit.BukkitEnvironment;
import art.arcane.iris.platform.bukkit.BukkitWorldGenerator;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.WorldCreator;
import org.bukkit.generator.ChunkGenerator;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Objects;

public class IrisWorldCreator {
    private final BukkitWorldGenerator.Factory generators;
    private String name;
    private boolean studio = false;
    private String dimensionName = null;
    private IrisDimension dimension;
    private long seed = 1337;
    private boolean persistent;
    private File studioPackSource;
    private GenerationHistory generationHistory;

    public IrisWorldCreator(BukkitWorldGenerator.Factory generators) {
        this.generators = Objects.requireNonNull(generators, "world generators");
    }

    public IrisWorldCreator dimension(String loadKey) {
        this.dimensionName = loadKey;
        this.dimension = null;
        return this;
    }

    public IrisWorldCreator dimension(IrisDimension dimension) {
        this.dimension = dimension;
        this.dimensionName = dimension.getLoadKey();
        return this;
    }

    public IrisWorldCreator name(String name) {
        this.name = name;
        return this;
    }

    public IrisWorldCreator seed(long seed) {
        this.seed = seed;
        return this;
    }

    public IrisWorldCreator studioMode() {
        this.studio = true;
        return this;
    }

    public IrisWorldCreator productionMode() {
        this.studio = false;
        return this;
    }

    public IrisWorldCreator persistent(boolean persistent) {
        this.persistent = persistent;
        return this;
    }

    public IrisWorldCreator studioPackSource(File source) {
        this.studioPackSource = Objects.requireNonNull(source, "Studio authoring source");
        return this;
    }

    public IrisWorldCreator generationHistory(GenerationHistory history) {
        this.generationHistory = Objects.requireNonNull(history, "Generation history");
        return this;
    }

    public WorldCreator create() {
        IrisDimension dim = dimension == null ? IrisData.loadAnyDimension(dimensionName, null) : dimension;
        NamespacedKey worldKey = IrisWorldStorage.keyFromName(name);
        World.Environment environment = findEnvironment();
        WorldCreator creator = persistent
                ? WorldCreatorCompat.ofPersistentKey(worldKey)
                : WorldCreatorCompat.ofKey(worldKey);
        File worldFolder = persistent
                ? WorldCreatorCompat.persistentDimensionRoot(worldKey)
                : IrisWorldStorage.dimensionRoot(worldKey);

        IrisWorld w = IrisWorld.builder()
                .platformIdentity(worldKey.toString())
                .name(creator.name())
                .minHeight(dim.getMinHeight())
                .maxHeight(dim.getMaxHeight())
                .seed(seed)
                .worldFolder(worldFolder)
                .build();
        GenerationHistory history = resolveGenerationHistory(w.worldFolder());
        File packRoot = studio
                ? Objects.requireNonNull(studioPackSource, "Studio authoring source")
                : history != null
                ? history.paths().packRoot(history.activeEpoch().epochId()).toFile()
                : new File(w.worldFolder(), "iris/pack");
        ChunkGenerator g = generators.create(
                w,
                studio,
                packRoot,
                dimensionName,
                history);

        return creator.environment(environment)
                .generateStructures(true)
                .generator(g).seed(seed);
    }

    GenerationHistory resolveGenerationHistory(File dimensionRoot) {
        if (!persistent && !studio) {
            if (generationHistory != null) {
                throw new IllegalStateException("Generation history requires a persistent or Studio world.");
            }
            return null;
        }
        Path root = Objects.requireNonNull(dimensionRoot, "Dimension root").toPath().toAbsolutePath().normalize();
        try {
            if (generationHistory == null) {
                return GenerationHistory.open(root, seed);
            }
            if (!generationHistory.paths().dimensionRoot().equals(root)) {
                throw new IllegalArgumentException("Generation history belongs to a different dimension root.");
            }
            generationHistory.requireWorldSeed(seed);
            return generationHistory;
        } catch (IOException failure) {
            throw new IllegalStateException("Iris generation history is unusable at " + dimensionRoot + ".", failure);
        }
    }

    private World.Environment findEnvironment() {
        IrisDimension dim = dimension == null ? IrisData.loadAnyDimension(dimensionName, null) : dimension;
        return BukkitEnvironment.from(dim == null ? null : dim.getEnvironment());
    }

    public IrisWorldCreator studio(boolean studio) {
        this.studio = studio;
        return this;
    }
}
