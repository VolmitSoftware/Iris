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

import art.arcane.iris.generation.procedural.part.PartNoise;
import art.arcane.iris.generation.procedural.part.ProceduralValue;
import art.arcane.iris.pack.PackLimits;
import art.arcane.iris.structure.layout.PieceCatalog.PieceSize;
import art.arcane.volmlib.util.math.RNG;

import java.util.ArrayList;
import java.util.List;

/** A dungeon's settings with what one site rolled of them, shared by every attempt to dig it. */
final class DungeonSetting {
    private static final long SIZE_SALT = 101L;
    /** Rock between the ceiling of one level and the floor of the next. */
    private static final int LEVEL_ROCK = 3;

    final IrisDungeonLayout layout;
    final LayoutContext context;
    final LayoutTerrain terrain;
    final CorridorDraw corridors;
    /** How far down the hand-built stairs lead. */
    final StairDrops drops;
    /** Around the widest corridor there is. */
    final Spread spread;
    /** Of the highest corridor there is. */
    final int height;
    final int cover;
    final int count;
    final int levels;
    final int depth;
    final List<IrisDungeonRoom> chambers;
    final double decay;
    private final int tallest;
    private final int endHeight;

    DungeonSetting(IrisDungeonLayout layout, LayoutContext context) {
        this.layout = layout;
        this.context = context;
        this.terrain = context.terrain();
        this.corridors = new CorridorDraw(layout.getCorridors());
        this.drops = new StairDrops(layout.getPassages(), context.pieces());
        this.spread = widest(corridors.widest(), layout.getPassages());
        this.height = corridors.highest();
        this.cover = Math.clamp(layout.getCover(), PackLimits.MIN_DUNGEON_COVER, PackLimits.MAX_DUNGEON_COVER);
        RNG sizes = random(context.seed() + SIZE_SALT);
        this.count = Math.max(layout.getRoute().size(), roll(layout.getCount(), sizes, 0, PackLimits.MIN_DUNGEON_ROOMS, PackLimits.MAX_DUNGEON_ROOMS));
        this.levels = Math.min(count, roll(layout.getLevels(), sizes, 0, PackLimits.MIN_DUNGEON_LEVELS, PackLimits.MAX_DUNGEON_LEVELS));
        this.depth = roll(layout.getDepth(), sizes, 0, PackLimits.MIN_DUNGEON_DEPTH, PackLimits.MAX_DUNGEON_DEPTH);
        this.chambers = layout.getChambers().isEmpty() && layout.getRooms().isEmpty() ? List.of(new IrisDungeonRoom()) : layout.getChambers();
        this.decay = context.style().decay().orElse(0);
        int highest = height;
        for (IrisDungeonRoom chamber : chambers) {
            highest = Math.max(highest, highest(chamber));
        }
        for (IrisDungeonStage stage : layout.getRoute()) {
            if (stage != null && stage.getChamber() != null) highest = Math.max(highest, highest(stage.getChamber()));
        }
        this.tallest = Math.max(Math.max(highest, highest(layout.getRooms())), highestLevel(layout.getPassages()));
        this.endHeight = Math.max(tallest, layout.getEnd().isEmpty() ? highest(layout.getEndChamber()) : highest(layout.getEnd()));
    }

    /** As wide as the corridors, or as the widest door of the hand-built ones. */
    private Spread widest(Spread corridors, List<IrisLayoutPiece> passages) {
        int widest = passages.stream().flatMap(piece -> piece.getPlace().stream()).flatMap(key -> context.pieces().doors(key).stream()).mapToInt(PieceDoor::width).max().orElse(0);
        return widest <= corridors.width() ? corridors : Spread.of(widest, corridors.margin() > 1);
    }

    /** The highest piece all doors of which lie on one level. */
    private int highestLevel(List<IrisLayoutPiece> pieces) {
        int highest = 0;
        for (IrisLayoutPiece piece : pieces) {
            for (String key : piece.getPlace()) {
                PieceSize size = context.pieces().size(key);
                if (size != null && context.pieces().doors(key).stream().mapToInt(PieceDoor::y).distinct().count() == 1) {
                    highest = Math.max(highest, size.height());
                }
            }
        }
        return highest;
    }

    private static int highest(IrisDungeonRoom chamber) {
        return (int) Math.ceil(chamber.getHeight().highest()) + (chamber.isRough() ? 1 : 0);
    }

    private int highest(List<IrisLayoutPiece> pieces) {
        int highest = 0;
        for (IrisLayoutPiece piece : pieces) {
            for (String key : piece.getPlace()) {
                PieceSize size = context.pieces().size(key);
                highest = size == null ? highest : Math.max(highest, size.height());
            }
        }
        return highest;
    }

    /** The lowest floor that keeps out of lava and bedrock. */
    int lowest() {
        return Math.max(terrain.minY() + 3, terrain.lavaSurface() == LayoutTerrain.DRY ? Integer.MIN_VALUE : terrain.lavaSurface() + 2);
    }

    /** Random numbers for one part of the plan. Seeds next to each other give unlike ones, which {@link RNG} alone does not. */
    static RNG random(long seed) {
        return new RNG(PartNoise.mix(seed));
    }

    static int roll(ProceduralValue value, RNG rng, double t, int lowest, int highest) {
        return Math.clamp((int) Math.round(value.sample(rng, t)), lowest, highest);
    }

    /**
     * The floors of the levels, from the top down; fewer than asked where lava or bedrock is near, and none when even
     * the first would lie too deep.
     *
     * @param top the ground over the first room
     */
    List<Integer> floors(int top, int deeper) {
        int lowest = lowest();
        int deepest = top - (levels == 1 ? endHeight : tallest) - 1 - cover;
        boolean underground = context.y() < terrain.ground(context.x(), context.z()) - PackLimits.MIN_DUNGEON_DEPTH;
        int floor = Math.min(deepest, underground ? context.y() : top - depth) - deeper;
        List<Integer> floors = new ArrayList<>();
        for (int level = 0; level < levels && floor >= lowest; level++) {
            floors.add(floor);
            floor -= drops.from((level + 2 >= levels ? endHeight : tallest) + 2 + LEVEL_ROCK, Passages.MOST);
        }
        return floors;
    }
}
