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

import art.arcane.iris.generation.block.B;
import art.arcane.iris.generation.geometry.IrisBlockVector;
import art.arcane.iris.pack.value.IrisDirection;
import art.arcane.iris.pack.value.IrisPosition;
import art.arcane.iris.structure.jigsaw.IrisJigsawConnector;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.object.IrisObjectRotation;
import art.arcane.iris.structure.placement.PlacedStructurePiece;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.math.Vector3i;

import java.util.List;
import java.util.Locale;
import java.util.function.IntUnaryOperator;

/**
 * How jigsaw pieces are drawn in the studio: a piece's object as it is stored, with each connector shown as the jigsaw
 * block Minecraft uses for it, or a piece placed by an assembly, rotated and with its connectors turned into their final
 * blocks.
 */
final class JigsawDrawing {
    private static final String JIGSAW_BLOCK = "minecraft:jigsaw";
    private static final Vector3i NO_CENTER = new Vector3i(0, 0, 0);

    private JigsawDrawing() {
    }

    /** The object's blocks shifted by {@code (dx, dy, dz)}; {@code object} may be missing, which draws nothing. */
    static void drawObject(SceneCanvas canvas, IrisObject object, int dx, int dy, int dz, int part) {
        if (object == null) {
            return;
        }
        object.getBlocks().forEach((position, state) ->
                canvas.draw(dx + position.getBlockX(), dy + position.getBlockY(), dz + position.getBlockZ(), state.key(), part));
    }

    /** Each connector as a jigsaw block facing where it connects, in the part {@code partOfConnector} gives its index. */
    static void drawConnectors(SceneCanvas canvas, IrisObject object, List<IrisJigsawConnector> connectors, int dx, int dy, int dz,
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
            canvas.draw(dx + at.getX() - center.getBlockX(), dy + at.getY() - center.getBlockY(), dz + at.getZ() - center.getBlockZ(),
                    markerOf(connector), partOfConnector.applyAsInt(index));
        }
    }

    /** A piece where an assembly placed it, as the world would get it: rotated, with its connectors' final blocks. */
    static void drawPlaced(SceneCanvas canvas, PlacedStructurePiece placed, int part) {
        IrisObject object = placed.getObject();
        IrisObjectRotation rotation = placed.getRotation();
        object.getBlocks().forEach((position, state) -> {
            IrisBlockVector rotated = rotation.rotate(position);
            canvas.draw(placed.getX() + rotated.getBlockX(), placed.getY() + rotated.getBlockY(), placed.getZ() + rotated.getBlockZ(),
                    rotation.rotate(state, 0, 0, 0).key(), part);
        });
        List<IrisJigsawConnector> connectors = placed.getPiece().getConnectors();
        if (connectors == null) {
            return;
        }
        for (IrisJigsawConnector connector : connectors) {
            drawFinalState(canvas, placed, connector, part);
        }
    }

    /** The jigsaw block a connector is authored as, such as {@code minecraft:jigsaw[orientation=north_up]}. */
    static String markerOf(IrisJigsawConnector connector) {
        return JIGSAW_BLOCK + "[orientation=" + orientationOf(connector.getDirection(), connector.getTop()) + "]";
    }

    // A connector being edited can face any way; one Minecraft has no jigsaw block for is drawn facing up from its front.
    private static String orientationOf(IrisDirection front, IrisDirection top) {
        IrisDirection facing = front == null ? IrisDirection.NORTH_NEGATIVE_Z : front;
        if (!facing.isVertical()) {
            return nameOf(facing) + "_up";
        }
        IrisDirection horizontalTop = top == null || top.isVertical() ? IrisDirection.NORTH_NEGATIVE_Z : top;
        return nameOf(facing) + "_" + nameOf(horizontalTop);
    }

    private static String nameOf(IrisDirection direction) {
        String constant = direction.name();
        return constant.substring(0, constant.indexOf('_')).toLowerCase(Locale.ROOT);
    }

    private static void drawFinalState(SceneCanvas canvas, PlacedStructurePiece placed, IrisJigsawConnector connector, int part) {
        if (connector == null || connector.getPosition() == null) {
            return;
        }
        Vector3i center = placed.getObject().getCenter();
        IrisPosition at = connector.getPosition();
        IrisBlockVector rotated = placed.getRotation().rotate(new IrisBlockVector(
                at.getX() - center.getBlockX(), at.getY() - center.getBlockY(), at.getZ() - center.getBlockZ()));
        NativeBlockState finalState = B.getStateOrNull(connector.getFinalState(), false);
        if (finalState == null) {
            return;
        }
        canvas.draw(placed.getX() + rotated.getBlockX(), placed.getY() + rotated.getBlockY(), placed.getZ() + rotated.getBlockZ(),
                placed.getRotation().rotate(finalState, 0, 0, 0).key(), part);
    }
}
