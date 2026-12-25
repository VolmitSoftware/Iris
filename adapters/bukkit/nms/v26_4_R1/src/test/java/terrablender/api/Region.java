package terrablender.api;

import java.util.List;
import java.util.function.Consumer;

/** Stand-in with the names that {@code LandPlacement} looks for. */
public record Region(String name, int weight, List<?> biomes) {
    public enum Type { OVERWORLD, NETHER }

    public String getName() {
        return name;
    }

    public Type getType() {
        return Type.OVERWORLD;
    }

    public int getWeight() {
        return weight;
    }

    public void addBiomes(Object registry, Consumer<Object> mapper) {
        biomes.forEach(mapper);
    }
}
