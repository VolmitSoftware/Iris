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

package art.arcane.iris.structure.graph;

import art.arcane.iris.pack.value.IrisDirection;
import art.arcane.iris.pack.value.IrisPosition;
import art.arcane.iris.structure.graph.StructureGraphClosure.ConnectorReference;
import art.arcane.iris.structure.jigsaw.IrisJigsawCompatibility;
import art.arcane.iris.structure.jigsaw.IrisJigsawConnector;
import art.arcane.iris.structure.jigsaw.IrisJigsawMode;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.placement.IrisStructure;

/**
 * Checks each authored connector of a piece: its directions, joint, position within the object, names and
 * metadata, portability, and the planar socket contract. The result records which checks passed, since a
 * connector that fails any of them can neither source nor target an attachment.
 */
final class StructureGraphConnectorRules {
    private final IrisStructure structure;
    private final StructureGraphDiagnosticLog diagnostics;

    StructureGraphConnectorRules(IrisStructure structure, StructureGraphDiagnosticLog diagnostics) {
        this.structure = structure;
        this.diagnostics = diagnostics;
    }

    ConnectorReference validate(String pieceKey, int index, IrisJigsawConnector connector, IrisObject object) {
        String label = "Jigsaw piece '" + pieceKey + "' connectors[" + index + "]";
        String keySuffix = pieceKey + ":" + index;
        boolean validDirection = require(connector.getDirection() != null,
                StructureGraphDiagnostic.Code.INVALID_CONNECTOR_DIRECTION,
                label + " does not declare a direction.", "connector:direction:" + keySuffix);
        boolean validTop = require(connector.getTop() != null,
                StructureGraphDiagnostic.Code.INVALID_CONNECTOR_DIRECTION,
                label + " does not declare a top direction.", "connector:top:" + keySuffix);
        boolean validJoint = require(connector.getJoint() != null,
                StructureGraphDiagnostic.Code.INVALID_CONNECTOR,
                label + " does not declare a joint type.", "connector:joint:" + keySuffix);
        boolean validPosition = isValidPosition(connector.getPosition(), object);
        if (connector.getPosition() == null || object != null && !validPosition) {
            diagnostics.add(StructureGraphDiagnostic.Code.INVALID_CONNECTOR_POSITION,
                    invalidPositionMessage(label, connector.getPosition(), object),
                    "connector:position:" + keySuffix);
        }
        boolean validNames = require(connector.getName() != null && connector.getTargetName() != null,
                StructureGraphDiagnostic.Code.INVALID_CONNECTOR,
                label + " must declare non-null name and targetName values.", "connector:names:" + keySuffix);
        boolean validMetadata = require(connector.getChannel() != null
                        && connector.getFinalState() != null
                        && !connector.getFinalState().isBlank(),
                StructureGraphDiagnostic.Code.INVALID_CONNECTOR_METADATA,
                label + " must declare a channel and non-blank finalState.", "connector:metadata:" + keySuffix);
        reportNonPortableChannel(connector, label, keySuffix);
        boolean validPlanarContract = validatePlanarContract(
                label, keySuffix, connector, object, validDirection, validTop, validPosition);
        return new ConnectorReference(pieceKey, index, connector, validPosition, validDirection, validTop,
                validJoint, validNames, validMetadata, validPlanarContract);
    }

    private boolean require(boolean valid, StructureGraphDiagnostic.Code code, String message,
                            String deduplicationKey) {
        if (!valid) {
            diagnostics.add(code, message, deduplicationKey);
        }
        return valid;
    }

    private void reportNonPortableChannel(IrisJigsawConnector connector, String label, String keySuffix) {
        if (structure.resolvedCompatibility() == IrisJigsawCompatibility.VANILLA_PORTABLE
                && connector.getChannel() != null && !connector.getChannel().isBlank()) {
            diagnostics.add(StructureGraphDiagnostic.Code.NON_PORTABLE_CONNECTOR,
                    label + " declares Iris-only channel '" + connector.getChannel()
                            + "' in a VANILLA_PORTABLE structure.",
                    "connector:portable-channel:" + keySuffix);
        }
    }

    /** Planar connectors face a horizontal direction, keep UP as top, and sit on the canonical face-center socket. */
    private boolean validatePlanarContract(String label, String keySuffix, IrisJigsawConnector connector,
                                           IrisObject object, boolean validDirection, boolean validTop,
                                           boolean validPosition) {
        if (structure.resolvedMode() != IrisJigsawMode.PLANAR_JIGSAW) {
            return true;
        }
        boolean valid = true;
        if (validDirection && connector.getDirection().isVertical()) {
            diagnostics.add(StructureGraphDiagnostic.Code.INVALID_PLANAR_CONNECTOR,
                    label + " uses vertical direction "
                            + connector.getDirection().name()
                            + "; planar connectors must face north, east, south,"
                            + " or west.",
                    "connector:planar-direction:" + keySuffix);
            valid = false;
        }
        if (validTop && connector.getTop() != IrisDirection.UP_POSITIVE_Y) {
            diagnostics.add(StructureGraphDiagnostic.Code.INVALID_PLANAR_CONNECTOR,
                    label + " has top "
                            + connector.getTop().name()
                            + "; planar connectors must use UP_POSITIVE_Y to keep"
                            + " connected cells on one Y level.",
                    "connector:planar-top:" + keySuffix);
            valid = false;
        }
        if (!validDirection || connector.getDirection().isVertical() || object == null || !validPosition) {
            return valid;
        }
        IrisPosition objectSize = new IrisPosition(object.getW(), object.getH(), object.getD());
        IrisPosition expected = IrisJigsawConnector.canonicalPlanarPosition(objectSize, connector.getDirection());
        if (!expected.equals(connector.getPosition())) {
            diagnostics.add(StructureGraphDiagnostic.Code.INVALID_PLANAR_CONNECTOR,
                    label + " is at "
                            + connector.getPosition() + "; the canonical " + connector.getDirection().name()
                            + " face-center socket for object dimensions " + objectSize + " is " + expected + ".",
                    "connector:planar-position:" + keySuffix);
            valid = false;
        }
        return valid;
    }

    private static String invalidPositionMessage(String label, IrisPosition position, IrisObject object) {
        if (position == null) {
            return label + " does not declare a position.";
        }
        if (object == null) {
            return label + " position " + position + " cannot be checked because its object is missing.";
        }
        return label + " position " + position
                + " is outside object bounds 0.." + (object.getW() - 1) + ", 0.." + (object.getH() - 1)
                + ", 0.." + (object.getD() - 1) + ".";
    }

    private static boolean isValidPosition(IrisPosition position, IrisObject object) {
        if (position == null || object == null) {
            return false;
        }
        return position.getX() >= 0 && position.getX() < object.getW()
                && position.getY() >= 0 && position.getY() < object.getH()
                && position.getZ() >= 0 && position.getZ() < object.getD();
    }
}
