package art.arcane.iris.testsupport;

import art.arcane.iris.platform.generation.PlatformChunkGenerator;
import org.bukkit.World;
import org.bukkit.generator.ChunkGenerator;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

/**
 * Iris recognises its worlds by the generator Bukkit reports for them, so a test world becomes an Iris world by
 * reporting a generator that is both a Bukkit and an Iris generator.
 */
public final class IrisWorldGenerators {
    private IrisWorldGenerators() {
    }

    public static PlatformChunkGenerator generatorOf(World world) {
        PlatformChunkGenerator generator = generator();
        attach(world, generator);
        return generator;
    }

    public static PlatformChunkGenerator generator() {
        return (PlatformChunkGenerator) mock(ChunkGenerator.class,
                withSettings().extraInterfaces(PlatformChunkGenerator.class));
    }

    public static void attach(World world, PlatformChunkGenerator generator) {
        when(world.getGenerator()).thenReturn((ChunkGenerator) generator);
    }
}
