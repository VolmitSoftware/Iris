package art.arcane.iris.pack.datapack.export.compile;

import art.arcane.iris.generation.block.IrisBlockData;
import art.arcane.iris.pack.ContentKeyValidator;
import art.arcane.iris.pack.datapack.export.TargetBlocks;
import art.arcane.iris.pack.datapack.export.VanillaBlockState;
import art.arcane.iris.pack.datapack.export.ir.ExportDiagnostic;
import art.arcane.iris.pack.datapack.export.ir.ExportLimit;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.loading.IrisRegistrant;
import art.arcane.iris.pack.loading.ResourceLoader;
import art.arcane.iris.pack.validation.CompatAction;
import art.arcane.iris.pack.validation.CompatFinding;
import art.arcane.iris.pack.validation.CompatRegistry;
import art.arcane.iris.pack.validation.ContentGate;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.spi.PlatformRegistries;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/** Turns the blocks of a pack into those of the target version, and reports each one it lacks once for a file. */
public final class BlockStateResolver {
    /** The folders whose files the pack does without when one of their blocks is missing. */
    private static final Set<String> SKIPPED = Set.of("biomes", "regions", "caves");
    /** The folders that hold the blocks of buildings and objects. */
    private static final Set<String> BUILT = Set.of("objects", "procedural", "structures");

    private final IrisData data;
    private final TargetBlocks target;
    private final PlatformRegistries registries;
    private final List<ExportDiagnostic> diagnostics;
    private final Map<String, Resolution> resolutions = new HashMap<>();
    private final Set<List<String>> reported = new HashSet<>();

    public BlockStateResolver(IrisData data, TargetBlocks target, PlatformRegistries registries, List<ExportDiagnostic> diagnostics) {
        this.data = Objects.requireNonNull(data);
        this.target = Objects.requireNonNull(target);
        this.registries = registries;
        this.diagnostics = Objects.requireNonNull(diagnostics);
    }

    static BlockStateResolver create(PackCompileContext context) {
        PlatformRegistries registries = IrisPlatforms.isBound() ? IrisPlatforms.get().registries() : null;
        TargetBlocks target = new TargetBlocks(context.capabilities().target().getVersion(), context.vanilla().blocks(),
                context.data().getContentGate().fallbacks(), registries == null ? Map.of() : registries.blockStateProperties());
        return new BlockStateResolver(context.data(), target, registries, context.diagnostics());
    }

    public Optional<VanillaBlockState> resolve(IrisBlockData block, String resource) {
        if (block == null || block.getBlock() == null || block.getBlock().isBlank()) {
            return Optional.empty();
        }
        return resolve(candidates(block), resource, ExportLimit.BLOCK_STATE);
    }

    public Optional<VanillaBlockState> resolve(String state, String resource) {
        return resolve(List.of(state), resource, ExportLimit.BLOCK_STATE);
    }

    /** A block of an object or a structure. */
    public Optional<VanillaBlockState> resolveObject(String state, String resource) {
        return resolve(List.of(state), resource, ExportLimit.CUSTOM_BLOCK);
    }

    /** The name of the first block of a palette that the target version has, for a place that holds only one. */
    public String first(List<IrisBlockData> palette, String standard, String resource) {
        List<String> missing = new ArrayList<>();
        String found = standard;
        for (IrisBlockData block : palette) {
            List<String> states = block == null || block.getBlock() == null || block.getBlock().isBlank() ? List.of() : candidates(block);
            if (states.stream().anyMatch((String state) -> resolution(state).state() != null)) {
                found = resolve(states, resource, ExportLimit.BLOCK_STATE).orElseThrow().name();
                break;
            }
            states.stream().findFirst().ifPresent((String state) -> missing.add(resolution(state).block()));
        }
        for (String block : missing) {
            replaced(resource, block, found);
        }
        return found;
    }

    /** What the pack itself lost or replaced while it was loaded, because the server that exports it lacks a block. */
    void reportPack() {
        Map<String, ResourceLoader<?>> loaders = new HashMap<>();
        for (ResourceLoader<?> loader : data.getLoaders().values()) {
            loaders.put(loader.getResourceTypeName().toLowerCase(Locale.ROOT), loader);
        }
        for (CompatFinding finding : data.getCompatReport().findings()) {
            ResourceLoader<?> loader = loaders.get(finding.subjectType());
            if (finding.registry() != CompatRegistry.BLOCK || loader == null) {
                continue;
            }
            String folder = loader.getFolderName();
            String resource = folder + "/" + finding.subjectKey();
            if (finding.action() == CompatAction.SUBSTITUTED) {
                Resolution fallback = resolution(finding.key());
                replaced(resource, finding.key(), fallback.state() == null ? null : fallback.state().name());
            } else if (finding.action() == CompatAction.EXCLUDED && SKIPPED.contains(folder)) {
                report(resource, finding.key(), ExportLimit.BLOCK_STATE,
                        "Not exported, because block '" + finding.key() + "' does not exist in Minecraft " + target.version());
            } else if (finding.action() == CompatAction.EXCLUDED) {
                lost(resource, finding.key(), BUILT.contains(folder) ? ExportLimit.CUSTOM_BLOCK : ExportLimit.BLOCK_STATE);
            } else if (!BUILT.contains(folder) && names(loader, finding)) {
                lost(resource, finding.key(), ExportLimit.BLOCK_STATE);
            }
        }
    }

    /** Whether the file itself holds the block, and not a file that it refers to. */
    private static boolean names(ResourceLoader<?> loader, CompatFinding finding) {
        IrisRegistrant file = loader.load(finding.subjectKey(), false);
        return file != null && file.getCompat() != null && file.getCompat().reasons().contains(finding);
    }

    private Optional<VanillaBlockState> resolve(List<String> states, String resource, ExportLimit foreign) {
        Resolution named = resolution(states.getFirst());
        Resolution used = named;
        for (int index = 1; index < states.size() && used.state() == null; index++) {
            used = resolution(states.get(index));
        }
        for (Resolution resolution : List.of(named, used)) {
            if (resolution.problem() != null) {
                report(resource, resolution.problem(), ExportLimit.BLOCK_STATE, resolution.problem());
            }
        }
        if (!named.exact() && used.state() != null) {
            replaced(resource, named.block(), used.state().name());
        } else if (!named.exact()) {
            lost(resource, named.block(), foreign);
        }
        return Optional.ofNullable(used.state());
    }

    /** @param foreign the limit for a block that no version of Minecraft has */
    private void lost(String resource, String block, ExportLimit foreign) {
        report(resource, block, block.startsWith("minecraft:") ? ExportLimit.BLOCK_STATE : foreign,
                absent(block) + " and is not exported");
    }

    private void replaced(String resource, String block, String replacement) {
        report(resource, block, ExportLimit.BLOCK_STATE,
                absent(block) + " and exports as " + (replacement == null ? "its backup" : "'" + replacement + "'"));
    }

    private String absent(String block) {
        return "Block '" + block + "' does not exist in Minecraft " + target.version();
    }

    private void report(String resource, String subject, ExportLimit limit, String message) {
        if (reported.add(List.of(resource, subject))) {
            diagnostics.add(new ExportDiagnostic(limit, resource, message));
        }
    }

    /** The state a block entry names, and then its backups. */
    private List<String> candidates(IrisBlockData block) {
        List<String> states = new ArrayList<>();
        IrisBlockData custom = data.getBlockLoader() == null ? null : data.getBlockLoader().load(block.getBlock(), false);
        if (custom == null || custom.getBlock() == null || custom.getBlock().equals(block.getBlock())) {
            states.add(block.stateKey());
        } else {
            IrisBlockData merged = IrisBlockData.from(custom.stateKey());
            merged.getData().putAll(block.getData());
            states.add(merged.stateKey());
            addBackups(custom, states);
        }
        addBackups(block, states);
        return states;
    }

    private static void addBackups(IrisBlockData block, List<String> states) {
        for (IrisBlockData backup = block.getBackup(); backup != null; backup = backup.getBackup()) {
            states.add(backup.stateKey());
        }
    }

    private Resolution resolution(String state) {
        return resolutions.computeIfAbsent(state, this::parse);
    }

    private Resolution parse(String state) {
        String normalized = ContentGate.normalizeState(state);
        if (normalized == null) {
            return new Resolution("", null, true, null);
        }
        TargetBlocks.Match match = target.find(normalized);
        if (match.state() == null) {
            return new Resolution(match.block(), null, false, null);
        }
        String problem = null;
        String validated = match.state();
        List<String> propertyProblems = registries == null ? List.of() : ContentKeyValidator.validateBlockStateProperties(registries, List.of(validated));
        if (!propertyProblems.isEmpty()) {
            validated = ContentGate.baseKey(validated);
            problem = String.join("; ", propertyProblems) + "; the block exports in its default state";
        }
        try {
            return new Resolution(match.block(), VanillaBlockState.parse(validated), match.exact(), problem);
        } catch (IllegalArgumentException exception) {
            return new Resolution(match.block(), null, true, "Block state '" + validated + "' is not exported: " + exception.getMessage());
        }
    }

    /**
     * @param block what the pack names, without properties
     * @param exact whether the target version has that block
     */
    private record Resolution(String block, VanillaBlockState state, boolean exact, String problem) {
    }
}
