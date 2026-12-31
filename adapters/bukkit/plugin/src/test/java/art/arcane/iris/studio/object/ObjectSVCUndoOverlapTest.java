package art.arcane.iris.studio.object;

import art.arcane.iris.world.task.J;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.event.world.WorldUnloadEvent;
import org.junit.Test;
import org.mockito.MockedStatic;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

/** Undoes a small paste and a large one laid over it. */
public class ObjectSVCUndoOverlapTest {
    private static final int LARGE = 5_000;

    private final BlockData before = mock(BlockData.class);
    private final BlockData small = mock(BlockData.class);
    private final BlockData large = mock(BlockData.class);
    private final Map<Block, BlockData> land = new HashMap<>();
    private final List<Block> blocks = new ArrayList<>();
    private final ObjectSVC undo = new ObjectSVC();

    @Test
    public void overlappingPastesUndoneTogetherLeaveTheLandAsItWas() {
        paste();
        ticking(scheduled -> undo.revertChanges(2));
        assertRestored();
    }

    @Test
    public void anUndoStartedWhileAnotherRunsLeavesTheLandAsItWas() {
        paste();
        ticking(scheduled -> {
            undo.revertChanges(1);
            undo.revertChanges(1);
        });
        assertRestored();
    }

    @Test
    public void aPasteOverAnUndoThatStillRunsCanBeUndoneItself() {
        paste();
        BlockData late = mock(BlockData.class);
        ticking(scheduled -> {
            undo.revertChanges(2);
            for (int tick = 0; tick < 3; tick++) {
                scheduled.poll().run();
            }
            Map<Block, BlockData> underLate = new HashMap<>(land);
            assertTrue(underLate.containsValue(large) && underLate.containsValue(before));
            land.replaceAll((block, data) -> late);
            undo.addChanges(underLate);
        });
        assertEquals(LARGE, Collections.frequency(land.values(), late));

        ticking(scheduled -> undo.revertChanges(1));
        assertRestored();
    }

    @Test
    public void nothingIsPutBackIntoAWorldThatIsGone() {
        paste();
        undo.on(new WorldUnloadEvent(blocks.getFirst().getWorld()));
        assertEquals(0, undo.getUndos().size());
    }

    @Test
    public void undoingOnePasteLeavesTheOneBelow() {
        paste();
        ticking(scheduled -> undo.revertChanges(1));
        for (int index = 0; index < LARGE; index++) {
            assertEquals(index < 10 ? small : before, land.get(blocks.get(index)));
        }
        assertEquals(1, undo.getUndos().size());
    }

    private void paste() {
        World world = mock(World.class);
        Map<Block, BlockData> underSmall = new HashMap<>();
        Map<Block, BlockData> underLarge = new HashMap<>();
        for (int index = 0; index < LARGE; index++) {
            Block block = mock(Block.class);
            when(block.getLocation()).thenReturn(new Location(world, index, 64, 0));
            when(block.getWorld()).thenReturn(world);
            doAnswer(invocation -> land.put(block, invocation.getArgument(0))).when(block).setBlockData(any(BlockData.class), anyBoolean());
            blocks.add(block);
            if (index < 10) {
                underSmall.put(block, before);
            }
            underLarge.put(block, index < 10 ? small : before);
            land.put(block, large);
        }
        undo.addChanges(underSmall);
        undo.addChanges(underLarge);
    }

    private void assertRestored() {
        for (Block block : blocks) {
            assertEquals(before, land.get(block));
        }
        assertEquals(0, undo.getUndos().size());
    }

    /** Runs what is scheduled tick by tick, in the order a server would. */
    private static void ticking(Consumer<Deque<Runnable>> command) {
        Deque<Runnable> scheduled = new ArrayDeque<>();
        try (MockedStatic<J> scheduling = mockStatic(J.class)) {
            scheduling.when(() -> J.runGlobal(any(Runnable.class))).thenAnswer(invocation -> scheduled.add(invocation.getArgument(0)));
            scheduling.when(() -> J.s(any(Runnable.class))).thenAnswer(invocation -> scheduled.add(invocation.getArgument(0)));
            scheduling.when(() -> J.s(any(Runnable.class), anyInt())).thenAnswer(invocation -> scheduled.add(invocation.getArgument(0)));
            scheduling.when(() -> J.runAt(any(Location.class), any(Runnable.class))).thenAnswer(invocation -> {
                invocation.getArgument(1, Runnable.class).run();
                return true;
            });
            command.accept(scheduled);
            while (!scheduled.isEmpty()) {
                scheduled.poll().run();
            }
        }
    }
}
