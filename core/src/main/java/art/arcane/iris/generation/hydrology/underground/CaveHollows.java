package art.arcane.iris.generation.hydrology.underground;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Finds the hollows of a cave that hold a fluid by themselves. The cave is filled layer by layer from below, and a hollow
 * is full in the last layer before it meets one that leaks away.
 */
final class CaveHollows {
    /** @param deepest a block on the lowest floor, @param level the highest surface it holds, @param widest its largest surface */
    record Hollow(int deepest, int level, int widest) {
    }

    /** Open blocks that hang together up to one layer. */
    private static final class Body {
        private Body joined;
        private int deepest;
        private int widest;
        private boolean leaks;

        private Body root() {
            Body root = this;
            while (root.joined != null) {
                root = root.joined;
            }
            if (joined != null) {
                joined = root;
            }
            return root;
        }
    }

    private final DeepCaves caves;
    private final int minArea;
    private final int[] queue;
    private final List<Hollow> found = new ArrayList<>();

    private CaveHollows(DeepCaves caves, int minArea) {
        this.caves = caves;
        this.minArea = minArea;
        this.queue = new int[caves.layer];
    }

    static List<Hollow> find(DeepCaves caves, int highest, int minArea) {
        CaveHollows hollows = new CaveHollows(caves, minArea);
        hollows.rise(highest);
        return hollows.found;
    }

    private void rise(int highest) {
        Body[] below = new Body[caves.layer];
        List<Body> under = List.of();
        for (int y = 1; y <= highest; y++) {
            Body[] here = new Body[caves.layer];
            List<Body> parts = new ArrayList<>();
            for (int column = 0; column < caves.layer; column++) {
                if (here[column] == null && caves.at(y * caves.layer + column) != DeepCaves.ROCK) {
                    parts.add(spread(y, column, here));
                }
            }
            for (int column = 0; column < caves.layer; column++) {
                if (here[column] != null && below[column] != null) {
                    Body lower = below[column].root();
                    Body upper = here[column].root();
                    if (lower != upper) {
                        lower.joined = upper;
                    }
                }
            }
            under = join(parts, under, y - 1);
            below = here;
        }
        for (Body body : under) {
            note(body, highest);
        }
    }

    private Body spread(int y, int start, Body[] here) {
        Body body = new Body();
        body.deepest = y * caves.layer + start;
        int size = 0;
        queue[size++] = start;
        here[start] = body;
        for (int next = 0; next < size; next++) {
            int index = y * caves.layer + queue[next];
            body.leaks |= caves.at(index) != DeepCaves.AIR;
            for (int side = 0; side < 4; side++) {
                int x = caves.x(index) + DeepCaves.DX[side];
                int z = caves.z(index) + DeepCaves.DZ[side];
                if (x < 0 || x >= caves.span || z < 0 || z >= caves.span) {
                    continue;
                }
                int beside = z * caves.span + x;
                if (here[beside] == null && caves.at(y * caves.layer + beside) != DeepCaves.ROCK) {
                    here[beside] = body;
                    queue[size++] = beside;
                }
            }
        }
        body.widest = size;
        return body;
    }

    /** What the parts of a new layer and the bodies under them make together. Bodies that leak from here on are noted as full. */
    private List<Body> join(List<Body> parts, List<Body> under, int level) {
        Map<Body, List<Body>> groups = new LinkedHashMap<>();
        for (Body part : parts) {
            groups.computeIfAbsent(part.root(), root -> new ArrayList<>()).add(part);
        }
        Map<Body, List<Body>> filled = new LinkedHashMap<>();
        for (Body body : under) {
            filled.computeIfAbsent(body.root(), root -> new ArrayList<>()).add(body);
        }
        List<Body> joined = new ArrayList<>(groups.size());
        for (Map.Entry<Body, List<Body>> group : groups.entrySet()) {
            Body root = group.getKey();
            List<Body> lower = filled.getOrDefault(root, List.of());
            boolean leaks = group.getValue().stream().anyMatch(part -> part.leaks) || lower.stream().anyMatch(body -> body.leaks);
            int area = group.getValue().stream().mapToInt(part -> part.widest).sum();
            if (leaks) {
                lower.forEach(body -> note(body, level));
            }
            int widest = area;
            int deepest = root.deepest;
            for (Body body : lower) {
                widest = Math.max(widest, body.widest);
                deepest = Math.min(deepest, body.deepest);
            }
            Body whole = new Body();
            whole.leaks = leaks;
            whole.widest = widest;
            whole.deepest = deepest;
            root.joined = whole;
            joined.add(whole);
        }
        return joined;
    }

    private void note(Body body, int level) {
        if (!body.leaks && body.widest >= minArea) {
            found.add(new Hollow(body.deepest, level, body.widest));
        }
    }
}
