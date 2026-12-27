package art.arcane.iris.generation.hydrology.grid;

/** The natural ground of a box of blocks, read between the nodes of a lattice. */
public final class LatticeGround {
    private final float[] nodes;
    private final int originX;
    private final int originZ;
    private final int step;
    private final int width;

    private LatticeGround(float[] nodes, int originX, int originZ, int step, int width) {
        this.nodes = nodes;
        this.originX = originX;
        this.originZ = originZ;
        this.step = step;
        this.width = width;
    }

    public static LatticeGround of(HeightLattice lattice, int minX, int minZ, int maxX, int maxZ) {
        int step = lattice.cell();
        int firstI = Math.floorDiv(minX, step);
        int firstJ = Math.floorDiv(minZ, step);
        int width = Math.floorDiv(maxX, step) + 2 - firstI;
        int depth = Math.floorDiv(maxZ, step) + 2 - firstJ;
        HydrologySampleBuffer samples = new HydrologySampleBuffer(width * depth);
        lattice.fill(firstI, firstJ, width, depth, samples);
        return new LatticeGround(samples.height(), firstI * step, firstJ * step, step, width);
    }

    public double height(int x, int z) {
        int i = (x - originX) / step;
        int j = (z - originZ) / step;
        float u = (x - originX) / (float) step - i;
        float v = (z - originZ) / (float) step - j;
        int node = j * width + i;
        return (1f - v) * ((1f - u) * nodes[node] + u * nodes[node + 1]) + v * ((1f - u) * nodes[node + width] + u * nodes[node + width + 1]);
    }
}
