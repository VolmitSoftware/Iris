package art.arcane.volmlib.nativelib.minecraft26_2.modded;

import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.ByteTag;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntArrayTag;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.PoolElementStructurePiece;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.pieces.PiecesContainer;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceType;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class NativeStructureReplayTest {
    private static final BlockPos IN_CHUNK = new BlockPos(15, 10, 1);
    private static final BlockPos IN_NEXT_CHUNK = new BlockPos(18, 10, 1);

    private final Map<BlockPos, BlockState> previous = new HashMap<>();
    private StructurePieceSerializationContext context;
    private NativeStructureReplay replay;

    @BeforeClass
    public static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Before
    public void open() {
        context = mock(StructurePieceSerializationContext.class);
        replay = new NativeStructureReplay(context, new ChunkPos(0, 0), previous::get);
    }

    @Test
    public void aHutGetsItsMobsAgain() {
        StructureStart start = start(piece(StructurePieceType.SWAMPLAND_HUT, 10, "Witch", "Cat"));

        CompoundTag replayed = replayed(start);

        assertEquals(ByteTag.valueOf(false), replayed.get("Witch"));
        assertEquals(ByteTag.valueOf(false), replayed.get("Cat"));
        assertEquals("the stored start keeps what it knows", ByteTag.valueOf(true),
                start.getPieces().getFirst().createTag(context).get("Witch"));
    }

    @Test
    public void piecesOutsideTheChunkAreLeftAlone() {
        StructureStart start = start(piece(StructurePieceType.SWAMPLAND_HUT, 40, "Witch", "Cat"));

        assertSame(start, replay.unplaced(start));
    }

    @Test
    public void onlyPiecesThatChangeWhileTheyArePlacedAreCopied() {
        StructurePiece jigsaw = mock(PoolElementStructurePiece.class);
        when(jigsaw.getBoundingBox()).thenReturn(new BoundingBox(4, 8, 0, 9, 14, 6));
        StructureStart jigsaws = start(jigsaw);
        StructurePiece stairs = piece(StructurePieceType.MINE_SHAFT_STAIRS, 10);

        assertSame(jigsaws, replay.unplaced(jigsaws));
        assertNotSame(stairs, replay.unplaced(start(stairs)).getPieces().getFirst());
    }

    @Test
    public void aCorridorGetsItsSpawnerBackInTheChunkThatHadIt() {
        previous.put(IN_CHUNK, state(Blocks.SPAWNER));

        assertEquals(ByteTag.valueOf(false), replayed(start(corridor())).get("hps"));
    }

    @Test
    public void aCorridorWithItsSpawnerInAnotherChunkGetsNoSecondOne() {
        previous.put(IN_NEXT_CHUNK, state(Blocks.SPAWNER));

        assertEquals(ByteTag.valueOf(true), replayed(start(corridor())).get("hps"));
    }

    @Test
    public void aCorridorWithoutAnySpawnerLeftGetsOne() {
        assertEquals(ByteTag.valueOf(false), replayed(start(corridor())).get("hps"));
    }

    @Test
    public void aFortressTurnGetsAChestOnlyWhereItHadOne() {
        StructureStart start = start(piece(StructurePieceType.NETHER_FORTRESS_CASTLE_SMALL_CORRIDOR_LEFT_TURN, 10));
        assertEquals(ByteTag.valueOf(false), replayed(start).get("Chest"));

        previous.put(IN_CHUNK, state(Blocks.CHEST));

        assertEquals(ByteTag.valueOf(true), replayed(start).get("Chest"));
    }

    private CompoundTag replayed(StructureStart start) {
        StructureStart unplaced = replay.unplaced(start);
        assertNotSame(start, unplaced);
        assertEquals(start.getChunkPos(), unplaced.getChunkPos());
        assertEquals(start.getReferences(), unplaced.getReferences());
        assertEquals(start.getPieces().getFirst().getBoundingBox(), unplaced.getPieces().getFirst().getBoundingBox());
        return unplaced.getPieces().getFirst().createTag(context);
    }

    private StructurePiece corridor() {
        return piece(StructurePieceType.MINE_SHAFT_CORRIDOR, 10, "sc", "hps");
    }

    private StructurePiece piece(StructurePieceType type, int minX, String... set) {
        CompoundTag tag = new CompoundTag();
        tag.put("BB", new IntArrayTag(new int[]{minX, 8, 0, minX + 10, 14, 6}));
        tag.putInt("O", 2);
        tag.putInt("GD", 1);
        tag.putInt("Num", 2);
        for (String key : set) {
            tag.putBoolean(key, true);
        }
        return type.load(context, tag);
    }

    private static StructureStart start(StructurePiece piece) {
        return new StructureStart(mock(Structure.class), new ChunkPos(0, 0), 1, new PiecesContainer(List.of(piece)));
    }

    private static BlockState state(Block block) {
        return block.defaultBlockState();
    }
}
