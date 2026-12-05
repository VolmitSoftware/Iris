package art.arcane.iris.generation.hydrology.water;

import art.arcane.iris.generation.hydrology.grid.CellHeap;

/** Where water held in a pond box spills: the lowest pass on the way from its floor out to the box edge or the sea. */
final class PondSpillways {
    private PondSpillways() {
    }

    static Spill spill(PondBox box, float[] ground, int floor, boolean[] exits) {
        int[] parent = new int[ground.length];
        drain(box, ground, exits, parent);
        return top(box, ground, floor, parent);
    }

    static float[] drain(PondBox box, float[] ground, boolean[] exits, int[] parent) {
        int count = ground.length;
        float[] filled = new float[count];
        boolean[] closed = new boolean[count];
        int[] around = new int[8];
        CellHeap open = new CellHeap(2 * (box.width() + box.depth()));
        for (int node = 0; node < count; node++) {
            if (box.ocean()[node] || (exits == null ? box.border(node) : exits[node])) {
                filled[node] = ground[node];
                parent[node] = -1;
                closed[node] = true;
                open.push(ground[node], node);
            }
        }
        while (!open.isEmpty()) {
            int node = open.pop();
            int neighbours = box.around(node, around);
            for (int index = 0; index < neighbours; index++) {
                int neighbour = around[index];
                if (!closed[neighbour]) {
                    closed[neighbour] = true;
                    parent[neighbour] = node;
                    filled[neighbour] = Math.max(ground[neighbour], filled[node]);
                    open.push(filled[neighbour], neighbour);
                }
            }
        }
        return filled;
    }

    static Spill top(PondBox box, float[] ground, int floor, int[] parent) {
        int top = floor;
        for (int node = floor; node >= 0; node = parent[node]) {
            if (ground[node] > ground[top]) {
                top = node;
            }
        }
        return new Spill(box.x(top), box.z(top), ground[top]);
    }

    record Spill(int x, int z, float height) {
    }
}
