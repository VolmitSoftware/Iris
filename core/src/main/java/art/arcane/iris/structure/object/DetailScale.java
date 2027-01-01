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

package art.arcane.iris.structure.object;

import art.arcane.iris.generation.block.B;
import art.arcane.iris.generation.block.TileData;
import art.arcane.iris.generation.block.VectorMap;
import art.arcane.iris.generation.geometry.IrisBlockVector;
import art.arcane.iris.generation.procedural.BlockFace;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.math.Vector3i;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Carries what an object holds to its scaled copy. A block that holds something keeps its size, so its contents stay one. */
final class DetailScale {
    private static final IrisBlockVector NOWHERE = new IrisBlockVector(0, 0, 0);
    private static final IrisBlockVector ABOVE = new IrisBlockVector(0, 1, 0);

    private final double scale;
    private final IrisBlockVector sourceCenter;
    private final IrisBlockVector targetCenter;
    private final List<Held> held = new ArrayList<>();

    /** A block kept at its own size, and the direction of the block it rests on. */
    private record Held(IrisBlockVector source, IrisBlockVector toward, NativeBlockState block, TileData tile) {
    }

    DetailScale(double scale, IrisBlockVector sourceCenter, IrisBlockVector targetCenter) {
        this.scale = scale;
        this.sourceCenter = sourceCenter;
        this.targetCenter = targetCenter;
    }

    static DetailScale centered(double scale, Vector3i source, Vector3i target) {
        return new DetailScale(scale, new IrisBlockVector(source.getX(), source.getY(), source.getZ()),
                new IrisBlockVector(target.getX(), target.getY(), target.getZ()));
    }

    static DetailScale aroundOrigin(double scale) {
        return new DetailScale(scale, NOWHERE, NOWHERE);
    }

    void hold(IrisBlockVector source, IrisBlockVector support, NativeBlockState block, TileData tile) {
        held.add(new Held(source.clone(), support == null ? NOWHERE : new IrisBlockVector(support.getX() - source.getX(),
                support.getY() - source.getY(), support.getZ() - source.getZ()), block, tile));
    }

    /** Puts the held blocks into {@code output}, whose other blocks are final, and gives it the scaled details. */
    void apply(ObjectDetails details, IrisObject output) {
        Map<IrisBlockVector, ObjectFixture> fixtures = new HashMap<>();
        VectorMap<Boolean> sourceCleared = new VectorMap<>();
        details.cleared().forEach(position -> sourceCleared.put(position, true));
        List<IrisBlockVector> cleared = new ArrayList<>();
        for (Held block : held) {
            IrisBlockVector cell = cell(block.source(), block.toward());
            if (fixtures.putIfAbsent(cell, details.fixtures().get(block.source())) != null) {
                continue;
            }
            output.blocks.put(cell, block.block());
            if (block.tile() == null) {
                output.states.remove(cell);
            } else {
                output.states.put(cell, block.tile().clone());
            }
            if (standsInClearing(block.source(), sourceCleared)) {
                cleared.add(block.source());
            }
        }
        details.fixtures().forEach((source, fixture) -> {
            IrisBlockVector cell = fixture.single() ? null : top(source, output.blocks);
            if (cell != null) {
                fixtures.putIfAbsent(cell, fixture);
            }
        });
        cleared.addAll(details.cleared());
        List<ObjectAnchor> anchors = details.anchors().stream().map(this::scaled).toList();
        output.setDetails(ObjectDetails.baked(details.origin() == null ? null : cell(details.origin(), NOWHERE), fixtures, open(cleared, output.blocks), anchors, details.shaped()));
    }

    /** The highest cell a position fills that still holds a block: interpolation may have rounded the first choice off. */
    private IrisBlockVector top(IrisBlockVector source, VectorMap<NativeBlockState> blocks) {
        IrisBlockVector cell = cell(source, ABOVE);
        if (!B.isAir(blocks.get(cell))) {
            return cell;
        }
        return cells(source).stream().filter(other -> !B.isAir(blocks.get(other)))
                .max(Comparator.comparingInt(IrisBlockVector::getBlockY)).orElse(null);
    }

    private static boolean standsInClearing(IrisBlockVector source, VectorMap<Boolean> cleared) {
        for (BlockFace face : BlockFace.values()) {
            if (cleared.containsKey(new IrisBlockVector(source.getX() + face.stepX(), source.getY() + face.stepY(), source.getZ() + face.stepZ()))) {
                return true;
            }
        }
        return false;
    }

    private ObjectAnchor scaled(ObjectAnchor anchor) {
        BlockFace back = anchor.facing().opposite();
        return new ObjectAnchor(anchor.name(), cell(anchor.position(), new IrisBlockVector(back.stepX(), 0, back.stepZ())), anchor.facing());
    }

    /** Every cell the cleared positions grow to that no block took. */
    private List<IrisBlockVector> open(List<IrisBlockVector> cleared, VectorMap<NativeBlockState> blocks) {
        VectorMap<Boolean> seen = new VectorMap<>();
        List<IrisBlockVector> open = new ArrayList<>();
        for (IrisBlockVector source : cleared) {
            for (IrisBlockVector cell : cells(source)) {
                if (B.isAir(blocks.get(cell)) && seen.put(cell, true) == null) {
                    open.add(cell);
                }
            }
        }
        return open;
    }

    /** Every cell a position reaches into, the partly covered ones included. */
    private List<IrisBlockVector> cells(IrisBlockVector source) {
        List<IrisBlockVector> cells = new ArrayList<>();
        for (int x = lowest(source.getX() + sourceCenter.getX()); x <= highest(source.getX() + sourceCenter.getX()); x++) {
            for (int y = lowest(source.getY() + sourceCenter.getY()); y <= highest(source.getY() + sourceCenter.getY()); y++) {
                for (int z = lowest(source.getZ() + sourceCenter.getZ()); z <= highest(source.getZ() + sourceCenter.getZ()); z++) {
                    cells.add(new IrisBlockVector(x - targetCenter.getX(), y - targetCenter.getY(), z - targetCenter.getZ()));
                }
            }
        }
        return cells;
    }

    private int lowest(double source) {
        return (int) Math.floor(source * scale);
    }

    private int highest(double source) {
        return (int) Math.ceil((source + 1) * scale) - 1;
    }

    /** The one cell a position ends up in: the outermost it fills on the sides {@code toward} points to, else the first. */
    private IrisBlockVector cell(IrisBlockVector source, IrisBlockVector toward) {
        return new IrisBlockVector(cell(source.getX() + sourceCenter.getX(), toward.getX()) - targetCenter.getX(),
                cell(source.getY() + sourceCenter.getY(), toward.getY()) - targetCenter.getY(),
                cell(source.getZ() + sourceCenter.getZ(), toward.getZ()) - targetCenter.getZ());
    }

    private int cell(double source, double toward) {
        int first = (int) Math.ceil(source * scale);
        int last = (int) Math.floor((source + 1) * scale) - 1;
        if (first > last) {
            return (int) Math.floor((source + 0.5) * scale);
        }
        return toward > 0 ? last : first;
    }
}
