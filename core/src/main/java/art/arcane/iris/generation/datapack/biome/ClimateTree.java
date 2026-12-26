package art.arcane.iris.generation.datapack.biome;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.ToIntFunction;

/**
 * Finds the biome with the nearest climate. The tree is built as the game builds its own, because of two equally near
 * biomes it returns the one that comes first in it.
 */
final class ClimateTree {
    private static final int CHILDREN = 19;
    private static final int DIMENSIONS = ClimatePoint.DIMENSIONS;
    static final int NONE = -1;
    /** Stands for the biome that the dimension itself has at a climate. */
    static final int OWN = -2;

    private final int[] min;
    private final int[] max;
    // The children of a node lie next to each other. A leaf has none.
    private final int[] firstChild;
    private final int[] lastChild;
    private final int[] biomes;

    ClimateTree(List<ClimatePoint> points, ToIntFunction<String> biomeIndex) {
        if (points.isEmpty()) {
            throw new IllegalArgumentException("a list of biomes is empty");
        }
        List<Node> leaves = new ArrayList<>();
        for (ClimatePoint point : points) {
            Span[] spans = new Span[DIMENSIONS];
            for (int i = 0; i < DIMENSIONS; i++) {
                spans[i] = point.dimension(i);
            }
            leaves.add(new Node(spans, List.of(), biomeIndex.applyAsInt(point.biome())));
        }
        List<Node> nodes = new ArrayList<>();
        nodes.add(build(leaves));
        firstChild = new int[points.size() * 2];
        lastChild = new int[points.size() * 2];
        for (int i = 0; i < nodes.size(); i++) {
            firstChild[i] = nodes.size();
            nodes.addAll(nodes.get(i).children);
            lastChild[i] = nodes.size();
        }
        min = new int[nodes.size() * DIMENSIONS];
        max = new int[nodes.size() * DIMENSIONS];
        biomes = new int[nodes.size()];
        for (int i = 0; i < nodes.size(); i++) {
            Node node = nodes.get(i);
            biomes[i] = node.biome;
            for (int d = 0; d < DIMENSIONS; d++) {
                min[i * DIMENSIONS + d] = node.spans[d].min();
                max[i * DIMENSIONS + d] = node.spans[d].max();
            }
        }
    }

    private record Node(Span[] spans, List<Node> children, int biome) {
        static Node of(List<Node> children) {
            Span[] spans = children.getFirst().spans.clone();
            for (Node child : children) {
                for (int d = 0; d < DIMENSIONS; d++) {
                    spans[d] = new Span(Math.min(spans[d].min(), child.spans[d].min()), Math.max(spans[d].max(), child.spans[d].max()));
                }
            }
            return new Node(spans, List.copyOf(children), NONE);
        }

        int center(int dimension) {
            return (spans[dimension].min() + spans[dimension].max()) / 2;
        }

        int magnitude() {
            int sum = 0;
            for (int d = 0; d < DIMENSIONS; d++) {
                sum += Math.abs(center(d));
            }
            return sum;
        }

        int size() {
            int sum = 0;
            for (Span span : spans) {
                sum += span.max() - span.min();
            }
            return sum;
        }
    }

    private static Node build(List<Node> children) {
        if (children.size() == 1) {
            return children.getFirst();
        }
        if (children.size() <= CHILDREN) {
            children.sort(Comparator.comparingInt(Node::magnitude));
            return Node.of(children);
        }
        long best = Long.MAX_VALUE;
        int dimension = 0;
        List<Node> buckets = List.of();
        for (int d = 0; d < DIMENSIONS; d++) {
            sort(children, d, false);
            List<Node> candidate = buckets(children);
            long cost = 0L;
            for (Node bucket : candidate) {
                cost += bucket.size();
            }
            if (best > cost) {
                best = cost;
                dimension = d;
                buckets = candidate;
            }
        }
        sort(buckets, dimension, true);
        List<Node> built = new ArrayList<>();
        for (Node bucket : buckets) {
            built.add(build(new ArrayList<>(bucket.children)));
        }
        return Node.of(built);
    }

    private static void sort(List<Node> nodes, int dimension, boolean absolute) {
        Comparator<Node> order = null;
        for (int i = 0; i < DIMENSIONS; i++) {
            int d = (dimension + i) % DIMENSIONS;
            Comparator<Node> next = Comparator.comparingInt(node -> absolute ? Math.abs(node.center(d)) : node.center(d));
            order = order == null ? next : order.thenComparing(next);
        }
        nodes.sort(order);
    }

    private static List<Node> buckets(List<Node> nodes) {
        int size = CHILDREN;
        while ((long) size * CHILDREN < nodes.size()) {
            size *= CHILDREN;
        }
        List<Node> buckets = new ArrayList<>();
        for (int from = 0; from < nodes.size(); from += size) {
            buckets.add(Node.of(nodes.subList(from, Math.min(from + size, nodes.size()))));
        }
        return buckets;
    }

    /**
     * The leaf nearest to a climate. Of equally near ones it is {@code suggested}, and otherwise the first.
     *
     * @param suggested the leaf found last, or {@link #NONE}
     */
    int find(long[] climate, int suggested) {
        Search search = new Search(climate, suggested, suggested == NONE ? Long.MAX_VALUE : distance(suggested, climate, Long.MAX_VALUE));
        if (firstChild[0] == lastChild[0]) {
            return 0;
        }
        search(0, search);
        return search.leaf;
    }

    int biome(int leaf) {
        return biomes[leaf];
    }

    /** Whether another biome is as near to a climate as the leaf that was found for it, so that the last search decides. */
    boolean isTied(long[] climate, int leaf) {
        return isTied(0, climate, leaf, distance(leaf, climate, Long.MAX_VALUE));
    }

    private boolean isTied(int node, long[] climate, int leaf, long nearest) {
        for (int child = firstChild[node]; child < lastChild[node]; child++) {
            long distance = distance(child, climate, nearest + 1L);
            if (distance <= nearest && (firstChild[child] == lastChild[child]
                    ? distance == nearest && biomes[child] != biomes[leaf] : isTied(child, climate, leaf, nearest))) {
                return true;
            }
        }
        return false;
    }

    private static final class Search {
        private final long[] climate;
        private int leaf;
        private long distance;

        private Search(long[] climate, int leaf, long distance) {
            this.climate = climate;
            this.leaf = leaf;
            this.distance = distance;
        }
    }

    private void search(int node, Search search) {
        for (int child = firstChild[node]; child < lastChild[node]; child++) {
            long distance = distance(child, search.climate, search.distance);
            if (distance < search.distance) {
                if (firstChild[child] == lastChild[child]) {
                    search.leaf = child;
                    search.distance = distance;
                } else {
                    search(child, search);
                }
            }
        }
    }

    // Gives up as soon as it is not below the limit.
    private long distance(int node, long[] climate, long limit) {
        long sum = 0L;
        int index = node * DIMENSIONS;
        for (int d = 0; d < DIMENSIONS && sum < limit; d++) {
            long value = climate[d];
            // The end of a range is outside of it.
            long above = value - max[index + d] + 1L;
            long away = above > 0L ? above : Math.max(min[index + d] - value, 0L);
            sum += away * away;
        }
        return sum;
    }
}
