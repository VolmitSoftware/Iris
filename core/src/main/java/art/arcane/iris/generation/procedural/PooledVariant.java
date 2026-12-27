package art.arcane.iris.generation.procedural;

import art.arcane.iris.generation.cache.HeapBytes;
import art.arcane.iris.generation.cache.WeakLruParticipant;
import art.arcane.iris.generation.memory.MemoryBudget;
import art.arcane.iris.generation.runtime.GenerationMeter;
import art.arcane.iris.structure.object.IrisObject;
import com.google.gson.JsonParseException;

import java.util.Optional;
import java.util.function.Supplier;

/**
 * One variant of a recipe, baked when its blocks are first asked for. All of them share one budget participant; a
 * released one is baked again from its seed, which gives the same object.
 */
public final class PooledVariant extends WeakLruParticipant.Slot {
    private static final WeakLruParticipant BAKED = new WeakLruParticipant("Procedural object variants", MemoryBudget::get);
    private static final long EMPTY_BYTES = HeapBytes.object(HeapBytes.REFERENCE);

    private final ProceduralVariants recipe;
    private final int index;
    private final ProceduralInputs inputs;
    private volatile Optional<IrisObject> baked;
    /** Kept when the object itself is released. Null until they are known. */
    private volatile Optional<VariantSize> largest;
    private volatile Optional<VariantSize> size;
    /** What is wrong with the recipe, which stays wrong; null when nothing is known to be. */
    private volatile RuntimeException failure;

    PooledVariant(ProceduralVariants recipe, int index, ProceduralInputs inputs) {
        this.recipe = recipe;
        this.index = index;
        this.inputs = inputs;
    }

    /** The object; empty when it has no blocks or does not suit the room. A recipe that is wrong fails every time, without being tried again. */
    Optional<IrisObject> object() {
        Optional<IrisObject> current = baked;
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
            Optional<IrisObject> fresh = GenerationMeter.loading(() -> checked(() -> recipe.variant(index, inputs)));
            long nanos = System.nanoTime() - started;
            size = fresh.map(VariantSize::of);
            BAKED.retain(this, () -> baked = fresh, EMPTY_BYTES + fresh.map(IrisObject::retainedBytes).orElse(0L), nanos);
            return fresh;
        }
    }

    /** Room the object is never larger than, known without baking it; empty when it has no blocks. */
    public Optional<VariantSize> largest() {
        Optional<VariantSize> known = largest;
        if (known == null) {
            known = checked(() -> recipe.largest(index, inputs));
            largest = known;
        }
        return known;
    }

    /** The room the object takes, for which it is baked once; empty when it has no blocks. */
    public Optional<VariantSize> size() {
        Optional<VariantSize> known = size;
        if (known == null) {
            object();
            known = size;
        }
        return known;
    }

    private <T> Optional<T> checked(Supplier<Optional<T>> work) {
        if (failure == null) {
            try {
                return work.get();
            } catch (IllegalArgumentException | JsonParseException wrongRecipe) {
                failure = wrongRecipe;
            }
        }
        recipe.failed(inputs, failure);
        return Optional.empty();
    }

    @Override
    protected void release() {
        baked = null;
    }
}
