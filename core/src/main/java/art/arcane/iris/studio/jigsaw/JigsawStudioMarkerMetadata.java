package art.arcane.iris.studio.jigsaw;

import art.arcane.iris.pack.value.IrisPosition;
import art.arcane.iris.structure.jigsaw.IrisJigsawConnector;
import art.arcane.iris.structure.jigsaw.IrisJigsawPiece;
import art.arcane.iris.structure.object.IrisObjectRotation;
import art.arcane.iris.studio.jigsaw.JigsawStudioCapture.CapturedConnector;
import art.arcane.iris.studio.jigsaw.JigsawStudioCapture.LocalPosition;
import art.arcane.volmlib.util.collection.KMap;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

import static art.arcane.iris.studio.jigsaw.JigsawStudioCapture.inversePosition;

/** The NBT a jigsaw marker block carries for a connector, and the connector metadata a capture restores from it. */
final class JigsawStudioMarkerMetadata {
    private JigsawStudioMarkerMetadata() {
    }

    static KMap<String, Object> markerNbt(IrisJigsawConnector connector) {
        IrisJigsawConnector activeConnector = Objects.requireNonNull(connector, "Jigsaw Studio connector");
        KMap<String, Object> nbt = new KMap<>();
        nbt.put("name", studioIdentifier(activeConnector.getName()));
        nbt.put("target", studioIdentifier(activeConnector.getTargetName()));
        nbt.put("pool", JigsawStudioMarkerKeyCodec.encodePool(activeConnector.getPool()));
        nbt.put("final_state", activeConnector.getFinalState());
        nbt.put("joint", activeConnector.getJoint().name().toLowerCase(Locale.ROOT));
        nbt.put("selection_priority", activeConnector.getSelectionPriority());
        nbt.put("placement_priority", activeConnector.getPlacementPriority());
        return nbt;
    }

    static boolean markerNbtMatches(
            Map<String, Object> expected,
            Map<String, Object> hydrated
    ) {
        if (hydrated == null) {
            return false;
        }
        for (Map.Entry<String, Object> entry : expected.entrySet()) {
            Object actual = hydrated.get(entry.getKey());
            if (entry.getValue() instanceof Number expectedNumber) {
                if (!(actual instanceof Number actualNumber)
                        || expectedNumber.longValue() != actualNumber.longValue()) {
                    return false;
                }
            } else if (!Objects.equals(entry.getValue(), actual)) {
                return false;
            }
        }
        return true;
    }

    static boolean nbtContains(Object expected, Object actual) {
        if (expected instanceof Number expectedNumber) {
            if (!(actual instanceof Number actualNumber)) {
                return false;
            }
            if (isIntegral(expectedNumber) && isIntegral(actualNumber)) {
                return expectedNumber.longValue() == actualNumber.longValue();
            }
            return Double.compare(expectedNumber.doubleValue(), actualNumber.doubleValue()) == 0;
        }
        if (expected instanceof Map<?, ?> expectedMap) {
            if (!(actual instanceof Map<?, ?> actualMap)) {
                return false;
            }
            for (Map.Entry<?, ?> entry : expectedMap.entrySet()) {
                if (!actualMap.containsKey(entry.getKey())
                        || !nbtContains(entry.getValue(), actualMap.get(entry.getKey()))) {
                    return false;
                }
            }
            return true;
        }
        if (expected instanceof List<?> expectedList) {
            if (!(actual instanceof List<?> actualList) || expectedList.size() != actualList.size()) {
                return false;
            }
            for (int index = 0; index < expectedList.size(); index++) {
                if (!nbtContains(expectedList.get(index), actualList.get(index))) {
                    return false;
                }
            }
            return true;
        }
        return Objects.equals(expected, actual);
    }

    private static boolean isIntegral(Number number) {
        return number instanceof Byte
                || number instanceof Short
                || number instanceof Integer
                || number instanceof Long;
    }

    static void restoreCapturedMetadata(
            IrisJigsawConnector captured,
            IrisJigsawPiece sourcePiece
    ) {
        IrisJigsawConnector activeCaptured = Objects.requireNonNull(captured, "Captured jigsaw connector");
        IrisJigsawConnector original = connectorAt(sourcePiece, activeCaptured.getPosition());
        if (original == null) {
            return;
        }
        activeCaptured.setName(restoreIdentifier(activeCaptured.getName(), original.getName()));
        activeCaptured.setTargetName(restoreIdentifier(
                activeCaptured.getTargetName(),
                original.getTargetName()));
        activeCaptured.setChannel(original.getChannel() == null ? "" : original.getChannel());
    }

    static void restoreCapturedMetadataForDisplay(
            IrisJigsawConnector captured,
            IrisJigsawPiece sourcePiece,
            JigsawStudioCellDimensions displayDimensions,
            int displayRotationQuarterTurns
    ) {
        if (Math.floorMod(displayRotationQuarterTurns, 4) == 0) {
            restoreCapturedMetadata(captured, sourcePiece);
            return;
        }
        int quarterTurns = Math.floorMod(displayRotationQuarterTurns, 4);
        int sourceWidth = (quarterTurns & 1) == 0
                ? displayDimensions.width()
                : displayDimensions.depth();
        int sourceDepth = (quarterTurns & 1) == 0
                ? displayDimensions.depth()
                : displayDimensions.width();
        LocalPosition position = inversePosition(
                captured.getPosition().getX(),
                captured.getPosition().getY(),
                captured.getPosition().getZ(),
                sourceWidth,
                sourceDepth,
                quarterTurns);
        IrisObjectRotation inverseRotation = IrisObjectRotation.of(0, 90.0D * quarterTurns, 0);
        IrisJigsawConnector sourceOriented = CapturedConnector.from(captured).toConnector()
                .setPosition(new IrisPosition(position.x(), position.y(), position.z()))
                .setDirection(inverseRotation.rotate(captured.getDirection()))
                .setTop(inverseRotation.rotate(captured.getTop()));
        restoreCapturedMetadata(sourceOriented, sourcePiece);
        captured.setName(sourceOriented.getName());
        captured.setTargetName(sourceOriented.getTargetName());
        captured.setChannel(sourceOriented.getChannel());
    }

    private static IrisJigsawConnector connectorAt(IrisJigsawPiece piece, IrisPosition position) {
        if (piece == null || piece.getConnectors() == null || position == null) {
            return null;
        }
        for (IrisJigsawConnector connector : piece.getConnectors()) {
            if (connector != null && position.equals(connector.getPosition())) {
                return connector;
            }
        }
        return null;
    }

    private static String restoreIdentifier(String captured, String original) {
        if (original != null && studioIdentifier(original).equals(captured)) {
            return original;
        }
        return captured;
    }

    private static String studioIdentifier(String value) {
        String normalized = Objects.requireNonNull(value, "Jigsaw Studio marker identifier").trim();
        return normalized.indexOf(':') < 0 ? "iris:" + normalized : normalized;
    }
}
