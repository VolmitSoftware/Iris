package art.arcane.iris.probe.cave.view;

import art.arcane.iris.probe.cave.CaveBlocks;
import art.arcane.iris.probe.cave.CaveVolume;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Random;
import java.util.function.IntPredicate;
import java.util.stream.IntStream;

/** Finds the places a person can stand with the longest views into a cave. */
final class CaveVantage {
    static final double EYE = 1.62D;
    private static final int STANDS = 6000;
    private static final int RAYS = 640;
    private static final int YAWS = 24;
    private static final double[] PITCHES = {-14D, 0D, 14D};
    private static final double FAR = 56D;
    private static final double NEAR = 2.5D;
    private static final int EDGE = 6;
    /** Worth of a ray that leaves the generated volume, where the picture would show nothing. */
    private static final double CUT_OFF = 0.1D;
    private static final double[][] DIRECTIONS = directions();

    /** A camera: its eye in volume blocks, and where it looks. Yaw follows the game: 0 is south and 90 is west. */
    record View(double x, double y, double z, double yaw, double pitch, double reach, double score) {
        double[] forward() {
            double turn = Math.toRadians(yaw);
            double tilt = Math.toRadians(pitch);
            return new double[]{-Math.sin(turn) * Math.cos(tilt), Math.sin(tilt), Math.cos(turn) * Math.cos(tilt)};
        }
    }

    private final CaveScene scene;
    private final IntPredicate target;

    /** @param target the cells that belong to the cave being drawn */
    CaveVantage(CaveScene scene, IntPredicate target) {
        this.scene = scene;
        this.target = target;
    }

    /** Up to {@code count} views, the best first and the others from elsewhere or facing another way. */
    List<View> choose(int count) {
        List<int[]> stands = stands();
        List<View> views = new ArrayList<>(IntStream.range(0, stands.size()).parallel()
                .mapToObj((int index) -> look(stands.get(index))).flatMap(List::stream).toList());
        views.sort(Comparator.comparingDouble(View::score).reversed());
        List<View> chosen = new ArrayList<>();
        for (double separation = 24D; separation >= 6D && chosen.size() < count; separation /= 2D) {
            for (View view : views) {
                double apart = separation;
                if (chosen.size() < count && chosen.stream().allMatch((View other) -> different(view, other, apart))) {
                    chosen.add(view);
                }
            }
        }
        return chosen;
    }

    private static boolean different(View view, View other, double separation) {
        double distance = Math.hypot(Math.hypot(view.x() - other.x(), view.z() - other.z()), view.y() - other.y());
        double turn = Math.abs(Math.floorMod(Math.round(view.yaw() - other.yaw()) + 180L, 360L) - 180L);
        return distance >= separation || distance >= separation / 3D && turn >= 120D;
    }

    private List<int[]> stands() {
        CaveVolume volume = scene.volume;
        List<int[]> stands = new ArrayList<>();
        for (int y = 1; y < scene.height - 2; y++) {
            for (int z = EDGE; z < scene.width - EDGE; z++) {
                for (int x = EDGE; x < scene.width - EDGE; x++) {
                    int feet = volume.index(x, y, z);
                    if (target.test(feet) && open(x, y, z) && scene.wall(x, y - 1, z) && open(x, y + 1, z) && open(x, y + 2, z)
                            && scene.looks[scene.cells[volume.index(x, y + 1, z)]].empty) {
                        stands.add(new int[]{x, y, z});
                    }
                }
            }
        }
        if (stands.size() <= STANDS) {
            return stands;
        }
        Random random = new Random(stands.size());
        return random.ints(STANDS, 0, stands.size()).mapToObj(stands::get).toList();
    }

    private boolean open(int x, int y, int z) {
        return scene.looks[scene.cells[scene.volume.index(x, y, z)]].block.kind().open();
    }

    private List<View> look(int[] stand) {
        double x = stand[0] + 0.5D;
        double y = stand[1] + EYE;
        double z = stand[2] + 0.5D;
        double[] distances = new double[RAYS];
        double[] worth = new double[RAYS];
        for (int ray = 0; ray < RAYS; ray++) {
            distances[ray] = sight(x, y, z, DIRECTIONS[ray], worth, ray);
        }
        View best = null;
        View behind = null;
        for (int turn = 0; turn < YAWS; turn++) {
            double yaw = turn * 360D / YAWS;
            for (double pitch : PITCHES) {
                View view = rate(new View(x, y, z, yaw, pitch, 0D, 0D), distances, worth);
                if (best == null || view.score() > best.score()) {
                    best = view;
                }
            }
        }
        double away = best.yaw() + 180D;
        for (double pitch : PITCHES) {
            View view = rate(new View(x, y, z, away % 360D, pitch, 0D, 0D), distances, worth);
            if (behind == null || view.score() > behind.score()) {
                behind = view;
            }
        }
        return List.of(best, behind);
    }

    private static View rate(View view, double[] distances, double[] worth) {
        double[] forward = view.forward();
        double sum = 0D;
        double weights = 0D;
        double reach = 0D;
        double near = 0D;
        double square = 0D;
        int rays = 0;
        for (int ray = 0; ray < RAYS; ray++) {
            double facing = DIRECTIONS[ray][0] * forward[0] + DIRECTIONS[ray][1] * forward[1] + DIRECTIONS[ray][2] * forward[2];
            if (facing < 0.72D) {
                continue;
            }
            // The middle of the picture counts most.
            double weight = (facing - 0.6D) * (facing - 0.6D);
            weights += weight;
            // Long views matter less and less, so one deep tunnel does not beat a wide room.
            sum += weight * Math.pow(distances[ray], 0.7D) * worth[ray];
            reach += weight * distances[ray];
            square += weight * distances[ray] * distances[ray];
            near += distances[ray] < NEAR || worth[ray] == CUT_OFF ? 1D : 0D;
            rays++;
        }
        double clear = 1D - near / rays;
        double mean = reach / weights;
        // Pillars and ledges in front of far walls make a picture; a bare bowl does not.
        double relief = 0.45D + Math.min(0.75D, Math.sqrt(Math.max(0D, square / weights - mean * mean)) / mean);
        return new View(view.x(), view.y(), view.z(), view.yaw(), view.pitch(), reach / weights,
                relief * sum / weights * clear * clear * (view.pitch() == 0D ? 1D : 0.94D));
    }

    /** Free distance along a ray. Its worth drops when it ends outside the target cave or leaves the volume. */
    private double sight(double ox, double oy, double oz, double[] direction, double[] worth, int ray) {
        double step = 0.5D;
        int last = -1;
        for (double distance = step; distance < FAR; distance += step) {
            int x = (int) Math.floor(ox + direction[0] * distance);
            int y = (int) Math.floor(oy + direction[1] * distance);
            int z = (int) Math.floor(oz + direction[2] * distance);
            if (!scene.volume.inside(x, y, z)) {
                worth[ray] = CUT_OFF;
                return distance;
            }
            int index = scene.volume.index(x, y, z);
            CaveScene.Look look = scene.looks[scene.cells[index]];
            if (look.block.kind() == CaveBlocks.Kind.SOLID || distance < NEAR && !look.empty) {
                worth[ray] = last < 0 || target.test(last) ? 1D : 0.35D;
                return distance;
            }
            last = index;
        }
        // Beyond the lamp, the picture is only dark.
        worth[ray] = 0.7D;
        return FAR;
    }

    private static double[][] directions() {
        double[][] directions = new double[RAYS][];
        double golden = Math.PI * (3D - Math.sqrt(5D));
        for (int ray = 0; ray < RAYS; ray++) {
            double y = 1D - 2D * (ray + 0.5D) / RAYS;
            double radius = Math.sqrt(1D - y * y);
            directions[ray] = new double[]{Math.cos(golden * ray) * radius, y, Math.sin(golden * ray) * radius};
        }
        return directions;
    }
}
