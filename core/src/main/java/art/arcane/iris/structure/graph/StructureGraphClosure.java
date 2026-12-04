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
import art.arcane.iris.structure.jigsaw.IrisJigsawConnector;
import art.arcane.iris.structure.jigsaw.IrisJigsawMode;
import art.arcane.iris.structure.jigsaw.IrisJigsawPiece;
import art.arcane.iris.structure.jigsaw.IrisJigsawPool;
import art.arcane.iris.structure.jigsaw.IrisJigsawThemeSet;
import art.arcane.iris.structure.jigsaw.IrisJigsawWorkcellArchetype;
import art.arcane.iris.structure.jigsaw.JigsawJoint;
import art.arcane.iris.structure.placement.IrisStructure;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static art.arcane.iris.structure.graph.StructureGraphKeys.normalize;

/**
 * Every pool, piece, object and connector reachable through a structure's references, as loaded, and the
 * matching rules over them: which pool entries can resolve, which pieces are enabled, and which connectors can
 * attach to each other.
 */
final class StructureGraphClosure {
    private static final int[] NO_ROTATION = {0};
    private static final int[] Y_ROTATIONS = {0, 90, 180, 270};
    private static final int QUARTER_TURN_DEGREES = 90;
    private static final int FULL_TURN_DEGREES = 360;

    private final IrisStructure structure;
    private final CompiledStructureGraph.Builder graph;
    private final Map<String, List<PoolEntryReference>> poolEntries;
    private final Map<String, List<ConnectorReference>> pieceConnectors;
    private final Map<String, String> pieceObjects;
    private final Map<IrisJigsawWorkcellArchetype, PlanarJigsawWorkcellResolver.ResolvedWorkcell> planarWorkcells;

    StructureGraphClosure(IrisStructure structure, CompiledStructureGraph.Builder graph,
                          Map<String, List<PoolEntryReference>> poolEntries,
                          Map<String, List<ConnectorReference>> pieceConnectors,
                          Map<String, String> pieceObjects,
                          Map<IrisJigsawWorkcellArchetype, PlanarJigsawWorkcellResolver.ResolvedWorkcell> planarWorkcells) {
        this.structure = structure;
        this.graph = graph;
        this.poolEntries = poolEntries;
        this.pieceConnectors = pieceConnectors;
        this.pieceObjects = pieceObjects;
        this.planarWorkcells = planarWorkcells;
    }

    IrisStructure structure() {
        return structure;
    }

    CompiledStructureGraph.Builder graph() {
        return graph;
    }

    Map<IrisJigsawWorkcellArchetype, PlanarJigsawWorkcellResolver.ResolvedWorkcell> planarWorkcells() {
        return planarWorkcells;
    }

    List<PoolEntryReference> entriesOf(String poolKey) {
        return poolEntries.getOrDefault(poolKey, List.of());
    }

    List<ConnectorReference> connectorsOf(String pieceKey) {
        return pieceConnectors.getOrDefault(pieceKey, List.of());
    }

    /** The object key the piece declares, or null when the piece never loaded. */
    String objectKeyOf(String pieceKey) {
        return pieceObjects.get(pieceKey);
    }

    /** The largest depth a connector chain may reach; a structure with no valid depth still gets one level. */
    int depthBoundary() {
        return Math.max(1, structure.getMaxDepth());
    }

    /** The declared theme keys, or the single unthemed theme when the structure declares none. */
    List<String> themes() {
        if (structure.getThemeSets() == null || structure.getThemeSets().isEmpty()) {
            return List.of("");
        }
        List<String> themes = new ArrayList<>(structure.getThemeSets().size());
        for (IrisJigsawThemeSet theme : structure.getThemeSets()) {
            if (theme != null && !normalize(theme.getKey()).isEmpty()) {
                themes.add(normalize(theme.getKey()));
            }
        }
        return themes.isEmpty() ? List.of("") : List.copyOf(themes);
    }

    /** Whether the entry can place: a positive weight and chance, and a loaded piece and object. */
    boolean entryIsResolvable(PoolEntryReference entry) {
        if (entry.weight() <= 0 || !Double.isFinite(entry.chance()) || entry.chance() <= 0D
                || entry.chance() > 1D) {
            return false;
        }
        if (entry.empty()) {
            return entry.pieceKey().isEmpty();
        }
        if (entry.pieceKey().isEmpty() || !graph.pieces().containsKey(entry.pieceKey())) {
            return false;
        }
        String objectKey = pieceObjects.getOrDefault(entry.pieceKey(), "");
        return !objectKey.isEmpty() && graph.objects().containsKey(objectKey);
    }

    /** Whether the entry can place for the theme at the depth, before any piece was placed. */
    boolean entryIsViable(PoolEntryReference entry, String theme, int depth) {
        if (!entryIsResolvable(entry)) {
            return false;
        }
        if (entry.empty()) {
            return true;
        }
        IrisJigsawPiece piece = graph.pieces().get(entry.pieceKey());
        return piece != null
                && pieceEnabled(entry.pieceKey())
                && JigsawPoolSelection.pieceEligible(piece, theme, depth, 0);
    }

    boolean pieceEnabled(String pieceKey) {
        if (structure.resolvedMode() != IrisJigsawMode.PLANAR_JIGSAW || planarWorkcells.isEmpty()) {
            return true;
        }
        IrisJigsawPiece piece = graph.pieces().get(pieceKey);
        return piece == null || PlanarJigsawWorkcellResolver.workcell(planarWorkcells, piece).enabled();
    }

    /** The loaded pools a connector targeting the first pool draws from, the first pool only when included. */
    List<String> candidatePools(String firstPool, boolean includeFirst) {
        List<String> result = new ArrayList<>();
        IrisJigsawPool pool = graph.pools().get(firstPool);
        if (pool == null) {
            return result;
        }
        for (String candidate : JigsawPoolSelection.candidatePoolKeys(firstPool, pool, includeFirst)) {
            if (graph.pools().containsKey(candidate)) {
                result.add(candidate);
            }
        }
        return result;
    }

    /** The connectors and rotations of the piece that attach to the source, highest selection priority first. */
    List<ConnectorMatch> compatibleConnectors(OrientedConnector source, String candidatePieceKey) {
        List<ConnectorMatch> compatible = new ArrayList<>();
        IrisJigsawPiece candidatePiece = graph.pieces().get(candidatePieceKey);
        if (candidatePiece == null) {
            return compatible;
        }
        for (ConnectorReference candidate : connectorsOf(candidatePieceKey)) {
            for (int rotation : rotationsFor(candidatePiece)) {
                if (connectorsCompatible(source, candidate, rotation)) {
                    compatible.add(new ConnectorMatch(candidate, rotation));
                }
            }
        }
        compatible.sort((first, second) -> Integer.compare(
                second.connector().connector().getSelectionPriority(),
                first.connector().connector().getSelectionPriority()));
        return compatible;
    }

    /** Whether the piece offers a connector that attaches to any of the source orientations. */
    boolean attachesToAny(List<OrientedConnector> sources, String candidatePieceKey) {
        for (OrientedConnector source : sources) {
            if (!compatibleConnectors(source, candidatePieceKey).isEmpty()) {
                return true;
            }
        }
        return false;
    }

    static int[] rotationsFor(IrisJigsawPiece piece) {
        return piece.isRotatable() ? Y_ROTATIONS.clone() : NO_ROTATION.clone();
    }

    private static boolean connectorsCompatible(OrientedConnector source, ConnectorReference candidate,
                                                int candidateRotation) {
        if (!source.connector().canSource() || !candidate.canTarget()) {
            return false;
        }
        IrisJigsawConnector sourceConnector = source.definition();
        IrisJigsawConnector candidateConnector = candidate.connector();
        if (!Objects.equals(sourceConnector.getChannel(), candidateConnector.getChannel())) {
            return false;
        }
        if (!Objects.equals(sourceConnector.getTargetName(), candidateConnector.getName())) {
            return false;
        }
        IrisDirection sourceDirection = rotateDirection(sourceConnector.getDirection(), source.rotation());
        IrisDirection candidateDirection = rotateDirection(candidateConnector.getDirection(), candidateRotation);
        if (candidateDirection != sourceDirection.reverse()) {
            return false;
        }
        if (sourceConnector.getJoint() != JigsawJoint.ALIGNED) {
            return true;
        }
        IrisDirection sourceTop = rotateDirection(sourceConnector.getTop(), source.rotation());
        IrisDirection candidateTop = rotateDirection(candidateConnector.getTop(), candidateRotation);
        return candidateTop == sourceTop;
    }

    private static IrisDirection rotateDirection(IrisDirection direction, int degrees) {
        if (direction.isVertical()) {
            return direction;
        }
        int turns = Math.floorMod(degrees, FULL_TURN_DEGREES) / QUARTER_TURN_DEGREES;
        IrisDirection rotated = direction;
        for (int turn = 0; turn < turns; turn++) {
            rotated = switch (rotated) {
                case NORTH_NEGATIVE_Z -> IrisDirection.WEST_NEGATIVE_X;
                case WEST_NEGATIVE_X -> IrisDirection.SOUTH_POSITIVE_Z;
                case SOUTH_POSITIVE_Z -> IrisDirection.EAST_POSITIVE_X;
                case EAST_POSITIVE_X -> IrisDirection.NORTH_NEGATIVE_Z;
                case UP_POSITIVE_Y, DOWN_NEGATIVE_Y -> rotated;
            };
        }
        return rotated;
    }

    /** One entry of a loaded pool, as authored. */
    record PoolEntryReference(String poolKey, int index, String pieceKey, int weight, double chance, boolean empty) {
        String id() {
            return poolKey + "#" + index;
        }
    }

    /** One authored connector of a loaded piece, with the checks it passed. */
    record ConnectorReference(String pieceKey, int index, IrisJigsawConnector connector,
                              boolean validPosition, boolean validDirection, boolean validTop,
                              boolean validJoint, boolean validNames, boolean validMetadata,
                              boolean validPlanarContract) {
        String id() {
            return pieceKey + "#" + index;
        }

        boolean canSource() {
            return canTarget() && !normalize(connector.getPool()).isEmpty();
        }

        boolean canTarget() {
            return connector != null && validPosition && validDirection && validTop && validJoint && validNames
                    && validMetadata && validPlanarContract;
        }
    }

    /** A connector of a piece placed at a yaw rotation. */
    record OrientedConnector(ConnectorReference connector, int rotation) {
        IrisJigsawConnector definition() {
            return connector.connector();
        }
    }

    record ConnectorMatch(ConnectorReference connector, int rotation) {
    }
}
