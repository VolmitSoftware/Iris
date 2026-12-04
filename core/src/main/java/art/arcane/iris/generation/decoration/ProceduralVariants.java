package art.arcane.iris.generation.decoration;

import art.arcane.iris.generation.cache.HeapBytes;
import art.arcane.iris.generation.cache.WeakLruParticipant;
import art.arcane.iris.generation.memory.MemoryBudget;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.volmlib.util.collection.KList;

import java.util.function.Supplier;

/**
 * The baked variant pool of one procedural formation, tree or crystal definition. Every pool shares one budget
 * participant; a released pool is baked again from its seed, which gives the same variants.
 */
public final class ProceduralVariants extends WeakLruParticipant.Slot {
    private static final WeakLruParticipant BAKED = new WeakLruParticipant("Procedural object variants", MemoryBudget::get);

    private volatile KList<IrisObject> baked;

    public KList<IrisObject> get(Supplier<KList<IrisObject>> bake) {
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
