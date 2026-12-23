package art.arcane.iris.probe.cave;

import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Collections;
import java.util.Deque;
import java.util.Map;
import java.util.Set;
import java.util.SortedMap;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Function;

/** Every cave biome a pack names, with the places that name it. */
public record CaveReferences(SortedMap<String, SortedSet<String>> biomes) {
    /**
     * {@code roots} and {@code direct} map a source to the biomes it names. Children are followed below the roots only,
     * since a room or a shape paints with the biome it names and never picks one of its children.
     */
    public static CaveReferences collect(Map<String, ? extends Collection<String>> roots, Map<String, ? extends Collection<String>> direct,
                                         Function<String, Collection<String>> children) {
        SortedMap<String, SortedSet<String>> biomes = new TreeMap<>();
        Deque<String> pending = new ArrayDeque<>();
        roots.forEach((String source, Collection<String> keys) -> {
            for (String key : keys) {
                if (refer(biomes, source, key)) {
                    pending.add(key);
                }
            }
        });
        Set<String> followed = new TreeSet<>(pending);
        while (!pending.isEmpty()) {
            String parent = pending.removeFirst();
            for (String child : children.apply(parent)) {
                if (refer(biomes, "child of " + parent, child) && followed.add(child)) {
                    pending.add(child);
                }
            }
        }
        direct.forEach((String source, Collection<String> keys) -> keys.forEach((String key) -> refer(biomes, source, key)));
        return new CaveReferences(Collections.unmodifiableSortedMap(biomes));
    }

    public SortedMap<String, SortedSet<String>> missing(Set<String> appearing) {
        SortedMap<String, SortedSet<String>> missing = new TreeMap<>(biomes);
        missing.keySet().removeAll(appearing);
        return missing;
    }

    /** Shapes that none of the {@code live} hosts lists, each with the hosts that list it but never carve. */
    public static SortedMap<String, SortedSet<String>> unusedShapes(Collection<String> shapes, Map<String, ? extends Collection<String>> hosts,
                                                                    Set<String> live) {
        SortedMap<String, SortedSet<String>> unused = new TreeMap<>();
        for (String shape : shapes) {
            SortedSet<String> binders = new TreeSet<>();
            hosts.forEach((String host, Collection<String> caves) -> {
                if (caves.contains(shape)) {
                    binders.add(host);
                }
            });
            if (Collections.disjoint(binders, live)) {
                unused.put(shape, binders);
            }
        }
        return unused;
    }

    private static boolean refer(SortedMap<String, SortedSet<String>> biomes, String source, String key) {
        if (key == null || key.isBlank()) {
            return false;
        }
        biomes.computeIfAbsent(key, (String ignored) -> new TreeSet<>()).add(source);
        return true;
    }
}
