package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.cave.field.HeightBand;
import art.arcane.iris.generation.context.ChunkContext;
import art.arcane.iris.generation.context.IrisContext;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.generation.runtime.IrisEngineMantle;
import art.arcane.volmlib.util.mantle.flag.ReservedFlag;
import art.arcane.volmlib.util.mantle.runtime.MantleChunk;
import art.arcane.volmlib.util.mantle.runtime.MantleHooks;
import art.arcane.volmlib.util.matter.Matter;

import java.util.function.Function;

/** Carves a chunk into a copy that is thrown away once it was read. The chunk itself need not exist. */
record CarvedCopy(Engine engine) {
    private static final int CHUNK = 16;

    /** @param band the heights to carve. Water caves are only cut where it is {@link HeightBand#UNLIMITED}. */
    <T> T read(IrisComplex complex, int chunkX, int chunkZ, HeightBand band, Function<MantleChunk<Matter>, T> reader) {
        EngineMantle mantle = engine.getMantle();
        IrisContext current = IrisContext.get();
        long session = current == null ? 0L : current.getGenerationSessionId();
        ChunkContext context = new ChunkContext(chunkX << 4, chunkZ << 4, complex, session, false, ChunkContext.PrefillPlan.NONE, null);
        MantleChunk<Matter> chunk = new MantleChunk<>(engine.getHeight() + CHUNK - 1 >> 4, chunkX, chunkZ,
                IrisEngineMantle.createRuntimeDataAdapter(engine.getData()), MantleHooks.NONE);
        try (IrisContext.Scope contextScope = IrisContext.open(engine, session, context);
             MantleWriter writer = MantleWriter.around(mantle, mantle.getMantle(), chunk, chunkX, chunkZ, 0)) {
            if (mantle.getRegisteredComponents().get(ReservedFlag.CARVED) instanceof MantleCarvingComponent caves && caves.isEnabled()) {
                caves.carve(writer, chunkX, chunkZ, context, band);
            }
            if (band == HeightBand.UNLIMITED) {
                MantleHydrologyComponent.writeWaterCaves(writer, complex, complex.getHydrologyRuntime(), chunkX, chunkZ);
            }
            return reader.apply(chunk);
        }
    }
}
