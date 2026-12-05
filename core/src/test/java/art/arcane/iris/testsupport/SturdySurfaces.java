package art.arcane.iris.testsupport;

import art.arcane.iris.generation.decoration.DecoratorPlatformHooks;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import org.junit.rules.ExternalResource;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Binds a platform surface rule for decoration tests: a state carries what sits on it, or hangs under it, only when
 * the test marked it sturdy on that face. No face fixer is bound, so a vine reaching one fails the test loudly.
 */
public final class SturdySurfaces extends ExternalResource {
    private final Set<NativeBlockState> sturdyTops = ConcurrentHashMap.newKeySet();
    private final Set<NativeBlockState> sturdyUndersides = ConcurrentHashMap.newKeySet();
    private DecoratorPlatformHooks.Bindings previous;

    private SturdySurfaces() {
    }

    public static SturdySurfaces bound() {
        return new SturdySurfaces();
    }

    public NativeBlockState sturdy(NativeBlockState state) {
        sturdyTops.add(state);
        sturdyUndersides.add(state);
        return state;
    }

    public void loseUnderside(NativeBlockState state) {
        sturdyUndersides.remove(state);
    }

    @Override
    protected void before() {
        previous = DecoratorPlatformHooks.bind(null, this::canGoOn);
    }

    @Override
    protected void after() {
        DecoratorPlatformHooks.restore(previous);
    }

    private boolean canGoOn(NativeBlockState surface, boolean upward) {
        return (upward ? sturdyTops : sturdyUndersides).contains(surface);
    }
}
