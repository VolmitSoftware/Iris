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

import art.arcane.iris.generation.block.B;
import art.arcane.iris.generation.concurrent.MultiBurst;
import art.arcane.iris.generation.decoration.tree.TreeBlockMaterial;
import art.arcane.iris.generation.mantle.RecordedMantles;
import art.arcane.iris.generation.mantle.RecordedObjects;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.value.IrisPosition;
import art.arcane.iris.structure.layout.GroundWorks;
import art.arcane.iris.structure.layout.LayoutAttempt;
import art.arcane.iris.structure.layout.LayoutPlacer;
import art.arcane.iris.structure.layout.LayoutRefusal;
import art.arcane.iris.structure.layout.LayoutSite;
import art.arcane.iris.structure.layout.LoadedGround;
import art.arcane.iris.structure.layout.PackPieceCatalog;
import art.arcane.iris.structure.object.IObjectPlacer;
import art.arcane.iris.structure.object.IrisObjectPlacement;
import art.arcane.iris.structure.object.ObjectPlaceMode;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.math.RNG;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

/**
 * A structure worked out for one spot in a loaded world. Preparing it takes long and touches no world, so it belongs on
 * a worker thread; only {@link #write} has to run on the thread that owns the ground.
 */
public final class PreparedStructure {
    private static final Set<String> STALKS = Set.of("minecraft:bamboo", "minecraft:cactus", "minecraft:sugar_cane");

    private final IrisData data;
    private final IrisStructure structure;
    private final @Nullable LoadedGround ground;
    private final LayoutAttempt attempt;
    private final List<PlacedStructurePiece> pieces;
    private final IrisPosition position;
    private final long seed;
    private final RNG rng;
    private RecordedObjects inTheWay;

    private PreparedStructure(IrisData data, IrisStructure structure, @Nullable LoadedGround ground, @Nullable LayoutAttempt attempt,
                              List<PlacedStructurePiece> pieces, IrisPosition position, long seed, RNG rng) {
        this.data = data;
        this.structure = structure;
        this.ground = ground;
        this.attempt = attempt;
        this.pieces = pieces;
        this.position = position;
        this.seed = seed;
        this.rng = rng;
    }

    /**
     * Reads the ground up to {@link IrisStructure#getMaxSizeChunks()} chunks around the origin, on the threads that own it,
     * and works the structure out on a worker thread. Those chunks have to be loaded.
     *
     * @param origin where the structure starts; a surface layout takes its height from the ground instead
     * @param chunks loads the chunks farther out that an object in the way stands in
     */
    public static CompletableFuture<PreparedStructure> prepare(IrisData data, IrisStructure structure, IrisPosition origin,
                                                               IObjectPlacer world, int minY, int maxY, LoadedGround.ChunkThreads threads,
                                                               RecordedObjects.Chunks chunks) {
        CompletableFuture<LoadedGround> ground = structure.getLayout() == null ? CompletableFuture.completedFuture(null)
                : LoadedGround.read(world, world.getEngine(), data, origin.getX() >> 4, origin.getZ() >> 4, structure.getMaxSizeChunks(), minY, maxY, threads);
        return ground.thenApplyAsync(read -> prepare(data, structure, read, origin), MultiBurst.burst)
                .thenComposeAsync(prepared -> prepared.findObjects(world.getEngine(), chunks), MultiBurst.burst);
    }

    private CompletableFuture<PreparedStructure> findObjects(Engine engine, RecordedObjects.Chunks chunks) {
        if (refusal() != null) {
            return CompletableFuture.completedFuture(this);
        }
        if (ground != null) {
            ground.looseWood().cut(this::forEachCleared, ground);
        }
        if (engine == null) {
            return CompletableFuture.completedFuture(this);
        }
        inTheWay = new RecordedObjects(engine);
        try (RecordedMantles mantles = new RecordedMantles(engine)) {
            forEachCleared((x, z, from, to) -> inTheWay.touch(mantles, x, z, from, to));
        }
        return inTheWay.follow(chunks).thenApply(ignored -> this);
    }

    private void forEachCleared(GroundWorks.ClearedVisitor visitor) {
        if (attempt != null) {
            attempt.site().ground().forEachCleared(ground, visitor);
        }
        pieces.forEach(piece -> piece.forEachBlock((x, y, z) -> visitor.visit(x, z, y, y)));
    }

    private static PreparedStructure prepare(IrisData data, IrisStructure structure, @Nullable LoadedGround ground, IrisPosition origin) {
        long seed = (long) origin.getX() * 341873128712L + origin.getZ();
        RNG rng = new RNG(seed);
        if (structure.getLayout() == null) {
            List<PlacedStructurePiece> pieces = StructureAssembler.forData(data, structure, origin).assemble(rng).pieces();
            return new PreparedStructure(data, structure, ground, null, pieces, origin, seed, rng);
        }
        LayoutAttempt attempt = LayoutSite.plan(data, structure, new PackPieceCatalog(data), ground,
                origin.getX(), origin.getY(), origin.getZ(), seed, false);
        LayoutSite site = attempt.site();
        return site == null ? new PreparedStructure(data, structure, ground, attempt, List.of(), origin, seed, rng)
                : new PreparedStructure(data, structure, ground, attempt, site.pieces(), site.plan().known(), seed, rng);
    }

    /** Why the structure does not fit here, or null when it does. */
    public LayoutRefusal refusal() {
        return attempt == null ? null : attempt.refusal();
    }

    public List<PlacedStructurePiece> pieces() {
        return pieces;
    }

    /** Where a player is told the structure stands. */
    public IrisPosition position() {
        return position;
    }

    public void write(IObjectPlacer placer) {
        if (inTheWay != null) {
            inTheWay.remove(placer);
        }
        if (ground != null) {
            ground.looseWood().remove(placer);
        }
        forEachCleared((x, z, from, to) -> {
            removeStalk(placer, x, to, z, 1);
            removeStalk(placer, x, from, z, -1);
        });
        if (attempt != null) {
            LayoutPlacer.write(data, structure, attempt.site(), ground, placer, seed);
            return;
        }
        for (PlacedStructurePiece piece : pieces) {
            IrisObjectPlacement config = new IrisObjectPlacement();
            config.setMode(ObjectPlaceMode.STRUCTURE_PIECE);
            config.setRotation(piece.getRotation());
            config.getPlace().add(piece.getObject().getLoadKey());
            if (!structure.getEdit().isEmpty()) {
                config.setEdit(structure.getEdit());
            }
            piece.getObject().place(piece.getX(), piece.getY(), piece.getZ(), placer, config, rng, null, null, data);
        }
    }

    /** Generation does not record what stands on itself, so the rest of a stalk is taken out from where the structure cuts it. */
    private static void removeStalk(IObjectPlacer world, int x, int y, int z, int step) {
        if (isStalk(world.get(x, y, z))) {
            for (int next = y + step; isStalk(world.get(x, next, z)); next += step) {
                world.set(x, next, z, B.getAirState());
            }
        }
    }

    private static boolean isStalk(NativeBlockState state) {
        return state != null && !state.isAir() && STALKS.contains(TreeBlockMaterial.of(state).materialKey());
    }
}
