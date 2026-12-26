package art.arcane.iris.generation.datapack.height;

/** The space a dimension fills with land, and its sea level. */
public record Heights(int minY, int height, int seaLevel) {
    public int maxY() {
        return minY + height - 1;
    }
}
