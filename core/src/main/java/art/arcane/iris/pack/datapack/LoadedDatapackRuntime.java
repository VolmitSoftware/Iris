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
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.world.IrisStartupValidation;

import java.io.IOException;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/**
 * Whether the Iris datapack the server loaded at startup still matches what the packs compile to, so worlds can be
 * created without another install. Any change to the external datapacks invalidates it; a change that needs new
 * registry entries locks world creation until the server restarts.
 */
public final class LoadedDatapackRuntime {
    private static final String RESTART_REQUIRED_DENIAL = "Iris installed or updated a dimension pack that requires "
            + "a server restart before world creation or Studio open.";
    private static final String RESTART_REQUIRED_REASON =
            "Iris datapack changes require a restart before player admission or world creation.";

    private final Object lock = new Object();
    private final DatapackCompilerInputs inputs;
    private final ServerWorldgenRegistry registry;
    private final BooleanSupplier hostEnabled;
    private volatile boolean ready;
    private volatile String compilerInputFingerprint = "";
    private volatile Map<String, String> registryRequirements = Map.of();
    private volatile long generation;
    private volatile boolean restartRequired;

    LoadedDatapackRuntime(DatapackCompilerInputs inputs, ServerWorldgenRegistry registry, BooleanSupplier hostEnabled) {
        this.inputs = Objects.requireNonNull(inputs, "inputs");
        this.registry = Objects.requireNonNull(registry, "registry");
        this.hostEnabled = Objects.requireNonNull(hostEnabled, "hostEnabled");
    }

    public boolean isReadyFor(IrisDimension dimension) {
        IrisDimension requiredDimension = Objects.requireNonNull(dimension, "Iris dimension");
        if (!ready
                || restartRequired
                || !hostEnabled.getAsBoolean()) {
            return false;
        }
        try {
            if (!registry.supportsIrisWorldGeneration()
                    || registry.missingDimensionTypes(requiredDimension.getDimensionTypeKey())) {
                return false;
            }
            Map<String, String> requiredRegistryEntries = inputs.registryRequirements(requiredDimension);
            return loadedRegistrySatisfies(registryRequirements, requiredRegistryEntries);
        } catch (IOException | RuntimeException exception) {
            IrisLogging.reportError("Unable to verify loaded Iris datapack registry requirements.", exception);
            return false;
        }
    }

    public void reset() {
        synchronized (lock) {
            ready = false;
            compilerInputFingerprint = "";
            registryRequirements = Map.of();
            generation++;
            restartRequired = false;
        }
    }

    public Invalidation invalidate() {
        synchronized (lock) {
            boolean wasReady = ready;
            String fingerprint = compilerInputFingerprint;
            ready = false;
            generation++;
            return new Invalidation(generation, wasReady, fingerprint);
        }
    }

    public void restoreIfUnchanged(Invalidation invalidation) {
        if (invalidation == null || !invalidation.wasReady() || invalidation.fingerprint().isBlank()) {
            return;
        }
        String currentFingerprint;
        try {
            currentFingerprint = inputs.currentFingerprint();
        } catch (IOException | RuntimeException exception) {
            IrisLogging.reportError("Unable to restore loaded Iris datapack runtime readiness.", exception);
            return;
        }
        synchronized (lock) {
            if (generation != invalidation.generation()
                    || ready
                    || restartRequired
                    || !reusableRuntimeFingerprint(invalidation.fingerprint(), currentFingerprint)) {
                return;
            }
            compilerInputFingerprint = currentFingerprint;
            ready = true;
        }
    }

    /** Locks world creation and player admission until the server restarts. */
    public void requireRestart() {
        requireWorldCreationRestart();
        IrisStartupValidation.requireRestart(RESTART_REQUIRED_REASON);
    }

    public void requireWorldCreationRestart() {
        synchronized (lock) {
            invalidate();
            restartRequired = true;
        }
    }

    public Optional<String> worldCreationDenialReason(boolean forceStudio) {
        Optional<String> startupDenial = IrisStartupValidation.studioDenialReason(forceStudio);
        if (startupDenial.isPresent()) {
            return startupDenial;
        }
        if (!forceStudio && restartRequired) {
            return Optional.of(RESTART_REQUIRED_DENIAL);
        }
        return Optional.empty();
    }

    public void requireWorldCreationReady(boolean forceStudio) {
        Optional<String> denial = worldCreationDenialReason(forceStudio);
        if (denial.isPresent()) {
            throw new IllegalStateException("Iris world creation is locked: " + denial.get());
        }
    }

    <T> T exclusively(Supplier<T> action) {
        synchronized (lock) {
            return action.get();
        }
    }

    void beginStartup() {
        synchronized (lock) {
            invalidate();
            compilerInputFingerprint = "";
            registryRequirements = Map.of();
            restartRequired = false;
        }
    }

    void markReady(boolean loadedRuntimeReady) {
        ready = loadedRuntimeReady;
    }

    boolean restartRequired() {
        return restartRequired;
    }

    String compilerInputFingerprint() {
        return compilerInputFingerprint;
    }

    void pinCompilerInputFingerprint(String fingerprint) {
        compilerInputFingerprint = fingerprint;
    }

    void pinRegistryRequirements(Map<String, String> requirements) {
        registryRequirements = requirements;
    }

    /** The pinned fingerprint while the loaded runtime is ready, so an install can skip recomputing it. */
    String restoredCompilerInputFingerprint() {
        if (!ready || restartRequired) {
            return "";
        }
        return Objects.requireNonNullElse(compilerInputFingerprint, "");
    }

    boolean compilerInputsChangedSinceLoad(String currentFingerprint) {
        return !compilerInputFingerprint.isBlank()
                && !reusableRuntimeFingerprint(compilerInputFingerprint, currentFingerprint);
    }

    boolean registryRequiresRestart(Map<String, String> currentRequirements) {
        return runtimeRequiresRegistryRestart(registryRequirements, currentRequirements);
    }

    static boolean loadedRegistrySatisfies(
            Map<String, String> loadedRequirements,
            Map<String, String> requiredEntries
    ) {
        if (loadedRequirements == null || requiredEntries == null || requiredEntries.isEmpty()) {
            return false;
        }
        for (Map.Entry<String, String> entry : requiredEntries.entrySet()) {
            if (!entry.getValue().equals(loadedRequirements.get(entry.getKey()))) {
                return false;
            }
        }
        return true;
    }

    static boolean runtimeRequiresRegistryRestart(
            Map<String, String> loadedRequirements,
            Map<String, String> currentRequirements
    ) {
        if (currentRequirements == null) {
            return true;
        }
        if (currentRequirements.isEmpty()) {
            return false;
        }
        return !loadedRegistrySatisfies(loadedRequirements, currentRequirements);
    }

    static boolean reusableRuntimeFingerprint(String loadedFingerprint, String currentFingerprint) {
        return loadedFingerprint != null
                && !loadedFingerprint.isBlank()
                && loadedFingerprint.equals(currentFingerprint);
    }

    public record Invalidation(
            long generation,
            boolean wasReady,
            String fingerprint
    ) {
        public Invalidation {
            fingerprint = Objects.requireNonNullElse(fingerprint, "");
        }
    }
}
