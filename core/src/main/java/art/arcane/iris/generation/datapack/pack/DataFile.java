package art.arcane.iris.generation.datapack.pack;

/** A registry entry as the current format writes it, with the pack and the path it was read from. */
public record DataFile(String id, String origin, Json json) {
}
