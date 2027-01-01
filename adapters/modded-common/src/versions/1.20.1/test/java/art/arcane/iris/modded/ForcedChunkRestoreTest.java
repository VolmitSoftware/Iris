package art.arcane.iris.modded;

import art.arcane.iris.testsupport.Bootstrap;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeModdedServer;
import net.minecraft.SharedConstants;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.ForcedChunksSavedData;
import net.minecraft.world.level.storage.DimensionDataStorage;
import org.junit.BeforeClass;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class ForcedChunkRestoreTest {
    @BeforeClass
    public static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    public void restoresVanillaAndLoaderTicketsForLateDimensions() {
        ServerLevel level = mock(ServerLevel.class);
        ServerChunkCache chunks = mock(ServerChunkCache.class);
        DimensionDataStorage storage = mock(DimensionDataStorage.class);
        when(level.getDataStorage()).thenReturn(storage);
        when(level.getChunkSource()).thenReturn(chunks);
        var data = new ForcedChunksSavedData();
        ChunkPos saved = new ChunkPos(-21, 8);
        data.getChunks().add(saved.toLong());
        when(storage.<ForcedChunksSavedData>get(any(), eq(ForcedChunksSavedData.FILE_ID))).thenReturn(data);

        var restored = new ArrayList<ForcedChunksSavedData>();
        NativeModdedServer.restoreForcedChunks(level, (world, entries) -> {
            assertSame(level, world);
            restored.add(entries);
        });

        verify(chunks).updateChunkForced(saved, true);
        assertEquals(List.of(data), restored);
    }
}
