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

package art.arcane.iris.pack;

import art.arcane.iris.generation.concurrent.IrisClassLoader;
import art.arcane.volmlib.util.json.JSONArray;
import art.arcane.volmlib.util.json.JSONException;
import art.arcane.volmlib.util.json.JSONObject;
import art.arcane.volmlib.util.json.JSONTokener;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Stream;

public final class PackValidationIo {
    private static final ThreadLocal<ValidationRunReads> ACTIVE_RUN = new ThreadLocal<>();

    private PackValidationIo() {
    }

    /**
     * Runs one validation pass in which every folder listing and every JSON parse is done once and shared by all
     * steps. The shared trees are read-only by contract. Nothing outlives the pass, so the next pass sees edits.
     * A stopped pass has no result: it ends with a {@link CancellationException}.
     */
    static <T> T withinValidationRun(BooleanSupplier stopped, Supplier<T> validation) {
        if (ACTIVE_RUN.get() != null) {
            return validation.get();
        }
        ValidationRunReads run = new ValidationRunReads(stopped);
        ACTIVE_RUN.set(run);
        try {
            T result = validation.get();
            run.requireRunning();
            return result;
        } finally {
            ACTIVE_RUN.remove();
        }
    }

    /**
     * Works on every subject at once, with the shared reads of this validation run. Keeps the order of the subjects.
     * A failure is thrown after the last step has ended, so nobody reads the pack any more.
     */
    static <S, T> List<T> inParallel(List<S> subjects, Function<S, T> step) {
        ValidationRunReads run = ACTIVE_RUN.get();
        List<StepResult<T>> results = subjects.parallelStream().map(subject -> {
            ValidationRunReads outer = ACTIVE_RUN.get();
            ACTIVE_RUN.set(run);
            try {
                return IrisClassLoader.call(() -> StepResult.of(run, step, subject));
            } finally {
                ACTIVE_RUN.set(outer);
            }
        }).toList();
        return results.stream().map(StepResult::valueOrThrow).toList();
    }

    static JSONObject parseJson(File file) throws IOException {
        if (parseValue(file) instanceof JSONObject json) {
            return json;
        }
        throw new JSONException("A list stands where settings belong");
    }

    /** What the file holds: settings, or the list of entries a snippet can stand for. */
    static Object parseValue(File file) throws IOException {
        ValidationRunReads run = ACTIVE_RUN.get();
        if (run == null) {
            return parseFile(file);
        }
        return run.parsedJson(file).jsonOrThrow();
    }

    private static Object parseFile(File file) throws IOException {
        return parse(Files.readString(file.toPath(), StandardCharsets.UTF_8));
    }

    static Object parse(String json) {
        JSONTokener tokens = new JSONTokener(json);
        boolean list = tokens.nextClean() == '[';
        tokens.back();
        return list ? new JSONArray(tokens) : new JSONObject(tokens);
    }

    /** As {@link #parseValue}, but null when the file can not be read. */
    static Object readValue(File file) {
        try {
            return parseValue(file);
        } catch (IOException | RuntimeException parseFailure) {
            return null;
        }
    }

    static JSONObject readJson(File file) {
        try {
            return parseJson(file);
        } catch (IOException | RuntimeException parseFailure) {
            // Every folder scanned through readJson is also scanned by a readGraphJson pass
            // (validateUnsupportedStructureTransforms / validateStructureStarts), which records the
            // parse failure as a blocking error. Reporting here too would duplicate it per scan.
            return null;
        }
    }

    static String referenceKey(JSONArray references, int index, String keyField) {
        JSONObject weighted = references.optJSONObject(index);
        return weighted == null ? references.optString(index, null) : weighted.optString(keyField, null);
    }

    static boolean isScannableJsonPath(Path path) {
        String name = path.getFileName().toString();
        if (!name.endsWith(".json")) {
            return false;
        }
        String str = path.toString().replace(File.separatorChar, '/');
        if (str.contains("/" + PackValidator.CACHE_FOLDER + "/")) {
            return false;
        }
        if (str.contains("/" + PackValidator.OBJECTS_FOLDER + "/")) {
            return false;
        }
        if (str.contains("/.iris/")) {
            return false;
        }
        return true;
    }

    static List<File> listJsonRecursive(File root) {
        ValidationRunReads run = ACTIVE_RUN.get();
        if (run == null) {
            return walkJsonFiles(root);
        }
        return new ArrayList<>(run.jsonFiles(root));
    }

    private static List<File> walkJsonFiles(File root) {
        List<File> out = new ArrayList<>();
        try (Stream<Path> stream = Files.walk(root.toPath())) {
            stream.filter(Files::isRegularFile)
                    .filter(p -> p.getFileName().toString().endsWith(".json"))
                    .forEach(p -> out.add(p.toFile()));
        } catch (Throwable ignored) {
        }
        return out;
    }

    static String deriveKey(File resourceFolder, File resourceFile) {
        Path relative = resourceFolder.toPath().relativize(resourceFile.toPath());
        String str = relative.toString().replace(File.separatorChar, '/');
        if (!str.endsWith(".json")) {
            return null;
        }
        return str.substring(0, str.length() - ".json".length());
    }

    public static Set<String> listReferencedKeysFromCorpus(String corpus) {
        Set<String> keys = new HashSet<>();
        if (corpus == null) {
            return keys;
        }
        int i = 0;
        while (i < corpus.length()) {
            int start = corpus.indexOf('"', i);
            if (start < 0) {
                break;
            }
            int end = corpus.indexOf('"', start + 1);
            if (end < 0) {
                break;
            }
            keys.add(corpus.substring(start + 1, end));
            i = end + 1;
        }
        return keys;
    }

    private record StepResult<T>(T value, Throwable failure) {
        static <S, T> StepResult<T> of(ValidationRunReads run, Function<S, T> step, S subject) {
            try {
                if (run != null) {
                    run.requireRunning();
                }
                return new StepResult<>(step.apply(subject), null);
            } catch (RuntimeException | Error failure) {
                return new StepResult<>(null, failure);
            }
        }

        T valueOrThrow() {
            if (failure instanceof Error error) {
                throw error;
            }
            if (failure instanceof RuntimeException exception) {
                throw exception;
            }
            return value;
        }
    }

    private static final class ValidationRunReads {
        private final Map<File, List<File>> jsonFilesByRoot = new ConcurrentHashMap<>();
        private final Map<Path, ParsedJson> parsedByPath = new ConcurrentHashMap<>();
        private final BooleanSupplier stopped;

        ValidationRunReads(BooleanSupplier stopped) {
            this.stopped = stopped;
        }

        void requireRunning() {
            if (stopped.getAsBoolean()) {
                throw new CancellationException("Validation stopped");
            }
        }

        List<File> jsonFiles(File root) {
            requireRunning();
            return jsonFilesByRoot.computeIfAbsent(root, PackValidationIo::walkJsonFiles);
        }

        ParsedJson parsedJson(File file) {
            requireRunning();
            return parsedByPath.computeIfAbsent(file.toPath().toAbsolutePath().normalize(),
                    ignored -> ParsedJson.parse(file));
        }
    }

    private record ParsedJson(Object json, Exception failure) {
        static ParsedJson parse(File file) {
            try {
                return new ParsedJson(parseFile(file), null);
            } catch (IOException | RuntimeException failure) {
                return new ParsedJson(null, failure);
            }
        }

        Object jsonOrThrow() throws IOException {
            if (failure instanceof IOException readFailure) {
                throw readFailure;
            }
            if (failure instanceof RuntimeException parseFailure) {
                throw parseFailure;
            }
            return json;
        }
    }
}
