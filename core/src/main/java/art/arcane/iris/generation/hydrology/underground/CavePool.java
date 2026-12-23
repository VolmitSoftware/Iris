package art.arcane.iris.generation.hydrology.underground;

/**
 * One body of standing fluid.
 *
 * @param level   height of its surface
 * @param wet     fluid cells
 * @param walls   rock that holds them
 * @param cleared rock above the surface that a cut pool removes
 * @param area    columns at the surface
 */
record CavePool(int level, long[] wet, long[] walls, long[] cleared, int area) {
}
