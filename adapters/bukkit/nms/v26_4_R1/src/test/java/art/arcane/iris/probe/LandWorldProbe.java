package art.arcane.iris.probe;

import art.arcane.iris.generation.land.LandPlan;
import art.arcane.iris.probe.LandWorld.Area;
import art.arcane.iris.probe.LandWorldStep.Side;
import art.arcane.volmlib.nativelib.terrain.NativePlacementFailures;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/** Pictures of the sample pack with the land of some datapacks, the steps at its border, or what its chunks cost with and without that land. */
public final class LandWorldProbe {
    private static final int SIDE = 9;
    private static final int PLACES = 2;

    private LandWorldProbe() {
    }

    /** @param arguments pictures, or pictures and the names of the places with commas between them, lands, rivers, steps, memory, generator or time, the seed, the folder for pictures, then datapacks, the lowest first */
    public static void main(String[] arguments) throws Exception {
        long seed = Long.parseLong(arguments[1]);
        Path folder = Path.of(arguments[2]);
        List<Path> packs = List.of(arguments).subList(3, arguments.length).stream().map(Path::of).toList();
        HeadlessNativeBootstrap.initialize();
        NativePlacementFailures.register((failure, kind, id, x, z) -> System.out.println("failed " + kind + " " + id + " at " + x + " " + z + ": " + failure));
        try (PaperRegistryScope scope = PaperRegistryScope.open(); LandGame game = packs.isEmpty() ? LandGame.of(Map.of()) : LandGame.open(packs)) {
            switch (arguments[0]) {
                case "memory" -> new LandWorldCost(game, seed).memory();
                case "generator" -> new LandWorldCost(game, seed).generator();
                case "time" -> new LandWorldCost(game, seed).time();
                case "steps" -> steps(game, seed);
                case "lands" -> lands(game, seed, folder);
                case "rivers" -> {
                    try (LandWorld world = new LandWorld(game, LandWorld.MEETING, seed)) {
                        System.out.println("rivers of Iris by the distance to a land: " + new LandWorldPlaces(world).irisRivers(512));
                    }
                }
                default -> pictures(game, seed, folder, arguments[0].substring("pictures".length()));
            }
        }
        System.exit(0);
    }

    /** @param wanted names with commas between them, or nothing for all */
    private static void pictures(LandGame game, long seed, Path folder, String wanted) throws Exception {
        try (LandWorld world = new LandWorld(game, LandWorld.MEETING, seed)) {
            LandWorldPlaces places = new LandWorldPlaces(world);
            LandWorldPictures pictures = new LandWorldPictures(world, folder);
            pictures.plan(600, 10, List.of());
            List<Area> drawn = new ArrayList<>();
            for (String name : wanted.isEmpty() ? List.of("dry", "village", "coast", "iris-river", "land-river") : List.of(wanted.split(","))) {
                Area area;
                try {
                    area = switch (name) {
                        case "dry" -> places.dry(SIDE);
                        case "village" -> places.village(SIDE);
                        case "coast" -> places.coast(SIDE);
                        case "iris-river" -> places.irisRiver(SIDE);
                        default -> places.landRiver(SIDE);
                    };
                } catch (AssertionError none) {
                    System.out.println(name + ": " + none.getMessage());
                    continue;
                }
                System.out.println(name + " " + area);
                world.decorate(area);
                draw(pictures, name, area);
                world.forget();
                drawn.add(area);
            }
            pictures.plan(600, 10, drawn);
        }
    }

    /** The steps between the grounds of both lands at some dry places, and where the highest of them come from. */
    private static void lands(LandGame game, long seed, Path folder) throws Exception {
        try (LandWorld world = new LandWorld(game, LandWorld.SEVERAL, seed)) {
            LandWorldPlaces places = new LandWorldPlaces(world);
            LandWorldPictures pictures = new LandWorldPictures(world, folder);
            for (String first : new String[]{"minecraft:overworld", null}) {
                String name = first == null ? "nether" : "lands";
                Area area = places.between(SIDE, first, "minecraft:the_nether");
                world.make(area);
                System.out.println(name + " " + area + " bare");
                print(world, LandWorldStep.of(world, area));
                world.decorate(area);
                draw(pictures, name, area);
                world.forget();
            }
        }
    }

    private static void draw(LandWorldPictures pictures, String name, Area area) throws IOException {
        int middle = area.width() / 2;
        pictures.above(name, area);
        pictures.profile(name, area, true, area.minZ() + middle);
        pictures.profile(name, area, false, area.minX() + middle);
        pictures.beside(name, new Area(area.chunkX() + 2, area.chunkZ() + 2, SIDE - 4), 35D);
    }

    private static void steps(LandGame game, long seed) throws Exception {
        try (LandWorld world = new LandWorld(game, LandWorld.MEETING, seed)) {
            List<Area> places = new ArrayList<>();
            for (int place = 0; place < PLACES; place++) {
                Area area = new LandWorldPlaces(world).dry(SIDE, places);
                places.add(area);
                world.make(area);
                List<LandWorldStep> steps = LandWorldStep.of(world, area);
                System.out.println(area + " bare");
                print(world, steps);
                changes(world, area);
                System.out.println(area + " decorated");
                print(world, steps.stream().map(step -> step.now(world)).sorted(Comparator.comparingInt(LandWorldStep::height).reversed()).toList());
                world.forget();
            }
        }
    }

    private static void print(LandWorld world, List<LandWorldStep> steps) {
        for (int apart = 0; apart <= LandWorldStep.REACH; apart++) {
            int from = apart;
            List<LandWorldStep> all = steps.stream().filter(step -> step.apart() == from).toList();
            List<LandWorldStep> made = all.stream().filter(LandWorldStep::isMade).toList();
            System.out.printf("  %d from the border: %d pairs, %d above 3, %d above 6, at most %d; by the border itself %d above 3, %d above 6, at most %d%n", apart, all.size(),
                    count(all, 3), count(all, 6), all.isEmpty() ? 0 : all.getFirst().height(), count(made, 3), count(made, 6), made.isEmpty() ? 0 : made.getFirst().height());
        }
        steps.stream().filter(LandWorldStep::isMade).filter(step -> step.height() > 3).filter(new Apart()).limit(6).forEach(step -> {
            System.out.println("  " + step);
            System.out.println("    " + row(world, step));
        });
    }

    /** The columns before and after a step in its own direction, as natural, planned and block. */
    private static String row(LandWorld world, LandWorldStep step) {
        StringBuilder row = new StringBuilder(step.first().x() == step.second().x() ? "along Z:" : "along X:");
        for (int along = -6; along <= 7; along++) {
            Side side = Side.of(world, step.first().x() + along * (step.second().x() - step.first().x()), step.first().z() + along * (step.second().z() - step.first().z()));
            row.append(" %s%.0f/%.0f/%d".formatted(side.owner() == LandPlan.IRIS ? "I" : "L", side.natural(), side.planned(), side.ground()));
        }
        return row.toString();
    }

    /** Which stage of the server moved the ground after the engine. */
    private static void changes(LandWorld world, Area area) {
        for (int chunk = 0; chunk < area.side() * area.side(); chunk++) {
            int chunkX = area.chunkX() + chunk / area.side();
            int chunkZ = area.chunkZ() + chunk % area.side();
            Area around = new Area(chunkX - 1, chunkZ - 1, 3);
            int[] before = grounds(world, around);
            world.stages().placeStructures(chunkX, chunkZ);
            int[] built = grounds(world, around);
            world.stages().placeFeatures(chunkX, chunkZ);
            changes("structures " + world.stages().reaching(chunkX, chunkZ).stream().map(world.stages()::name).toList(), around, before, built);
            changes("features", around, built, grounds(world, around));
        }
    }

    private static void changes(String stage, Area around, int[] before, int[] after) {
        int changed = 0;
        int most = 0;
        for (int column = 0; column < before.length; column++) {
            changed += Math.abs(after[column] - before[column]) > 2 ? 1 : 0;
            most = Math.abs(after[column] - before[column]) > Math.abs(after[most] - before[most]) ? column : most;
        }
        if (changed > 0) {
            System.out.printf("  %s in chunk %d %d: %d columns by more than 2, %d %d from %d to %d%n", stage, around.chunkX() + 1, around.chunkZ() + 1, changed,
                    around.minX() + most / around.width(), around.minZ() + most % around.width(), before[most], after[most]);
        }
    }

    private static int[] grounds(LandWorld world, Area area) {
        int[] grounds = new int[area.width() * area.width()];
        for (int column = 0; column < grounds.length; column++) {
            grounds[column] = world.ground(area.minX() + column / area.width(), area.minZ() + column % area.width());
        }
        return grounds;
    }

    private static long count(List<LandWorldStep> steps, int height) {
        return steps.stream().filter(step -> step.height() > height).count();
    }

    /** Lets only steps through that are some blocks away from each other. */
    private static final class Apart implements Predicate<LandWorldStep> {
        private final List<LandWorldStep> kept = new ArrayList<>();

        @Override
        public boolean test(LandWorldStep step) {
            if (kept.stream().anyMatch(other -> Math.abs(other.first().x() - step.first().x()) + Math.abs(other.first().z() - step.first().z()) < 12)) {
                return false;
            }
            return kept.add(step);
        }
    }
}
