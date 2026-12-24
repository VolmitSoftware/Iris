package art.arcane.iris.world.boat;

public enum BoatState {
    IN_WATER,
    UNDER_WATER,
    UNDER_FLOWING_WATER,
    ON_LAND,
    IN_AIR;

    public boolean submerged() {
        return this == UNDER_WATER || this == UNDER_FLOWING_WATER;
    }
}
