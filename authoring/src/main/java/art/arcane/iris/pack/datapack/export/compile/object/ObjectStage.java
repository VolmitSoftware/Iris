package art.arcane.iris.pack.datapack.export.compile.object;

import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.decoration.IrisProceduralObjects;
import art.arcane.iris.generation.procedural.ProceduralObjectCatalog;
import art.arcane.iris.generation.procedural.ProceduralVariants;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.pack.datapack.DataVersion;
import art.arcane.iris.pack.datapack.export.StructureTemplateEncoder;
import art.arcane.iris.pack.datapack.export.TemplateBlock;
import art.arcane.iris.pack.datapack.export.VanillaBlockState;
import art.arcane.iris.pack.datapack.export.VanillaResourceIdentifier;
import art.arcane.iris.pack.datapack.export.compile.CompileStage;
import art.arcane.iris.pack.datapack.export.compile.PackCompileContext;
import art.arcane.iris.pack.datapack.export.compile.WeightedState;
import art.arcane.iris.pack.datapack.export.ir.BinaryResource;
import art.arcane.iris.pack.datapack.export.ir.BiomeDef;
import art.arcane.iris.pack.datapack.export.ir.ExportDiagnostic;
import art.arcane.iris.pack.datapack.export.ir.ExportLimit;
import art.arcane.iris.pack.datapack.export.ir.JsonResource;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.loading.ObjectResourceLoader;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.object.IrisObjectPlacement;
import art.arcane.iris.structure.object.IrisObjectPlacementScaleInterpolator;
import art.arcane.iris.structure.object.MirrorImages;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

public final class ObjectStage implements CompileStage {
    private static final String NAME = "objects";

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public void apply(PackCompileContext context) {
        if (!context.objects()) {
            return;
        }
        new Run(context).compile();
    }

    private static final class Run {
        private static final int MAX_STILT_BASES = 16;
        private static final String TREE_FOLDER = "trees/";
        private static final int MAX_TEMPLATES = 32;
        private static final String CAVE_SUFFIX = "_cave";

        private final PackCompileContext context;
        private final String namespace;
        private final DataVersion target;
        private final IrisData data;
        private final List<ExportDiagnostic> diagnostics;
        private final FeatureJson json;
        private final ObjectVariantBaker baker;
        private final VariantPlanner planner;
        private final PlacementCompiler compiler;
        private final LootCompiler loot;
        private final FixtureCompiler fixtures;
        private final WideObjectStructures wide;
        private final StructureTemplateEncoder encoder = new StructureTemplateEncoder();
        private final Map<String, IrisObject> objects = new HashMap<>();
        private final Map<SourceKey, ObjectSource> sources = new HashMap<>();
        private final Set<ExportDiagnostic> objectDiagnostics = new HashSet<>();
        private final Map<String, BakedVariant> baked = new HashMap<>();
        private final Map<IrisObjectPlacement, VariantPlanner.Plan> plans = new IdentityHashMap<>();
        private final Map<IrisObjectPlacement, List<ObjectTemplates>> templates = new IdentityHashMap<>();
        private final Map<IrisObjectPlacement, Boolean> reported = new IdentityHashMap<>();
        private final Map<IrisObjectPlacement, Set<VanillaBlockState>> containers = new IdentityHashMap<>();
        private final Map<IrisObjectPlacement, List<VanillaBlockState>> stiltBases = new IdentityHashMap<>();
        private final Map<IrisObjectPlacement, Map<String, CompiledPlacement>> compiled = new IdentityHashMap<>();
        private final Map<String, JsonResource> jsonResources = new TreeMap<>();
        private final Map<String, BinaryResource> binaryResources = new TreeMap<>();
        private final Map<String, Set<String>> structureBiomes = new TreeMap<>();
        private int exported;

        private Run(PackCompileContext context) {
            this.context = context;
            namespace = context.namespace();
            target = context.capabilities().target();
            data = context.data();
            diagnostics = context.diagnostics();
            json = new FeatureJson(context.capabilities());
            baker = new ObjectVariantBaker();
            planner = new VariantPlanner(context.dimension(), data, preventLeafDecay());
            compiler = new PlacementCompiler(namespace, context.capabilities(), context.dimensionDef());
            loot = new LootCompiler(namespace, data);
            fixtures = new FixtureCompiler(data, loot);
            wide = new WideObjectStructures(namespace);
        }

        private void compile() {
            IrisDimension dimension = context.dimension();
            reportSpawners(dimension.getEntitySpawners(), "dimensions/" + dimension.getLoadKey());
            Map<String, IrisRegion> regions = regions(dimension);
            Set<String> defined = new TreeSet<>();
            for (BiomeDef biome : context.biomes()) {
                defined.add(namespace + ":" + biome.id());
            }
            for (Map.Entry<String, String> entry : context.biomeCodes().loadKeyByBiomeId().entrySet()) {
                IrisBiome biome = defined.contains(entry.getKey()) ? data.getBiomeLoader().load(entry.getValue(), false) : null;
                if (biome == null) {
                    continue;
                }
                reportSpawners(biome.getEntitySpawners(), "biomes/" + biome.getLoadKey());
                IrisRegion region = regions.get(entry.getValue());
                LootCompiler.LootScope scope = new LootCompiler.LootScope(dimension, region, biome);
                List<IrisObjectPlacement> placements = new ArrayList<>(biome.getObjects());
                placements.addAll(recipes(biome.getProceduralObjects()));
                if (region != null) {
                    placements.addAll(region.getObjects());
                    placements.addAll(recipes(region.getProceduralObjects()));
                }
                for (IrisObjectPlacement placement : placements) {
                    if (placement == null || placement.getPlace().isEmpty()) {
                        continue;
                    }
                    if (placement.getCarvingSupport().supportsSurface()) {
                        place(entry.getKey(), placement, PlacementInput.Anchor.SURFACE, scope);
                    }
                    if (placement.getCarvingSupport().supportsCarving()) {
                        place(entry.getKey(), placement, PlacementInput.Anchor.CAVE, scope);
                    }
                }
            }
            if (exported > 0) {
                diagnostics.add(new ExportDiagnostic(ExportDiagnostic.Severity.INFO, ExportLimit.STRUCTURE_AVOIDANCE,
                        "dimensions/" + dimension.getLoadKey(), "Objects do not avoid Minecraft structures"));
            }
            emit();
        }

        private static List<IrisObjectPlacement> recipes(IrisProceduralObjects procedural) {
            return procedural == null ? List.of() : procedural.placements();
        }

        private void place(String biomeId, IrisObjectPlacement placement, PlacementInput.Anchor anchor, LootCompiler.LootScope scope) {
            String name = name(placement, anchor);
            VariantPlanner.Plan plan = plans.computeIfAbsent(placement, ignored -> planner.plan(placement, name, diagnostics));
            List<ObjectTemplates> objects = templates.computeIfAbsent(placement, ignored -> bake(placement, plan, name));
            if (objects.isEmpty()) {
                return;
            }
            if (anchor == PlacementInput.Anchor.CAVE) {
                reportRooms(placement, name);
            }
            reportMarkers(placement, name);
            Map<VanillaBlockState, String> bindings = bindings(placement, objects, scope);
            Map<String, CompiledPlacement> byBinding = compiled.computeIfAbsent(placement, ignored -> new HashMap<>());
            String key = anchor + "|" + bindings;
            CompiledPlacement result = byBinding.get(key);
            if (result == null) {
                result = compile(placement, anchor, plan, objects, bindings, name);
                byBinding.put(key, result);
            }
            for (String placed : result.placedFeatures()) {
                context.features().add(biomeId, result.step(), placed);
            }
            for (String structure : result.structures()) {
                structureBiomes.computeIfAbsent(structure, ignored -> new TreeSet<>()).add(biomeId);
            }
            exported++;
        }

        private CompiledPlacement compile(IrisObjectPlacement placement, PlacementInput.Anchor anchor, VariantPlanner.Plan plan,
                                          List<ObjectTemplates> objects, Map<VanillaBlockState, String> bindings, String name) {
            List<JsonObject> processors = new ArrayList<>();
            for (ObjectEdit edit : plan.processorEdits()) {
                processors.add(editProcessor(edit));
            }
            if (!bindings.isEmpty()) {
                processors.add(loot.appendLoot(bindings, json));
            }
            List<VanillaBlockState> bases = PlacementCompiler.stilted(placement.getMode())
                    ? stiltBases.computeIfAbsent(placement, ignored -> stiltBases(objects))
                    : List.of();
            PlacementInput input = new PlacementInput(placement, anchor, tree(placement), objects, processors, bases, name);
            CompiledPlacement result = compiler.compile(input, diagnostics);
            for (JsonResource resource : result.resources()) {
                addJson(resource);
            }
            for (ObjectTemplates object : objects) {
                for (TemplateChoice choice : object.choices()) {
                    addTemplate(choice.variant());
                }
            }
            return result;
        }

        private List<ObjectTemplates> bake(IrisObjectPlacement placement, VariantPlanner.Plan plan, String name) {
            List<String> keys = new ArrayList<>();
            List<List<TemplateChoice>> choices = new ArrayList<>();
            List<BakedVariant> all = new ArrayList<>();
            for (String objectKey : placement.getPlace()) {
                List<String> members = members(objectKey);
                if (members.isEmpty()) {
                    continue;
                }
                List<Pick> picks = picks(members.size(), plan.variants().size());
                Map<List<Object>, TemplateChoice> merged = new LinkedHashMap<>();
                for (Pick pick : picks) {
                    String member = members.get(pick.member());
                    VariantPlanner.PlannedVariant planned = planned(member, plan).get(pick.planned());
                    BakedVariant variant = baked(member, planned.spec());
                    merged.merge(List.of(variant.id(), planned.quarters()), new TemplateChoice(variant, planned.quarters(), planned.weight()),
                            (first, same) -> new TemplateChoice(variant, first.quarters(), first.weight() + same.weight()));
                }
                int combinations = members.stream().mapToInt(member -> (int) planned(member, plan).stream()
                        .map(planned -> List.of(planned.spec(), planned.quarters())).distinct().count()).sum();
                if (merged.size() < combinations) {
                    report(new ExportDiagnostic(ExportDiagnostic.Severity.INFO, ExportLimit.OBJECT_VARIANT, name,
                            "The " + members.size() + " variants of " + objectKey + " export as " + merged.size() + " templates out of "
                                    + combinations + " combinations with rotation, scale, warp and mirror"));
                }
                merged.values().forEach(choice -> all.add(choice.variant()));
                keys.add(objectKey);
                choices.add(List.copyOf(merged.values()));
            }
            Map<String, BakedVariant> aligned = new HashMap<>();
            List<BakedVariant> lifted = ObjectVariantBaker.alignBases(all);
            for (int index = 0; index < all.size(); index++) {
                aligned.put(all.get(index).id(), lifted.get(index));
            }
            List<ObjectTemplates> objects = new ArrayList<>(keys.size());
            for (int index = 0; index < keys.size(); index++) {
                List<TemplateChoice> alignedChoices = new ArrayList<>();
                for (TemplateChoice choice : choices.get(index)) {
                    alignedChoices.add(new TemplateChoice(aligned.get(choice.variant().id()), choice.quarters(), choice.weight()));
                }
                objects.add(new ObjectTemplates(keys.get(index), alignedChoices));
            }
            return objects;
        }

        private List<VariantPlanner.PlannedVariant> planned(String member, VariantPlanner.Plan plan) {
            IrisObject object = object(member);
            return object.getDetails() != null && object.getDetails().shaped() ? plan.shaped() : plan.variants();
        }

        /** The objects a key may place, all equally likely: every variant of a recipe unless the key pins one. */
        private List<String> members(String objectKey) {
            if (ProceduralObjectCatalog.isProceduralKey(objectKey)) {
                return data.objectVariants(objectKey).stream().map(IrisObject::getLoadKey).toList();
            }
            return object(objectKey) == null ? List.of() : List.of(objectKey);
        }

        /** At most {@link #MAX_TEMPLATES} pairs that spread evenly over both the variants and the planned shapes. */
        private static List<Pick> picks(int members, int planned) {
            List<Pick> picks = new ArrayList<>();
            if (members * planned <= MAX_TEMPLATES) {
                for (int index = 0; index < members * planned; index++) {
                    picks.add(new Pick(index / planned, index % planned));
                }
                return picks;
            }
            for (int index = 0; index < MAX_TEMPLATES; index++) {
                picks.add(members >= planned
                        ? new Pick(index * members / MAX_TEMPLATES, index % planned)
                        : new Pick(index % members, index * planned / MAX_TEMPLATES));
            }
            return picks;
        }

        private BakedVariant baked(String objectKey, VariantSpec spec) {
            String path = VanillaResourceIdentifier.sanitizePath(objectKey.replace(ProceduralObjectCatalog.VARIANT_SEPARATOR, '/'));
            String id = ObjectVariantBaker.templateId(namespace, path, spec, target);
            BakedVariant variant = baked.get(id);
            if (variant == null) {
                // The engine scales what holds something as one block, so its own scaling is used for objects that do.
                boolean scaled = spec.scale() != 1 && object(objectKey).getDetails() != null;
                variant = baker.bake(id, source(new SourceKey(objectKey, spec.mirrored(), scaled ? spec.scale() : 1)),
                        scaled ? spec.unscaled() : spec);
                baked.put(id, variant);
            }
            return variant;
        }

        private IrisObject object(String objectKey) {
            if (!objects.containsKey(objectKey)) {
                objects.put(objectKey, data.getObjectLoader().load(objectKey, false));
            }
            return objects.get(objectKey);
        }

        private ObjectSource source(SourceKey key) {
            ObjectSource source = sources.get(key);
            if (source == null) {
                IrisObject object = object(key.objectKey());
                String resource = resource(key.objectKey());
                if (key.equals(new SourceKey(key.objectKey(), false, 1))) {
                    source = source(object, resource);
                } else {
                    IrisObject sized = key.scale() == 1 ? object : object.scaled(key.scale(), IrisObjectPlacementScaleInterpolator.NONE);
                    // Whatever is wrong with an object is reported for the object itself.
                    source(new SourceKey(key.objectKey(), false, 1));
                    source = ObjectSource.of(key.mirrored() ? MirrorImages.of(sized) : sized, resource, fixtures, new ArrayList<>());
                }
                sources.put(key, source);
            }
            return source;
        }

        private ObjectSource source(IrisObject object, String resource) {
            List<ExportDiagnostic> found = new ArrayList<>();
            ObjectSource source = ObjectSource.of(object, resource, fixtures, found);
            found.forEach(this::report);
            return source;
        }

        /** The variants of a recipe have most of what they lose in common. */
        private void report(ExportDiagnostic diagnostic) {
            if (objectDiagnostics.add(diagnostic)) {
                diagnostics.add(diagnostic);
            }
        }

        private static String resource(String objectKey) {
            return ProceduralObjectCatalog.isProceduralKey(objectKey)
                    ? ProceduralObjectCatalog.KEY_PREFIX + ProceduralObjectCatalog.definitionPath(objectKey) : "objects/" + objectKey;
        }

        /** A recipe with a room param is made to fit the cave it stands in, which a saved template cannot be. */
        private void reportRooms(IrisObjectPlacement placement, String name) {
            for (String objectKey : placement.getPlace()) {
                if (data.getObjectLoader() instanceof ObjectResourceLoader loader && loader.procedural().takesRoom(objectKey)) {
                    report(new ExportDiagnostic(ExportDiagnostic.Severity.INFO, ExportLimit.OBJECT_VARIANT, name,
                            objectKey + " is not sized to the cave it stands in"));
                }
            }
        }

        private Map<VanillaBlockState, String> bindings(IrisObjectPlacement placement, List<ObjectTemplates> objects, LootCompiler.LootScope scope) {
            Set<VanillaBlockState> found = containers.computeIfAbsent(placement, ignored -> containers(placement, objects));
            Map<String, String> byBlock = new TreeMap<>();
            Map<VanillaBlockState, String> bindings = new LinkedHashMap<>();
            for (VanillaBlockState container : found) {
                String table = byBlock.computeIfAbsent(container.name(),
                        block -> loot.binding(placement, block, scope, diagnostics).orElse(""));
                if (!table.isEmpty()) {
                    bindings.put(container, table);
                }
            }
            return bindings;
        }

        /** The containers the placement fills. A processor tells them apart by block state only. */
        private Set<VanillaBlockState> containers(IrisObjectPlacement placement, List<ObjectTemplates> objects) {
            Set<VanillaBlockState> found = new TreeSet<>((first, second) -> first.canonical().compareTo(second.canonical()));
            Set<VanillaBlockState> filled = new HashSet<>();
            for (ObjectTemplates object : objects) {
                for (TemplateChoice choice : object.choices()) {
                    for (TemplateBlock block : choice.variant().volume().blocks()) {
                        if (LootCompiler.container(block.state())) {
                            (block.nbt() != null && block.nbt().containsKey("LootTable") ? filled : found).add(block.state());
                        }
                    }
                }
            }
            for (VanillaBlockState state : filled) {
                if (found.remove(state)) {
                    report(new ExportDiagnostic(ExportDiagnostic.Severity.WARNING, ExportLimit.OBJECT_CONTENTS,
                            resource(placement.getPlace().getFirst()), "Some " + state.name() + " blocks have loot of their own, so the others"
                                    + " facing the same way stay empty"));
                }
            }
            return found;
        }

        private JsonObject editProcessor(ObjectEdit edit) {
            JsonArray rules = new JsonArray();
            int total = edit.totalWeight();
            for (VanillaBlockState find : edit.find()) {
                double consumed = 0;
                for (WeightedState replacement : edit.replace()) {
                    double share = edit.chance() * replacement.weight() / total;
                    double probability = consumed >= 1 ? 1 : Math.min(1, share / (1 - consumed));
                    consumed += share;
                    JsonObject input = new JsonObject();
                    if (edit.exact()) {
                        input.addProperty("predicate_type", "minecraft:random_blockstate_match");
                        input.add("block_state", json.syntax().blockState(find));
                    } else {
                        input.addProperty("predicate_type", "minecraft:random_block_match");
                        input.addProperty("block", find.name());
                    }
                    input.addProperty("probability", (float) probability);
                    JsonObject location = new JsonObject();
                    location.addProperty("predicate_type", "minecraft:always_true");
                    JsonObject rule = new JsonObject();
                    rule.add("input_predicate", input);
                    rule.add("location_predicate", location);
                    rule.add("output_state", json.syntax().blockState(replacement.state()));
                    rules.add(rule);
                }
            }
            JsonObject processor = new JsonObject();
            processor.addProperty("processor_type", "minecraft:rule");
            processor.add("rules", rules);
            return processor;
        }

        private static List<VanillaBlockState> stiltBases(List<ObjectTemplates> objects) {
            Map<String, Integer> counts = new TreeMap<>();
            Map<String, VanillaBlockState> states = new HashMap<>();
            for (ObjectTemplates object : objects) {
                for (TemplateChoice choice : object.choices()) {
                    int lowest = Integer.MAX_VALUE;
                    for (TemplateBlock block : choice.variant().volume().blocks()) {
                        lowest = Math.min(lowest, block.y());
                    }
                    for (TemplateBlock block : choice.variant().volume().blocks()) {
                        if (block.y() == lowest) {
                            counts.merge(block.state().name(), 1, Integer::sum);
                            states.putIfAbsent(block.state().name(), block.state());
                        }
                    }
                }
            }
            List<String> names = new ArrayList<>(counts.keySet());
            names.sort((first, second) -> Integer.compare(counts.get(second), counts.get(first)));
            List<VanillaBlockState> bases = new ArrayList<>(Math.min(MAX_STILT_BASES, names.size()));
            for (String name : names.subList(0, Math.min(MAX_STILT_BASES, names.size()))) {
                bases.add(states.get(name));
            }
            return bases;
        }

        private Map<String, IrisRegion> regions(IrisDimension dimension) {
            Map<String, IrisRegion> regions = new HashMap<>();
            for (String regionKey : dimension.getRegionKeys()) {
                IrisRegion region = data.getRegionLoader().load(regionKey, false);
                if (region == null) {
                    continue;
                }
                reportSpawners(region.getEntitySpawners(), "regions/" + region.getLoadKey());
                List<String> roots = new ArrayList<>();
                roots.addAll(region.getLandBiomeKeys());
                roots.addAll(region.getSeaBiomeKeys());
                roots.addAll(region.getShoreBiomeKeys());
                roots.addAll(region.getCaveBiomeKeys());
                for (String biome : members(roots)) {
                    regions.putIfAbsent(biome, region);
                }
            }
            return regions;
        }

        private Set<String> members(List<String> roots) {
            Set<String> members = new TreeSet<>();
            List<String> pending = new ArrayList<>(roots);
            while (!pending.isEmpty()) {
                String key = pending.removeLast();
                if (key == null || !members.add(key)) {
                    continue;
                }
                IrisBiome biome = data.getBiomeLoader().load(key, false);
                if (biome != null) {
                    pending.addAll(biome.getChildKeys());
                }
            }
            return members;
        }

        private void reportMarkers(IrisObjectPlacement placement, String name) {
            if (placement.getMarkers().isEmpty() || reported.put(placement, Boolean.TRUE) != null) {
                return;
            }
            diagnostics.add(new ExportDiagnostic(ExportDiagnostic.Severity.INFO, ExportLimit.CUSTOM_ENTITY, name,
                    placement.getMarkers().size() + " object markers are not exported"));
        }

        private void reportSpawners(List<String> spawners, String resource) {
            if (spawners == null || spawners.isEmpty()) {
                return;
            }
            diagnostics.add(new ExportDiagnostic(ExportDiagnostic.Severity.INFO, ExportLimit.CUSTOM_ENTITY, resource,
                    spawners.size() + " entity spawner rules are not exported"));
        }

        private void addTemplate(BakedVariant variant) {
            String path = "data/" + namespace + "/structure/" + variant.id().substring(namespace.length() + 1) + ".nbt";
            if (binaryResources.containsKey(path)) {
                return;
            }
            try {
                binaryResources.put(path, new BinaryResource(path, encoder.encode(variant.volume(), target)));
            } catch (IOException exception) {
                throw new UncheckedIOException("Could not encode object template " + variant.id(), exception);
            }
        }

        private void addJson(JsonResource resource) {
            JsonResource existing = jsonResources.putIfAbsent(resource.path(), resource);
            if (existing != null && !existing.json().equals(resource.json())) {
                throw new IllegalStateException("Object export produced two different resources at " + resource.path());
            }
        }

        private void emit() {
            for (JsonResource resource : loot.resources()) {
                addJson(resource);
            }
            for (Map.Entry<String, Set<String>> structure : structureBiomes.entrySet()) {
                addJson(wide.biomeTag(structure.getKey(), structure.getValue()));
            }
            // Structures were exported before and may fill their containers from the same tables.
            Map<String, JsonResource> known = new HashMap<>();
            context.jsonResources().forEach(resource -> known.put(resource.path(), resource));
            for (JsonResource resource : jsonResources.values()) {
                JsonResource existing = known.get(resource.path());
                if (existing == null) {
                    context.jsonResources().add(resource);
                } else if (!existing.json().equals(resource.json())) {
                    throw new IllegalStateException("The export produced two different resources at " + resource.path());
                }
            }
            context.binaryResources().addAll(binaryResources.values());
        }

        private String name(IrisObjectPlacement placement, PlacementInput.Anchor anchor) {
            String first = Objects.requireNonNull(placement.getPlace().getFirst(), "Object placement key");
            String path = VanillaResourceIdentifier.sanitizePath(first);
            String leaf = path.substring(path.lastIndexOf('/') + 1);
            return anchor == PlacementInput.Anchor.CAVE ? leaf + CAVE_SUFFIX : leaf;
        }

        private boolean tree(IrisObjectPlacement placement) {
            if (placement.getTrees() != null && !placement.getTrees().isEmpty()) {
                return true;
            }
            for (String key : placement.getPlace()) {
                if (key != null && (key.startsWith(TREE_FOLDER) || treeRecipe(key))) {
                    return true;
                }
            }
            return false;
        }

        private boolean treeRecipe(String key) {
            return data.getObjectLoader() instanceof ObjectResourceLoader loader
                    && loader.procedural().variants(key).filter(ProceduralVariants::isTree).isPresent();
        }

        private static boolean preventLeafDecay() {
            IrisSettings settings = IrisSettings.settings;
            return settings == null || settings.getGenerator().preventLeafDecay;
        }

        /** @param scale only for objects that hold something, which are scaled before they are baked */
        private record SourceKey(String objectKey, boolean mirrored, double scale) {
        }

        private record Pick(int member, int planned) {
        }
    }
}
