package art.arcane.iris.generation.geometry;

/** The vertical extent of a world: its lowest block, the block above its highest, and the distance between them. */
public interface WorldHeights {
    int getMinHeight();

    int getMaxHeight();

    int getHeight();
}
