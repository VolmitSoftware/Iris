package art.arcane.iris.world.history;

record RegenerationPosition(int x, int z) {
    boolean isWithin(int reach, int chunkX, int chunkZ) {
        return Math.abs(x - chunkX) <= reach && Math.abs(z - chunkZ) <= reach;
    }
}
