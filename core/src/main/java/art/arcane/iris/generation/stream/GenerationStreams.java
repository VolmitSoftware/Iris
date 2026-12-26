package art.arcane.iris.generation.stream;

import art.arcane.iris.generation.memory.MemoryBudget;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.generation.context.ChunkContext;
import art.arcane.volmlib.util.function.Function3;
import art.arcane.volmlib.util.stream.ProceduralStream;

public final class GenerationStreams {
    private GenerationStreams() {
    }

    /**
     * A column cache under the memory budget. The budget holds it weakly, so it stays registered while the caller
     * keeps the returned stream.
     */
    public static <T> CachedStream2D<T> cache2D(ProceduralStream<T> stream, String name, Engine engine) {
        CachedStream2D<T> cached = new CachedStream2D<>(name, engine, stream);
        MemoryBudget.get().register(cached);
        return cached;
    }

    /**
     * A column cache under the memory budget. The budget holds it weakly, so it stays registered while the caller
     * keeps the returned stream.
     */
    public static CachedDoubleStream2D cache2DDouble(ProceduralStream<Double> stream, String name, Engine engine) {
        CachedDoubleStream2D cached = new CachedDoubleStream2D(name, engine, stream);
        MemoryBudget.get().register(cached);
        return cached;
    }

    public static <T> ProceduralStream<T> contextInjecting(ProceduralStream<T> stream, Engine engine, IrisComplex complex,
                                                            Function3<ChunkContext, Integer, Integer, T> contextAccessor) {
        return new ContextInjectingStream<>(stream, engine, complex, contextAccessor);
    }
}
