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

package art.arcane.iris.structure.layout;

import art.arcane.iris.generation.block.VectorMap;
import art.arcane.iris.generation.concurrent.GenerationWait;
import art.arcane.iris.generation.geometry.IrisBlockVector;
import art.arcane.iris.generation.procedural.ProceduralInputs;
import art.arcane.iris.generation.procedural.ProceduralObjectCatalog;
import art.arcane.iris.generation.procedural.part.ProceduralObject;
import art.arcane.iris.generation.procedural.part.ProceduralParam;
import art.arcane.iris.generation.runtime.GenerationCounter;
import art.arcane.iris.generation.runtime.GenerationMeter;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.loading.ObjectResourceLoader;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.object.ObjectDetails;
import art.arcane.iris.structure.placement.IrisStructure;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The objects of a pack, measured on first use. A recipe is measured over its pooled variants, which are baked once per
 * pack anyway; one that takes the size of its plot counts with the largest it rolls.
 */
public final class PackPieceCatalog implements PieceCatalog {
    private final IrisData data;
    private final Map<String, CompletableFuture<PieceSize>> sizes = new ConcurrentHashMap<>();
    private final Map<String, List<PieceDoor>> doors = new ConcurrentHashMap<>();

    public PackPieceCatalog(IrisData data) {
        this.data = data;
    }

    @Override
    public PieceSize size(String key) {
        if (key == null || key.isBlank()) {
            return null;
        }
        return size(key, false);
    }

    private PieceSize size(String key, boolean ahead) {
        CompletableFuture<PieceSize> known = sizes.get(key);
        if (known == null) {
            CompletableFuture<PieceSize> claim = new CompletableFuture<>();
            known = sizes.putIfAbsent(key, claim);
            if (known == null) {
                // A bake may load other resources. Never hold a map lock while doing it.
                try {
                    if (GenerationCounter.ENABLED) GenerationCounter.PIECE_SIZE_MISSES.increment();
                    PieceSize measured = GenerationMeter.loading(() -> measure(key));
                    claim.complete(measured);
                    return measured;
                } catch (Throwable failure) {
                    sizes.remove(key, claim);
                    claim.completeExceptionally(failure);
                    throw failure;
                }
            }
        }
        if (GenerationCounter.ENABLED) GenerationCounter.PIECE_SIZE_HITS.increment();
        // Another planner already owns this piece. Only a layout that needs it now must wait.
        if (ahead) return null;
        if (!known.isDone()) {
            long started = GenerationCounter.ENABLED ? System.nanoTime() : 0L;
            GenerationWait.beforeJoin(known);
            if (GenerationCounter.ENABLED) {
                GenerationCounter.PIECE_SIZE_WAITS.increment();
                GenerationCounter.PIECE_SIZE_WAIT_NANOS.add(System.nanoTime() - started);
            }
        }
        try {
            return known.join();
        } catch (CompletionException failure) {
            if (failure.getCause() instanceof RuntimeException cause) throw cause;
            if (failure.getCause() instanceof Error cause) throw cause;
            throw failure;
        }
    }

    /** What is left to measure of a structure before all its objects are known; independent of each other. */
    public List<Runnable> unmeasured(IrisStructure structure) {
        return structure.requireLayout().planners().stream().flatMap(planner -> planner.pieces().stream())
                .flatMap(piece -> piece.getPlace().stream()).filter(key -> key != null && !key.isBlank() && !sizes.containsKey(key)).distinct()
                .<Runnable>map(key -> () -> size(key, true)).toList();
    }

    @Override
    public ParamRange param(String key, String name) {
        ProceduralObject recipe = recipe(key);
        if (recipe == null) {
            return null;
        }
        for (ProceduralParam param : recipe.params()) {
            if (param.name().equals(name) && param.value().params().isEmpty()) {
                return new ParamRange(param.value().lowest(), param.value().highest());
            }
        }
        return null;
    }

    @Override
    public List<PieceDoor> doors(String key) {
        List<PieceDoor> known = doors.get(key);
        if (known == null) {
            known = listed(key);
            doors.put(key, known);
        }
        return known;
    }

    @Override
    public PieceOutline outline(PlannedPiece piece, SiteObjects objects) {
        IrisObject object = objects.of(piece);
        if (object == null) {
            return PieceOutline.NONE;
        }
        PieceOutline outline = PieceOutline.of(PieceBaker.place(object, piece), piece.plot());
        PieceDoor door = PieceDoor.front(doors(piece.key()), 1 - piece.y());
        if (door != null) {
            PieceDoor way = door.turned(piece.front()).movedOut(1);
            outline.levelBefore(piece.x() + way.middleX(), piece.z() + way.middleZ(), way.side().stepX(), way.side().stepZ(), piece.plot());
        }
        return outline;
    }

    private List<PieceDoor> listed(String key) {
        PieceSize size = ProceduralObjectCatalog.isProceduralKey(key) ? null : size(key);
        IrisObjectDoors list = size == null || data.getDoorsLoader() == null ? null : data.getDoorsLoader().load(key, false);
        return list == null ? List.of() : list.getDoors().stream().map(door -> PieceDoor.of(door, size)).toList();
    }

    private ProceduralObject recipe(String key) {
        if (!ProceduralObjectCatalog.isProceduralKey(key) || data.getProceduralObjectLoader() == null) {
            return null;
        }
        String path = ProceduralObjectCatalog.definitionPath(key);
        return path.isEmpty() ? null : data.getProceduralObjectLoader().load(path, false);
    }

    private PieceSize measure(String key) {
        if (!ProceduralObjectCatalog.isProceduralKey(key)) {
            IrisObject object = data.load(IrisObject.class, key, false);
            return object == null || object.isCompatExcluded() || object.getBlocks().isEmpty() ? null
                    : new PieceSize(Math.max(1, object.getW()), Math.max(1, object.getD()), Math.max(1, object.getH()), 0);
        }
        List<IrisObject> variants = data.getObjectLoader() instanceof ObjectResourceLoader objects
                ? objects.procedural().placeable(key) : List.of();
        PieceSize measured = measure(variants);
        if (measured == null) {
            return null;
        }
        ParamRange width = param(key, ProceduralInputs.WIDTH);
        ParamRange depth = param(key, ProceduralInputs.DEPTH);
        return new PieceSize(width == null ? measured.width() : Math.max(measured.width(), (int) Math.ceil(width.max())),
                depth == null ? measured.depth() : Math.max(measured.depth(), (int) Math.ceil(depth.max())),
                measured.height(), measured.below());
    }

    /** The room every variant fits in, the same to both sides of the origin; null when nothing was baked. */
    private static PieceSize measure(List<IrisObject> variants) {
        int sideways = 0;
        int endways = 0;
        int highest = 0;
        int lowest = 0;
        boolean any = false;
        for (IrisObject variant : variants) {
            ObjectDetails details = variant.getDetails();
            IrisBlockVector origin = PieceBaker.origin(variant);
            if (!variant.getBlocks().isEmpty()) {
                VectorMap.Box blocks = variant.getBlocks().box();
                sideways = Math.max(sideways, Math.max(origin.getBlockX() - blocks.minX(), blocks.maxX() - origin.getBlockX()));
                endways = Math.max(endways, Math.max(origin.getBlockZ() - blocks.minZ(), blocks.maxZ() - origin.getBlockZ()));
                highest = Math.max(highest, blocks.maxY() - origin.getBlockY());
                lowest = Math.min(lowest, blocks.minY() - origin.getBlockY());
                any = true;
            }
            if (details != null) {
                for (IrisBlockVector cleared : details.cleared()) {
                    lowest = Math.min(lowest, cleared.getBlockY() - origin.getBlockY());
                }
            }
        }
        return any ? new PieceSize(2 * sideways + 1, 2 * endways + 1, highest + 1, -lowest) : null;
    }
}
