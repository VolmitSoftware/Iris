package art.arcane.iris.modded.command;

import art.arcane.iris.studio.editor.ServerContent;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeModFile;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeModMetadata;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeModdedLoader;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeModdedServer;
import org.junit.Test;

import java.nio.file.Path;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class ModdedServerContentTest {
    private final NativeModdedLoader loader = mock(NativeModdedLoader.class);

    @Test
    public void namesTheModsWithoutIrisAndTheDatapacksOfTheWorld() {
        Path mods = Path.of("mods");
        Path datapacks = Path.of("world", "datapacks");
        when(loader.modFiles()).thenReturn(List.of(
                new NativeModFile(new NativeModMetadata("craft", "Craft", "1.0"), List.of(mods.resolve("craft.jar"))),
                new NativeModFile(new NativeModMetadata("irisworldgen", "Iris", "5.0"), List.of(mods.resolve("iris.jar")))));
        NativeModdedServer server = mock(NativeModdedServer.class);
        when(server.datapacks()).thenReturn(datapacks);
        when(server.enabledDatapacks()).thenReturn(List.of("vanilla", "mod:craft", "file/highlands.zip"));
        when(loader.currentServer()).thenReturn(server);

        assertEquals(List.of(
                new ServerContent.Source(ServerContent.Kind.MOD, "craft", "Craft", "1.0", List.of(mods.resolve("craft.jar"))),
                new ServerContent.Source(ServerContent.Kind.DATAPACK, "highlands", "highlands", "", List.of(datapacks.resolve("highlands.zip")))),
                new ModdedServerContent(() -> loader).sources());
    }

    @Test
    public void aServerThatIsGoneHasOnlyMods() {
        when(loader.modFiles()).thenReturn(List.of());

        assertEquals(List.of(), new ModdedServerContent(() -> loader).sources());
    }
}
