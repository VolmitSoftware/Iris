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

package art.arcane.iris.structure.jigsaw.scene;

import art.arcane.iris.pack.value.IrisDirection;
import art.arcane.iris.pack.value.IrisPosition;
import art.arcane.iris.structure.jigsaw.IrisJigsawConnector;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.placement.ConnectorSpot;
import art.arcane.iris.structure.placement.PlacedConnector;
import art.arcane.iris.structure.placement.PlacedStructurePiece;
import art.arcane.iris.studio.scene.SceneBlocks;
import art.arcane.iris.studio.scene.SceneMark;
import art.arcane.iris.studio.scene.SceneMark.Tone;
import art.arcane.volmlib.util.math.Vector3i;

import java.util.List;
import java.util.Set;
import java.util.function.IntUnaryOperator;

/**
 * The lines drawn over jigsaw scenes: a box around each piece, an arrow out of each connector coloured by whether it can
 * attach and whether something did, where an assembly gave up, and how far a structure may reach.
 */
final class JigsawMarks {
    /** How far a connector's arrow reaches out of the middle of its block. */
    static final double ARROW_REACH_BLOCKS = 1.5;
    private static final double BLOCK_MIDDLE = 0.5;
    static final double FAILURE_PIN_BLOCKS = 12;
    private static final Vector3i NO_CENTER = new Vector3i(0, 0, 0);

    private JigsawMarks() {
    }

    /** The box an object takes when drawn shifted by {@code (dx, dy, dz)}, as {@link JigsawDrawing#drawObject} draws it. */
    static void markObject(SceneCanvas canvas, IrisObject object, int dx, int dy, int dz, int part) {
        if (object == null) {
            return;
        }
        Vector3i center = object.getCenter();
        int minX = dx - center.getBlockX();
        int minY = dy - center.getBlockY();
        int minZ = dz - center.getBlockZ();
        canvas.mark(SceneMark.box(Tone.OUTLINE, part, minX, minY, minZ, minX + object.getW(), minY + object.getH(), minZ + object.getD()));
    }

    /** An arrow out of each connector of a piece as it is stored, where {@link JigsawDrawing#drawConnectors} draws its block. */
    static void markConnectors(SceneCanvas canvas, IrisObject object, List<IrisJigsawConnector> connectors, int dx, int dy, int dz,
                               IntUnaryOperator partOfConnector) {
        if (connectors == null) {
            return;
        }
        Vector3i center = object == null ? NO_CENTER : object.getCenter();
        for (int index = 0; index < connectors.size(); index++) {
            IrisJigsawConnector connector = connectors.get(index);
            if (connector == null) {
                continue;
            }
            IrisPosition at = connector.getPosition() == null ? new IrisPosition() : connector.getPosition();
            IrisDirection facing = connector.getDirection() == null ? IrisDirection.NORTH_NEGATIVE_Z : connector.getDirection();
            markArrow(canvas, isComplete(connector) ? Tone.OPEN : Tone.BROKEN, partOfConnector.applyAsInt(index),
                    dx + at.getX() - center.getBlockX(), dy + at.getY() - center.getBlockY(), dz + at.getZ() - center.getBlockZ(), facing);
        }
    }

    /** The room a placed piece takes, the box the assembler keeps other pieces out of. */
    static void markPlaced(SceneCanvas canvas, PlacedStructurePiece piece, int part) {
        canvas.mark(SceneMark.box(Tone.OUTLINE, part, piece.getMinX(), piece.getMinY(), piece.getMinZ(),
                piece.getMaxX() + 1, piece.getMaxY() + 1, piece.getMaxZ() + 1));
    }

    /** An arrow out of each connector of a placed piece, linked when one of {@code everySpot} sits where its mate would. */
    static void markPlacedConnectors(SceneCanvas canvas, List<PlacedConnector> connectors, Set<ConnectorSpot> everySpot, int part) {
        for (PlacedConnector placed : connectors) {
            ConnectorSpot spot = placed.spot();
            Tone tone = !isComplete(placed.connector()) ? Tone.BROKEN : everySpot.contains(spot.mate()) ? Tone.LINKED : Tone.OPEN;
            markArrow(canvas, tone, part, spot.x(), spot.y(), spot.z(), spot.facing());
        }
    }

    /**
     * The connector an assembly gave up on, and the block in front of it, where nothing would fit. A pin drops onto that
     * block from high above, since one block is lost in the view of a whole structure.
     */
    static void markFailure(SceneCanvas canvas, ConnectorSpot spot) {
        ConnectorSpot gap = spot.mate();
        canvas.mark(SceneMark.box(Tone.FAILURE, SceneBlocks.NO_PART, gap.x(), gap.y(), gap.z(), gap.x() + 1, gap.y() + 1, gap.z() + 1));
        canvas.mark(SceneMark.arrow(Tone.FAILURE, SceneBlocks.NO_PART,
                gap.x() + BLOCK_MIDDLE, gap.y() + 1 + FAILURE_PIN_BLOCKS, gap.z() + BLOCK_MIDDLE,
                gap.x() + BLOCK_MIDDLE, gap.y() + 1, gap.z() + BLOCK_MIDDLE));
        markArrow(canvas, Tone.FAILURE, SceneBlocks.NO_PART, spot.x(), spot.y(), spot.z(), spot.facing());
    }

    /** The square around the origin a structure's pieces must stay within, from {@code minY} to {@code maxY}. */
    static void markLimit(SceneCanvas canvas, int radiusBlocks, int minY, int maxY) {
        canvas.mark(SceneMark.box(Tone.LIMIT, SceneBlocks.NO_PART, -radiusBlocks, minY, -radiusBlocks, radiusBlocks + 1, maxY + 1, radiusBlocks + 1));
    }

    /** Whether a connector names its pool, its own name and its target; one missing any of them attaches to nothing. */
    static boolean isComplete(IrisJigsawConnector connector) {
        return isNamed(connector.getPool()) && isNamed(connector.getName()) && isNamed(connector.getTargetName());
    }

    private static boolean isNamed(String value) {
        return value != null && !value.isBlank();
    }

    private static void markArrow(SceneCanvas canvas, Tone tone, int part, int x, int y, int z, IrisDirection facing) {
        double fromX = x + BLOCK_MIDDLE;
        double fromY = y + BLOCK_MIDDLE;
        double fromZ = z + BLOCK_MIDDLE;
        canvas.mark(SceneMark.arrow(tone, part, fromX, fromY, fromZ,
                fromX + facing.x() * ARROW_REACH_BLOCKS, fromY + facing.y() * ARROW_REACH_BLOCKS, fromZ + facing.z() * ARROW_REACH_BLOCKS));
    }
}
