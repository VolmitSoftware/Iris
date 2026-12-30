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
import art.arcane.iris.generation.procedural.built.MaterialForms;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

import java.util.List;

/** Turns the canvas into block data: each block takes its role's material, or the first of its rules that applies. */
final class MaterialPainter {
    private static final long RULE_SEED_STRIDE = 7907L;
    private static final int[][] SIDES = {{1, 0, 0}, {-1, 0, 0}, {0, 0, 1}, {0, 0, -1}};
    private static final int[][] AROUND = {{1, 0, 0}, {-1, 0, 0}, {0, 0, 1}, {0, 0, -1}, {0, 1, 0}, {0, -1, 0}};

    private final PartCanvas canvas;
    private final Int2ObjectOpenHashMap<ProceduralMaterial> materialByRole = new Int2ObjectOpenHashMap<>();
    private final ProceduralMaterial fallback;
    private final ObjectBuilder blocks;
    private final long paletteSeed;
    private final long ruleSeed;
    private final int lowestY;
    private final int heightSpan;
    /** Whether any rule asks which sides of a block are open. */
    private final boolean looksAround;
    private final java.util.Map<MaterialRule, art.arcane.volmlib.util.noise.CNG> fields = new java.util.IdentityHashMap<>();
    private SkyColumns sky;

    MaterialPainter(PartCanvas canvas, List<ProceduralMaterial> materials, ObjectBuilder blocks, long paletteSeed, long ruleSeed) {
        this.canvas = canvas;
        this.blocks = blocks;
        this.paletteSeed = paletteSeed;
        this.ruleSeed = ruleSeed;
        this.fallback = materials.isEmpty() ? null : materials.getFirst();
        for (ProceduralMaterial material : materials) {
            materialByRole.putIfAbsent(canvas.role(material.role()), material);
        }
        this.looksAround = materials.stream().flatMap(material -> material.rules().stream()).anyMatch(rule -> rule.face() != null || rule.site() != MaterialSite.ANY);
        if (materials.stream().flatMap(m -> m.rules().stream()).anyMatch(r -> r.enabled() && (r.site() == MaterialSite.SKY || r.site() == MaterialSite.SHELTER))) {
            sky = new SkyColumns(canvas);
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

    /** Paints the blocks that were {@code added} between others since, and those whose sides they covered. */
    void repaint(Long2ObjectMap<NativeBlockState> painted, LongList added) {
        LongOpenHashSet changed = new LongOpenHashSet(added);
        if (sky != null && !added.isEmpty()) {
            sky = new SkyColumns(canvas);
            LongOpenHashSet columns = new LongOpenHashSet();
            for (long at : added) columns.add(PartCanvas.key(PartCanvas.x(at), 0, PartCanvas.z(at)));
            for (long at : canvas.cells().keySet()) {
                if (columns.contains(PartCanvas.key(PartCanvas.x(at), 0, PartCanvas.z(at)))) changed.add(at);
            }
        }
        if (looksAround) {
            for (int index = 0; index < added.size(); index++) {
                long key = added.getLong(index);
                for (int[] side : AROUND) {
                    changed.add(PartCanvas.key(PartCanvas.x(key) + side[0], PartCanvas.y(key) + side[1], PartCanvas.z(key) + side[2]));
                }
            }
        }
        for (LongIterator keys = changed.iterator(); keys.hasNext(); ) {
            long key = keys.nextLong();
            PartCanvas.Cell cell = canvas.get(key);
            NativeBlockState state = cell == null ? null : blockFor(key, cell);
            if (state != null && !blocks.isAir(state)) {
                painted.put(key, state);
            } else {
                painted.remove(key);
            }
        }
    }

    private NativeBlockState blockFor(long key, PartCanvas.Cell cell) {
        NativeBlockState kept = canvas.kept(key);
        if (kept != null) {
            return kept;
        }
        BuildBlock built = canvas.built(key);
        ProceduralMaterial material = materialOf(cell, built);
        if (material == null) {
            BuildRole role = built == null || built.block() != null ? null : withoutMaterial(cell);
            return role == null ? null : BlockForms.shaped(blocks, blocks.block(role.block()), built.shape(), null);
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

    /** The cut blocks the material of a position names; null when it names none or the block there is not the material's. */
    MaterialForms forms(long key) {
        PartCanvas.Cell cell = canvas.get(key);
        BuildBlock built = canvas.built(key);
        if (cell == null || canvas.kept(key) != null || built != null && built.block() != null) {
            return null;
        }
        ProceduralMaterial material = materialOf(cell, built);
        return material == null ? null : material.forms();
    }

    /** The material of a cell, or of a role that stands in for its own; null when the block of such a role takes its place. */
    private ProceduralMaterial materialOf(PartCanvas.Cell cell, BuildBlock built) {
        ProceduralMaterial material = materialByRole.get(cell.role());
        if (material != null || built == null) {
            return material == null ? fallback : material;
        }
        BuildRole role = BuildRole.of(canvas.roleName(cell.role()));
        while (role != null && role.block() == null) {
            material = materialByRole.get(canvas.role(role.key()));
            if (material != null) {
                return material;
            }
            role = role.next();
        }
        return role == null || built.block() != null ? fallback : null;
    }

    /** The first role standing in for the one of a cell that has a block of its own; null when none has. */
    private BuildRole withoutMaterial(PartCanvas.Cell cell) {
        BuildRole role = BuildRole.of(canvas.roleName(cell.role()));
        while (role != null && role.block() == null) {
            role = role.next();
        }
        return role;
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
        if (!rule.enabled()) return false;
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
        if (rule.site() != MaterialSite.ANY && !FormRules.site(rule.site(),
                !canvas.has(x - 1, y, z) || !canvas.has(x + 1, y, z),
                !canvas.has(x, y, z - 1) || !canvas.has(x, y, z + 1),
                !canvas.has(x, y + 1, z), !canvas.has(x, y - 1, z),
                sky != null && sky.lit(x, y, z), y == lowestY)) return false;
        if (rule.field() != null) {
            double sample = fields.computeIfAbsent(rule, r -> blocks.field(r.field(), paletteSeed)).noise(x, z);
            if (!Double.isFinite(sample) || sample < rule.threshold().at(height)) return false;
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
        return blocks.withPropertyIfAccepted(state, "axis", axis.key());
    }
}
