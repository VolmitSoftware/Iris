package art.arcane.iris.pack;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.cave.IrisCave;
import art.arcane.iris.generation.block.IrisBlockData;
import art.arcane.iris.generation.decoration.HydrologyVegetation;
import art.arcane.iris.generation.decoration.IrisDecorator;
import art.arcane.iris.generation.hydrology.config.IrisCavePools;
import art.arcane.iris.generation.hydrology.config.IrisFluidProfile;
import art.arcane.iris.generation.hydrology.config.IrisChannelEdge;
import art.arcane.iris.generation.hydrology.config.IrisHydrology;
import art.arcane.iris.generation.hydrology.config.IrisHydrologyPolicy;
import art.arcane.iris.generation.hydrology.config.IrisHydrologyTier;
import art.arcane.iris.generation.hydrology.config.IrisHydrologyUnderground;
import art.arcane.iris.generation.hydrology.config.IrisHydrologyWetness;
import art.arcane.iris.generation.hydrology.plan.HydrologySettings;
import art.arcane.iris.generation.hydrology.underground.CavePolicyChecks;
import art.arcane.iris.generation.hydrology.underground.CavePoolFiller;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisMaterialPalette;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.generation.terrain.ShoreBiomeLineages;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.loading.IrisRegistrant;
import art.arcane.iris.pack.loading.SnippetFolder;
import art.arcane.iris.pack.schema.annotation.Snippet;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.volmlib.util.json.JSONArray;
import art.arcane.volmlib.util.json.JSONObject;
import art.arcane.volmlib.util.mantle.flag.ReservedFlag;
import com.google.gson.annotations.SerializedName;
import com.google.gson.reflect.TypeToken;

import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

final class PackHydrologyValidator {
    private static final String CONFIG = "hydrology";
    private static final String POLICY = "hydrologyPolicy";
    private static final String DEFAULT_FLUID = "water";
    private static final String SNIPPET_ROOT = "snippet/";
    static final List<RangeField> RANGES = List.of(
            new RangeField("ponds.freeboard", Floor.NON_NEGATIVE, true),
            new RangeField("ponds.seeded.radius", Floor.POSITIVE, true),
            new RangeField("ponds.seeded.depth", Floor.POSITIVE, true),
            new RangeField("ponds.seeded.channelSpacing", Floor.POSITIVE, true),
            new RangeField("underground.seaInlets.length", Floor.POSITIVE, true),
            new RangeField("underground.seaInlets.mouthHalfWidth", Floor.POSITIVE, false),
            new RangeField("underground.seaInlets.headHalfWidth", Floor.POSITIVE, false),
            new RangeField("underground.seaInlets.depth", Floor.POSITIVE, true),
            new RangeField("underground.grottos.radius", Floor.POSITIVE, false),
            new RangeField("underground.grottos.headroom", Floor.POSITIVE, true),
            new RangeField("underground.grottos.mouthWidth", Floor.POSITIVE, false),
            new RangeField("underground.grottos.length", Floor.POSITIVE, true),
            new RangeField("underground.sinkingRivers.length", Floor.POSITIVE, true),
            new RangeField("underground.sinkingRivers.drop", Floor.POSITIVE, true),
            new RangeField("underground.sinkingRivers.radius", Floor.POSITIVE, false),
            new RangeField("underground.sinkingRivers.headroom", Floor.POSITIVE, true),
            new RangeField("underground.sinkingRivers.fallHeight", Floor.POSITIVE, true),
            new RangeField("underground.sinkingRivers.hallRadius", Floor.POSITIVE, false),
            new RangeField("underground.cavePools.freeboard", Floor.NON_NEGATIVE, true)
    );
    private static final List<TierRange> TIER_RANGES = List.of(
            new TierRange("halfWidth", 0D, HydrologySettings.MAX_HALF_WIDTH),
            new TierRange("meander.bendLength", HydrologySettings.MIN_BEND_LENGTH, HydrologySettings.MAX_BEND_LENGTH),
            new TierRange("riverbed.armSize", 0D, HydrologySettings.MAX_ARM_SIZE)
    );
    private static final List<String> CONTOUR_PARTS = List.of("bars", "riverbed", "rocks", "falls", "valley");
    private static final List<String> FLUID_REFERENCES = List.of("ponds.fluid", "underground.cavePools.fluid");
    private static final IrisHydrologyTier DEFAULT_TIER = new IrisHydrologyTier();
    private static final Set<String> WATER_BLOCKS = Set.of("minecraft:water");
    private static final String MANTLE_WATER = "the falling water at waterfalls and cascades and cave pools";

    private PackHydrologyValidator() {
    }

    static Validation validate(File packFolder, File[] dimensionFiles) {
        List<String> errors = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        if (packFolder == null || !packFolder.isDirectory() || dimensionFiles == null) {
            return new Validation(errors, warnings);
        }
        List<File> sortedDimensions = new ArrayList<>(List.of(dimensionFiles));
        sortedDimensions.sort(Comparator.comparing(File::getPath));
        File dimensionsFolder = new File(packFolder, PackValidator.DIMENSIONS_FOLDER);
        Findings findings = new Findings(errors, warnings);
        IrisData data = null;
        try {
            for (File dimensionFile : sortedDimensions) {
                data = validateDimension(packFolder, dimensionsFolder, dimensionFile, data, findings);
            }
        } finally {
            close(packFolder, data, errors);
        }
        return new Validation(errors, warnings);
    }

    private static IrisData validateDimension(File packFolder, File dimensionsFolder, File dimensionFile, IrisData data,
                                              Findings findings) {
        List<String> errors = findings.errors();
        JSONObject dimension = PackValidationIo.readJson(dimensionFile);
        if (dimension == null || !dimension.has(CONFIG)) {
            return data;
        }
        String dimensionKey = PackValidationIo.deriveKey(dimensionsFolder, dimensionFile);
        String path = "Dimension '" + dimensionKey + "'." + CONFIG;
        if (!(dimension.opt(CONFIG) instanceof JSONObject hydrology)) {
            errors.add(path + " must be an object.");
            return data;
        }
        warnUnknownKeys(path, hydrology, IrisHydrology.class, packFolder, findings.warnings());
        if (!hydrology.optBoolean("enabled", false)) {
            return data;
        }
        int reported = errors.size();
        validateRanges(path, hydrology, errors);
        warnPartialTiers(path, hydrology, findings.warnings());
        Set<String> fluids = fluidNames(hydrology);
        Set<String> seams = seamNames(hydrology);
        validateFluidReferences(path, hydrology, fluids, errors);
        IrisData loaded = data == null ? IrisData.openDatapackCompiler(packFolder) : data;
        IrisDimension loadedDimension = loaded.getDimensionLoader().load(dimensionKey, false);
        if (loadedDimension == null) {
            return loaded;
        }
        warnMantleOff("Dimension '" + dimensionKey + "'", loadedDimension, findings.warnings());
        validatePolicies(path, dimensionKey, loaded, loadedDimension, new PolicyFluids(fluids, seams), errors, findings.warnings());
        validateWaterCaves(path + ".underground", loaded, loadedDimension.getHydrology(), errors);
        warnShoreBiomesWithoutWidth(dimensionKey, loaded, loadedDimension, findings.warnings());
        if (errors.size() == reported && validateCompile(path, loadedDimension, errors)) {
            validateDecoratorBlocks(path, loaded, loadedDimension.getHydrology(), errors);
            warnFluidsWithoutSeam(dimensionKey, loaded, loadedDimension, findings.warnings());
        }
        return loaded;
    }

    static void warnUnknownKeys(String field, Object value, Type type, File packFolder, List<String> warnings) {
        warnUnknownKeys(field, value, type, new KeyScan(packFolder, warnings, new HashSet<>()));
    }

    private static void warnUnknownKeys(String field, Object value, Type type, KeyScan scan) {
        Class<?> raw = TypeToken.get(type).getRawType();
        if (value instanceof JSONArray array) {
            Type element = elementType(type, raw);
            for (int index = 0; index < array.length(); index++) {
                warnUnknownKeys(field + "[" + index + "]", array.opt(index), element, scan);
            }
        } else if (value instanceof JSONObject object) {
            if (Map.class.isAssignableFrom(raw)) {
                Type entry = typeArgument(type, 1);
                for (String key : new TreeSet<>(object.keySet())) {
                    warnUnknownKeys(field + "." + key, object.opt(key), entry, scan);
                }
            } else if (hasDeclaredKeys(raw)) {
                warnUnknownFields(field, object, raw, scan);
            }
        } else if (value instanceof String reference && reference.startsWith(SNIPPET_ROOT) && raw.isAnnotationPresent(Snippet.class)) {
            warnUnknownSnippetKeys(field, reference, raw, scan);
        }
    }

    private static void warnUnknownFields(String field, JSONObject object, Class<?> type, KeyScan scan) {
        Map<String, Type> declared = declaredKeys(type);
        for (String key : new TreeSet<>(object.keySet())) {
            String child = field + "." + key;
            Type declaredType = declared.get(key);
            if (declaredType == null) {
                scan.warnings().add(child + " is not a known key, so its value is ignored. Known keys there: " + declared.keySet() + ".");
            } else {
                warnUnknownKeys(child, object.opt(key), declaredType, scan);
            }
        }
    }

    private static void warnUnknownSnippetKeys(String field, String reference, Class<?> type, KeyScan scan) {
        SnippetFolder.Lookup lookup = new SnippetFolder(type.getDeclaredAnnotation(Snippet.class).value())
                .find(scan.packFolder(), reference);
        String snippet = lookup.key();
        if (!scan.activeSnippets().add(snippet)) {
            return;
        }
        JSONObject object = lookup.found() ? PackValidationIo.readJson(lookup.file()) : null;
        if (object != null) {
            warnUnknownFields(field + " (" + snippet + ")", object, type, scan);
        }
        scan.activeSnippets().remove(snippet);
    }

    private static Type elementType(Type type, Class<?> raw) {
        if (raw.isArray()) {
            return raw.getComponentType();
        }
        return Collection.class.isAssignableFrom(raw) ? typeArgument(type, 0) : Object.class;
    }

    private static Type typeArgument(Type type, int index) {
        if (type instanceof ParameterizedType parameterized && index < parameterized.getActualTypeArguments().length) {
            return parameterized.getActualTypeArguments()[index];
        }
        return Object.class;
    }

    private static boolean hasDeclaredKeys(Class<?> type) {
        return !type.isPrimitive() && !type.isEnum() && !type.isArray() && !type.isInterface()
                && !Modifier.isAbstract(type.getModifiers()) && !Collection.class.isAssignableFrom(type)
                && !type.getPackageName().startsWith("java.");
    }

    private static Map<String, Type> declaredKeys(Class<?> type) {
        Map<String, Type> keys = new TreeMap<>();
        for (Class<?> current = type; current != null && current != Object.class; current = current.getSuperclass()) {
            for (Field field : current.getDeclaredFields()) {
                int modifiers = field.getModifiers();
                if (Modifier.isStatic(modifiers) || Modifier.isTransient(modifiers) || field.isSynthetic()) {
                    continue;
                }
                SerializedName serialized = field.getAnnotation(SerializedName.class);
                keys.putIfAbsent(serialized == null ? field.getName() : serialized.value(), field.getGenericType());
                if (serialized != null) {
                    for (String alternate : serialized.alternate()) {
                        keys.putIfAbsent(alternate, field.getGenericType());
                    }
                }
            }
        }
        return keys;
    }

    private static boolean validateCompile(String path, IrisDimension dimension, List<String> errors) {
        try {
            HydrologySettings settings = HydrologySettings.compile(dimension.getHydrology(), 0L, dimension.getFluidHeight(), 0,
                    dimension.getMaxHeight() - dimension.getMinHeight());
            new CavePoolFiller(settings, dimension.getMinHeight());
            return true;
        } catch (RuntimeException failure) {
            errors.add(path + " does not compile: " + reason(failure));
            return false;
        }
    }

    private static void validateDecoratorBlocks(String path, IrisData data, IrisHydrology hydrology, List<String> errors) {
        for (int index = 0; index < hydrology.getTiers().size(); index++) {
            validateDecorators(path + ".tiers[" + index + "].decorators", hydrology.getTiers().get(index).getDecorators(), data, errors);
        }
        validateDecorators(path + ".ponds.decorators", hydrology.getPonds().getDecorators(), data, errors);
    }

    private static void validateDecorators(String field, List<IrisDecorator> decorators, IrisData data, List<String> errors) {
        try {
            if (IrisPlatforms.isBound()) {
                HydrologyVegetation.Decorators.compile(decorators, data, field);
            } else {
                HydrologySettings.requireDecorators(decorators, field);
            }
        } catch (RuntimeException failure) {
            errors.add(reason(failure) + ".");
        }
    }

    private static String reason(RuntimeException failure) {
        return failure.getMessage() == null ? failure.getClass().getSimpleName() : failure.getMessage();
    }

    private static void validateWaterCaves(String path, IrisData data, IrisHydrology hydrology, List<String> errors) {
        IrisHydrologyUnderground underground = hydrology.getUnderground();
        String passages = underground == null || underground.getPassages() == null ? "" : underground.getPassages().trim();
        if (!passages.isEmpty()) {
            IrisCave cave = data.getCaveLoader().load(passages, false);
            if (cave == null || !cave.shaped()) {
                errors.add(path + ".passages names '" + passages + "', which is not a tunnel or cavern under caves/.");
            }
        }
        for (String biome : hydrology.waterCaveBiomes()) {
            if (data.getBiomeLoader().load(biome, false) == null) {
                errors.add(path + " paints its caves with the biome '" + biome + "', which does not exist.");
            }
        }
    }

    private static void validateRanges(String path, JSONObject hydrology, List<String> errors) {
        JSONArray tiers = hydrology.optJSONArray("tiers");
        if (tiers != null) {
            for (int index = 0; index < tiers.length(); index++) {
                JSONObject tier = tiers.optJSONObject(index);
                if (tier != null) {
                    validateTierRanges(path + ".tiers[" + index + "]", tier, errors);
                }
            }
        }
        for (RangeField range : RANGES) {
            Object value = nested(hydrology, range.path());
            if (value != null) {
                range(path + "." + range.path(), value, range.floor(), range.whole(), errors);
            }
        }
    }

    private static void validateTierRanges(String path, JSONObject tier, List<String> errors) {
        for (TierRange limits : TIER_RANGES) {
            Object value = nested(tier, limits.path());
            if (value == null) {
                continue;
            }
            String field = path + "." + limits.path();
            double[] range = range(field, value, Floor.POSITIVE, false, errors);
            if (range != null && range[0] < limits.least()) {
                errors.add(field + " must not go below " + (int) limits.least() + ".");
            } else if (range != null && range[1] > limits.most()) {
                errors.add(field + " must not go above " + (int) limits.most() + ".");
            }
        }
    }

    private static void warnPartialTiers(String path, JSONObject hydrology, List<String> warnings) {
        JSONArray tiers = hydrology.optJSONArray("tiers");
        if (tiers == null) {
            return;
        }
        for (int index = 0; index < tiers.length(); index++) {
            JSONObject tier = tiers.optJSONObject(index);
            if (tier == null) {
                continue;
            }
            String field = path + ".tiers[" + index + "] ('" + tier.optString("name", DEFAULT_TIER.getName()) + "')";
            if (!tier.has("halfWidth")) {
                warnings.add(field + " does not set halfWidth, so it takes the default " + DEFAULT_TIER.getHalfWidth() + ".");
            }
            boolean contoured = IrisChannelEdge.CONTOUR.name().equals(tier.optString("edge", DEFAULT_TIER.getEdge().name()));
            if (!contoured) {
                warnUnusedContourParts(field, tier, warnings);
            }
            if (!contoured && !tier.has("bankBand")) {
                warnings.add(field + " does not set bankBand, so it takes the default " + DEFAULT_TIER.getBankBand()
                        + " and leaves the ground beside its channels as it is.");
            }
        }
    }

    private static void warnUnusedContourParts(String field, JSONObject tier, List<String> warnings) {
        List<String> unused = CONTOUR_PARTS.stream().filter(part -> Boolean.TRUE.equals(nested(tier, part + ".enabled"))).toList();
        if (!unused.isEmpty()) {
            warnings.add(field + " turns on " + String.join(" and ", unused) + ", which need edge CONTOUR; with edge LINE they are ignored.");
        }
    }

    private static void warnMantleOff(String path, IrisDimension dimension, List<String> warnings) {
        if (!dimension.isUseMantle()) {
            warnings.add(path + " sets useMantle to false while hydrology is enabled, so " + MANTLE_WATER + " are not generated.");
        }
        if (dimension.getDisabledComponents() != null && dimension.getDisabledComponents().contains(ReservedFlag.RIVER_HYDROLOGY)) {
            warnings.add(path + " disables the " + ReservedFlag.RIVER_HYDROLOGY + " component while hydrology is enabled, so " + MANTLE_WATER
                    + " are not generated.");
        }
    }

    private static double[] range(String field, Object value, Floor floor, boolean whole, List<String> errors) {
        if (!(value instanceof JSONArray pair) || pair.length() != 2 || !(pair.opt(0) instanceof Number first)
                || !(pair.opt(1) instanceof Number second)) {
            errors.add(field + " must be written as [min, max].");
            return null;
        }
        double minimum = first.doubleValue();
        double maximum = second.doubleValue();
        if (!Double.isFinite(minimum) || !Double.isFinite(maximum)) {
            errors.add(field + " must hold finite numbers.");
            return null;
        }
        if (whole && (minimum != Math.rint(minimum) || maximum != Math.rint(maximum))) {
            errors.add(field + " must hold whole numbers.");
            return null;
        }
        if (minimum > maximum) {
            errors.add(field + " has its min above its max.");
            return null;
        }
        if (floor == Floor.POSITIVE ? minimum <= 0D : minimum < 0D) {
            errors.add(field + (floor == Floor.POSITIVE ? " must stay above 0." : " must not go below 0."));
            return null;
        }
        return new double[]{minimum, maximum};
    }

    private static Set<String> fluidNames(JSONObject hydrology) {
        JSONArray profiles = hydrology.optJSONArray("fluids");
        if (profiles == null) {
            return Set.of(DEFAULT_FLUID);
        }
        Set<String> names = new LinkedHashSet<>();
        for (int index = 0; index < profiles.length(); index++) {
            JSONObject profile = profiles.optJSONObject(index);
            if (profile != null) {
                names.add(profile.optString("name", DEFAULT_FLUID));
            }
        }
        return names;
    }

    private static Set<String> seamNames(JSONObject hydrology) {
        JSONArray profiles = hydrology.optJSONArray("fluids");
        if (profiles == null) {
            return Set.of();
        }
        Set<String> seams = new LinkedHashSet<>();
        for (int index = 0; index < profiles.length(); index++) {
            JSONObject profile = profiles.optJSONObject(index);
            String seam = profile == null ? null : profile.optString("seam", null);
            if (seam != null && !seam.isBlank()) {
                seams.add(seam);
            }
        }
        return seams;
    }

    private static void validateFluidReferences(String path, JSONObject hydrology, Set<String> fluids, List<String> errors) {
        JSONArray tiers = hydrology.optJSONArray("tiers");
        if (tiers == null) {
            requireFluid(path + ".tiers", DEFAULT_FLUID, fluids, path, errors);
        } else {
            for (int index = 0; index < tiers.length(); index++) {
                JSONObject tier = tiers.optJSONObject(index);
                if (tier != null) {
                    requireFluid(path + ".tiers[" + index + "].fluid", tier.optString("fluid", DEFAULT_FLUID), fluids, path, errors);
                }
            }
        }
        for (String reference : FLUID_REFERENCES) {
            Object value = nested(hydrology, reference);
            requireFluid(path + "." + reference, value instanceof String name ? name : DEFAULT_FLUID, fluids, path, errors);
        }
    }

    private static void validatePolicies(String path, String dimensionKey, IrisData data, IrisDimension dimension, PolicyFluids fluids,
                                         List<String> errors, List<String> warnings) {
        warnUnknownPolicyKeys("Dimension '" + dimensionKey + "'." + POLICY, dimension, data, warnings);
        validatePolicy("Dimension '" + dimensionKey + "'." + POLICY, dimension.getHydrologyPolicy(), dimension, data, fluids, path, errors);
        List<IrisRegion> regions = new ArrayList<>(dimension.getAllRegions(() -> data));
        regions.sort(Comparator.comparing(IrisRegion::getLoadKey, Comparator.nullsFirst(Comparator.naturalOrder())));
        for (IrisRegion region : regions) {
            if (region != null) {
                warnUnknownPolicyKeys("Region '" + region.getLoadKey() + "'." + POLICY, region, data, warnings);
                validatePolicy("Region '" + region.getLoadKey() + "'." + POLICY, region.getHydrologyPolicy(), dimension, data, fluids, path, errors);
            }
        }
        List<IrisBiome> biomes = new ArrayList<>(dimension.getReachableBiomes(() -> data));
        biomes.sort(Comparator.comparing(IrisBiome::getLoadKey, Comparator.nullsFirst(Comparator.naturalOrder())));
        for (IrisBiome biome : biomes) {
            if (biome != null) {
                warnUnknownPolicyKeys("Biome '" + biome.getLoadKey() + "'." + POLICY, biome, data, warnings);
                validatePolicy("Biome '" + biome.getLoadKey() + "'." + POLICY, biome.getHydrologyPolicy(), dimension, data, fluids, path, errors);
            }
        }
    }

    private static void warnUnknownPolicyKeys(String field, IrisRegistrant owner, IrisData data, List<String> warnings) {
        File file = owner.getLoadFile();
        JSONObject json = file == null ? null : PackValidationIo.readJson(file);
        if (json != null) {
            warnUnknownKeys(field, json.opt(POLICY), IrisHydrologyPolicy.class, data.getDataFolder(), warnings);
        }
    }

    private static void validatePolicy(String field, IrisHydrologyPolicy policy, IrisDimension dimension, IrisData data, PolicyFluids fluids,
                                       String configPath, List<String> errors) {
        if (policy == null) {
            return;
        }
        requireFillingFluid(field + ".fluid", policy.getFluid(), fluids, configPath, errors);
        IrisHydrologyUnderground underground = dimension.getHydrology().getUnderground();
        IrisCavePools base = underground == null || underground.getCavePools() == null ? new IrisCavePools() : underground.getCavePools();
        CavePolicyChecks.check(field, policy, dimension.getHydrologyPolicy(), base, data, problem -> errors.add(problem + "."));
        if (policy.getCrevasses() != null && policy.getCrevasses().getBottom() != null) {
            requireFillingFluid(field + ".crevasses.bottom.fluid", policy.getCrevasses().getBottom().getFluid(), fluids, configPath, errors);
        }
        if (policy.getDecorators() != null) {
            validateDecorators(field + ".decorators", policy.getDecorators(), data, errors);
        }
        requireMultiplier(field + ".rainfall", policy.getRainfall(), errors);
        requireMultiplier(field + ".pondDensity", policy.getPondDensity(), errors);
        IrisHydrologyWetness wetness = policy.getWetness();
        if (wetness != null && wetness.problem() != null) {
            errors.add(field + ".wetness " + wetness.problem() + ".");
        }
    }

    private static void requireFillingFluid(String field, String fluid, PolicyFluids fluids, String configPath, List<String> errors) {
        if (fluid == null) {
            return;
        }
        requireFluid(field, fluid, fluids.defined(), configPath, errors);
        if (fluids.seams().contains(fluid)) {
            errors.add(field + " names fluid '" + fluid + "', which is a seam profile; seams only line the edges of other fluids.");
        }
    }

    private static void warnShoreBiomesWithoutWidth(String dimensionKey, IrisData data, IrisDimension dimension, List<String> warnings) {
        List<IrisRegion> regions = new ArrayList<>(dimension.getAllRegions(() -> data));
        regions.sort(Comparator.comparing(IrisRegion::getLoadKey, Comparator.nullsFirst(Comparator.naturalOrder())));
        Set<IrisHydrologyPolicy> widened = Collections.newSetFromMap(new IdentityHashMap<>());
        Map<String, IrisBiome> lineageBiomes = new TreeMap<>();
        ShoreBiomeLineages.visit(dimension, regions, () -> data, (lineage, region) -> {
            Integer width = IrisHydrologyPolicy.inherited(lineage, region, dimension, IrisHydrologyPolicy::getShoreBiomeWidth);
            boolean wide = width != null && width > 0;
            for (IrisBiome biome : lineage) {
                if (biome.getLoadKey() != null) {
                    lineageBiomes.putIfAbsent(biome.getLoadKey(), biome);
                }
                if (wide && biome.getHydrologyPolicy() != null) {
                    widened.add(biome.getHydrologyPolicy());
                }
            }
            if (wide && region != null && region.getHydrologyPolicy() != null) {
                widened.add(region.getHydrologyPolicy());
            }
            if (wide && dimension.getHydrologyPolicy() != null) {
                widened.add(dimension.getHydrologyPolicy());
            }
        });
        warnShoreBiomesWithoutWidth("Dimension '" + dimensionKey + "'", dimension.getHydrologyPolicy(), widened, warnings);
        for (IrisRegion region : regions) {
            warnShoreBiomesWithoutWidth("Region '" + region.getLoadKey() + "'", region.getHydrologyPolicy(), widened, warnings);
        }
        for (IrisBiome biome : lineageBiomes.values()) {
            warnShoreBiomesWithoutWidth("Biome '" + biome.getLoadKey() + "'", biome.getHydrologyPolicy(), widened, warnings);
        }
    }

    private static void warnShoreBiomesWithoutWidth(String scope, IrisHydrologyPolicy policy, Set<IrisHydrologyPolicy> widened,
                                                    List<String> warnings) {
        if (policy != null && policy.getShoreBiomes() != null && !policy.getShoreBiomes().isEmpty() && !widened.contains(policy)) {
            warnings.add(scope + "." + POLICY + ".shoreBiomes lists shore biomes, but no shoreBiomeWidth above 0 applies to them,"
                    + " so none are placed.");
        }
    }

    private static void warnFluidsWithoutSeam(String dimensionKey, IrisData data, IrisDimension dimension, List<String> warnings) {
        String path = "Dimension '" + dimensionKey + "'." + CONFIG;
        Map<String, IrisFluidProfile> profiles = new HashMap<>();
        for (IrisFluidProfile profile : dimension.getHydrology().getFluids()) {
            profiles.put(profile.getName(), profile);
        }
        Map<String, Set<String>> rivers = riverFluidSources(dimensionKey, data, dimension);
        rivers.keySet().retainAll(profiles.keySet());
        for (Map.Entry<String, Set<String>> river : rivers.entrySet()) {
            IrisFluidProfile profile = profiles.get(river.getKey());
            Set<String> blocks = blockIds(profile.getPalette());
            if (hasSeam(profile) || blocks.equals(WATER_BLOCKS)) {
                continue;
            }
            List<String> met = new ArrayList<>();
            if (dimension.getFluidHeight() > 0 && !blocks.equals(blockIds(dimension.getFluidPalette()))) {
                met.add("the sea");
            }
            for (String other : rivers.keySet()) {
                IrisFluidProfile otherProfile = profiles.get(other);
                if (!hasSeam(otherProfile) && !blocks.equals(blockIds(otherProfile.getPalette()))) {
                    met.add("fluid '" + other + "'");
                }
            }
            if (!met.isEmpty()) {
                warnings.add(path + ".fluids profile '" + river.getKey() + "' sets no seam, so where its rivers meet " + String.join(" or ", met)
                        + " the fluids lie side by side. Set seam on the profile to line that edge. Its rivers come from "
                        + String.join(", ", river.getValue()) + ".");
            }
        }
    }

    private static Map<String, Set<String>> riverFluidSources(String dimensionKey, IrisData data, IrisDimension dimension) {
        Map<String, Set<String>> sources = new TreeMap<>();
        List<IrisRegion> regions = new ArrayList<>(dimension.getAllRegions(() -> data));
        ShoreBiomeLineages.visit(dimension, regions, () -> data, (lineage, region) -> {
            String fluid = IrisHydrologyPolicy.inherited(lineage, region, dimension, IrisHydrologyPolicy::getFluid);
            if (fluid == null) {
                addTierSources(dimensionKey, dimension, sources);
            } else {
                sources.computeIfAbsent(fluid, name -> new TreeSet<>()).add(policyFluidOwner(dimensionKey, lineage, region));
            }
        });
        if (sources.isEmpty()) {
            addTierSources(dimensionKey, dimension, sources);
        }
        return sources;
    }

    private static void addTierSources(String dimensionKey, IrisDimension dimension, Map<String, Set<String>> sources) {
        List<IrisHydrologyTier> tiers = dimension.getHydrology().getTiers();
        for (int index = 0; index < tiers.size(); index++) {
            sources.computeIfAbsent(tiers.get(index).getFluid(), name -> new TreeSet<>())
                    .add("Dimension '" + dimensionKey + "'." + CONFIG + ".tiers[" + index + "].fluid");
        }
    }

    private static String policyFluidOwner(String dimensionKey, List<IrisBiome> lineage, IrisRegion region) {
        for (IrisBiome biome : lineage) {
            if (biome.getHydrologyPolicy() != null && biome.getHydrologyPolicy().getFluid() != null) {
                return "Biome '" + biome.getLoadKey() + "'." + POLICY + ".fluid";
            }
        }
        if (region != null && region.getHydrologyPolicy() != null && region.getHydrologyPolicy().getFluid() != null) {
            return "Region '" + region.getLoadKey() + "'." + POLICY + ".fluid";
        }
        return "Dimension '" + dimensionKey + "'." + POLICY + ".fluid";
    }

    private static boolean hasSeam(IrisFluidProfile profile) {
        return profile.getSeam() != null && !profile.getSeam().isBlank();
    }

    private static Set<String> blockIds(IrisMaterialPalette palette) {
        Set<String> blocks = new TreeSet<>();
        for (IrisBlockData block : palette.getPalette()) {
            String id = block.getBlock().toLowerCase(Locale.ROOT);
            int state = id.indexOf('[');
            String name = state < 0 ? id : id.substring(0, state);
            blocks.add(name.contains(":") ? name : "minecraft:" + name);
        }
        return blocks;
    }

    private static void requireMultiplier(String field, Double value, List<String> errors) {
        if (value != null && !IrisHydrologyPolicy.validMultiplier(value)) {
            errors.add(field + " must be a finite value from 0 to " + (int) IrisHydrologyPolicy.MAX_MULTIPLIER + ", got " + value + ".");
        }
    }

    private static void close(File packFolder, IrisData data, List<String> errors) {
        if (data == null) {
            return;
        }
        try {
            data.close();
        } catch (RuntimeException failure) {
            IrisLogging.reportError("Hydrology pack validation could not release detached data for '" + packFolder.getName() + "'.", failure);
            errors.add("Hydrology validation could not release detached pack data: " + failure.getMessage() + ".");
        }
    }

    private static void requireFluid(String field, String fluid, Set<String> fluids, String configPath, List<String> errors) {
        if (!fluids.contains(fluid)) {
            errors.add(field + " names fluid '" + fluid + "', which " + configPath + ".fluids does not define " + fluids + ".");
        }
    }

    private static Object nested(JSONObject root, String path) {
        Object current = root;
        for (String part : path.split("\\.")) {
            if (!(current instanceof JSONObject object) || !object.has(part)) {
                return null;
            }
            current = object.opt(part);
        }
        return current;
    }

    enum Floor {
        NON_NEGATIVE,
        POSITIVE
    }

    record RangeField(String path, Floor floor, boolean whole) {
    }

    private record TierRange(String path, double least, double most) {
    }

    record Validation(List<String> errors, List<String> warnings) {
        Validation {
            errors = List.copyOf(errors);
            warnings = List.copyOf(warnings);
        }
    }

    private record PolicyFluids(Set<String> defined, Set<String> seams) {
    }

    private record Findings(List<String> errors, List<String> warnings) {
    }

    private record KeyScan(File packFolder, List<String> warnings, Set<String> activeSnippets) {
    }
}
