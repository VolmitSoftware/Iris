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

package art.arcane.iris.probe;

import art.arcane.iris.generation.block.B;
import art.arcane.iris.generation.geometry.IrisBlockVector;
import art.arcane.iris.generation.procedural.ProceduralInputs;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.value.IrisDirection;
import art.arcane.iris.structure.layout.FlatLayoutTerrain;
import art.arcane.iris.structure.layout.GroundSpace;
import art.arcane.iris.structure.layout.GroundWriter;
import art.arcane.iris.structure.layout.JoinLog;
import art.arcane.iris.structure.layout.LayoutAttempt;
import art.arcane.iris.structure.layout.LayoutBounds;
import art.arcane.iris.structure.layout.LayoutPlacer;
import art.arcane.iris.structure.layout.LayoutSite;
import art.arcane.iris.structure.layout.PackPieceCatalog;
import art.arcane.iris.structure.layout.SiteDrawing;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.placement.IrisStructure;
import art.arcane.iris.structure.placement.PlacedStructurePiece;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.SplittableRandom;

/** Plans and builds a structure's layout on level ground, whose surface is at height 0. */
final class StudioLayout implements GroundSpace {
    private final Map<IrisBlockVector, NativeBlockState> changed = new LinkedHashMap<>();
    private final NativeBlockState surface = B.getState("minecraft:grass_block");
    private final NativeBlockState soil = B.getState("minecraft:dirt");

    private StudioLayout() {
    }

    /**
     * The steps, objects, ground and underground floors of the layout as JSON.
     *
     * @param number any number; neighbours give sites as unlike each other as those of a world
     * @param decay replaces how decayed the layout says it is, unless it is empty
     */
    static Map<String, Object> sample(IrisData data, IrisStructure structure, long number, OptionalDouble decay) {
        long seed = new SplittableRandom(number).nextLong();
        FlatLayoutTerrain level = new FlatLayoutTerrain(0, FlatLayoutTerrain.SAMPLE.minY(), FlatLayoutTerrain.SAMPLE.maxY());
        ProceduralInputs style = structure.getLayout().style(seed);
        if (decay.isPresent()) {
            style = new ProceduralInputs(style.params(), style.theme(), decay);
        }
        JoinLog log = JoinLog.recording();
        LayoutAttempt attempt = LayoutSite.plan(data, structure, new PackPieceCatalog(data), level, 0, 0, 0, seed, false, style, log);
        LayoutSite site = attempt.site();
        List<Map<String, Object>> transforms = new ArrayList<>();
        List<Blocks> models = new ArrayList<>();
        Blocks ground = new Blocks();
        Blocks land = new Blocks();
        if (site != null) {
            Map<IrisObject, Integer> indices = new IdentityHashMap<>();
            for (PlacedStructurePiece piece : site.pieces()) {
                Integer model = indices.get(piece.getObject());
                if (model == null) {
                    model = models.size();
                    indices.put(piece.getObject(), model);
                    models.add(Blocks.of(piece.getObject()));
                }
                transforms.add(Map.of("x", piece.getX(), "y", piece.getY(), "z", piece.getZ(),
                        "north", piece.getRotation().rotate(IrisDirection.NORTH_NEGATIVE_Z).name(),
                        "object", piece.getObject().getLoadKey(), "drawn", SiteDrawing.isDrawnKey(piece.getObject().getLoadKey()),
                        "model", model));
            }
            StudioLayout space = new StudioLayout();
            GroundWriter.write(data, site.ground(), level, space, seed);
            boolean keepsLand = structure.getLayout().keepsLand();
            site.pieces().forEach((PlacedStructurePiece piece) -> space.open(piece, keepsLand));
            space.write(site.plan().bounds(), ground, land);
        }
        return Map.of("replay", LayoutPlacer.replay(attempt, log), "transforms", transforms,
                "models", models, "ground", ground, "land", land,
                "floors", site == null || site.plan().drawing() == null ? List.of() : site.plan().drawing().floors());
    }

    /** Digs the space an object keeps empty out of the land, such as the way down into a cellar. */
    private void open(PlacedStructurePiece piece, boolean keepsLand) {
        IrisObject object = piece.getObject();
        object.getBlocks().forEach((IrisBlockVector cell, NativeBlockState block) -> {
            if (block.isAir() && (!keepsLand || block.key().equals("minecraft:cave_air"))) {
                open(piece, cell);
            }
        });
        if (object.getDetails() != null) {
            object.getDetails().cleared().forEach((IrisBlockVector cell) -> open(piece, cell));
        }
    }

    private void open(PlacedStructurePiece piece, IrisBlockVector cell) {
        IrisBlockVector turned = piece.getRotation().rotate(cell.clone());
        int y = piece.getY() + turned.getBlockY();
        if (y <= 0) {
            dig(piece.getX() + turned.getBlockX(), y, piece.getZ() + turned.getBlockZ());
        }
    }

    /** What the layout built, and the land around it that shows. A layout that leaves the ground alone has neither. */
    private void write(LayoutBounds bounds, Blocks built, Blocks around) {
        if (changed.isEmpty()) {
            return;
        }
        changed.forEach(built::add);
        for (int x = bounds.minX(); x <= bounds.maxX(); x++) {
            for (int z = bounds.minZ(); z <= bounds.maxZ(); z++) {
                // One more layer, or a seam of a small picture shows through the bank.
                for (int y = 0; y == 0 || isExposed(x, y, z) || isExposed(x, y + 1, z); y--) {
                    IrisBlockVector position = new IrisBlockVector(x, y, z);
                    if (!changed.containsKey(position)) {
                        around.add(position, terrain(x, y, z));
                    }
                }
            }
        }
    }

    private boolean isExposed(int x, int y, int z) {
        return isClear(x, y, z) || isClear(x, y + 1, z) || isClear(x + 1, y, z) || isClear(x - 1, y, z)
                || isClear(x, y, z + 1) || isClear(x, y, z - 1);
    }

    /** Whether the layout left a spot that the blocks beside it show through. */
    private boolean isClear(int x, int y, int z) {
        NativeBlockState block = changed.get(new IrisBlockVector(x, y, z));
        return block != null && !block.isOccluding();
    }

    @Override
    public NativeBlockState terrain(int x, int y, int z) {
        return y > 0 ? null : y == 0 ? surface : soil;
    }

    @Override
    public boolean isOpen(int x, int y, int z) {
        return y > 0;
    }

    @Override
    public boolean isFlooded(int x, int y, int z) {
        return false;
    }

    @Override
    public void put(int x, int y, int z, NativeBlockState block) {
        changed.put(new IrisBlockVector(x, y, z), block);
    }

    @Override
    public void dig(int x, int y, int z) {
        put(x, y, z, B.getAirState());
    }

    @Override
    public void clear(int x, int y, int z) {
    }

    /** Blocks as a palette and four numbers each: x, y, z and the palette index. */
    private record Blocks(List<String> palette, List<Integer> voxels) {
        Blocks() {
            this(new ArrayList<>(), new ArrayList<>());
        }

        static Blocks of(IrisObject object) {
            Blocks blocks = new Blocks();
            object.getBlocks().forEach(blocks::add);
            return blocks;
        }

        void add(IrisBlockVector position, NativeBlockState block) {
            if (block.isAir()) {
                return;
            }
            int index = palette.indexOf(block.key());
            if (index < 0) {
                index = palette.size();
                palette.add(block.key());
            }
            voxels.addAll(List.of(position.getBlockX(), position.getBlockY(), position.getBlockZ(), index));
        }
    }
}
