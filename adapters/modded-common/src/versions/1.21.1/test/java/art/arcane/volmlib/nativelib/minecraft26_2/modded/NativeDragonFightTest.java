package art.arcane.volmlib.nativelib.minecraft26_2.modded;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.dimension.end.EndDragonFight;
import org.junit.Test;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class NativeDragonFightTest {
    @Test
    public void aNewWorldHasItsFightAhead() {
        assertEquals(EndDragonFight.Data.DEFAULT, new NativeDragonFight().fight());
    }

    @Test
    public void aFightIsReadAsItWasSaved() {
        EndDragonFight.Data fight = new EndDragonFight.Data(false, true, true, false,
                Optional.of(new UUID(1L, 2L)), Optional.of(new BlockPos(0, 63, 0)), Optional.of(List.of(4, 9)));
        NativeDragonFight kept = new NativeDragonFight();
        kept.keep(fight);

        assertTrue(kept.isDirty());
        assertEquals(fight, NativeDragonFight.load(kept.save(new CompoundTag(), null), null).fight());
    }
}
