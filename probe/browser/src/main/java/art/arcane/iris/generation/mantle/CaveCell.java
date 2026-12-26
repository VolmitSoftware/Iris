package art.arcane.iris.generation.mantle;

import art.arcane.volmlib.util.matter.MatterCavern;

/** What Studio shows of one block of a cave. The order is part of what it reads. */
public enum CaveCell {
    ROCK, OPEN, PILLAR, WATER, LAVA, PALETTE, REJECTED;

    /** What a carved block shows once {@code terrain} has settled its pool. */
    static CaveCell of(MatterCavern cavern, int x, int y, int z, NamedCaveFluid.Terrain terrain) {
        boolean pool = NamedCaveFluid.requiresSupport(cavern);
        return switch ((pool ? NamedCaveFluid.resolve(cavern, x, y, z, terrain) : cavern).getLiquid()) {
            case 1 -> PALETTE;
            case 2 -> LAVA;
            case NamedCaveFluid.WATER -> WATER;
            default -> pool ? REJECTED : OPEN;
        };
    }
}
