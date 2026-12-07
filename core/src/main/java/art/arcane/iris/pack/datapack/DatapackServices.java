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

import java.util.Objects;
import java.util.function.Function;

/**
 * The datapack services of one running server, wired once at startup from its environment and handed to whoever
 * needs them.
 */
public record DatapackServices(
        LoadedDatapackRuntime runtime,
        ServerRestart restart,
        IrisDatapackInstaller installer,
        InstalledDatapackVerifier verifier,
        DatapackIngestService ingest
) {
    public DatapackServices {
        Objects.requireNonNull(runtime, "runtime");
        Objects.requireNonNull(restart, "restart");
        Objects.requireNonNull(installer, "installer");
        Objects.requireNonNull(verifier, "verifier");
        Objects.requireNonNull(ingest, "ingest");
    }

    /**
     * @param restartFactory builds the platform's restart from the runtime it must lock before restarting
     * @param restartNotice  tells the operators online when a compile added registry entries
     */
    public static DatapackServices create(
            DatapackEnvironment environment,
            Function<LoadedDatapackRuntime, ServerRestart> restartFactory,
            InstalledDatapackVerifier.RestartNotice restartNotice
    ) {
        DatapackCompilerInputs inputs = new DatapackCompilerInputs(environment);
        LoadedDatapackRuntime runtime = new LoadedDatapackRuntime(inputs, environment.worldgenRegistry(), environment.hostEnabled());
        ServerRestart restart = Objects.requireNonNull(restartFactory.apply(runtime), "restart");
        DatapackImportSources importSources = new DatapackImportSources(environment.locations(), environment.packs());
        DatapackIngestService ingest = new DatapackIngestService(environment, runtime, restart, importSources);
        InstalledDatapackVerifier verifier = new InstalledDatapackVerifier(
                environment.packs(), environment.locations(), restartNotice, environment.worldgenRegistry());
        IrisDatapackInstaller installer = new IrisDatapackInstaller(
                runtime, inputs, environment.locations(), ingest::reapplyFromStaging, verifier);
        return new DatapackServices(runtime, restart, installer, verifier, ingest);
    }
}
