package art.arcane.iris.generation.land;

import art.arcane.iris.generation.datapack.terrain.LandDimension;

/**
 * A dimension whose land regions show.
 *
 * @param id     its place in {@link LandRuntime#lands}
 * @param offset how far the whole land moves up so that its sea lies at the fluidHeight in world Y; 0 without a sea.
 *               {@code IrisDimension.getFluidHeight()} counts from the world's bottom instead
 */
public record Land(int id, String dimension, LandDimension source, int offset) {
}
