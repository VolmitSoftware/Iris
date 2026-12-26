package art.arcane.iris.generation.land;

import java.util.List;

/** A region takes its land from a dimension that is not there. */
public final class LandMissingException extends RuntimeException {
    private final String dimension;
    private final List<String> missing;

    /** @param missing the datapacks and mods that the land was made with and that are gone, empty when nothing is known */
    public LandMissingException(String dimension, List<String> missing) {
        super(missing.isEmpty()
                ? "There is no dimension " + dimension + " on this server that Iris does not make itself. A region of this world takes its land"
                + " from there. Add the datapack or mod that has it, or change the setting land of the region."
                : "The land of " + dimension + " needs " + String.join(", ", missing) + ". Put it back and start the server again.");
        this.dimension = dimension;
        this.missing = List.copyOf(missing);
    }

    public String dimension() {
        return dimension;
    }

    public List<String> missing() {
        return missing;
    }
}
