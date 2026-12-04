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

package art.arcane.iris.structure.placement;

import art.arcane.iris.pack.value.IrisDirection;
import art.arcane.iris.pack.value.IrisPosition;
import art.arcane.iris.structure.jigsaw.IrisJigsawConnector;
import art.arcane.iris.structure.jigsaw.IrisJigsawPiece;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.object.IrisObjectRotation;

/**
 * Where pieces and their connectors land in the world. Planar jigsaw places pieces on a grid of rotated
 * footprints with connectors on canonical face centers; every other mode rotates the object around its center
 * and keeps the authored connector positions.
 */
final class JigsawPieceGeometry {
    private final boolean planar;

    JigsawPieceGeometry(boolean planar) {
        this.planar = planar;
    }

    /** The piece placed with its logical center at the given position. */
    PlacedStructurePiece build(IrisJigsawPiece piece, IrisObject object, int x, int y, int z,
                               IrisObjectRotation rotation) {
        return planar ? buildPlanar(piece, object, x, y, z, rotation) : buildCentered(piece, object, x, y, z, rotation);
    }

    /** The connector's position relative to the logical center of its rotated piece. */
    IrisPosition connectorOffset(IrisObject object, IrisJigsawConnector connector, IrisObjectRotation rotation) {
        if (planar) {
            IrisPosition dimensions = rotatedDimensions(object, rotation);
            IrisPosition position = IrisJigsawConnector.canonicalPlanarPosition(
                    dimensions,
                    rotation.rotate(connector.getDirection()));
            return new IrisPosition(
                    position.getX() - dimensions.getX() / 2,
                    position.getY() - dimensions.getY() / 2,
                    position.getZ() - dimensions.getZ() / 2);
        }
        IrisPosition center = new IrisPosition(object.getW() / 2, object.getH() / 2, object.getD() / 2);
        IrisPosition relative = new IrisPosition(
                connector.getPosition().getX() - center.getX(),
                connector.getPosition().getY() - center.getY(),
                connector.getPosition().getZ() - center.getZ());
        return rotation.rotate(relative, 0, 0, 0);
    }

    IrisPosition connectorPosition(PlacedStructurePiece piece, IrisJigsawConnector connector) {
        IrisPosition center = logicalCenter(piece);
        IrisPosition offset = connectorOffset(piece.getObject(), connector, piece.getRotation());
        return new IrisPosition(
                center.getX() + offset.getX(),
                center.getY() + offset.getY(),
                center.getZ() + offset.getZ());
    }

    /** The block in front of the connector. */
    IrisPosition connectorTarget(PlacedStructurePiece piece, IrisJigsawConnector connector) {
        IrisPosition position = connectorPosition(piece, connector);
        IrisDirection facing = piece.getRotation().rotate(connector.getDirection());
        return new IrisPosition(
                position.getX() + facing.x(),
                position.getY() + facing.y(),
                position.getZ() + facing.z());
    }

    JigsawOpenConnector openConnector(PlacedStructurePiece piece, IrisObject object, IrisJigsawConnector connector,
                                      int depth, int pieceDepth) {
        IrisPosition offset = connectorOffset(object, connector, piece.getRotation());
        IrisPosition center = logicalCenter(piece);
        return new JigsawOpenConnector(
                piece,
                connector,
                center.getX() + offset.getX(),
                center.getY() + offset.getY(),
                center.getZ() + offset.getZ(),
                piece.getRotation().rotate(connector.getDirection()),
                piece.getRotation().rotate(connector.getTop()),
                JigsawKeys.normalize(connector.getPool()),
                connector.getName(),
                connector.getTargetName(),
                connector.getChannel(),
                connector.getJoint(),
                depth,
                pieceDepth,
                connector.getPlacementPriority());
    }

    static boolean contains(PlacedStructurePiece piece, IrisPosition position) {
        return position.getX() >= piece.getMinX() && position.getX() <= piece.getMaxX()
                && position.getY() >= piece.getMinY() && position.getY() <= piece.getMaxY()
                && position.getZ() >= piece.getMinZ() && position.getZ() <= piece.getMaxZ();
    }

    private PlacedStructurePiece buildPlanar(IrisJigsawPiece piece, IrisObject object, int x, int y, int z,
                                             IrisObjectRotation rotation) {
        IrisPosition dimensions = rotatedDimensions(object, rotation);
        IrisPosition offset = planarPlacementOffset(object, rotation);
        int minX = x - dimensions.getX() / 2;
        int minY = y - dimensions.getY() / 2;
        int minZ = z - dimensions.getZ() / 2;
        return new PlacedStructurePiece(
                piece,
                object,
                x + offset.getX(),
                y + offset.getY(),
                z + offset.getZ(),
                rotation,
                minX,
                minY,
                minZ,
                minX + dimensions.getX() - 1,
                minY + dimensions.getY() - 1,
                minZ + dimensions.getZ() - 1);
    }

    private static PlacedStructurePiece buildCentered(IrisJigsawPiece piece, IrisObject object, int x, int y, int z,
                                                      IrisObjectRotation rotation) {
        int width = Math.max(1, object.getW());
        int height = Math.max(1, object.getH());
        int depth = Math.max(1, object.getD());
        int localMinX = -(width / 2);
        int localMinY = -(height / 2);
        int localMinZ = -(depth / 2);
        int localMaxX = localMinX + width - 1;
        int localMaxY = localMinY + height - 1;
        int localMaxZ = localMinZ + depth - 1;
        IrisPosition rotatedMin = rotation.rotate(new IrisPosition(localMinX, localMinY, localMinZ), 0, 0, 0);
        IrisPosition rotatedMax = rotation.rotate(new IrisPosition(localMaxX, localMaxY, localMaxZ), 0, 0, 0);
        int minX = Math.min(rotatedMin.getX(), rotatedMax.getX());
        int minY = Math.min(rotatedMin.getY(), rotatedMax.getY());
        int minZ = Math.min(rotatedMin.getZ(), rotatedMax.getZ());
        int maxX = Math.max(rotatedMin.getX(), rotatedMax.getX());
        int maxY = Math.max(rotatedMin.getY(), rotatedMax.getY());
        int maxZ = Math.max(rotatedMin.getZ(), rotatedMax.getZ());
        return new PlacedStructurePiece(piece, object, x, y, z, rotation,
                x + minX, y + minY, z + minZ, x + maxX, y + maxY, z + maxZ);
    }

    private IrisPosition logicalCenter(PlacedStructurePiece piece) {
        if (!planar) {
            return new IrisPosition(piece.getX(), piece.getY(), piece.getZ());
        }
        IrisPosition offset = planarPlacementOffset(piece.getObject(), piece.getRotation());
        return new IrisPosition(
                piece.getX() - offset.getX(),
                piece.getY() - offset.getY(),
                piece.getZ() - offset.getZ());
    }

    private static IrisPosition rotatedDimensions(IrisObject object, IrisObjectRotation rotation) {
        int width = Math.max(1, object.getW());
        int height = Math.max(1, object.getH());
        int depth = Math.max(1, object.getD());
        return quarterTurns(rotation) % 2 == 0
                ? new IrisPosition(width, height, depth)
                : new IrisPosition(depth, height, width);
    }

    private static IrisPosition planarPlacementOffset(IrisObject object, IrisObjectRotation rotation) {
        int width = Math.max(1, object.getW());
        int depth = Math.max(1, object.getD());
        return switch (quarterTurns(rotation)) {
            case 0 -> new IrisPosition();
            case 1 -> new IrisPosition(0, 0, width % 2 == 0 ? -1 : 0);
            case 2 -> new IrisPosition(
                    width % 2 == 0 ? -1 : 0,
                    0,
                    depth % 2 == 0 ? -1 : 0);
            case 3 -> new IrisPosition(depth % 2 == 0 ? -1 : 0, 0, 0);
            default -> throw new IllegalStateException("Unsupported planar quarter-turn count");
        };
    }

    private static int quarterTurns(IrisObjectRotation rotation) {
        return switch (rotation.rotate(IrisDirection.NORTH_NEGATIVE_Z)) {
            case NORTH_NEGATIVE_Z -> 0;
            case WEST_NEGATIVE_X -> 1;
            case SOUTH_POSITIVE_Z -> 2;
            case EAST_POSITIVE_X -> 3;
            case UP_POSITIVE_Y, DOWN_NEGATIVE_Y -> throw new IllegalStateException(
                    "Planar jigsaw rotation moved north onto a vertical axis");
        };
    }
}
