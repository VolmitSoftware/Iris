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
package art.arcane.iris.probe;

import art.arcane.iris.generation.image.CompiledIrisImageMap;
import art.arcane.iris.generation.image.IrisImage;
import art.arcane.iris.generation.image.IrisImageMap;
import art.arcane.iris.generation.noise.IrisGenerator;
import art.arcane.iris.generation.noise.IrisGeneratorStyle;
import art.arcane.iris.generation.procedural.ProceduralObjectCatalog;
import art.arcane.iris.generation.procedural.part.ProceduralObject;
import art.arcane.iris.generation.procedural.part.ResolvedProceduralObject;
import art.arcane.iris.generation.runtime.PackRuntime;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.probe.studio.StudioObjects;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.placement.IrisStructure;
import art.arcane.iris.studio.map.PackGeneratorSampler;
import art.arcane.volmlib.util.function.NoiseProvider;
import art.arcane.volmlib.util.noise.CNG;
import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.OptionalDouble;

/**
 * Shows single resources of a pack, which needs no world:
 * <pre>
 * noise X Z KEY STEP SIZE TYPE     the values of a field
 * assemble X Z KEY SEED DECAY      the layout of a structure
 * model KEY SEED DECAY             every variant of an object
 * </pre>
 */
final class StudioTools {
    private static final int MAX_GRID = 2048;
    private static final Gson JSON = new Gson();
    private static final String NONE = "-";

    private final Path pack;
    private final long seed;
    private IrisData data;

    StudioTools(Path pack, long seed) {
        this.pack = pack;
        this.seed = seed;
    }

    /** Returns false when the request needs a world. */
    boolean serve(String[] request, StudioJob job) throws IOException {
        switch (request[0]) {
            case "noise" -> {
                byte[] samples = noise(data(), seed, request, job);
                job.publish(out -> out.write(samples));
            }
            case "assemble" -> publish(job, assemble(data(), StudioPreview.value(request[3]), Long.parseLong(request[4]), decay(request[5]), job));
            case "model" -> publish(job, model(data(), StudioPreview.value(request[1]), request[2], decay(request[3]), job));
            default -> {
                return false;
            }
        }
        return true;
    }

    private synchronized IrisData data() {
        if (data == null) {
            data = IrisData.openRuntime(pack.toFile());
        }
        return data;
    }

    /** Reads the pack again for the next request. */
    synchronized void forget() {
        if (data != null) {
            data.close();
            data = null;
        }
    }

    private static void publish(StudioJob job, String text) throws IOException {
        job.publish(out -> out.write(text.getBytes(StandardCharsets.UTF_8)));
    }

    private static OptionalDouble decay(String token) {
        return token.equals(NONE) ? OptionalDouble.empty() : OptionalDouble.of(Double.parseDouble(token));
    }

    private static String assemble(IrisData data, String key, long seed, OptionalDouble decay, StudioJob job) {
        job.progress("Compiling " + key);
        IrisStructure structure = data.getStructureLoader().load(key, false);
        if (structure == null) {
            throw new IllegalArgumentException("Missing structure " + key);
        }
        job.progress("Planning " + key);
        return JSON.toJson(StudioLayout.sample(data, structure, seed, decay));
    }

    private static String model(IrisData data, String key, String seed, OptionalDouble decay, StudioJob job) throws IOException {
        job.progress("Building " + key);
        List<IrisObject> variants = seed.equals(NONE) && decay.isEmpty() ? data.objectVariants(key) : redrawn(data, key, seed, decay);
        if (variants.isEmpty()) {
            throw new IllegalArgumentException("No loadable model for " + key);
        }
        return StudioObjects.write(variants);
    }

    /** The variants of a recipe with another seed or wear than its file has. */
    private static List<IrisObject> redrawn(IrisData data, String key, String seed, OptionalDouble decay) throws IOException {
        String path = ProceduralObjectCatalog.definitionPath(key);
        Path file = data.getProceduralObjectLoader().findFile(path).toPath();
        JsonObject recipe = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
        if (!seed.equals(NONE)) {
            recipe.addProperty("seed", Long.parseLong(seed));
        }
        if (decay.isPresent()) {
            JsonObject wear = recipe.has("wear") ? recipe.getAsJsonObject("wear") : new JsonObject();
            wear.addProperty("decay", decay.getAsDouble());
            recipe.add("wear", wear);
        }
        ProceduralObject definition = data.getGson().fromJson(recipe, ProceduralObject.class);
        definition.setLoadKey(path);
        definition.setLoadFile(file.toFile());
        definition.setLoader(data);
        return new ResolvedProceduralObject(path, definition, data).variants();
    }

    /** Samples a field of the pack as big-endian floats. */
    private static byte[] noise(IrisData data, long seed, String[] args, StudioJob job) {
        int x = Integer.parseInt(args[1]);
        int z = Integer.parseInt(args[2]);
        String key = StudioPreview.value(args[3]);
        double step = Double.parseDouble(args[4]);
        int size = Integer.parseInt(args[5]);
        if (size < 1 || size > MAX_GRID || !Double.isFinite(step) || step <= 0) {
            throw new IllegalArgumentException("Invalid sampling grid");
        }
        NoiseProvider sampler = sampler(data, seed, key, args[6]);
        job.progress("Sampling " + key);
        ByteBuffer samples = ByteBuffer.allocate(4 * size * size);
        for (int j = 0; j < size; j++) {
            job.check();
            for (int i = 0; i < size; i++) {
                samples.putFloat((float) sampler.noise(x + (i - size / 2) * step, z + (j - size / 2) * step));
            }
        }
        return samples.array();
    }

    private static NoiseProvider sampler(IrisData data, long seed, String key, String type) {
        PackRuntime runtime = data.standalonePackRuntime();
        if (type.equals("image")) {
            IrisImageMap definition = data.getImageMapLoader().load(key);
            IrisImage image = data.getImageLoader().load(definition.getSource());
            return CompiledIrisImageMap.compile(definition, image)::sampleNormalized;
        }
        if (type.equals("expression")) {
            if (data.getExpressionLoader().load(key) == null) {
                throw new IllegalArgumentException("Missing " + key);
            }
            CNG style = new IrisGeneratorStyle().setExpression(key).create(seed, runtime);
            return (a, b) -> style.noise(a, b);
        }
        IrisGenerator generator = data.getGeneratorLoader().load(key);
        if (generator == null) {
            throw new IllegalArgumentException("Missing " + key);
        }
        return PackGeneratorSampler.of(generator, runtime, seed);
    }
}
