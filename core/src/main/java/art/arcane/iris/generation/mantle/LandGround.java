package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.datapack.material.BlockStates;
import art.arcane.iris.generation.datapack.terrain.ColumnMove;
import art.arcane.iris.generation.datapack.terrain.LandBlocks;
import art.arcane.iris.generation.datapack.terrain.LandMover;
import art.arcane.iris.generation.land.Land;
import art.arcane.iris.generation.land.LandPlan;
import art.arcane.iris.generation.land.LandRock;
import art.arcane.iris.generation.land.LandRuntime;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;

/** The blocks of land columns as they stand in the world, asked for before the land is written. Heights count from the bottom of the world. */
final class LandGround {
    private static final int CHUNK_MASK = 15;

    private final LandRuntime runtime;
    private final int minHeight;
    private Column last;

    LandGround(LandRuntime runtime, int minHeight) {
        this.runtime = runtime;
        this.minHeight = minHeight;
    }

    boolean isLand(int x, int z) {
        return runtime.plan().owner(x, z) != LandPlan.IRIS;
    }

    /** Null for air. */
    NativeBlockState block(int x, int y, int z) {
        Column column = column(x, z);
        int block = column.block(y + minHeight);
        return column.states().isAir(block) ? null : runtime.palette(column.land()).state(block);
    }

    /** Whether the land has a cave here, dry or flooded. */
    boolean isHollow(int x, int y, int z) {
        Column column = column(x, z);
        int worldY = y + minHeight;
        return worldY < column.ground() && !column.states().blocksMotion(column.block(worldY));
    }

    private Column column(int x, int z) {
        Column column = last;
        if (column == null || column.x() != x || column.z() != z) {
            Land land = runtime.lands().get(runtime.plan().owner(x, z));
            int chunkX = x >> 4;
            int chunkZ = z >> 4;
            LandBlocks blocks = column != null && column.land() == land && column.x() >> 4 == chunkX && column.z() >> 4 == chunkZ
                    ? column.blocks() : runtime.chunk(land, chunkX, chunkZ);
            column = Column.of(land, blocks, LandMover.move(blocks, runtime.plan()::shift, x & CHUNK_MASK, z & CHUNK_MASK), x, z);
            last = column;
        }
        return column;
    }

    private record Column(Land land, LandBlocks blocks, ColumnMove move, int x, int z, LandRock rock) {
        private static Column of(Land land, LandBlocks blocks, ColumnMove move, int x, int z) {
            return new Column(land, blocks, move, x, z, LandRock.of(blocks, land.source().states(), x & CHUNK_MASK, z & CHUNK_MASK));
        }

        private BlockStates states() {
            return land.source().states();
        }

        /** The first free world Y above the ground. */
        private int ground() {
            return move.ground() + land.offset();
        }

        private int block(int worldY) {
            int landY = worldY - land.offset();
            return rock.shown(landY, LandMover.shown(blocks, states(), move, x & CHUNK_MASK, landY, z & CHUNK_MASK));
        }
    }
}
