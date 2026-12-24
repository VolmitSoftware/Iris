package art.arcane.iris.generation.procedural;

import art.arcane.iris.generation.cache.HeapBytes;
import art.arcane.iris.generation.cache.WeakLruParticipant;
import art.arcane.iris.generation.memory.MemoryBudget;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.volmlib.util.collection.KList;

import java.util.function.Supplier;

/**
 * Baked variants of one recipe. All recipes share one budget participant; released variants are baked again from
 * their seed, which gives the same objects.
 */
final class BakedVariants extends WeakLruParticipant.Slot {
    private static final WeakLruParticipant BAKED = new WeakLruParticipant("Procedural object variants", MemoryBudget::get);

    private volatile KList<IrisObject> baked;

    KList<IrisObject> get(Supplier<KList<IrisObject>> bake) {
        KList<IrisObject> current = baked;
        if (current != null) {
            BAKED.hit(this);
            return current;
        }
        synchronized (this) {
            current = baked;
            if (current != null) {
                BAKED.hit(this);
                return current;
            }
            long started = System.nanoTime();
            KList<IrisObject> fresh = bake.get();
            long nanos = System.nanoTime() - started;
            BAKED.retain(this, () -> baked = fresh, weigh(fresh), nanos);
            return fresh;
        }
    }

    private static long weigh(KList<IrisObject> variants) {
        long bytes = HeapBytes.object(HeapBytes.REFERENCE + Integer.BYTES) + HeapBytes.array(variants.size(), HeapBytes.REFERENCE);
        for (IrisObject variant : variants) {
            bytes += variant.retainedBytes();
        }
        return bytes;
    }

    @Override
    protected void release() {
        baked = null;
    }
}
