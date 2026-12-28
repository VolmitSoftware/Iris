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

package art.arcane.iris.probe.browser;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.cave.IrisCave;
import art.arcane.iris.generation.decoration.IrisOreGenerator;
import art.arcane.iris.generation.mantle.CaveSample;
import art.arcane.iris.generation.noise.IrisExpression;
import art.arcane.iris.generation.noise.IrisExpressionFunction;
import art.arcane.iris.generation.noise.IrisExpressionLoad;
import art.arcane.iris.generation.noise.IrisGenerator;
import art.arcane.iris.generation.noise.IrisGeneratorStyle;
import art.arcane.iris.generation.terrain.FocusRegions;
import art.arcane.iris.generation.terrain.InferredType;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.pack.loading.IrisRegistrant;
import art.arcane.iris.pack.loading.SnippetFolder;
import art.arcane.iris.world.loot.IrisLootTable;
import art.arcane.volmlib.util.math.RNG;
import com.dfsek.paralithic.eval.tokenizer.ParseException;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/**
 * The files of a pack as text, by their path in the pack folder. A file is read when a preview needs it, so files may
 * come in any order and an unfinished one only fails the previews that use it.
 */
public final class PreviewPack {
    static final String SUFFIX = ".json";
    private static final String GENERATORS = "generators/";
    private static final String EXPRESSIONS = "expressions/";
    private static final String DIMENSIONS = "dimensions/";
    private static final String REGIONS = "regions/";
    private static final String BIOMES = "biomes/";
    private static final String LOOT = "loot/";
    private static final int[] FULL_STACKS = {};
    private static final RNG ANY_SEED = new RNG(0L);

    private final Map<String, String> files = new HashMap<>();
    private final Map<String, Known<?>> known = new HashMap<>();
    private final Set<String> openExpressions = new HashSet<>();
    private final Map<String, PreviewWorld> worlds = new HashMap<>();
    private final Map<String, IrisRegion> regionsAround = new HashMap<>();

    public void put(String path, String text) {
        if (!text.equals(files.put(path, text))) {
            changed(path);
        }
    }

    public void remove(String path) {
        files.remove(path);
        changed(path);
    }

    private void changed(String path) {
        for (Known<?> reading : known.values()) {
            reading.stale |= reading.files.contains(path);
        }
    }

    /** Reads one file with the snippets and expressions in it. A file without a part in a preview has no problem here. */
    public void check(String path) {
        if (!path.endsWith(SUFFIX)) {
            return;
        }
        PackProblem.Place asked = new PackProblem.Place(path, "");
        if (path.startsWith(GENERATORS)) {
            generator(keyOf(path, GENERATORS), asked);
        } else if (path.startsWith(EXPRESSIONS)) {
            expression(keyOf(path, EXPRESSIONS), asked);
        } else if (path.startsWith(DIMENSIONS)) {
            dimension(keyOf(path, DIMENSIONS), asked);
        } else if (path.startsWith(REGIONS)) {
            region(keyOf(path, REGIONS), asked);
        } else if (path.startsWith(BIOMES)) {
            biome(keyOf(path, BIOMES), InferredType.LAND, asked);
        } else if (path.startsWith(LOOT)) {
            chests(keyOf(path, LOOT), FULL_STACKS);
        } else if (path.startsWith(SnippetFolder.PREFIX)) {
            PackReader in = new PackReader(this, path, text(path, asked));
            PackTypes.readSnippet(path.split("/")[1], in);
            follow(in.reading());
        }
    }

    /** The text is the key of a pack file or, for one that is not saved, its content. */
    public PreviewNoise open(Kind kind, String text, boolean content, long seed) {
        PreviewRuntime runtime = new PreviewRuntime(this, 0L);
        return switch (kind) {
            case GENERATOR -> new PreviewNoise(content ? unsaved(text, PackTypes.IRIS_GENERATOR)
                    : generator(text, new PackProblem.Place(GENERATORS + text + SUFFIX, "")), runtime, seed);
            case EXPRESSION -> {
                IrisGeneratorStyle style = content ? runtime.unsaved(parsed(unsaved(text, PackTypes.IRIS_EXPRESSION), "")) : saved(text);
                yield new PreviewNoise(style.create(seed, runtime));
            }
            case STYLE -> new PreviewNoise(unsaved(text, PackTypes.IRIS_GENERATOR_STYLE).create(seed, runtime));
        };
    }

    /** The world of a dimension and a seed. It is the one opened last as long as no file that it needs has changed. */
    public PreviewWorld world(String dimension, long seed) {
        PreviewWorld opened = PreviewWorld.open(new WorldFiles(this, dimension), seed, worlds.get(dimension));
        worlds.put(dimension, opened);
        return opened;
    }

    /** What {@link PreviewChests#fill} says about chests with one loot table. */
    public int[] chests(String table, int from, int to, int[] sizes) {
        return chests(table, sizes).fill(from, to);
    }

    private PreviewChests chests(String table, int[] sizes) {
        Known<IrisLootTable> read = known(LOOT, table, "", new PackProblem.Place(LOOT + table + SUFFIX, ""), PackTypes.IRIS_LOOT_TABLE, loot -> {
        });
        return new PreviewChests(read.value, read.parts, sizes);
    }

    /**
     * A cave on its own, as the engine carves it into the dimension.
     *
     * @param text   the content of its file
     * @param key    the load key of the cave, which a shape without a seed rolls from
     * @param offset moves a shape to another seed
     * @param ground world Y of the flat ground above it
     */
    public CaveSample cave(String text, String key, String dimension, long seed, long offset, int ground) {
        IrisCave cave = unsaved(text, PackTypes.IRIS_CAVE);
        cave.setLoadKey(key);
        cave.bindNoise();
        return new CaveSample(dimension(dimension, dimensionFile(dimension)).value, cave, seed, offset, ground, new PreviewRuntime(this, seed));
    }

    /** The ores of a list that is no file, such as those of a biome. */
    public PreviewOres ores(String text, long seed) {
        PackReader in = new PackReader(this, "", text);
        List<IrisOreGenerator> ores = in.snippetContent(PackTypes.IRIS_ORE_GENERATOR);
        follow(in.reading());
        return new PreviewOres(ores, new PreviewRuntime(this, seed), seed);
    }

    private static String keyOf(String path, String folder) {
        return path.substring(folder.length(), path.length() - SUFFIX.length());
    }

    boolean hasGenerator(String key) {
        return files.containsKey(GENERATORS + key + SUFFIX);
    }

    /** A biome whose file may be missing, for a question that Iris answers without it. */
    IrisBiome biomeOrNull(String key) {
        String path = BIOMES + key + SUFFIX;
        return files.containsKey(path) ? biome(key, InferredType.LAND, new PackProblem.Place(path, "")).value : null;
    }

    IrisRegion regionAround(IrisDimension dimension, String focus) {
        IrisRegion made = FocusRegions.around(dimension, focus);
        IrisRegion known = regionsAround.putIfAbsent(made.getLoadKey(), made);
        return known == null ? made : known;
    }

    static PackProblem.Place dimensionFile(String key) {
        return new PackProblem.Place(DIMENSIONS + key + SUFFIX, "");
    }

    static PackProblem.Place regionFile(IrisRegion region) {
        return new PackProblem.Place(REGIONS + region.getLoadKey() + SUFFIX, "");
    }

    static PackProblem.Place biomeFile(IrisBiome biome) {
        return new PackProblem.Place(BIOMES + biome.getLoadKey() + SUFFIX, "");
    }

    Known<IrisDimension> dimension(String key, PackProblem.Place user) {
        return known(DIMENSIONS, key, "", user, PackTypes.IRIS_DIMENSION, dimension -> {
        });
    }

    IrisRegion region(String key, PackProblem.Place user) {
        return known(REGIONS, key, "", user, PackTypes.IRIS_REGION, region -> {
        }).value;
    }

    Known<IrisBiome> biome(String key, InferredType type, PackProblem.Place user) {
        return known(BIOMES, key, type.name(), user, PackTypes.IRIS_BIOME, biome -> biome.setInferredType(type));
    }

    IrisGenerator generator(String key, PackProblem.Place user) {
        return known(GENERATORS, key, "", user, PackTypes.IRIS_GENERATOR, generator -> {
        }).value;
    }

    IrisExpression expression(String key) {
        return expression(key, new PackProblem.Place(EXPRESSIONS + key + SUFFIX, "")).value;
    }

    private Known<IrisExpression> expression(String key, PackProblem.Place user) {
        if (!openExpressions.add(key)) {
            throw user.problem("The expression uses itself");
        }
        try {
            return known(EXPRESSIONS, key, "", user, PackTypes.IRIS_EXPRESSION, expression -> parsed(expression, EXPRESSIONS + key + SUFFIX));
        } finally {
            openExpressions.remove(key);
        }
    }

    private IrisGeneratorStyle saved(String expression) {
        expression(expression);
        return new IrisGeneratorStyle().setExpression(expression);
    }

    private <T> T unsaved(String text, PackReader.Entry<T> entry) {
        PackReader in = new PackReader(this, "", text);
        T value = in.whole(entry);
        follow(in.reading());
        return value;
    }

    /** The object of a file. It stays the same one while what the file says about it does. */
    @SuppressWarnings("unchecked")
    private <T extends IrisRegistrant> Known<T> known(String folder, String key, String variant, PackProblem.Place user,
                                                      PackReader.Entry<T> entry, Consumer<T> finish) {
        String path = folder + key + SUFFIX;
        Known<T> before = (Known<T>) known.get(path + variant);
        if (before != null && !before.stale) {
            return before;
        }
        PackReader in = new PackReader(this, path, text(path, user));
        T value = in.whole(entry);
        value.setLoadKey(key);
        Reading reading = in.reading();
        follow(reading);
        finish.accept(value);
        String content = reading.content.toString();
        Known<T> now = before != null && before.content.equals(content)
                ? new Known<>(before.value, before.parts, content, reading.files)
                : new Known<>(value, reading.parts, content, reading.files);
        known.put(path + variant, now);
        return now;
    }

    /** Reads the expressions of all styles, and finds the styles that Iris would refuse when it needs them. */
    private void follow(Reading reading) {
        PreviewRuntime runtime = new PreviewRuntime(this, 0L);
        for (Reading.Part part : reading.parts) {
            if (!(part.value() instanceof IrisGeneratorStyle style)) {
                continue;
            }
            if (style.getExpression() != null) {
                Known<IrisExpression> expression = expression(style.getExpression(), part.place().of("expression"));
                reading.files.addAll(expression.files);
                reading.content.append(expression.content);
            } else if (style.getImageMap() != null) {
                throw part.place().of("imageMap").limit("The image map " + style.getImageMap() + " needs the engine");
            }
            try {
                style.createNoCache(ANY_SEED, runtime);
            } catch (IllegalArgumentException refused) {
                throw part.place().problem(refused.getMessage());
            }
        }
    }

    private static IrisExpression parsed(IrisExpression expression, String file) {
        PackProblem.Place whole = new PackProblem.Place(file, "");
        if (expression.getExpression() == null) {
            throw whole.problem("The expression is missing");
        }
        for (IrisExpressionLoad variable : expression.getVariables()) {
            if (variable.getEngineStreamValue() != null || variable.getEngineValue() != null) {
                throw whole.of("variables").limit("The variable " + variable.getName() + " needs the engine");
            }
        }
        for (IrisExpressionFunction function : expression.getFunctions()) {
            if (function.getEngineStreamValue() != null) {
                throw whole.of("functions").limit("The function " + function.getName() + " needs the engine");
            }
        }
        try {
            expression.parseStrictly(PreviewRuntime.Unbound::new);
            return expression;
        } catch (ParseException failure) {
            throw whole.of("expression").problem(failure.getMessage());
        }
    }

    /** The text of the land of a dimension. */
    String land(String dimension, PackProblem.Place user) {
        String text = files.get(PreviewLand.path(dimension));
        if (text == null) {
            throw user.problem(PreviewLand.missing(dimension));
        }
        return text;
    }

    String text(String path, PackProblem.Place user) {
        String text = files.get(path);
        if (text == null) {
            throw user.problem("The pack has no file " + path);
        }
        return text;
    }

    /** What {@link #open} opens. */
    public enum Kind {
        GENERATOR, EXPRESSION, STYLE
    }

    /** What a file came to, and the files that it takes to come to the same again. */
    static final class Known<T> {
        final T value;
        final List<Reading.Part> parts;
        private final String content;
        private final Set<String> files;
        private boolean stale;

        private Known(T value, List<Reading.Part> parts, String content, Set<String> files) {
            this.value = value;
            this.parts = parts;
            this.content = content;
            this.files = files;
        }
    }
}
