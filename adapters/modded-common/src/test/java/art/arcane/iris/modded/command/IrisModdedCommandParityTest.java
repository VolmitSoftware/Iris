package art.arcane.iris.modded.command;

import art.arcane.iris.localization.IrisLanguage;
import art.arcane.iris.localization.PackDownloadMessages;
import art.arcane.iris.world.lifecycle.LifecycleOperationCoordinator;
import art.arcane.iris.pack.PackDownloader;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.suggestion.Suggestion;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import com.mojang.brigadier.tree.CommandNode;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeCommandRegistration;
import net.minecraft.SharedConstants;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.Bootstrap;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class IrisModdedCommandParityTest {
    @Test
    public void registersPluginParityWhatCommandsAndAliases() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        CommandDispatcher<CommandSourceStack> dispatcher = new CommandDispatcher<>();

        IrisModdedCommands.register(new NativeCommandRegistration(dispatcher));

        CommandNode<CommandSourceStack> iris = child(dispatcher.getRoot(), "iris");
        CommandNode<CommandSourceStack> language = child(iris, "language");
        assertNotNull(language.getCommand());
        child(child(language, "self"), "locale");
        child(child(language, "server"), "locale");
        CommandNode<CommandSourceStack> what = child(iris, "what");
        child(what, "here");
        child(what, "biome");
        child(what, "region");
        child(what, "block");
        child(what, "hand");
        child(what, "markers");
        child(iris, "dust");
        child(iris, "d");
        child(iris, "create");
        child(iris, "c");
        child(iris, "teleport");
        child(iris, "tp");
        child(iris, "height");
        child(iris, "worlds");
        child(iris, "accesslist");
        child(child(iris, "goto"), "unregistered");
        for (String replace : new String[]{"replace", "override", "overwrite"}) {
            assertTrue(replace, child(child(iris, replace), "arguments").getChildren().isEmpty());
        }


        CommandNode<CommandSourceStack> download = child(iris, "download");
        CommandNode<CommandSourceStack> source = child(download, "source");
        assertTrue(source.getChildren().isEmpty());

        assertSame(iris, child(dispatcher.getRoot(), "ir").getRedirect());
        assertSame(iris, child(dispatcher.getRoot(), "irs").getRedirect());
    }

    @Test
    public void downloadSuggestsEveryBuiltInPackWithAndWithoutOverwrite() throws Exception {
        List<String> suggested = ModdedCommandTree.rootTree().build().getChild("download").getChild("source")
                .listSuggestions(null, new SuggestionsBuilder("", 0)).get().getList().stream()
                .map(Suggestion::getText).sorted().toList();

        assertEquals(List.of("link=", "pack=end", "pack=end overwrite=true", "pack=overworld",
                "pack=overworld overwrite=true", "pack=underworld", "pack=underworld overwrite=true"), suggested);
    }

    @Test
    public void downloadRequestAcceptsOnlyBuiltInsAndZipLinks() {
        IrisModdedCommands.DownloadRequest overworld = IrisModdedCommands.parseDownloadRequest("pack=overworld");
        IrisModdedCommands.DownloadRequest underworld = IrisModdedCommands.parseDownloadRequest("pack=UNDERWORLD");
        IrisModdedCommands.DownloadRequest end = IrisModdedCommands.parseDownloadRequest("pack=end");
        IrisModdedCommands.DownloadRequest link = IrisModdedCommands.parseDownloadRequest(
                "link=https://packs.example.test/custom.zip?token=a=b"
        );

        assertNotNull(end);
        assertEquals("end", end.pack());
        assertNotNull(overworld);
        assertEquals("overworld", overworld.pack());
        assertNotNull(underworld);
        assertEquals("underworld", underworld.pack());
        assertNotNull(link);
        assertEquals("https://packs.example.test/custom.zip?token=a=b", link.url());
        String displayTarget = IrisModdedCommands.downloadDisplayTarget(link);
        assertEquals(IrisLanguage.plain(PackDownloadMessages.PROGRESS_SOURCE_REMOTE), displayTarget);
        assertFalse(displayTarget.contains("token"));
        assertNull(IrisModdedCommands.parseDownloadRequest("overworld"));
        assertNull(IrisModdedCommands.parseDownloadRequest("pack=custom"));
        assertNull(IrisModdedCommands.parseDownloadRequest("link=https://packs.example.test/custom.tar.gz"));
        assertNull(IrisModdedCommands.parseDownloadRequest("pack=underworld branch=stable"));
        assertFalse(overworld.overwrite());
    }

    @Test
    public void downloadOverwriteRequiresOneSourceAndAnExplicitBoolean() {
        IrisModdedCommands.DownloadRequest pack = IrisModdedCommands.parseDownloadRequest("pack=underworld overwrite=true");
        IrisModdedCommands.DownloadRequest link = IrisModdedCommands.parseDownloadRequest(
                "overwrite=true link=https://packs.example.test/custom.zip?token=a=b");

        assertNotNull(pack);
        assertTrue(pack.overwrite());
        assertEquals("underworld", pack.pack());
        assertNotNull(link);
        assertTrue(link.overwrite());
        assertEquals("https://packs.example.test/custom.zip?token=a=b", link.url());
        assertFalse(IrisModdedCommands.parseDownloadRequest("pack=overworld overwrite=false").overwrite());
        assertNull(IrisModdedCommands.parseDownloadRequest("overwrite=true"));
        assertNull(IrisModdedCommands.parseDownloadRequest("pack=overworld overwrite=yes"));
        assertNull(IrisModdedCommands.parseDownloadRequest("pack=overworld overwrite=true overwrite=false"));
        assertNull(IrisModdedCommands.parseDownloadRequest("pack=overworld pack=underworld"));
        assertNull(IrisModdedCommands.parseDownloadRequest("pack=overworld link=https://packs.example.test/custom.zip"));
    }

    @Test
    public void downloadCompletionMessageOnlyReportsActualPackChanges() {
        assertEquals(
                "Pack installed on disk. Restart the server before using it.",
                IrisModdedCommands.downloadCompletionMessage(
                        new PackDownloader.PackInstallResult("overworld", true, true)
                )
        );
        assertEquals(
                "Pack installed on disk.",
                IrisModdedCommands.downloadCompletionMessage(
                        new PackDownloader.PackInstallResult("overworld", true, false)
                )
        );
        assertNull(IrisModdedCommands.downloadCompletionMessage(
                new PackDownloader.PackInstallResult("overworld", false, false)
        ));
        assertNull(IrisModdedCommands.downloadCompletionMessage(null));
    }

    @Test
    public void downloadBusyMessageDistinguishesPackDownloadsFromOtherLifecycleWork() {
        LifecycleOperationCoordinator.ActiveOperation packDownload = new LifecycleOperationCoordinator.ActiveOperation(
                1L,
                LifecycleOperationCoordinator.Domain.PACK_MUTATION,
                LifecycleOperationCoordinator.OperationKind.PACK_DOWNLOAD,
                "overworld"
        );
        LifecycleOperationCoordinator.ActiveOperation worldCreation = new LifecycleOperationCoordinator.ActiveOperation(
                2L,
                LifecycleOperationCoordinator.Domain.WORLD_MUTATION,
                LifecycleOperationCoordinator.OperationKind.WORLD_CREATE,
                "iris_world"
        );

        assertEquals(
                IrisLanguage.plain(PackDownloadMessages.IN_PROGRESS),
                IrisModdedCommands.downloadBusyMessage(packDownload)
        );
        assertEquals(
                "Iris is still creating the world 'iris_world'. Try again when that is done.",
                IrisModdedCommands.downloadBusyMessage(worldCreation)
        );
    }

    @Test
    public void helpDocumentsParityCommandsAndPlatformStubs() {
        assertTrue(ModdedCommandHelp.documents("what", "here"));
        assertTrue(ModdedCommandHelp.documents("what", "biome"));
        assertTrue(ModdedCommandHelp.documents("what", "region"));
        assertTrue(ModdedCommandHelp.documents("what", "block"));
        assertTrue(ModdedCommandHelp.documents("what", "hand"));
        assertTrue(ModdedCommandHelp.documents("what", "markers"));
        assertTrue(ModdedCommandHelp.documents("", "dust"));
        assertTrue(ModdedCommandHelp.documents("", "teleport"));
        assertTrue(ModdedCommandHelp.documents("", "c"));
        assertTrue(ModdedCommandHelp.documents("object", "we"));
        assertTrue(ModdedCommandHelp.documents("world", "mainworld"));
        assertTrue(ModdedCommandHelp.documents("", "replace"));
        assertTrue(ModdedCommandHelp.documents("", "override"));
        assertTrue(ModdedCommandHelp.documents("", "overwrite"));
        assertTrue(ModdedCommandHelp.documents("goto", "unregistered"));
        assertTrue(ModdedCommandHelp.documents("pack", "compat"));
        assertTrue(ModdedCommandHelp.documents("pack", "cp"));
    }

    @Test
    public void categoryLiteralsFallBackToHelpWithoutArguments() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        CommandDispatcher<CommandSourceStack> dispatcher = new CommandDispatcher<>();

        IrisModdedCommands.register(new NativeCommandRegistration(dispatcher));

        CommandNode<CommandSourceStack> iris = child(dispatcher.getRoot(), "iris");
        assertNotNull("iris", iris.getCommand());
        for (String category : new String[]{"help", "find", "goto", "pregen", "pregenerate", "object", "o",
                "studio", "std", "s", "pack", "pk", "world", "w", "datapack", "datapacks", "dp",
                "structure", "struct", "str", "developer", "dev"}) {
            assertNotNull(category, child(iris, category).getCommand());
        }
        assertNotNull("pack compat", child(child(iris, "pack"), "compat").getCommand());
        assertNotNull("pack cp", child(child(iris, "pk"), "cp").getCommand());
    }

    @Test
    public void consoleHelpListsEveryEntryWithInlineUsageAndDescription() {
        List<String> root = ModdedCommandHelp.consoleLines("");

        assertTrue(root.stream().anyMatch((String line) -> line.startsWith("/iris developer (dev) - ")));
        assertTrue(root.stream().anyMatch((String line) -> line.startsWith("/iris teleport <dimension> [player] (tp) - ")));
        assertTrue(root.stream().anyMatch((String line) -> line.startsWith(
                "/iris download <pack=overworld|pack=underworld|pack=end|link=<zip-url>> [overwrite=true] (dl) - ")));
        assertTrue(ModdedCommandHelp.consoleLines("pregen").stream().anyMatch((String line) ->
                line.startsWith("/iris pregen start <radius> [dimension] [at] [x] [z] [sync] [nocache] - ")));
    }

    private static CommandNode<CommandSourceStack> child(
            CommandNode<CommandSourceStack> parent, String name) {
        CommandNode<CommandSourceStack> child = parent.getChild(name);
        assertNotNull(name, child);
        return child;
    }
}
