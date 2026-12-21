package art.arcane.iris.pack.datapack;

import art.arcane.iris.pack.datapack.v263.DataFixerV263;
import art.arcane.iris.pack.datapack.v264.DataFixerV264;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;

public class DataVersionTest {
    @Test
    public void runtimeSelectionPreservesEverySupportedVersion() {
        assertSame(DataVersion.V1_21_1, DataVersion.forMinecraftVersion("1.21.1"));
        assertSame(DataVersion.V26_1_2, DataVersion.forMinecraftVersion("26.1.2"));
        assertSame(DataVersion.V26_2, DataVersion.forMinecraftVersion("26.2"));
        assertSame(DataVersion.V26_2, DataVersion.forMinecraftVersion("26.2.0"));
        assertSame(DataVersion.V26_3, DataVersion.forMinecraftVersion("26.3"));
        assertSame(DataVersion.V26_3, DataVersion.forMinecraftVersion("26.3.0"));
        assertSame(DataVersion.V26_4, DataVersion.forMinecraftVersion("26.4"));
        assertSame(DataVersion.V26_4, DataVersion.forMinecraftVersion("26.4.0"));
        assertSame(DataVersion.V26_4, DataVersion.forMinecraftVersion("26.4.1"));
        assertSame(DataVersion.UNSUPPORTED, DataVersion.forMinecraftVersion("26.4.2"));
        assertSame(DataVersion.UNSUPPORTED, DataVersion.forMinecraftVersion("26.5"));
    }

    @Test
    public void latestRemainsNewestSupportedRelease() {
        assertSame(DataVersion.V26_4, DataVersion.getLatest());
    }

    @Test
    public void packFormatsMatchServerVersionJson() {
        assertEquals(48, DataVersion.V1_21_1.getPackFormat());
        assertEquals(101, DataVersion.V26_1_2.getPackFormat());
        assertEquals(107, DataVersion.V26_2.getPackFormat());
        assertEquals(121, DataVersion.V26_3.getPackFormat());
        assertEquals(129, DataVersion.V26_4.getPackFormat());
    }

    @Test
    public void exportMetadataMatchesServerVersionJson() {
        assertEquals(0, DataVersion.V26_4.getPackFormatMinor());
        assertEquals(5141, DataVersion.V26_4.getWorldDataVersion());
        assertEquals(0, DataVersion.V26_3.getPackFormatMinor());
        assertEquals(5023, DataVersion.V26_3.getWorldDataVersion());
        assertEquals(1, DataVersion.V26_2.getPackFormatMinor());
        assertEquals(4903, DataVersion.V26_2.getWorldDataVersion());
        assertEquals(1, DataVersion.V26_1_2.getPackFormatMinor());
        assertEquals(4790, DataVersion.V26_1_2.getWorldDataVersion());
        assertEquals(3955, DataVersion.V1_21_1.getWorldDataVersion());
    }

    @Test
    public void minSupportedPackFormatIsTheOldestSupportedRuntime() {
        assertEquals(48, DataVersion.minSupportedPackFormat());
    }

    @Test
    public void bothSupportedReleasesShareAFixer() {
        assertNotNull(DataVersion.V26_1_2.get());
        assertNotNull(DataVersion.V26_2.get());
        assertSame(DataVersion.V26_1_2.get().getClass(), DataVersion.V26_2.get().getClass());
    }

    @Test
    public void release26_4HasItsOwnFixer() {
        assertSame(DataFixerV264.class, DataVersion.V26_4.get().getClass());
        assertSame(DataFixerV263.class, DataVersion.V26_3.get().getClass());
    }
}
