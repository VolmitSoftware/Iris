package art.arcane.iris.studio;

import art.arcane.iris.world.runtime.WorldDeletionQueue;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

final class RecordingDeletionQueue implements WorldDeletionQueue {
    final List<String> queuedFamilies = new ArrayList<>();

    @Override
    public int queueExactForStartupDeletion(Collection<String> worldNames) {
        throw new UnsupportedOperationException("Studio queues whole world families");
    }

    @Override
    public int queueFamilyForStartupDeletion(Collection<String> worldNames) {
        queuedFamilies.addAll(worldNames);
        return worldNames.size();
    }
}
