package art.arcane.iris.generation.hydrology.underground;

import art.arcane.iris.generation.hydrology.grid.DemGrid;
import art.arcane.iris.generation.hydrology.water.Pond;
import art.arcane.iris.generation.hydrology.water.PondMask;
import art.arcane.iris.generation.hydrology.water.Reach;

import java.util.Arrays;
import java.util.List;

/** What lies over a cave in the map of a window: the ground, and the beds of rivers and ponds. */
final class RockCover {
    private static final float BANK = 4f;
    private static final int BED_CELL = 4;
    /** Cells from a point to the farthest corner around it, so no bed slips between two cells. */
    private static final float HALF_DIAGONAL = 0.71f;

    private final DemGrid ground;
    private final int bedWidth;
    private final int bedDepth;
    private final float[] beds;

    /** @param ownRiver id of a river that runs into the cave and does not count as cover, or 0 */
    RockCover(DemGrid ground, List<Reach> reaches, List<Pond> ponds, long ownRiver) {
        this.ground = ground;
        this.bedWidth = (ground.width() - 1) * ground.cell() / BED_CELL + 1;
        this.bedDepth = (ground.depth() - 1) * ground.cell() / BED_CELL + 1;
        this.beds = new float[bedWidth * bedDepth];
        Arrays.fill(beds, Float.POSITIVE_INFINITY);
        for (Reach reach : reaches) {
            if (ownRiver != 0L && reach.id() == ownRiver) {
                continue;
            }
            for (int point = 0; point < reach.xs().length; point += 2) {
                bed(reach.xs()[point], reach.zs()[point], reach.halfWidth()[point] + BANK, reach.grade()[point] - reach.depth()[point]);
            }
        }
        for (Pond pond : ponds) {
            PondMask mask = pond.mask();
            for (int j = 0; j < mask.depth(); j++) {
                for (int i = 0; i < mask.width(); i++) {
                    if (mask.node(i, j)) {
                        bed(mask.originX() + i * mask.step(), mask.originZ() + j * mask.step(), mask.step() + BANK, pond.floor());
                    }
                }
            }
        }
    }

    private void bed(float x, float z, float radius, float height) {
        float centreX = (x - ground.originX()) / BED_CELL;
        float centreZ = (z - ground.originZ()) / BED_CELL;
        float reach = radius / BED_CELL;
        for (int j = Math.max(0, (int) Math.ceil(centreZ - reach)); j <= Math.min(bedDepth - 1, (int) Math.floor(centreZ + reach)); j++) {
            for (int i = Math.max(0, (int) Math.ceil(centreX - reach)); i <= Math.min(bedWidth - 1, (int) Math.floor(centreX + reach)); i++) {
                if ((i - centreX) * (i - centreX) + (j - centreZ) * (j - centreZ) <= reach * reach) {
                    beds[j * bedWidth + i] = Math.min(beds[j * bedWidth + i], height);
                }
            }
        }
    }

    /** The lowest ground within some blocks, or negative infinity past the edge of the map. */
    float ground(float x, float z, float radius) {
        int cell = ground.cell();
        int minI = (int) Math.floor((x - radius - ground.originX()) / cell);
        int maxI = (int) Math.ceil((x + radius - ground.originX()) / cell);
        int minJ = (int) Math.floor((z - radius - ground.originZ()) / cell);
        int maxJ = (int) Math.ceil((z + radius - ground.originZ()) / cell);
        if (minI < 0 || minJ < 0 || maxI >= ground.width() || maxJ >= ground.depth()) {
            return Float.NEGATIVE_INFINITY;
        }
        float lowest = Float.POSITIVE_INFINITY;
        for (int j = minJ; j <= maxJ; j++) {
            for (int i = minI; i <= maxI; i++) {
                lowest = Math.min(lowest, ground.get(i, j));
            }
        }
        return lowest;
    }

    /** The lowest river or pond bed within some blocks, or positive infinity where there is none. */
    float bed(float x, float z, float radius) {
        float centreX = (x - ground.originX()) / BED_CELL;
        float centreZ = (z - ground.originZ()) / BED_CELL;
        float reach = radius / BED_CELL + HALF_DIAGONAL;
        if (centreX < reach || centreZ < reach || centreX > bedWidth - 1 - reach || centreZ > bedDepth - 1 - reach) {
            return Float.NEGATIVE_INFINITY;
        }
        float lowest = Float.POSITIVE_INFINITY;
        for (int j = (int) Math.ceil(centreZ - reach); j <= centreZ + reach; j++) {
            for (int i = (int) Math.ceil(centreX - reach); i <= centreX + reach; i++) {
                if ((i - centreX) * (i - centreX) + (j - centreZ) * (j - centreZ) <= reach * reach) {
                    lowest = Math.min(lowest, beds[j * bedWidth + i]);
                }
            }
        }
        return lowest;
    }
}
