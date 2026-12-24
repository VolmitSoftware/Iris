package art.arcane.iris.structure.placement;

import art.arcane.iris.structure.graph.StructureAssemblyResult;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CancellationException;

/** An offline assembly, with relative block coordinates and no references to live pack objects. */
public record AssemblyReplay(List<Step> steps, String outcome, int omitted) {
    public enum Action { CONNECT, PLACE, REJECT, FALLBACK, END }

    public record Footprint(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
        public static Footprint of(PlacedStructurePiece p) {
            return new Footprint(p.getMinX(), p.getMinY(), p.getMinZ(), p.getMaxX(), p.getMaxY(), p.getMaxZ());
        }
    }

    public record Socket(int x, int y, int z, String direction, String target, String pool) {}
    public record Step(Action action, String key, String reason, Socket socket, Footprint bounds) {}

    /** A number of pieces, as the outcome names it. */
    public static String counted(int pieces) {
        return pieces + (pieces == 1 ? " piece" : " pieces");
    }

    static final class Recorder {
        // Keep the complete layout even when a pathological pool produces many failed trials.
        private static final int DETAIL_LIMIT = 20_000;
        private final List<Step> steps = new ArrayList<>();
        private Socket socket;
        private int omitted;

        void connect(Socket source) {
            socket = source;
            add(Action.CONNECT, source.pool(), "Looking for " + source.target(), null);
        }

        void reject(String key, String reason) {
            add(Action.REJECT, key, reason, null);
        }

        void add(Action action, String key, String reason, PlacedStructurePiece piece) {
            if (Thread.currentThread().isInterrupted()) throw new CancellationException();
            if (steps.size() >= DETAIL_LIMIT && action != Action.PLACE) {
                omitted++;
                return;
            }
            steps.add(new Step(action, key, reason, socket, piece == null ? null : Footprint.of(piece)));
        }

        AssemblyReplay finish(StructureAssemblyResult result) {
            String summary = result.status() + " · " + counted(result.pieces().size())
                    + (result.selectedTheme().isBlank() ? "" : " · " + result.selectedTheme())
                    + (result.detail().isBlank() ? "" : " · " + result.detail());
            return new AssemblyReplay(List.copyOf(steps), summary, omitted);
        }
    }
}
