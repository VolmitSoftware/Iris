package art.arcane.iris.studio.jigsaw;

import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.studio.jigsaw.JigsawStudioPreviewPlanner.BlockPosition;
import art.arcane.iris.studio.jigsaw.JigsawStudioPreviewPlanner.BlockUpdate;
import art.arcane.iris.studio.jigsaw.JigsawStudioPreviewPlanner.PreviewBounds;
import art.arcane.iris.studio.jigsaw.JigsawStudioPreviewPlanner.PreviewPlan;
import art.arcane.iris.world.task.RegionScheduler;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

import static art.arcane.iris.studio.jigsaw.JigsawStudioPreviewPlanner.chunkX;
import static art.arcane.iris.studio.jigsaw.JigsawStudioPreviewPlanner.chunkZ;
import static art.arcane.iris.studio.jigsaw.JigsawStudioPreviewPlanner.updates;

public final class JigsawStudioPreviewRenderer {
    private final Map<UUID, RenderState> requests = new HashMap<>();
    private final RegionScheduler scheduler;

    JigsawStudioPreviewRenderer(RegionScheduler scheduler) {
        this.scheduler = Objects.requireNonNull(scheduler, "Jigsaw Studio scheduler");
    }


    public void render(
            World world,
            UUID requestId,
            long generation,
            PreviewPlan plan,
            Consumer<RenderResult> completion
    ) {
        World activeWorld = Objects.requireNonNull(world, "Jigsaw Studio preview world");
        UUID activeRequestId = Objects.requireNonNull(requestId, "Jigsaw Studio preview request ID");
        PreviewPlan activePlan = Objects.requireNonNull(plan, "Jigsaw Studio preview plan");
        Consumer<RenderResult> callback = Objects.requireNonNull(completion, "Jigsaw Studio preview callback");
        Map<BlockPosition, String> previous;
        Set<BlockPosition> uncertain;
        Map<Long, List<BlockUpdate>> updates;
        synchronized (this) {
            RenderState old = requests.get(activeRequestId);
            previous = old == null || !old.worldId().equals(activeWorld.getUID())
                    ? Map.of()
                    : old.blocks();
            uncertain = old == null || !old.worldId().equals(activeWorld.getUID())
                    ? Set.of()
                    : Set.copyOf(old.pending());
            updates = updates(previous, activePlan.blocks(), uncertain);
            Set<BlockPosition> pending = new HashSet<>();
            for (List<BlockUpdate> chunkUpdates : updates.values()) {
                for (BlockUpdate update : chunkUpdates) {
                    pending.add(update.position());
                }
            }
            requests.put(activeRequestId, new RenderState(
                    activeWorld.getUID(), generation, activePlan.blocks(), activePlan.bounds(), pending));
        }
        if (updates.isEmpty()) {
            callback.accept(new RenderResult(true, 0, ""));
            return;
        }
        AtomicInteger remaining = new AtomicInteger(updates.size());
        AtomicBoolean failed = new AtomicBoolean();
        for (Map.Entry<Long, List<BlockUpdate>> chunk : updates.entrySet()) {
            int chunkX = chunkX(chunk.getKey());
            int chunkZ = chunkZ(chunk.getKey());
            boolean scheduled = scheduler.runRegion(
                    activeWorld,
                    chunkX,
                    chunkZ,
                    () -> applyChunk(
                            activeWorld,
                            activeRequestId,
                            generation,
                            chunk.getValue(),
                            remaining,
                            failed,
                            callback));
            if (!scheduled) {
                failed.set(true);
                if (remaining.decrementAndGet() == 0) {
                    callback.accept(new RenderResult(
                            false,
                            activePlan.blocks().size(),
                            "One or more preview chunks could not be scheduled"));
                }
            }
        }
    }

    public synchronized PreviewBounds bounds(UUID requestId) {
        RenderState state = requests.get(requestId);
        return state == null ? null : state.bounds();
    }

    public synchronized boolean contains(UUID requestId, int x, int y, int z) {
        RenderState state = requests.get(requestId);
        return state != null && state.bounds().contains(x, y, z);
    }

    public void removeRequest(UUID requestId) {
        if (requestId == null) {
            return;
        }
        RenderState removed;
        synchronized (this) {
            removed = requests.remove(requestId);
        }
        if (removed != null) {
            World world = Bukkit.getWorld(removed.worldId());
            if (world != null) {
                clear(world, removalPositions(removed));
            }
        }
    }

    void forgetRequest(UUID requestId) {
        if (requestId == null) {
            return;
        }
        synchronized (this) {
            requests.remove(requestId);
        }
    }

    public void removeAll() {
        Map<UUID, RenderState> removed;
        synchronized (this) {
            removed = Map.copyOf(requests);
            requests.clear();
        }
        for (RenderState state : removed.values()) {
            World world = Bukkit.getWorld(state.worldId());
            if (world != null) {
                clear(world, removalPositions(state));
            }
        }
    }


    private void applyChunk(
            World world,
            UUID requestId,
            long generation,
            List<BlockUpdate> updates,
            AtomicInteger remaining,
            AtomicBoolean failed,
            Consumer<RenderResult> completion
    ) {
        int changed = 0;
        List<BlockPosition> applied = new ArrayList<>(updates.size());
        try {
            if (!isCurrent(world.getUID(), requestId, generation)) {
                return;
            }
            for (BlockUpdate update : updates) {
                Block block = world.getBlockAt(update.position().x(), update.position().y(), update.position().z());
                BlockData data = Bukkit.createBlockData(update.stateKey());
                block.setBlockData(data, false);
                applied.add(update.position());
                changed++;
            }
        } catch (RuntimeException exception) {
            failed.set(true);
            IrisLogging.reportError(exception);
        } finally {
            synchronized (this) {
                RenderState active = requests.get(requestId);
                if (active != null
                        && active.worldId().equals(world.getUID())
                        && active.generation() == generation) {
                    active.pending().removeAll(applied);
                }
            }
            if (remaining.decrementAndGet() == 0) {
                RenderState state;
                boolean pendingEmpty;
                synchronized (this) {
                    state = requests.get(requestId);
                    pendingEmpty = state != null && state.pending().isEmpty();
                }
                boolean current = state != null
                        && state.worldId().equals(world.getUID())
                        && state.generation() == generation;
                completion.accept(new RenderResult(
                        current && pendingEmpty && !failed.get(),
                        current ? state.blocks().size() : changed,
                        failed.get() || current && !pendingEmpty
                                ? "One or more preview blocks could not be rendered"
                                : ""));
            }
        }
    }

    private synchronized boolean isCurrent(UUID worldId, UUID requestId, long generation) {
        RenderState state = requests.get(requestId);
        return state != null && state.worldId().equals(worldId) && state.generation() == generation;
    }


    private void clear(World world, Set<BlockPosition> positions) {
        Map<Long, List<BlockUpdate>> updates = new HashMap<>();
        for (BlockPosition position : positions) {
            updates.computeIfAbsent(
                    JigsawStudioCapture.chunkKey(position.x() >> 4, position.z() >> 4),
                    ignored -> new ArrayList<>()).add(new BlockUpdate(position, JigsawStudioPreviewPlanner.AIR));
        }
        for (Map.Entry<Long, List<BlockUpdate>> chunk : updates.entrySet()) {
            scheduler.runRegion(world, chunkX(chunk.getKey()), chunkZ(chunk.getKey()), () -> {
                for (BlockUpdate update : chunk.getValue()) {
                    world.getBlockAt(
                                    update.position().x(),
                                    update.position().y(),
                                    update.position().z())
                            .setType(Material.AIR, false);
                }
            });
        }
    }

    private static Set<BlockPosition> removalPositions(RenderState state) {
        Set<BlockPosition> positions = new HashSet<>(state.blocks().keySet());
        positions.addAll(state.pending());
        return Set.copyOf(positions);
    }


    public record RenderResult(boolean successful, int blockCount, String failure) {
        public RenderResult {
            failure = failure == null ? "" : failure;
        }
    }

    private record RenderState(
            UUID worldId,
            long generation,
            Map<BlockPosition, String> blocks,
            PreviewBounds bounds,
            Set<BlockPosition> pending
    ) {
        private RenderState {
            Objects.requireNonNull(worldId, "Jigsaw Studio preview world ID");
            blocks = Map.copyOf(Objects.requireNonNull(blocks, "Jigsaw Studio preview state blocks"));
            bounds = Objects.requireNonNull(bounds, "Jigsaw Studio preview state bounds");
            pending = Objects.requireNonNull(pending, "Jigsaw Studio preview pending blocks");
        }
    }

}
