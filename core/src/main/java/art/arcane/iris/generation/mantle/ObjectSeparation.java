/*
 * Iris is a World Generator for Minecraft Bukkit Servers
 * Copyright (c) 2022 Arcane Arts (Volmit Software)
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

package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.noise.IrisGeneratorStyle;
import art.arcane.iris.generation.runtime.PackRuntime;
import art.arcane.iris.structure.object.IrisObjectPlacement;
import art.arcane.volmlib.util.math.RNG;

import java.util.List;
import java.util.Optional;

/**
 * The chance and spacing of object placements, on the surface or in caves.
 *
 * <p>A separated placement rolls one candidate spot per chunk. The candidate stands only when no candidate of a lower rank,
 * among equally spaced rules, or one with a shorter radius, lies closer than the separation. Spots and ranks come from the seed, the chunk
 * and the objects alone, so every chunk agrees on them across chunk, biome and region borders, and objects never stand
 * closer than the separation, whatever order chunks generate in.
 */
final class ObjectSeparation {
    private static final int CHUNK_WIDTH_BLOCKS = 16;
    private static final int CHUNK_SHIFT = 4;
    private static final long TURN_SEED_SALT = 0x1F83D9ABFB41BD6BL;

    private final long seed;
    /** Seeds the density noise of every chunk alike. */
    private final RNG noise;
    private final PackRuntime runtime;
    private final ChunkPlacements chunkPlacements;

    ObjectSeparation(long seed, PackRuntime runtime, ChunkPlacements chunkPlacements) {
        this.seed = seed;
        this.noise = new RNG(seed);
        this.runtime = runtime;
        this.chunkPlacements = chunkPlacements;
    }

    /** The placements of a chunk, in placing order. */
    @FunctionalInterface
    interface ChunkPlacements {
        List<IrisObjectPlacement> at(int chunkX, int chunkZ);

        /** Whether a placement of the chunk may stand on this column of it. */
        default boolean allows(int chunkX, int chunkZ, IrisObjectPlacement placement, int x, int z) {
            return true;
        }
    }

    /** Where a chunk would place, in block coordinates, with the random that picks and places the object there. */
    record Candidate(int x, int z, long rank, RNG rng) {
        boolean isCloserThan(Candidate other, int blocks) {
            long dx = x - other.x;
            long dz = z - other.z;
            return dx * dx + dz * dz < (long) blocks * blocks;
        }
    }

    /** The chance to place at the block column: the placement's chance, multiplied by its chance noise when it has one. */
    double chanceAt(IrisObjectPlacement placement, double x, double z) {
        IrisGeneratorStyle style = placement.getChanceStyle();
        if (style == null) {
            return placement.getChance();
        }
        return placement.getChance() * style.create(seed, runtime).fitDouble(0D, 1D, x, z);
    }

    // Terrain checks and object writes consume random draws. Give each attempt its own
    // stream so a read-only location prediction can skip those draws entirely.
    record Roll(int count, int minX, int minZ, RNG rng, Candidate fixed) {
        /** Whether the object goes to the column of its candidate or nowhere. */
        boolean isFixed() {
            return fixed != null;
        }

        Candidate next() {
            if (fixed != null) {
                return fixed;
            }
            return new Candidate(minX + rng.nextInt(16), minZ + rng.nextInt(16), 0, new RNG(rng.nextLong()));
        }
    }

    /** @param turn how many placements of the chunk with the same objects rolled before this one, which would share its spots otherwise */
    Optional<Roll> roll(int chunkX, int chunkZ, IrisObjectPlacement placement, int turn) {
        if (placement.isSeparated()) {
            return keptCandidate(chunkX, chunkZ, placement).map(c -> new Roll(1, c.x(), c.z(), c.rng(), c));
        }
        int x = chunkX << CHUNK_SHIFT;
        int z = chunkZ << CHUNK_SHIFT;
        RNG rng = new RNG(chunkSeed(chunkX, chunkZ, placement.getPlace().hashCode() + (turn + 1L) * TURN_SEED_SALT));
        if (!rng.chance(chanceAt(placement, x + 8, z + 8))) {
            return Optional.empty();
        }
        return Optional.of(new Roll(placement.getDensity(noise, x, z, runtime), x, z, rng, null));
    }

    Optional<Candidate> keptCandidate(int chunkX, int chunkZ, IrisObjectPlacement placement) {
        int reach = placement.getSeparation();
        if (reach <= 0 || reach > IrisObjectPlacement.MAX_SEPARATION) {
            return Optional.empty();
        }
        if (candidateOf(chunkX, chunkZ, placement).isEmpty()) {
            return Optional.empty();
        }
        Winner winner = winnerAt(chunkX, chunkZ, placement);
        if (winner == null || winner.placement() != placement) {
            return Optional.empty();
        }
        Candidate own = winner.candidate();
        int minX = Math.floorDiv(own.x() - reach + 1, CHUNK_WIDTH_BLOCKS);
        int maxX = Math.floorDiv(own.x() + reach - 1, CHUNK_WIDTH_BLOCKS);
        int minZ = Math.floorDiv(own.z() - reach + 1, CHUNK_WIDTH_BLOCKS);
        int maxZ = Math.floorDiv(own.z() + reach - 1, CHUNK_WIDTH_BLOCKS);
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                if (x == chunkX && z == chunkZ || !spotAt(x, z, placement).isCloserThan(own, reach)) {
                    continue;
                }
                Winner other = winnerAt(x, z, placement);
                if (other != null && other.beats(winner)) {
                    return Optional.empty();
                }
            }
        }
        return Optional.of(own);
    }

    private record Winner(IrisObjectPlacement placement, Candidate candidate) {
        // A shorter radius always takes priority. The larger rule sees every conflict
        // inside the larger radius, so neither side needs a global pack scan.
        boolean beats(Winner other) {
            if (placement.getSeparation() != other.placement.getSeparation()) {
                return placement.getSeparation() < other.placement.getSeparation();
            }
            if (candidate.rank() != other.candidate.rank()) {
                return candidate.rank() < other.candidate.rank();
            }
            return candidate.x() < other.candidate.x()
                    || candidate.x() == other.candidate.x() && candidate.z() < other.candidate.z();
        }
    }

    // The strongest passing rule owns a shared spot. Declaration order breaks ties.
    private Winner winnerAt(int x, int z, IrisObjectPlacement placement) {
        Winner winner = null;
        for (IrisObjectPlacement other : chunkPlacements.at(x, z)) {
            if (!other.isSeparated() || other.getSeparation() > IrisObjectPlacement.MAX_SEPARATION
                    || !other.getPlace().equals(placement.getPlace())
                    || winner != null && other.getSeparation() <= winner.placement().getSeparation()) {
                continue;
            }
            Optional<Candidate> candidate = candidateOf(x, z, other);
            if (candidate.isPresent()) {
                winner = new Winner(other, candidate.get());
            }
        }
        return winner;
    }

    private Optional<Candidate> candidateOf(int chunkX, int chunkZ, IrisObjectPlacement placement) {
        Candidate spot = spotAt(chunkX, chunkZ, placement);
        RNG rng = spot.rng();
        if (!rng.chance(chanceAt(placement, spot.x(), spot.z())) || !chunkPlacements.allows(chunkX, chunkZ, placement, spot.x(), spot.z())) {
            return Optional.empty();
        }
        return Optional.of(new Candidate(spot.x(), spot.z(), rng.nextLong(), rng));
    }

    /** Where separated placements of these objects stand in the chunk when they pass, known without asking which ones it has. */
    private Candidate spotAt(int chunkX, int chunkZ, IrisObjectPlacement placement) {
        RNG rng = new RNG(chunkSeed(chunkX, chunkZ, placement.getPlace().hashCode()));
        int x = (chunkX << CHUNK_SHIFT) + rng.nextInt(CHUNK_WIDTH_BLOCKS);
        int z = (chunkZ << CHUNK_SHIFT) + rng.nextInt(CHUNK_WIDTH_BLOCKS);
        return new Candidate(x, z, 0, rng);
    }

    // Each input is mixed in after the previous one: XORing scaled coordinates gave chunk x,z and -x,-z the same seed
    // whenever both were odd.
    private long chunkSeed(int chunkX, int chunkZ, long salt) {
        return splitMix(splitMix(splitMix(seed + salt) + chunkX) + chunkZ);
    }

    private static long splitMix(long value) {
        long mixed = value + 0x9E3779B97F4A7C15L;
        mixed = (mixed ^ (mixed >>> 30)) * 0xBF58476D1CE4E5B9L;
        mixed = (mixed ^ (mixed >>> 27)) * 0x94D049BB133111EBL;
        return mixed ^ (mixed >>> 31);
    }
}
