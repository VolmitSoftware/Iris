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
package art.arcane.iris.generation.procedural.part;

import art.arcane.iris.generation.procedural.ObjectBuilder;
import art.arcane.iris.generation.procedural.ProceduralBlocks;
import art.arcane.iris.generation.procedural.built.BlockForms;
import art.arcane.iris.generation.procedural.built.BuildBlock;
import art.arcane.iris.generation.procedural.built.BuildRole;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongIterator;

import java.util.List;

/** Turns the canvas into block data: each block takes its role's material, or the first of its rules that applies. */
final class MaterialPainter {
    private static final long RULE_SEED_STRIDE = 7907L;
    private static final int[][] SIDES = {{1, 0, 0}, {-1, 0, 0}, {0, 0, 1}, {0, 0, -1}};

    private final PartCanvas canvas;
    private final Int2ObjectOpenHashMap<ProceduralMaterial> materialByRole = new Int2ObjectOpenHashMap<>();
    private final ProceduralMaterial fallback;
    private final ObjectBuilder blocks;
    private final long paletteSeed;
    private final long ruleSeed;
    private final int lowestY;
    private final int heightSpan;

    MaterialPainter(PartCanvas canvas, List<ProceduralMaterial> materials, ObjectBuilder blocks, long paletteSeed, long ruleSeed) {
        this.canvas = canvas;
        this.blocks = blocks;
        this.paletteSeed = paletteSeed;
        this.ruleSeed = ruleSeed;
        this.fallback = materials.isEmpty() ? null : materials.getFirst();
        for (ProceduralMaterial material : materials) {
            materialByRole.putIfAbsent(canvas.role(material.role()), material);
        }
        int lowest = Integer.MAX_VALUE;
        int highest = Integer.MIN_VALUE;
        for (LongIterator keys = canvas.cells().keySet().iterator(); keys.hasNext(); ) {
            int y = PartCanvas.y(keys.nextLong());
            lowest = Math.min(lowest, y);
            highest = Math.max(highest, y);
        }
        this.lowestY = lowest;
        this.heightSpan = Math.max(1, highest - lowest);
    }

    /** The block of every claimed position, leaving out those a rule turned to air. */
    Long2ObjectOpenHashMap<NativeBlockState> paint() {
        Long2ObjectOpenHashMap<NativeBlockState> painted = new Long2ObjectOpenHashMap<>(canvas.cells().size());
        for (Long2ObjectMap.Entry<PartCanvas.Cell> entry : canvas.cells().long2ObjectEntrySet()) {
            long key = entry.getLongKey();
            NativeBlockState state = blockFor(key, entry.getValue());
            if (state != null && !blocks.isAir(state)) {
                painted.put(key, state);
            }
        }
        return painted;
    }

    private NativeBlockState blockFor(long key, PartCanvas.Cell cell) {
        NativeBlockState kept = canvas.kept(key);
        if (kept != null) {
            return kept;
        }
        BuildBlock built = canvas.built(key);
        ProceduralMaterial material = materialByRole.get(cell.role());
        if (material == null && built != null) {
            BuildRole role = BuildRole.of(canvas.roleName(cell.role()));
            while (material == null && role != null && role.block() == null) {
                material = materialByRole.get(canvas.role(role.key()));
                role = role.next();
            }
            if (material == null && role != null && built.block() == null) {
                return BlockForms.shaped(blocks, blocks.block(role.block()), built.shape(), null);
            }
        }
        if (material == null) {
            material = fallback;
        }
        if (material == null) {
            return null;
        }
        int x = PartCanvas.x(key);
        int y = PartCanvas.y(key);
        int z = PartCanvas.z(key);
        BlockChoice choice = material.choice();
        List<MaterialRule> rules = material.rules();
        for (int index = 0; index < rules.size(); index++) {
            if (applies(rules.get(index), index, x, y, z, cell)) {
                choice = rules.get(index).choice();
                break;
            }
        }
        NativeBlockState state = built != null && built.block() != null ? blocks.block(built.block())
                : choice.at(blocks, paletteSeed, x, y, z);
        if (state == null || blocks.isAir(state)) {
            return state;
        }
        if (built != null) {
            NativeBlockState shaped = BlockForms.shaped(blocks, state, built.shape(), built.block() == null ? material.forms() : null);
            return built.instead() == null || !BlockForms.fillsBlock(shaped) ? shaped : cutFrom(BuildRole.of(built.instead()), built, x, y, z);
        }
        return alignedToAxis(state, cell.axis());
    }

    /** The cut out of the material of a role, or of the ones that stand in for it; null when none of them can be cut that way. */
    private NativeBlockState cutFrom(BuildRole first, BuildBlock built, int x, int y, int z) {
        for (BuildRole role = first; role != null; role = role.next()) {
            ProceduralMaterial material = materialByRole.get(canvas.role(role.key()));
            NativeBlockState state = material == null ? null : material.choice().at(blocks, paletteSeed, x, y, z);
            NativeBlockState shaped = state == null || blocks.isAir(state) ? null : BlockForms.shaped(blocks, state, built.shape(), material.forms());
            if (shaped != null && !BlockForms.fillsBlock(shaped)) {
                return shaped;
            }
        }
        return null;
    }

    private boolean applies(MaterialRule rule, int index, int x, int y, int z, PartCanvas.Cell cell) {
        double height = (y - lowestY) / (double) heightSpan;
        if (rule.height() != null && !rule.height().contains(height)) {
            return false;
        }
        if (rule.along() != null && !rule.along().contains(cell.along())) {
            return false;
        }
        if (rule.face() != null && !open(rule.face(), x, y, z)) {
            return false;
        }
        return PartNoise.passes(rule.pattern(), rule.chance().at(height), rule.scale(), x, y, z, ruleSeed + index * RULE_SEED_STRIDE);
    }

    private boolean open(RuleFace face, int x, int y, int z) {
        return switch (face) {
            case UP -> !canvas.has(x, y + 1, z);
            case DOWN -> !canvas.has(x, y - 1, z);
            case SIDE -> openSide(x, y, z);
            case ANY -> openSide(x, y, z) || !canvas.has(x, y + 1, z) || !canvas.has(x, y - 1, z);
        };
    }

    private boolean openSide(int x, int y, int z) {
        for (int[] side : SIDES) {
            if (!canvas.has(x + side[0], y, z + side[2])) {
                return true;
            }
        }
        return false;
    }

    private NativeBlockState alignedToAxis(NativeBlockState state, PartCanvas.Axis axis) {
        if (axis == PartCanvas.Axis.NONE || !ProceduralBlocks.hasProperty(state, "axis")) {
            return state;
        }
        return blocks.withPropertyIfAccepted(state, "axis",axis.name().toLowerCase());
    }
}
