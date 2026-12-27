package art.arcane.iris.pack.datapack.export;

import art.arcane.iris.pack.validation.ContentGate;
import art.arcane.iris.pack.validation.LegacyBlockRenames;
import art.arcane.volmlib.nativelib.terrain.NativeBlockProperty;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

/**
 * The blocks of the Minecraft version an export is for. One it lacks is replaced as on a server without it: by its other
 * name, or by the {@code blockFallbacks} of the pack.
 *
 * @param version    how Mojang names the version
 * @param names      every block of the version; empty when they are not known, and then every Minecraft name counts
 * @param fallbacks  the state to use instead of a missing block, by its name
 * @param properties what the state of a block can hold, by its name
 */
public record TargetBlocks(String version, Set<String> names, Map<String, String> fallbacks,
                           Map<String, List<NativeBlockProperty>> properties) {
    public TargetBlocks {
        Objects.requireNonNull(version, "Minecraft version");
        names = Set.copyOf(names);
        fallbacks = Map.copyOf(fallbacks);
    }

    /** @param normalized a state as {@link ContentGate#normalizeState} gives it */
    public Match find(String normalized) {
        String block = ContentGate.baseKey(normalized);
        if (exists(block)) {
            return new Match(block, normalized, true);
        }
        String renamed = LegacyBlockRenames.renamed(normalized);
        if (renamed != null && exists(ContentGate.baseKey(renamed))) {
            return new Match(block, renamed, true);
        }
        Set<String> passed = new HashSet<>();
        String missing = normalized;
        while (passed.add(ContentGate.baseKey(missing))) {
            String fallback = ContentGate.normalizeState(fallbacks.get(ContentGate.baseKey(missing)));
            if (fallback == null) {
                break;
            }
            if (exists(ContentGate.baseKey(fallback))) {
                return new Match(block, shaped(fallback, missing), false);
            }
            missing = ContentGate.shapedLike(missing, fallback);
        }
        return new Match(block, null, false);
    }

    private boolean exists(String block) {
        return names.isEmpty() ? block.startsWith("minecraft:") : names.contains(block);
    }

    /** The replacement turned and shaped like the block it stands for, except for what the fallback names itself. */
    private String shaped(String fallback, String original) {
        String block = ContentGate.baseKey(fallback);
        Map<String, String> state = new TreeMap<>(ContentGate.propertiesOf(fallback));
        ContentGate.propertiesOf(original).forEach((String name, String value) -> {
            if (accepts(block, name, value)) {
                state.putIfAbsent(name, value);
            }
        });
        return state.isEmpty() ? block : state.entrySet().stream()
                .map((Map.Entry<String, String> property) -> property.getKey() + "=" + property.getValue())
                .collect(Collectors.joining(",", block + "[", "]"));
    }

    private boolean accepts(String block, String name, String value) {
        for (NativeBlockProperty property : properties.getOrDefault(block, List.of())) {
            if (property.name().equals(name)) {
                return property.allowedValues().stream().anyMatch((Object allowed) -> String.valueOf(allowed).equals(value));
            }
        }
        return false;
    }

    /**
     * @param block what was looked for, without properties
     * @param state what the version has for it; null when it has nothing
     * @param exact whether that is the block itself
     */
    public record Match(String block, String state, boolean exact) {
    }
}
