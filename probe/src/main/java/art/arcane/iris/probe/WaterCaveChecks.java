package art.arcane.iris.probe;

import art.arcane.iris.generation.hydrology.underground.WaterCave;
import art.arcane.iris.generation.hydrology.underground.WaterCaveShape;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/** Compares one planned water cave with the blocks that were generated for it. */
final class WaterCaveChecks {
    private static final int[][] SIDES = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
    private static final int MOST_FLOWED = 200_000;
    private static final int MOST_WALKED = 60_000;
    private static final int COVERED = 68;
    /** Share of the water that may lie in small pockets of the walls, which nobody can see. */
    private static final double SEALED_IN_ROCK = 0.01D;

    private final BlockVolume volume;
    private final WaterCave cave;
    private final WaterCaveShape shape;
    private final Map<String, Integer> notWater = new TreeMap<>();
    private final Map<String, Integer> notOpen = new TreeMap<>();
    private final List<String> flows = new ArrayList<>();
    private final Set<Long> still = new HashSet<>();
    /** Still water of rivers, pools and the sea right beside or above an open block of the cave. */
    private final Set<Long> waiting = new HashSet<>();
    private final int stillKind;
    private long wet;
    private long dry;
    private long sky;
    private final Set<Long> escaped = new HashSet<>();

    WaterCaveChecks(BlockVolume volume, WaterCave cave, boolean lavaSea) {
        this.volume = volume;
        this.cave = cave;
        this.shape = new WaterCaveShape(cave);
        this.stillKind = lavaSea ? BlockVolume.LAVA : BlockVolume.WATER;
        compare();
    }

    /**
     * @param escaped open blocks that water would run into
     * @param cutOff  water without a way through water to the mouth
     * @param sky     columns past the covered length with nothing over them
     * @param boat    share of the main passage a boat can reach from the mouth
     * @param walked  floor blocks a player can walk to from the landing, water excluded
     * @param away    how far from the landing that leads
     * @param tunnel  none, whole, or where on the dry way on the walk ends short of the caves
     */
    record Result(long wet, long dry, int notWater, int notOpen, long escaped, long cutOff, long sky, double boat, int walked, int away, String tunnel, String details) {
        long failures() {
            return escaped + (cutOff > SEALED_IN_ROCK * wet ? cutOff : 0L);
        }
    }

    Result result() {
        flow();
        long cut = cutOff();
        double boat = boat();
        Walk walk = walk();
        return new Result(wet, dry, sum(notWater), sum(notOpen), escaped.size(), cut, sky, boat, walk.blocks().size(), walk.away(), tunnel(walk),
                "notWater " + notWater + " notOpen " + notOpen + " flows " + flows);
    }

    private static int sum(Map<String, Integer> counts) {
        return counts.values().stream().mapToInt(Integer::intValue).sum();
    }

    private void compare() {
        int[] bounds = cave.bounds();
        Set<Long> late = lateColumns();
        for (int chunkZ = bounds[1] >> 4; chunkZ <= bounds[3] >> 4; chunkZ++) {
            for (int chunkX = bounds[0] >> 4; chunkX <= bounds[2] >> 4; chunkX++) {
                WaterCaveShape near = shape.scoped(chunkX << 4, chunkZ << 4, (chunkX << 4) + 15, (chunkZ << 4) + 15);
                if (near.empty() || !volume.known(chunkX << 4, chunkZ << 4)) {
                    continue;
                }
                for (int z = chunkZ << 4; z < (chunkZ << 4) + 16; z++) {
                    for (int x = chunkX << 4; x < (chunkX << 4) + 16; x++) {
                        int[] range = near.range(x, z);
                        if (range != null) {
                            column(near, x, z, range, late.contains(BlockVolume.key(x, z)));
                        }
                    }
                }
            }
        }
    }

    private void column(WaterCaveShape near, int x, int z, int[] range, boolean covered) {
        int top = -1;
        for (int y = Math.max(1, range[0]); y <= Math.min(volume.height() - 1, range[1]); y++) {
            if (!near.inside(x, y, z)) {
                continue;
            }
            top = y;
            int kind = volume.kind(x, y, z);
            if (y <= cave.level()) {
                wet++;
                if (kind == stillKind) {
                    still.add(cell(x, y, z));
                } else {
                    notWater.merge(volume.name(x, y, z), 1, Integer::sum);
                }
                continue;
            }
            dry++;
            if (kind == BlockVolume.OPEN) {
                besideStill(x, y + 1, z);
                for (int[] side : SIDES) {
                    besideStill(x + side[0], y, z + side[1]);
                }
            } else if (kind != BlockVolume.THIN) {
                notOpen.merge(volume.name(x, y, z), 1, Integer::sum);
            }
        }
        if (covered && top >= 0) {
            int y = top;
            while (y < volume.height() && !volume.solid(x, y, z)) {
                y++;
            }
            sky += y == volume.height() ? 1L : 0L;
        }
    }

    private void besideStill(int x, int y, int z) {
        if (volume.kind(x, y, z) == stillKind) {
            waiting.add(cell(x, y, z));
        }
    }

    private boolean fluid(int x, int y, int z) {
        return volume.kind(x, y, z) == stillKind;
    }

    private Set<Long> lateColumns() {
        Set<Long> late = new HashSet<>();
        for (WaterCave.Arm arm : cave.arms()) {
            float along = 0f;
            for (int point = 1; point < arm.xs().length; point++) {
                along += (float) Math.hypot(arm.xs()[point] - arm.xs()[point - 1], arm.zs()[point] - arm.zs()[point - 1]);
                if (along >= COVERED) {
                    for (int dz = -4; dz <= 4; dz++) {
                        for (int dx = -4; dx <= 4; dx++) {
                            late.add(BlockVolume.key((int) Math.floor(arm.xs()[point]) + dx, (int) Math.floor(arm.zs()[point]) + dz));
                        }
                    }
                }
            }
        }
        return late;
    }

    /** Lets the water run the way the game does: down first, sideways from still water and where it lands on rock. */
    private void flow() {
        Map<Long, Integer> amounts = new HashMap<>();
        ArrayDeque<Long> frontier = new ArrayDeque<>();
        for (Set<Long> source : List.of(still, waiting)) {
            for (long cell : source) {
                if (amounts.put(cell, 9) == null) {
                    frontier.add(cell);
                }
            }
        }
        while (!frontier.isEmpty() && escaped.size() < MOST_FLOWED) {
            long cell = frontier.poll();
            int amount = amounts.get(cell);
            int x = x(cell);
            int y = y(cell);
            int z = z(cell);
            if (volume.open(x, y - 1, z) && !amounts.containsKey(cell(x, y - 1, z))) {
                run(amounts, frontier, x, y - 1, z, 8);
                continue;
            }
            boolean hole = volume.open(x, y - 1, z) || fluid(x, y - 1, z);
            if (amount == 9 || !hole && amount > 1) {
                for (int[] side : SIDES) {
                    if (volume.open(x + side[0], y, z + side[1]) && amounts.getOrDefault(cell(x + side[0], y, z + side[1]), 0) < Math.min(8, amount) - 1) {
                        run(amounts, frontier, x + side[0], y, z + side[1], Math.min(8, amount) - 1);
                    }
                }
            }
        }
    }

    private void run(Map<Long, Integer> amounts, ArrayDeque<Long> frontier, int x, int y, int z, int amount) {
        long cell = cell(x, y, z);
        amounts.put(cell, amount);
        frontier.add(cell);
        if (escaped.add(cell) && flows.size() < 8) {
            flows.add(x + "," + y + "," + z + (shape.inside(x, y, z) ? "" : " outside"));
        }
    }

    private long cutOff() {
        WaterCave.Arm main = cave.main();
        int startX = (int) Math.floor(main.xs()[main.mouth()]);
        int startZ = (int) Math.floor(main.zs()[main.mouth()]);
        int startY = cave.level();
        ArrayDeque<Long> frontier = new ArrayDeque<>();
        Set<Long> reached = new HashSet<>();
        for (int dz = -2; dz <= 2; dz++) {
            for (int dx = -2; dx <= 2; dx++) {
                if (fluid(startX + dx, startY, startZ + dz) && reached.add(cell(startX + dx, startY, startZ + dz))) {
                    frontier.add(cell(startX + dx, startY, startZ + dz));
                }
            }
        }
        while (!frontier.isEmpty()) {
            long cell = frontier.poll();
            for (int[] step : new int[][]{{0, -1, 0}, {0, 1, 0}, {1, 0, 0}, {-1, 0, 0}, {0, 0, 1}, {0, 0, -1}}) {
                int x = x(cell) + step[0];
                int y = y(cell) + step[1];
                int z = z(cell) + step[2];
                long next = cell(x, y, z);
                if (still.contains(next) && reached.add(next)) {
                    frontier.add(next);
                }
            }
        }
        return still.stream().filter(cell -> !reached.contains(cell)).count();
    }

    /** Pushes a square of two by two blocks from the mouth along the water. */
    private double boat() {
        WaterCave.Arm main = cave.main();
        int level = cave.level();
        int startX = (int) Math.floor(main.xs()[main.mouth()]);
        int startZ = (int) Math.floor(main.zs()[main.mouth()]);
        ArrayDeque<int[]> frontier = new ArrayDeque<>();
        Set<Long> reached = new HashSet<>();
        for (int dz = -3; dz <= 3; dz++) {
            for (int dx = -3; dx <= 3; dx++) {
                if (floats(startX + dx, level, startZ + dz) && reached.add(BlockVolume.key(startX + dx, startZ + dz))) {
                    frontier.add(new int[]{startX + dx, startZ + dz});
                }
            }
        }
        int[] bounds = cave.bounds();
        while (!frontier.isEmpty()) {
            int[] at = frontier.poll();
            for (int[] side : SIDES) {
                int x = at[0] + side[0];
                int z = at[1] + side[1];
                if (x >= bounds[0] && x <= bounds[2] && z >= bounds[1] && z <= bounds[3] && floats(x, level, z) && reached.add(BlockVolume.key(x, z))) {
                    frontier.add(new int[]{x, z});
                }
            }
        }
        int wanted = 0;
        int farthest = 0;
        for (int point = main.mouth(); point <= main.last(); point++) {
            if (main.centre()[point] - main.floor()[point] >= level - 1f) {
                break;
            }
            wanted++;
            boolean here = false;
            for (int dz = -4; dz <= 4 && !here; dz++) {
                for (int dx = -4; dx <= 4 && !here; dx++) {
                    here = reached.contains(BlockVolume.key((int) Math.floor(main.xs()[point]) + dx, (int) Math.floor(main.zs()[point]) + dz));
                }
            }
            farthest = here ? wanted : farthest;
        }
        return wanted == 0 ? 0D : (double) farthest / wanted;
    }

    private boolean floats(int x, int y, int z) {
        for (int dz = 0; dz <= 1; dz++) {
            for (int dx = 0; dx <= 1; dx++) {
                if (!fluid(x + dx, y, z + dz) || !volume.open(x + dx, y + 1, z + dz)) {
                    return false;
                }
            }
        }
        return true;
    }

    private record Walk(Set<Long> blocks, int away) {
        boolean passes(int x, int y, int z) {
            for (int dy = -3; dy <= 3; dy++) {
                for (int dz = -2; dz <= 2; dz++) {
                    for (int dx = -2; dx <= 2; dx++) {
                        if (blocks.contains(cell(x + dx, y + dy, z + dz))) {
                            return true;
                        }
                    }
                }
            }
            return false;
        }
    }

    private String tunnel(Walk walk) {
        WaterCave.Tunnel way = cave.tunnel();
        if (way == null) {
            return "none";
        }
        for (int station = 0; station < way.xs().length - 1; station++) {
            int x = (int) Math.floor(way.xs()[station]);
            int y = Math.round(way.floor()[station]);
            int z = (int) Math.floor(way.zs()[station]);
            if (!walk.passes(x, y, z)) {
                return "ends at " + x + "," + y + "," + z + " (" + station + " of " + (way.xs().length - 2) + ")";
            }
        }
        return "whole";
    }

    /** Walks on dry floor from the landing, one block up or three down at a time. */
    private Walk walk() {
        WaterCave.Arm main = cave.main();
        int startX = (int) Math.floor(main.xs()[main.last()]);
        int startZ = (int) Math.floor(main.zs()[main.last()]);
        int startY = Math.round(main.centre()[main.last()] - main.floor()[main.last()]) + 1;
        ArrayDeque<int[]> frontier = new ArrayDeque<>();
        Set<Long> seen = new HashSet<>();
        for (int dy = -3; dy <= 3; dy++) {
            for (int dz = -4; dz <= 4; dz++) {
                for (int dx = -4; dx <= 4; dx++) {
                    if (stands(startX + dx, startY + dy, startZ + dz) && seen.add(cell(startX + dx, startY + dy, startZ + dz))) {
                        frontier.add(new int[]{startX + dx, startY + dy, startZ + dz});
                    }
                }
            }
        }
        double away = 0D;
        while (!frontier.isEmpty() && seen.size() < MOST_WALKED) {
            int[] at = frontier.poll();
            away = Math.max(away, Math.hypot(at[0] - startX, at[2] - startZ));
            for (int[] side : SIDES) {
                for (int dy = 1; dy >= -3; dy--) {
                    int x = at[0] + side[0];
                    int y = at[1] + dy;
                    int z = at[2] + side[1];
                    if (stands(x, y, z)) {
                        if (seen.add(cell(x, y, z))) {
                            frontier.add(new int[]{x, y, z});
                        }
                        break;
                    }
                }
            }
        }
        return new Walk(seen, (int) away);
    }

    private boolean stands(int x, int y, int z) {
        return free(x, y, z) && free(x, y + 1, z) && volume.solid(x, y - 1, z);
    }

    private boolean free(int x, int y, int z) {
        int kind = volume.kind(x, y, z);
        return kind == BlockVolume.OPEN || kind == BlockVolume.THIN;
    }

    private static long cell(int x, int y, int z) {
        return (x + 0x200000L) << 42 | (z + 0x200000L) << 20 | (y + 0x1000L);
    }

    private static int x(long cell) {
        return (int) ((cell >>> 42) - 0x200000L);
    }

    private static int z(long cell) {
        return (int) (((cell >>> 20) & 0x3FFFFFL) - 0x200000L);
    }

    private static int y(long cell) {
        return (int) ((cell & 0xFFFFFL) - 0x1000L);
    }
}
