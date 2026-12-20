package art.arcane.iris.generation.runtime;

import art.arcane.iris.localization.C;
import art.arcane.iris.platform.bukkit.plugin.VolmitSender;
import org.junit.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

public class IrisEngineStatusTest {
    @Test
    public void serverTotalAndWorldLinesUseTheSameSample() {
        var worlds = List.of(world("explored[2]", 250), world("quiet", 5));
        var aggregate = EngineTelemetrySnapshot.aggregate(worlds);
        var metrics = new IrisEngineStatus.MaintenanceMetrics(0, 0, aggregate.loadedChunks(), 2, 0, 0, 0, 0, worlds);
        VolmitSender sender = mock(VolmitSender.class);
        IrisEngineStatus.sendWorlds(sender, metrics);
        ArgumentCaptor<String> lines = ArgumentCaptor.forClass(String.class);
        verify(sender, times(5)).sendMessage(lines.capture());
        var output = lines.getAllValues().stream().map(C::stripColor).toList();
        assertTrue(output.toString(), output.get(2).contains("255"));
        assertEquals("World explored[2] has 250 loaded chunks.", output.get(3));
        assertEquals("World quiet has 5 loaded chunks.", output.get(4));
    }

    private static EngineTelemetrySnapshot world(String name, long chunks) {
        return new EngineTelemetrySnapshot(1, name, name, "overworld", true, false, false, false, chunks,
                0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, Map.of());
    }
}
