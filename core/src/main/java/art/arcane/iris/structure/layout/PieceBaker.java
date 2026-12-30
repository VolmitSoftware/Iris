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

import art.arcane.iris.generation.geometry.IrisBlockVector;
import art.arcane.iris.generation.procedural.BlockFace;
import art.arcane.iris.generation.procedural.ProceduralObjectCatalog;
import art.arcane.iris.generation.runtime.GenerationFailures;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.loading.ObjectResourceLoader;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.object.IrisObjectRotation;
import art.arcane.iris.structure.object.ObjectAnchor;
import art.arcane.iris.structure.object.ObjectDetails;
import art.arcane.iris.structure.placement.PlacedStructurePiece;
import art.arcane.volmlib.util.collection.KList;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/** Turns planned pieces into objects at their places. */
final class PieceBaker {
    private static final Map<BlockFace, Double> DEGREES = degrees();
    /** How many blocks before an entrance nothing grows. */
    static final int DOORWAY = 2;
    /** How far around a site no fire burns and nothing with thorns grows. */
    private static final int KEPT_REACH = 10;

    private PieceBaker() {
    }

    /**
     * @param pieces every piece of the plan that has blocks and stays inside the plan's bounds, in the plan's order
     * @param ground the plan's ground works with the walks up to the entrances, planted wherever a piece leaves its plot free
     */
    record BakedSite(KList<PlacedStructurePiece> pieces, GroundWorks ground, CaveWorks caves) {
    }

    static BakedSite bake(SiteObjects objects, String structure, LayoutPlan plan) {
        IrisData data = objects.data();
        KList<PlacedStructurePiece> placed = new KList<>();
        GroundWorks ground = plan.ground().copy();
        CaveWorks caves = CaveWorks.NONE;
        LongOpenHashSet draped = new LongOpenHashSet();
        for (PlannedPiece piece : plan.pieces()) {
            IrisObject object;
            if (SiteDrawing.isDrawnKey(piece.key())) {
                SiteDrawing.Drawn drawn = plan.drawing().draw(data, List.copyOf(placed));
                object = drawn.object();
                caves = drawn.caves();
            } else {
                object = objects.of(piece);
            }
            if (object == null || object.getBlocks().isEmpty() && (object.getDetails() == null || object.getDetails().cleared().isEmpty())) {
                if (!wornAway(data, piece)) {
                    skip(structure, "it has no blocks", piece);
                }
                join(ground, plan, piece, null);
                plant(ground, piece, null, draped);
                continue;
            }
            PlacedStructurePiece stands = piece.level() == null ? place(object, piece) : DrapedObject.place(object, piece, ground);
            if (piece.level() != null) {
                draped.addAll(DrapedObject.covered(stands, ground));
            }
            if (plan.bounds().contains(new LayoutBounds(stands.getMinX(), stands.getMinZ(), stands.getMaxX(), stands.getMaxZ()))) {
                stands = join(ground, plan, piece, stands);
                placed.add(stands);
                plant(ground, piece, stands, draped);
                for (LayoutPlan.Walk walk : plan.walks()) {
                    if (walk.piece() == piece) {
                        walk(ground, walk, stands);
                    }
                }
            } else {
                skip(structure, "it is larger than the layout planned for", piece);
                join(ground, plan, piece, null);
            }
        }
        ground.keepAround(KEPT_REACH, plan.bounds());
        return new BakedSite(placed, ground, caves);
    }

    /** Leads the walls it stands on into the piece, and returns it as it is with them. */
    private static PlacedStructurePiece join(GroundWorks ground, LayoutPlan plan, PlannedPiece piece, PlacedStructurePiece stands) {
        PlacedStructurePiece joined = stands;
        for (WallJoint joint : plan.joints()) {
            if (joint.piece() == piece) {
                joined = joint.close(ground, joined);
            }
        }
        return joined;
    }

    /**
     * Lets the biome's plants grow on what a piece leaves free of its plot, or every building would stand on a bare lawn.
     *
     * @param stands null when nothing is left of the piece
     * @param draped the columns that objects which follow the ground lie on so far
     */
    private static void plant(GroundWorks ground, PlannedPiece piece, PlacedStructurePiece stands, LongOpenHashSet draped) {
        GroundColumn level = ground.at(piece.x(), piece.z());
        if (level == null) {
            return;
        }
        if (!SiteDrawing.isDrawnKey(piece.key()) && piece.y() > level.y() + 1) {
            return;
        }
        LongOpenHashSet covered = stands == null || piece.level() != null ? new LongOpenHashSet() : covered(stands, ground);
        for (int x = piece.plot().minX(); x <= piece.plot().maxX(); x++) {
            for (int z = piece.plot().minZ(); z <= piece.plot().maxZ(); z++) {
                GroundColumn column = ground.at(x, z);
                if (column != null && column.fence() == null && column.surface().equals(GroundSurface.BARE) && ground.raised(x, z).isEmpty()
                        && !covered.contains(GroundWorks.key(x, z)) && !draped.contains(GroundWorks.key(x, z))) {
                    ground.set(x, z, column.withSurface(GroundSurface.NATURAL));
                }
            }
        }
    }

    /** The columns an object has something in from their ground up, or keeps clear, with those before its entrance. */
    private static LongOpenHashSet covered(PlacedStructurePiece stands, GroundWorks ground) {
        IrisObject object = stands.getObject();
        ObjectDetails details = object.getDetails();
        Long2IntOpenHashMap highest = new Long2IntOpenHashMap();
        object.getBlocks().forEach((position, block) -> {
            if (!block.isAir()) {
                highest.mergeInt(GroundWorks.key(position.getBlockX(), position.getBlockZ()), stands.getY() + position.getBlockY(), Math::max);
            }
        });
        if (details != null) {
            details.cleared().forEach(position -> highest.mergeInt(GroundWorks.key(position.getBlockX(), position.getBlockZ()), stands.getY() + position.getBlockY(), Math::max));
            ObjectAnchor entrance = details.anchor(ObjectAnchor.ENTRANCE);
            for (int ahead = 1; entrance != null && ahead <= DOORWAY; ahead++) {
                highest.put(GroundWorks.key(entrance.position().getBlockX() + entrance.facing().stepX() * ahead,
                        entrance.position().getBlockZ() + entrance.facing().stepZ() * ahead), Integer.MAX_VALUE);
            }
        }
        LongOpenHashSet covered = new LongOpenHashSet(highest.size());
        highest.forEach((column, top) -> {
            IrisBlockVector turned = stands.getRotation().rotate(new IrisBlockVector(GroundWorks.x(column), 0, GroundWorks.z(column)));
            int x = stands.getX() + turned.getBlockX();
            int z = stands.getZ() + turned.getBlockZ();
            GroundColumn works = ground.at(x, z);
            if (works != null && top >= works.y()) {
                covered.add(GroundWorks.key(x, z));
            }
        });
        return covered;
    }

    /** From the entrance straight out to the row before the plot, then along it to the middle, where the path starts. */
    private static void walk(GroundWorks ground, LayoutPlan.Walk walk, PlacedStructurePiece stands) {
        PlannedPiece piece = walk.piece();
        int x;
        int z;
        if (walk.door() != null) {
            x = piece.x() + walk.door().middleX() + piece.front().stepX();
            z = piece.z() + walk.door().middleZ() + piece.front().stepZ();
        } else {
            ObjectDetails details = stands.getObject().getDetails();
            ObjectAnchor entrance = details == null ? null : details.anchor(ObjectAnchor.ENTRANCE);
            if (entrance == null) {
                return;
            }
            IrisBlockVector door = stands.getRotation().rotate(entrance.position().clone());
            x = stands.getX() + door.getBlockX();
            z = stands.getZ() + door.getBlockZ();
        }
        int aside = piece.sideways(x, z);
        for (int ahead = Math.min(1, piece.ahead(x, z)); ahead <= 1; ahead++) {
            pave(ground, walk, ahead, aside, aside);
        }
        pave(ground, walk, 1, Math.min(0, aside), Math.max(0, aside));
    }

    private static void pave(GroundWorks ground, LayoutPlan.Walk walk, int ahead, int from, int to) {
        PlannedPiece piece = walk.piece();
        GroundColumn level = ground.at(piece.x(), piece.z());
        for (int sideways = from - (walk.width() - 1) / 2; sideways <= to + walk.width() / 2; sideways++) {
            int x = piece.columnX(ahead, sideways);
            int z = piece.columnZ(ahead, sideways);
            GroundColumn column = ground.at(x, z);
            if (column != null && level != null && column.y() == level.y()) {
                ground.set(x, z, column.withSurface(walk.surface()));
            }
        }
    }

    private static void skip(String structure, String cause, PlannedPiece piece) {
        GenerationFailures.skipStructureObject(structure, piece.key(), cause, piece.x() >> 4, piece.z() >> 4);
    }

    /** Whether nothing is left of a recipe because the site is that old, which is no fault of the pack. */
    private static boolean wornAway(IrisData data, PlannedPiece piece) {
        return piece.inputs().decay().orElse(0) > 0 && ProceduralObjectCatalog.isProceduralKey(piece.key())
                && data.getObjectLoader() instanceof ObjectResourceLoader objects && objects.procedural().variants(piece.key()).isPresent();
    }

    /** The object of the piece; null when the pack has none or nothing is left of it. */
    static IrisObject object(IrisData data, PlannedPiece piece) {
        if (!ProceduralObjectCatalog.isProceduralKey(piece.key())) {
            return data.load(IrisObject.class, piece.key(), false);
        }
        return data.getObjectLoader() instanceof ObjectResourceLoader objects
                ? objects.procedural().object(piece.key(), piece.inputs(), piece.seed()).orElse(null) : null;
    }

    static PlacedStructurePiece place(IrisObject object, PlannedPiece piece) {
        IrisObjectRotation rotation = facing(piece.front());
        IrisBlockVector origin = rotation.rotate(origin(object).clone());
        int x = piece.x() - origin.getBlockX();
        int y = piece.y() - origin.getBlockY();
        int z = piece.z() - origin.getBlockZ();
        IrisBlockVector[] corners = corners(object);
        IrisBlockVector from = rotation.rotate(corners[0]);
        IrisBlockVector to = rotation.rotate(corners[1]);
        return new PlacedStructurePiece(object, x, y, z, rotation,
                x + Math.min(from.getBlockX(), to.getBlockX()), y + corners[0].getBlockY(), z + Math.min(from.getBlockZ(), to.getBlockZ()),
                x + Math.max(from.getBlockX(), to.getBlockX()), y + corners[1].getBlockY(), z + Math.max(from.getBlockZ(), to.getBlockZ()));
    }

    /** Where the planned position goes, in the positions of the object's blocks: the middle of a saved object's lowest layer. */
    static IrisBlockVector origin(IrisObject object) {
        ObjectDetails details = object.getDetails();
        return details == null || details.origin() == null ? new IrisBlockVector(0, -(object.getH() / 2), 0) : details.origin();
    }

    private static IrisBlockVector[] corners(IrisObject object) {
        int minX = -(object.getW() / 2);
        int minZ = -(object.getD() / 2);
        IrisBlockVector lowest = new IrisBlockVector(minX, -(object.getH() / 2), minZ);
        IrisBlockVector highest = new IrisBlockVector(minX + Math.max(1, object.getW()) - 1,
                lowest.getBlockY() + Math.max(1, object.getH()) - 1, minZ + Math.max(1, object.getD()) - 1);
        if (object.getDetails() != null) {
            for (IrisBlockVector block : object.getBlocks().keys()) {
                lowest = new IrisBlockVector(Math.min(lowest.getBlockX(), block.getBlockX()),
                        Math.min(lowest.getBlockY(), block.getBlockY()), Math.min(lowest.getBlockZ(), block.getBlockZ()));
                highest = new IrisBlockVector(Math.max(highest.getBlockX(), block.getBlockX()),
                        Math.max(highest.getBlockY(), block.getBlockY()), Math.max(highest.getBlockZ(), block.getBlockZ()));
            }
        }
        return new IrisBlockVector[]{lowest, highest};
    }

    /** The turn that brings an object's front, which faces south, to {@code front}. */
    static IrisObjectRotation facing(BlockFace front) {
        return IrisObjectRotation.of(0, DEGREES.get(front), 0);
    }

    private static Map<BlockFace, Double> degrees() {
        Map<BlockFace, Double> degrees = new EnumMap<>(BlockFace.class);
        for (int quarter = 0; quarter < 4; quarter++) {
            IrisBlockVector turned = IrisObjectRotation.of(0, quarter * 90D, 0).rotate(new IrisBlockVector(0, 0, 1));
            for (BlockFace face : BlockFace.values()) {
                if (face.stepX() == turned.getBlockX() && face.stepZ() == turned.getBlockZ() && !face.isVertical()) {
                    degrees.put(face, quarter * 90D);
                }
            }
        }
        return degrees;
    }
}
