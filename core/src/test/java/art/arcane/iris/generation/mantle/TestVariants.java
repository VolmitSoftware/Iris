package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.procedural.PooledVariant;
import art.arcane.iris.generation.procedural.VariantSize;

import java.util.Optional;
import java.util.function.Supplier;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Variants of recipes that are not there, of a known size. */
final class TestVariants {
    private TestVariants() {
    }

    static PooledVariant of(int width, int height, int depth) {
        VariantSize size = size(width, height, depth, false);
        return of(size, () -> size);
    }

    /** @param bake is asked for the size of the baked object, which must fit into {@code largest} */
    static PooledVariant of(VariantSize largest, Supplier<VariantSize> bake) {
        PooledVariant variant = mock(PooledVariant.class);
        when(variant.largest()).thenReturn(Optional.of(largest));
        when(variant.size()).thenAnswer(ignored -> Optional.of(bake.get()));
        return variant;
    }

    static PooledVariant broken() {
        PooledVariant variant = mock(PooledVariant.class);
        when(variant.largest()).thenThrow(new IllegalArgumentException("Stem radius too large"));
        when(variant.size()).thenThrow(new IllegalArgumentException("Stem radius too large"));
        return variant;
    }

    /** An object that fills its box. */
    static VariantSize size(int width, int height, int depth, boolean shaped) {
        return new VariantSize(width, height, depth, -(height / 2), height - 1 - height / 2, shaped);
    }
}
