/*
 * Iris is a World Generator for Minecraft Servers
 * Copyright (c) 2026 Arcane Arts (Volmit Software)
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package art.arcane.iris.structure.placement;

import art.arcane.iris.generation.runtime.Engine;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.math.RNG;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Which structure of its list a placement starts in a chunk. A start takes one whose family has no start around it, on
 * whatever grid, or else the one whose family is farthest away. The starts choose in an order that the grids and the seed
 * decide, on the land as it is before rivers, so the answer is the same whoever asks first.
 */
final class StructureChoice {
    /** How many squares of its own grid a start looks around. */
    private static final int SQUARES = 2;
    private static final long CHOICE_SIGNATURE = 0x3C6EF372FE94F82BL;
    private static final long INSTEAD_SIGNATURE = 0xA54FF53A5F1D36F1L;

    private final Engine engine;
    private final long seed;
    /** By structure, for those that name their family themselves. */
    private final Map<String, String> families = new HashMap<>();
    private final Map<Long, Grid> grids = new HashMap<>();
    /** The wider a grid, the earlier its starts choose. */
    private final List<Grid> ordered;
    private final Cache<Place, Seat> seats = Caffeine.newBuilder().maximumSize(16_384).build();

    StructureChoice(Engine engine) {
        this.engine = engine;
        this.seed = engine.getSeedManager().getMantle();
        for (IrisStructurePlacement placement : IrisStructureLocator.placements(engine)) {
            if (!placement.hasIrisStructures()) {
                continue;
            }
            for (String key : placement.getStructures()) {
                IrisStructure structure = engine.getData().load(IrisStructure.class, key, false);
                if (structure != null && structure.getFamily() != null && !structure.getFamily().isBlank()) {
                    families.put(key, structure.getFamily().trim());
                }
            }
            grids.computeIfAbsent(StructurePlacementGrid.placementIdentity(placement), identity -> Grid.of(identity, placement))
                    .families().addAll(families(placement.getStructures()));
        }
        this.ordered = grids.values().stream().sorted(Comparator.comparingInt(Grid::spacing).reversed().thenComparingLong(Grid::identity)).toList();
    }

    /** The key of the structure the placement starts in the chunk: what its cell draws, or at the last spots of the cell what it takes instead. */
    String at(IrisStructurePlacement placement, int chunkX, int chunkZ) {
        int[] first = StructurePlacementGrid.firstSpot(placement, chunkX, chunkZ, seed);
        Grid grid = grid(placement);
        Seat seat = seat(grid, first[0], first[1]);
        boolean isFirst = first[0] == chunkX && first[1] == chunkZ;
        if (seat.placement == null || isFirst && !isSame(seat.placement, placement)) {
            // A river can bring another list than the starts around expect.
            return choose(placement.getStructures(), grid, first[0], first[1]);
        }
        String chosen = chosen(grid, first[0], first[1], seat);
        int turn = StructurePlacementGrid.turn(placement, chunkX, chunkZ, seed);
        if (turn == 0) {
            return chosen;
        }
        List<String> instead = instead(grid, first[0], first[1], seat, chosen);
        return instead.get(Math.min(turn, instead.size()) - 1);
    }

    /** The structure the cell of the chunk draws, the same for all its spots. */
    String ofCell(IrisStructurePlacement placement, int chunkX, int chunkZ) {
        int[] first = StructurePlacementGrid.firstSpot(placement, chunkX, chunkZ, seed);
        Grid grid = grid(placement);
        Seat seat = seat(grid, first[0], first[1]);
        return seat.placement == null ? at(placement, chunkX, chunkZ) : chosen(grid, first[0], first[1], seat);
    }

    /**
     * Whether the cell of the chunk may start the placement at another spot than its first. In another land it does so only
     * where that has the structure as well, and a cell that begins in the sea stays empty.
     */
    boolean isOpen(IrisStructurePlacement placement, int chunkX, int chunkZ) {
        IrisStructurePlacement ofCell = ofLand(placement, chunkX, chunkZ);
        return ofCell != null && (isSame(ofCell, placement) || placement.getStructures().contains(at(placement, chunkX, chunkZ)));
    }

    /** The placement of the grid that counts where the cell has its first spot, before rivers; null when none does. */
    IrisStructurePlacement ofLand(IrisStructurePlacement onGrid, int chunkX, int chunkZ) {
        int[] first = StructurePlacementGrid.firstSpot(onGrid, chunkX, chunkZ, seed);
        return seat(grid(onGrid), first[0], first[1]).placement;
    }

    private static boolean isSame(IrisStructurePlacement placement, IrisStructurePlacement other) {
        return placement == other || placement != null && placement.equals(other);
    }

    private Grid grid(IrisStructurePlacement placement) {
        long identity = StructurePlacementGrid.placementIdentity(placement);
        Grid known = grids.get(identity);
        return known == null ? Grid.of(identity, placement) : known;
    }

    /** The family a structure names, or else its folder. One that lies in no folder is a family of its own. */
    private String family(String key) {
        String named = families.get(key);
        if (named != null) {
            return named;
        }
        int end = key.lastIndexOf('/');
        return end < 0 ? key : key.substring(key.lastIndexOf('/', end - 1) + 1, end);
    }

    private Seat seat(Grid grid, int chunkX, int chunkZ) {
        return seats.get(new Place(grid.identity(), chunkX, chunkZ), place -> {
            IrisStructurePlacement placement = StructurePlacementScope.beforeRivers(engine, grid.identity(), chunkX, chunkZ);
            return new Seat(placement, placement == null ? Set.of() : families(placement.getStructures()));
        });
    }

    /** What the seat starts, which is not to be asked of an empty one. Finding it only asks starts that choose earlier. */
    private String chosen(Grid grid, int chunkX, int chunkZ, Seat seat) {
        String chosen = seat.chosen;
        if (chosen == null) {
            chosen = choose(seat.placement.getStructures(), grid, chunkX, chunkZ);
            seat.chosen = chosen;
        }
        return chosen;
    }

    /**
     * What the seat starts where the land has no place for the structure it draws: one of the same family first, then those
     * whose family is farthest away, if that is a square of the grid at least. The same again when there is nothing else.
     */
    private List<String> instead(Grid grid, int chunkX, int chunkZ, Seat seat, String chosen) {
        List<String> instead = seat.instead;
        if (instead == null) {
            KList<String> structures = seat.placement.getStructures();
            List<String> others = new ArrayList<>(new LinkedHashSet<>(structures));
            others.remove(chosen);
            Collections.shuffle(others, new RNG(choiceSeed(grid, chunkX, chunkZ) ^ INSTEAD_SIGNATURE));
            Nearest nearest = around(families(structures), grid, chunkX, chunkZ);
            Optional<String> alike = others.stream().filter(key -> family(key).equals(family(chosen))).findFirst();
            others.removeIf(key -> family(key).equals(family(chosen)) || nearest.distance(key) < squared(grid.spacing()));
            others.sort(nearest::compare);
            alike.ifPresent(others::addFirst);
            instead = others.isEmpty() ? List.of(chosen) : List.copyOf(others);
            seat.instead = instead;
        }
        return instead;
    }

    private long choiceSeed(Grid grid, int chunkX, int chunkZ) {
        return StructurePlacementGrid.placementPriority(grid.placement(), chunkX, chunkZ, seed) ^ CHOICE_SIGNATURE;
    }

    private String choose(KList<String> structures, Grid grid, int chunkX, int chunkZ) {
        Nearest nearest = nearest(families(structures), grid, chunkX, chunkZ);
        RNG rng = new RNG(choiceSeed(grid, chunkX, chunkZ));
        List<String> free = structures.stream().filter(key -> nearest.distance(key) == Long.MAX_VALUE).toList();
        if (!free.isEmpty()) {
            return free.get(rng.nextInt(free.size()));
        }
        return farthest(structures, nearest, rng);
    }

    private static String farthest(List<String> structures, Nearest nearest, RNG rng) {
        int first = rng.nextInt(structures.size());
        String farthest = structures.get(first);
        for (int next = 1; next < structures.size(); next++) {
            String key = structures.get((first + next) % structures.size());
            if (nearest.compare(key, farthest) < 0) {
                farthest = key;
            }
        }
        return farthest;
    }

    /** The starts around that choose earlier. */
    private Nearest nearest(Set<String> wanted, Grid grid, int chunkX, int chunkZ) {
        Nearest nearest = new Nearest();
        for (Grid other : ordered) {
            boolean isOwn = other.identity() == grid.identity();
            add(nearest, wanted, other, grid.reach(), chunkX, chunkZ, (x, z) -> !isOwn || isEarlier(grid, x, z, chunkX, chunkZ));
            if (isOwn) {
                break;
            }
        }
        return nearest;
    }

    /** All the starts around, with those that keep away from this one because they choose later. */
    private Nearest around(Set<String> wanted, Grid grid, int chunkX, int chunkZ) {
        Nearest around = new Nearest();
        for (Grid other : ordered) {
            boolean isOwn = other.identity() == grid.identity();
            add(around, wanted, other, Math.min(grid.reach(), other.reach()), chunkX, chunkZ, (x, z) -> !isOwn || x != chunkX || z != chunkZ);
        }
        return around;
    }

    private void add(Nearest nearest, Set<String> wanted, Grid other, int reach, int chunkX, int chunkZ, BiIntPredicate counts) {
        if (Collections.disjoint(other.families(), wanted)) {
            return;
        }
        StructurePlacementGrid.forEachFirstSpot(other.placement(), chunkX - reach, chunkZ - reach, chunkX + reach, chunkZ + reach, seed, (x, z) -> {
            long distance = squared(x - chunkX) + squared(z - chunkZ);
            Seat seat = distance <= squared(reach) && counts.test(x, z) ? seat(other, x, z) : null;
            if (seat != null && !Collections.disjoint(seat.families, wanted)) {
                nearest.add(chosen(other, x, z, seat), distance);
            }
        });
    }

    /**
     * Which of two starts of a grid chooses first. The world is cut into blocks as wide as a start looks, and every other
     * one takes its turn at once: they are out of each other's sight, so no start waits for a long row of others.
     */
    private boolean isEarlier(Grid grid, int x, int z, int thanX, int thanZ) {
        int turn = turn(grid, x, z);
        int thanTurn = turn(grid, thanX, thanZ);
        if (turn != thanTurn) {
            return turn < thanTurn;
        }
        int compared = Long.compareUnsigned(StructurePlacementGrid.placementPriority(grid.placement(), x, z, seed),
                StructurePlacementGrid.placementPriority(grid.placement(), thanX, thanZ, seed));
        return compared != 0 ? compared < 0 : x != thanX ? x < thanX : z < thanZ;
    }

    private static int turn(Grid grid, int x, int z) {
        int block = grid.reach() + 1;
        return (Math.floorDiv(x, block) & 1) * 2 + (Math.floorDiv(z, block) & 1);
    }

    private Set<String> families(KList<String> structures) {
        Set<String> found = new HashSet<>();
        for (String key : structures) {
            found.add(family(key));
        }
        return found;
    }

    private static long squared(long value) {
        return value * value;
    }

    @FunctionalInterface
    private interface BiIntPredicate {
        boolean test(int x, int z);
    }

    private record Place(long grid, int chunkX, int chunkZ) {
    }

    /** The first spot of a cell with the placement that counts there before rivers; null when nothing starts. */
    private static final class Seat {
        private final IrisStructurePlacement placement;
        private final Set<String> families;
        /** Null until it is found. */
        private volatile String chosen;
        private volatile List<String> instead;

        private Seat(IrisStructurePlacement placement, Set<String> families) {
            this.placement = placement;
            this.families = families;
        }
    }

    /**
     * @param placement one of the placements on the grid
     * @param spacing   about how many chunks lie between two starts
     * @param families  those of every list on the grid
     */
    private record Grid(long identity, IrisStructurePlacement placement, int spacing, Set<String> families) {
        private static Grid of(long identity, IrisStructurePlacement placement) {
            int spacing = switch (placement.getDistribution()) {
                case RANDOM_SPREAD -> placement.getSpacing();
                case DENSITY -> Math.clamp(Math.round(1 / Math.sqrt(placement.getDensity())), 1, 4_096);
                case CONCENTRIC_RINGS -> placement.getRingDistance();
            };
            return new Grid(identity, placement, Math.max(1, spacing), new HashSet<>());
        }

        private int reach() {
            return SQUARES * spacing;
        }
    }

    /** The squared distance in chunks to the nearest start of every family and of every structure. */
    private final class Nearest {
        private final Map<String, Long> ofFamilies = new HashMap<>();
        private final Map<String, Long> ofStructures = new HashMap<>();

        private void add(String key, long distance) {
            ofFamilies.merge(family(key), distance, Math::min);
            ofStructures.merge(key, distance, Math::min);
        }

        private long distance(String key) {
            return ofFamilies.getOrDefault(family(key), Long.MAX_VALUE);
        }

        /** The one farther away comes first. */
        private int compare(String key, String than) {
            int compared = Long.compare(distance(than), distance(key));
            return compared != 0 ? compared : Long.compare(ofStructures.getOrDefault(than, Long.MAX_VALUE), ofStructures.getOrDefault(key, Long.MAX_VALUE));
        }
    }
}
