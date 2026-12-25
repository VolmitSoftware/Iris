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

import art.arcane.iris.generation.procedural.built.BuildBlock;
import art.arcane.iris.generation.procedural.part.DrawnObject;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.layout.FittedPiece.Footing;
import art.arcane.iris.structure.placement.PlacedStructurePiece;

import java.util.ArrayList;
import java.util.List;
import java.util.function.IntBinaryOperator;

/** Digs out the pieces of an assembly, closes the doors nothing goes on from, and keeps caves out. */
final class AssemblyMason implements Diggings {
    private static final long SEAL_SALT = 13L;

    private final AssemblyDrawing site;
    private final AssemblySetting set;
    private final DungeonMaterials materials;
    private final int middleX;
    private final int middleZ;
    private final Excavation rock = new Excavation();
    /** What is dug for pieces that stand as they are: nothing keeps caves out of it. */
    private final Excavation loose = new Excavation();
    private Excavation dug = rock;
    private final DrawnObject object = new DrawnObject(null, 0);
    private final DrawnObject seals = new DrawnObject(null, 0);

    AssemblyMason(AssemblyDrawing site) {
        this.site = site;
        this.set = site.set();
        this.materials = new DungeonMaterials(set.context.style().theme());
        this.middleX = set.context.x();
        this.middleZ = set.context.z();
    }

    SiteDrawing.Drawn build(IrisData data, List<PlacedStructurePiece> placed, String key) {
        PieceMason mason = new PieceMason(this, materials.wall());
        for (FittedPiece piece : site.pieces()) {
            PlacedStructurePiece stands = PieceMason.placed(piece, placed);
            dug = isLoose(piece) ? loose : rock;
            if (piece.isFollowing()) {
                mason.spare(stands);
            } else {
                mason.hollow(piece, stands, ground(piece), set.layout.isDig());
            }
        }
        for (FittedPiece cap : site.caps()) {
            PlacedStructurePiece stands = PieceMason.placed(cap, placed);
            dug = isLoose(cap) ? loose : rock;
            if (cap.isFollowing()) {
                mason.spare(stands);
            } else {
                mason.close(cap, stands, ground(cap));
            }
        }
        loose.forEachOpen(object.site()::clear);
        rock.forEachOpen(object.site()::clear);
        if (!set.layout.meetsCaves()) {
            rock.hull((x, y, z, side, walled) -> {
                if (y < site.ground().applyAsInt(x + middleX, z + middleZ) && !loose.isOpen(x, y, z) && !loose.isKept(x, y, z)) {
                    seals.site().put(x, y, z, materials.wall());
                }
            });
        }
        IrisObject baked = object.isEmpty() ? null : object.bake(data, key, materials.all(), List.of(), site.seed());
        List<CaveWorks.Seal> closed = new ArrayList<>();
        seals.paint(data, materials.all(), site.seed() + SEAL_SALT, (x, y, z, state) -> closed.add(new CaveWorks.Seal(x + middleX, y, z + middleZ, state)));
        return new SiteDrawing.Drawn(baked, new CaveWorks(closed, List.of(), List.of(), null));
    }

    private static boolean isLoose(FittedPiece piece) {
        return piece.footing() == Footing.FREE || piece.footing() == Footing.FOLLOWS;
    }

    private IntBinaryOperator ground(FittedPiece piece) {
        return switch (piece.footing()) {
            case BURIED -> PieceMason.NO_SKY;
            case GROUND -> (x, z) -> piece.ground();
            case FREE, FOLLOWS -> site.ground();
        };
    }

    @Override
    public void open(int x, int y, int z, boolean walled) {
        dug.open(x - middleX, y, z - middleZ, walled);
    }

    @Override
    public boolean isOpen(int x, int y, int z) {
        return dug.isOpen(x - middleX, y, z - middleZ);
    }

    @Override
    public void keep(int x, int y, int z) {
        dug.keep(x - middleX, y, z - middleZ);
    }

    @Override
    public boolean isKept(int x, int y, int z) {
        return dug.isKept(x - middleX, y, z - middleZ);
    }

    @Override
    public void put(int x, int y, int z, BuildBlock block) {
        object.site().put(x - middleX, y, z - middleZ, block);
    }
}
