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

package art.arcane.iris.probe.browser.compile;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.cave.IrisCave;
import art.arcane.iris.generation.cave.IrisCaveProfile;
import art.arcane.iris.generation.decoration.IrisOreGenerator;
import art.arcane.iris.generation.hydrology.config.IrisHydrology;
import art.arcane.iris.generation.hydrology.config.IrisHydrologyPolicy;
import art.arcane.iris.generation.image.IrisImageMapBinding;
import art.arcane.iris.generation.image.IrisLandmark;
import art.arcane.iris.generation.noise.IrisExpression;
import art.arcane.iris.generation.noise.IrisGenerator;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.generation.terrain.transform.IrisTerrainTransform;
import art.arcane.iris.pack.schema.annotation.AcceptsPlainNumber;
import art.arcane.iris.pack.schema.annotation.Required;
import art.arcane.iris.pack.schema.annotation.Snippet;
import art.arcane.iris.world.loot.IrisLoot;
import art.arcane.iris.world.loot.IrisLootTable;
import com.dfsek.paralithic.functions.natives.NativeFunction;
import com.dfsek.paralithic.functions.natives.NativeMath;
import com.google.gson.annotations.JsonAdapter;

import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.stream.Stream;

/**
 * Writes what the module cannot do by reflection: reading the properties of pack files, and calling the methods behind
 * Paralithic's functions. Both follow the compiled classes, so a new property or function needs no change here.
 */
public final class SourceGenerator {
    private static final String MATH = "com.dfsek.paralithic.functions.natives";
    private static final String FILES = "art.arcane.iris.probe.browser";
    /**
     * What a preview reads of the types that hold much more. {@link UnreadProperties} stops a build whose module
     * asks these types for anything else.
     */
    static final Map<Class<?>, List<String>> PARTS = Map.ofEntries(
            Map.entry(IrisDimension.class, List.of("regions", "regionStyle", "regionZoom", "continentalStyle", "continentZoom", "landChance",
                    "landBiomeStyle", "seaBiomeStyle", "biomeZoom", "landZoom", "seaZoom", "fluidHeight", "dimensionHeight",
                    "biomeBoundsSamplingStep", "terrainSamplingStep", "overlayNoise", "focus", "focusRegion",
                    "imageMaps", "landmarks", "hydrology", "terrainTransform", "shoreBiomeStyle", "caveBiomeStyle", "hydrologyPolicy",
                    "caveLavaHeight", "varyCaveWalls", "caveDensitySamplingStep")),
            Map.entry(IrisRegion.class, List.of("name", "rarity", "landBiomes", "seaBiomes", "shoreBiomes", "caveBiomes", "landBiomeZoom",
                    "seaBiomeZoom", "shoreBiomeZoom", "caveBiomeZoom", "shoreHeightMin", "shoreHeightMax", "shoreHeightZoom",
                    "shoreMinimumWidth", "hydrologyPolicy", "land")),
            Map.entry(IrisBiome.class, List.of("rarity", "children", "childStyle", "childShrinkFactor", "generators", "terrain3D", "carvingBiome",
                    "hydrologyPolicy")),
            Map.entry(IrisCaveProfile.class, List.of("enabled", "verticalRange", "verticalEdgeFade", "verticalEdgeFadeStrength", "baseDensityStyle",
                    "detailDensityStyle", "warpStyle", "baseWeight", "detailWeight", "warpStrength", "densityThreshold", "thresholdBias",
                    "sampleStep", "adaptiveSampling", "adaptiveSampleStep", "adaptiveThresholdMargin", "surfaceClearance",
                    "allowSurfaceBreak", "surfaceBreakStyle", "surfaceBreakNoiseThreshold", "surfaceBreakDepth",
                    "surfaceBreakThresholdBoost", "modules", "allowFluid", "fluidMinDepthBelowSurface", "fluidRequiresFloor", "allowLava")),
            Map.entry(IrisHydrologyPolicy.class, List.of("shoreBiomes", "shoreBiomeWidth")),
            Map.entry(IrisOreGenerator.class, List.of("chanceStyle", "generateSurface", "threshold", "range")),
            Map.entry(IrisHydrology.class, List.of("enabled")),
            Map.entry(IrisImageMapBinding.class, List.of("application")),
            Map.entry(IrisLandmark.class, List.of()),
            Map.entry(IrisTerrainTransform.class, List.of()),
            Map.entry(IrisLootTable.class, List.of("name", "rarity", "minPicked", "maxPicked", "maxTries", "loot")),
            Map.entry(IrisLoot.class, List.of("rarity", "minAmount", "maxAmount", "type")));

    /** The folders whose files a world reads in part. */
    private static final Map<String, Class<?>> FOLDERS = Map.of("dimensions", IrisDimension.class, "regions", IrisRegion.class,
            "biomes", IrisBiome.class, "generators", IrisGenerator.class);

    /** What a cave on its own asks of its dimension. */
    private static final List<String> CAVE = List.of("caveDensitySamplingStep", "caveLavaHeight", "dimensionHeight", "fluidHeight", "varyCaveWalls");

    /**
     * The properties at the top of a file that a preview comes from.
     *
     * @param world by the folder of the file. No other one changes a world
     * @param cave  the ones of a dimension that change a cave on its own
     */
    record Reads(SortedMap<String, List<String>> world, List<String> cave) {
    }

    private SourceGenerator() {
    }

    static Reads reads() {
        SortedMap<String, List<String>> world = new TreeMap<>();
        FOLDERS.forEach((folder, type) -> world.put(folder, properties(type).stream().map(Field::getName).sorted().toList()));
        return new Reads(world, CAVE);
    }

    public static void main(String[] args) throws ReflectiveOperationException, IOException {
        write(Path.of(args[0]), FILES, "PackTypes", packTypes(IrisGenerator.class, IrisExpression.class, IrisDimension.class,
                IrisRegion.class, IrisBiome.class, IrisCave.class, IrisLootTable.class, IrisOreGenerator.class));
        write(Path.of(args[1]), MATH, "MathCall", mathCall());
    }

    private static void write(Path output, String packageName, String name, String source) throws IOException {
        Path folder = Files.createDirectories(output.resolve(packageName.replace('.', '/')));
        Files.writeString(folder.resolve(name + ".java"), "package " + packageName + ";\n\n" + source);
    }

    private static String mathCall() throws ReflectiveOperationException {
        StringBuilder calls = new StringBuilder();
        for (Field field : NativeMath.class.getFields()) {
            if (field.getType() != NativeFunction.class) {
                continue;
            }
            Method method = ((NativeFunction) field.get(null)).getMethod();
            StringBuilder values = new StringBuilder();
            for (int index = 0; index < method.getParameterCount(); index++) {
                values.append(index == 0 ? "" : ", ").append("values[").append(index).append(']');
            }
            calls.append("""
                            if (function == NativeMath.%s) {
                                return new MathCall(%d) {
                                    @Override
                                    public double apply(double[] values) {
                                        return %s.%s(%s);
                                    }
                                };
                            }
                    """.formatted(field.getName(), method.getParameterCount(), method.getDeclaringClass().getName(), method.getName(), values));
        }
        return """
                public abstract class MathCall {
                    private final int arguments;

                    private MathCall(int arguments) {
                        this.arguments = arguments;
                    }

                    public int arguments() {
                        return arguments;
                    }

                    public abstract double apply(double[] values);

                    public static MathCall of(NativeFunction function) {
                %s        throw new IllegalArgumentException("Unknown function");
                    }
                }
                """.formatted(calls);
    }

    private static String packTypes(Class<?>... roots) throws ReflectiveOperationException {
        Set<Class<?>> types = new LinkedHashSet<>();
        Deque<Class<?>> open = new ArrayDeque<>(List.of(roots));
        StringBuilder readers = new StringBuilder();
        while (!open.isEmpty()) {
            Class<?> type = open.poll();
            if (types.add(type)) {
                readers.append(reader(type, open));
            }
        }
        StringBuilder source = new StringBuilder("import java.util.ArrayList;\nimport java.util.List;\n\nfinal class PackTypes {\n");
        StringBuilder snippets = new StringBuilder();
        for (Class<?> type : types) {
            Snippet snippet = type.getDeclaredAnnotation(Snippet.class);
            String folder = snippet == null ? "null" : '"' + snippet.value() + '"';
            source.append("    static final PackReader.Entry<").append(type.getName()).append("> ").append(constant(type))
                    .append(" = new PackReader.Entry<>(PackTypes::read").append(type.getSimpleName()).append(", ").append(folder).append(");\n");
            if (snippet != null) {
                snippets.append("            case ").append(folder).append(" -> in.snippetContent(").append(constant(type)).append(");\n");
            }
        }
        return source.append("\n    static List<?> readSnippet(String folder, PackReader in) {\n        return switch (folder) {\n")
                .append(snippets).append("            default -> List.of();\n        };\n    }\n").append(readers).append("}\n").toString();
    }

    private static String reader(Class<?> type, Deque<Class<?>> open) throws ReflectiveOperationException {
        // Iris reads these by hand and refuses a name it does not know.
        boolean strict = type.isAnnotationPresent(AcceptsPlainNumber.class);
        StringBuilder source = new StringBuilder("\n    private static ").append(type.getName()).append(" read").append(type.getSimpleName())
                .append("(PackReader in) {\n        ").append(type.getName()).append(" to = new ").append(type.getName())
                .append(strict ? "();\n        List<String> seen = new ArrayList<>();\n" : "();\n")
                .append("        for (String name = in.property(true); name != null; name = in.property(false)) {\n")
                .append(strict ? "            seen.add(name);\n" : "").append("            switch (name) {\n");
        Object defaults = type.getConstructor().newInstance();
        for (Field field : properties(type)) {
            String property = Character.toUpperCase(field.getName().charAt(0)) + field.getName().substring(1);
            source.append("                case \"").append(field.getName()).append("\" -> to.set").append(property).append('(')
                    .append(value(field, defaults, open)).append(");\n");
        }
        source.append("                default -> ").append(strict ? "throw in.unknown(name)" : "in.skip()").append(";\n            }\n        }\n");
        for (Field field : strict ? properties(type) : List.<Field>of()) {
            if (field.isAnnotationPresent(Required.class)) {
                source.append("        in.require(\"").append(field.getName()).append("\", seen);\n");
            }
        }
        return source.append("        return to;\n    }\n").toString();
    }

    private static List<Field> properties(Class<?> type) {
        List<Field> all = Stream.of(type.getDeclaredFields())
                .filter(field -> !Modifier.isStatic(field.getModifiers()) && !Modifier.isTransient(field.getModifiers())).toList();
        List<String> part = PARTS.get(type);
        if (part == null) {
            return all;
        }
        for (String name : part) {
            if (all.stream().noneMatch(field -> field.getName().equals(name))) {
                throw new IllegalStateException(type.getName() + " has no property " + name + ". Correct SourceGenerator.PARTS");
            }
        }
        return all.stream().filter(field -> part.contains(field.getName())).toList();
    }

    private static String value(Field field, Object defaults, Deque<Class<?>> open) throws IllegalAccessException {
        Class<?> type = field.getType();
        field.setAccessible(true);
        if (type == double.class) {
            return "in.number(" + field.getDouble(defaults) + "D)";
        }
        if (type == int.class) {
            return "in.integer(" + field.getInt(defaults) + ")";
        }
        if (type == long.class) {
            return "in.seed(" + field.getLong(defaults) + "L)";
        }
        if (type == Integer.class) {
            return "in.integer(null)";
        }
        if (type == Long.class) {
            return "in.seed(null)";
        }
        if (type == boolean.class) {
            return "in.flag(" + field.getBoolean(defaults) + ")";
        }
        if (type == String.class) {
            return "in.text()";
        }
        if (type.isEnum()) {
            return "in.choice(" + type.getCanonicalName() + ".values())";
        }
        if (Collection.class.isAssignableFrom(type)) {
            Class<?> entry = (Class<?>) ((ParameterizedType) field.getGenericType()).getActualTypeArguments()[0];
            if (entry == String.class) {
                return "in.texts()";
            }
            JsonAdapter adapter = entry.getDeclaredAnnotation(JsonAdapter.class);
            if (adapter != null) {
                return "in.references(new " + adapter.value().getCanonicalName() + "())";
            }
            open.add(entry);
            return "in.list(" + constant(entry) + ")";
        }
        if (!type.getName().startsWith("art.arcane.iris.")) {
            throw new IllegalStateException("The browser module cannot read " + field);
        }
        open.add(type);
        return type.isAnnotationPresent(AcceptsPlainNumber.class)
                ? "in.value(" + constant(type) + ", " + type.getName() + "::of)" : "in.object(" + constant(type) + ")";
    }

    private static String constant(Class<?> type) {
        return type.getSimpleName().replaceAll("(?<=[a-z])(?=[A-Z])", "_").toUpperCase(Locale.ROOT);
    }
}
