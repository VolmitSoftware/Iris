package art.arcane.iris.generation.mantle;

/** One chunk a component runs in past its common radius, and the chunks it may read, write or clear from there. */
public record DistantInvocation(int chunkX, int chunkZ, ChunkArea touches) {
}
