package art.arcane.iris.world.pregen;

/** Hands out the pregeneration cache for a world: the one the server keeps for it, or a freshly opened one. */
public interface PregenCaches {
    PregenCache forWorld(String worldIdentity);
}
