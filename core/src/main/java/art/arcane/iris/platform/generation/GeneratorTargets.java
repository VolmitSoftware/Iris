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

package art.arcane.iris.platform.generation;

import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.EngineTarget;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.localization.LegacyChatColor;
import art.arcane.iris.localization.ProgressFeedback;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.spi.IrisServices;
import art.arcane.iris.studio.WorldPackPublishing;
import art.arcane.iris.generation.runtime.IrisWorld;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.function.Supplier;

/** Loads the pack and dimension a generator runs, from generation history or from the installed pack. */
final class GeneratorTargets {
    private GeneratorTargets() {
    }

    static EngineTarget loadHistoryTarget(IrisWorld world, Path packRoot, String dimensionKey) throws IOException {
        IrisData data = IrisData.openRuntime(packRoot.toFile());
        try {
            data.dump();
            data.clearLists();
            IrisDimension dimension = data.getDimensionLoader().load(dimensionKey);
            if (dimension == null) {
                throw new IOException("Active Iris generation pack does not contain dimension '"
                        + dimensionKey + "': " + packRoot);
            }
            return new EngineTarget(world, dimension, data);
        } catch (Throwable failure) {
            if (!data.isClosed()) {
                data.close();
            }
            if (failure instanceof IOException ioFailure) {
                throw ioFailure;
            }
            if (failure instanceof RuntimeException runtimeFailure) {
                throw runtimeFailure;
            }
            if (failure instanceof Error error) {
                throw error;
            }
            throw new IOException("Unable to load the active Iris generation pack.", failure);
        }
    }

    static boolean servesPackRoot(IrisData data, Path packRoot) {
        return !data.isClosed() && data.getDataFolder().toPath().equals(packRoot);
    }

    /** Closes pack data no engine, pending startup target or active engine still reads from. */
    static void closeIfUnowned(IrisData data, @Nullable EngineTarget pendingTarget, @Nullable Engine activeEngine) {
        if (data.isClosed() || !data.getEngines().isEmpty()) {
            return;
        }
        if (pendingTarget != null && pendingTarget.getData() == data) {
            return;
        }
        if (activeEngine != null && activeEngine.getData() == data) {
            return;
        }
        data.close();
    }

    static EngineTarget loadInstalledTarget(IrisWorld world, File dataLocation, String dimensionKey,
                                            Supplier<ProgressFeedback> console) {
        IrisData data = IrisData.openRuntime(dataLocation);
        data.dump();
        data.clearLists();
        IrisDimension dimension = data.getDimensionLoader().load(dimensionKey);

        if (dimension == null) {
            dimension = installMissingDimension(data, dataLocation, dimensionKey, console);
        }

        return new EngineTarget(world, dimension, data);
    }

    private static IrisDimension installMissingDimension(IrisData data, File dataLocation, String dimensionKey,
                                                         Supplier<ProgressFeedback> console) {
        IrisLogging.error("Oh No! There's no pack in " + data.getDataFolder().getPath() + " or... there's no dimension for the key " + dimensionKey);
        IrisDimension test = IrisData.loadAnyDimension(dimensionKey, null);

        if (test == null) {
            IrisLogging.error("Nope, you don't have an installation containing " + dimensionKey + " try downloading it?");
            throw new RuntimeException("Missing Dimension: " + dimensionKey);
        }
        IrisLogging.warn("Looks like " + dimensionKey + " exists in " + test.getLoadFile().getPath() + " ");
        test = WorldPackPublishing.installInto(console.get(), dimensionKey, dataLocation);
        IrisLogging.warn("Attempted to install into " + data.getDataFolder().getPath());

        if (test == null) {
            IrisLogging.error("Failed to patch dimension!");
            throw new RuntimeException("Missing Dimension: " + dimensionKey);
        }
        IrisLogging.msg(LegacyChatColor.IRIS + "Woo! Patched the Engine!");
        return test;
    }
}
