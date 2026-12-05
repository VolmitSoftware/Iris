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

package art.arcane.iris.platform.bukkit;

import art.arcane.iris.spi.IrisLogging;
import art.arcane.volmlib.util.io.AtomicFileIO;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Raises server timeout settings and remembers the values it replaced, so they can be put back once the user turns
 * the automatic configuration off.
 */
final class ServerTimeoutConfiguration {
    private static final Object MUTATION_LOCK = new Object();
    private static final Gson JSON = new GsonBuilder().setPrettyPrinting().serializeNulls().create();

    private final Path recoveryFile;

    ServerTimeoutConfiguration(Path recoveryFile) {
        this.recoveryFile = Objects.requireNonNull(recoveryFile);
    }

    void raise(Path file, YamlConfiguration configuration, String key, long minimum) throws IOException {
        synchronized (MUTATION_LOCK) {
            Path target = file.toRealPath();
            YamlConfiguration persisted = load(target);
            Long original = value(persisted, key);
            List<SavedTimeout> changes = readChanges();
            SavedTimeout saved = find(changes, target, key);
            if (saved == null || !Objects.equals(original, saved.original()) && !Objects.equals(original, saved.applied())) {
                changes.remove(saved);
                changes.add(new SavedTimeout(target.toString(), key, original, minimum));
                writeChanges(changes);
            }
            Object previous = configuration.isSet(key) ? configuration.get(key) : null;
            configuration.set(key, minimum);
            try {
                AtomicFileIO.writeString(target, configuration.saveToString());
            } catch (IOException | RuntimeException failure) {
                configuration.set(key, previous);
                throw failure;
            }
        }
    }

    void restore(String key, Path liveFile, YamlConfiguration live) throws IOException {
        synchronized (MUTATION_LOCK) {
            List<SavedTimeout> changes = readChanges();
            for (SavedTimeout saved : List.copyOf(changes)) {
                if (!saved.key().equals(key)) {
                    continue;
                }
                Path target = Path.of(saved.file());
                YamlConfiguration configuration = load(target);
                if (Objects.equals(value(configuration, key), saved.applied())) {
                    configuration.set(key, saved.original());
                    AtomicFileIO.writeString(target, configuration.saveToString());
                    if (live != null && target.equals(liveFile.toRealPath())
                            && Objects.equals(value(live, key), saved.applied())) {
                        live.set(key, saved.original());
                    }
                    IrisLogging.info("Restored " + target + " " + key + " to "
                            + (saved.original() == null ? "its server default" : saved.original())
                            + ". Takes effect after a server restart.");
                } else {
                    IrisLogging.info("Kept the current " + target + " " + key
                            + " because it differs from the value saved by Iris.");
                }
                changes.remove(saved);
                writeChanges(changes);
            }
        }
    }

    private List<SavedTimeout> readChanges() throws IOException {
        if (!Files.exists(recoveryFile)) {
            return new ArrayList<>();
        }
        try {
            SavedTimeouts saved = JSON.fromJson(Files.readString(recoveryFile), SavedTimeouts.class);
            if (saved == null) {
                throw new IOException("Empty server timeout recovery data: " + recoveryFile);
            }
            return new ArrayList<>(saved.changes());
        } catch (JsonParseException | IllegalArgumentException exception) {
            throw new IOException("Invalid server timeout recovery data: " + recoveryFile, exception);
        }
    }

    private void writeChanges(List<SavedTimeout> changes) throws IOException {
        AtomicFileIO.writeString(recoveryFile, JSON.toJson(new SavedTimeouts(changes)));
    }

    private static SavedTimeout find(List<SavedTimeout> changes, Path target, String key) {
        for (SavedTimeout change : changes) {
            if (change.file().equals(target.toString()) && change.key().equals(key)) {
                return change;
            }
        }
        return null;
    }

    private static YamlConfiguration load(Path file) throws IOException {
        YamlConfiguration configuration = new YamlConfiguration();
        try {
            configuration.load(file.toFile());
        } catch (InvalidConfigurationException exception) {
            throw new IOException("Invalid server configuration: " + file, exception);
        }
        return configuration;
    }

    private static Long value(YamlConfiguration configuration, String key) throws IOException {
        if (!configuration.isSet(key)) {
            return null;
        }
        if (!configuration.isInt(key) && !configuration.isLong(key)) {
            throw new IOException("Server timeout " + key + " must be an integer.");
        }
        return configuration.getLong(key);
    }

    private record SavedTimeout(String file, String key, Long original, long applied) {
        private SavedTimeout {
            Objects.requireNonNull(file, "file");
            Objects.requireNonNull(key, "key");
            if (!Path.of(file).isAbsolute() || applied <= 0
                    || !key.equals("settings.timeout-time") && !key.equals("watchdog.early-warning-delay")) {
                throw new IllegalArgumentException("Invalid saved server timeout");
            }
        }
    }

    private record SavedTimeouts(List<SavedTimeout> changes) {
        private SavedTimeouts {
            changes = List.copyOf(changes);
        }
    }
}
