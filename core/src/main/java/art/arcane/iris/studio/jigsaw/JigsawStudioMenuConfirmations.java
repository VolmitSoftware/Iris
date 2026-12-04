package art.arcane.iris.studio.jigsaw;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Destructive menu clicks only act when clicked twice within a short window; this remembers each player's first click.
 */
final class JigsawStudioMenuConfirmations {
    private static final long CONFIRM_WINDOW_NANOS = 10_000_000_000L;

    private final Map<UUID, PendingUnlink> pendingUnlinks = new ConcurrentHashMap<>();
    private final Map<UUID, PendingDelete> pendingDeletes = new ConcurrentHashMap<>();
    private final Map<UUID, PendingProjectDelete> pendingProjectDeletes = new ConcurrentHashMap<>();

    void requestUnlink(UUID playerId, UUID requestId, String workcellId, String pieceKey,
                       JigsawStudioMenuState.Membership membership) {
        pendingUnlinks.put(playerId, new PendingUnlink(
                requestId,
                workcellId,
                pieceKey,
                membership.poolKey(),
                membership.entryIndex(),
                System.nanoTime() + CONFIRM_WINDOW_NANOS));
    }

    void requestVariantDelete(UUID playerId, UUID requestId, String workcellId, String pieceKey) {
        pendingDeletes.put(playerId, new PendingDelete(
                requestId,
                workcellId,
                pieceKey,
                System.nanoTime() + CONFIRM_WINDOW_NANOS));
    }

    void requestProjectDelete(UUID playerId, UUID requestId) {
        pendingProjectDeletes.put(playerId, new PendingProjectDelete(
                requestId,
                System.nanoTime() + CONFIRM_WINDOW_NANOS));
    }

    boolean isUnlinkConfirmed(
            UUID playerId,
            UUID requestId,
            String workcellId,
            String pieceKey,
            JigsawStudioMenuState.Membership membership
    ) {
        PendingUnlink pending = pendingUnlinks.get(playerId);
        if (pending == null) {
            return false;
        }
        if (pending.expiresAtNanos() < System.nanoTime()) {
            pendingUnlinks.remove(playerId, pending);
            return false;
        }
        return pending.requestId().equals(requestId)
                && pending.workcellId().equals(workcellId)
                && pending.pieceKey().equals(pieceKey)
                && pending.poolKey().equals(membership.poolKey())
                && pending.entryIndex() == membership.entryIndex();
    }

    boolean isDeleteConfirmed(
            UUID playerId,
            UUID requestId,
            String workcellId,
            String pieceKey
    ) {
        PendingDelete pending = pendingDeletes.get(playerId);
        if (pending == null) {
            return false;
        }
        if (pending.expiresAtNanos() < System.nanoTime()) {
            pendingDeletes.remove(playerId, pending);
            return false;
        }
        return pending.requestId().equals(requestId)
                && pending.workcellId().equals(workcellId)
                && pending.pieceKey().equals(pieceKey);
    }

    boolean isProjectDeleteConfirmed(UUID playerId, UUID requestId) {
        PendingProjectDelete pending = pendingProjectDeletes.get(playerId);
        if (pending == null) {
            return false;
        }
        if (pending.expiresAtNanos() < System.nanoTime()) {
            pendingProjectDeletes.remove(playerId, pending);
            return false;
        }
        return pending.requestId().equals(requestId);
    }

    void purgeExpired(UUID playerId) {
        PendingUnlink unlink = pendingUnlinks.get(playerId);
        if (unlink != null && unlink.expiresAtNanos() < System.nanoTime()) {
            pendingUnlinks.remove(playerId, unlink);
        }
        PendingDelete delete = pendingDeletes.get(playerId);
        if (delete != null && delete.expiresAtNanos() < System.nanoTime()) {
            pendingDeletes.remove(playerId, delete);
        }
        PendingProjectDelete projectDelete = pendingProjectDeletes.get(playerId);
        if (projectDelete != null && projectDelete.expiresAtNanos() < System.nanoTime()) {
            pendingProjectDeletes.remove(playerId, projectDelete);
        }
    }

    void clear(UUID playerId) {
        pendingUnlinks.remove(playerId);
        pendingDeletes.remove(playerId);
        pendingProjectDeletes.remove(playerId);
    }

    void clearAll() {
        pendingUnlinks.clear();
        pendingDeletes.clear();
        pendingProjectDeletes.clear();
    }

    private record PendingUnlink(
            UUID requestId,
            String workcellId,
            String pieceKey,
            String poolKey,
            int entryIndex,
            long expiresAtNanos
    ) {
    }

    private record PendingDelete(
            UUID requestId,
            String workcellId,
            String pieceKey,
            long expiresAtNanos
    ) {
    }

    private record PendingProjectDelete(UUID requestId, long expiresAtNanos) {
    }
}
