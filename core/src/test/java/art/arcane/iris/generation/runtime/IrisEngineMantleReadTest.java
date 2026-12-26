package art.arcane.iris.generation.runtime;

import art.arcane.iris.pack.loading.IrisData;
import art.arcane.volmlib.util.mantle.runtime.MantleDataAdapter;
import art.arcane.volmlib.util.matter.IrisMatter;
import art.arcane.volmlib.util.matter.Matter;
import art.arcane.volmlib.util.matter.MatterMarker;
import art.arcane.volmlib.util.matter.slices.MarkerMatter;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;

public class IrisEngineMantleReadTest {
    @Test
    public void missingReadsAndRemovalsLeaveSectionEmpty() {
        MantleDataAdapter<Matter> adapter = IrisEngineMantle.createRuntimeDataAdapter(mock(IrisData.class));
        Matter section = new IrisMatter(16, 16, 16);

        for (int y = 0; y < 16; y++) {
            assertNull(adapter.get(section, 0, y, 0, MatterMarker.class));
            adapter.remove(section, 0, y, 0, MatterMarker.class);
        }

        assertTrue(section.getSliceMap().isEmpty());
    }

    @Test
    public void existingSlicesKeepValuesAndCoordinateRemoval() {
        MantleDataAdapter<Matter> adapter = IrisEngineMantle.createRuntimeDataAdapter(mock(IrisData.class));
        Matter section = new IrisMatter(16, 16, 16);
        MarkerMatter slice = new MarkerMatter(16, 16, 16);
        MatterMarker value = new MatterMarker("sample");
        section.putSlice(MatterMarker.class, slice);
        slice.set(0, 0, 0, value);
        slice.set(4, 4, 4, value);

        assertSame(value, adapter.get(section, 4, 4, 4, MatterMarker.class));
        adapter.remove(section, 0, 0, 0, MatterMarker.class);

        assertNull(adapter.get(section, 0, 0, 0, MatterMarker.class));
        assertSame(value, adapter.get(section, 4, 4, 4, MatterMarker.class));
        assertEquals(1, section.getSliceMap().size());
    }
}
