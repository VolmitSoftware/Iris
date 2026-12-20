package art.arcane.iris.modded.command;

import art.arcane.iris.localization.IrisLanguage;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeCommandRegistration;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.context.ParsedCommandNode;
import com.mojang.brigadier.suggestion.Suggestion;
import com.mojang.brigadier.suggestion.Suggestions;
import net.minecraft.SharedConstants;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.SuggestionBox;
import net.minecraft.commands.suggestions.SuggestionContext;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.permissions.PermissionSet;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Suggestions and requirements as the server's suggestion tree computes them for a typing player or the console. */
public class IrisModdedCommandSuggestionTest {
    @Test
    public void localeSuggestionsRunOnTheServerSuggestionTree() throws Exception {
        List<String> locales = suggestions("iris language server ", PermissionSet.ALL_PERMISSIONS);
        assertTrue(locales.containsAll(IrisLanguage.availableLocales()));
        assertFalse(locales.isEmpty());
        assertTrue(suggestions("ir language server ", PermissionSet.ALL_PERMISSIONS).containsAll(locales));
    }

    @Test
    public void gamemasterCommandsDoNotParseWithoutPermission() {
        assertEquals(List.of("iris", "regen", "radius"), parsedNodes("iris regen 3", PermissionSet.ALL_PERMISSIONS));
        assertEquals(List.of("iris"), parsedNodes("iris regen 3", PermissionSet.NO_PERMISSIONS));
        for (String root : List.of("studio", "std", "s")) {
            for (String action : List.of("regen", "rg")) {
                String command = "iris " + root + " " + action + " 3";
                assertEquals(List.of("iris", root, action, "radius"), parsedNodes(command, PermissionSet.ALL_PERMISSIONS));
                assertEquals(List.of("iris"), parsedNodes(command, PermissionSet.NO_PERMISSIONS));
            }
            String stop = "iris " + root + " regen-stop";
            assertEquals(List.of("iris", root, "regen-stop"), parsedNodes(stop, PermissionSet.ALL_PERMISSIONS));
            assertEquals(List.of("iris"), parsedNodes(stop, PermissionSet.NO_PERMISSIONS));
        }
    }

    private static List<String> suggestions(String input, PermissionSet permissions) throws Exception {
        Suggestions suggestions = parse(input, permissions).computeSuggestions().get();
        return suggestions.getList().stream().map(Suggestion::getText).toList();
    }

    private static List<String> parsedNodes(String input, PermissionSet permissions) {
        return parse(input, permissions).parseResults().getContext().getNodes().stream()
                .map((ParsedCommandNode<SuggestionContext> node) -> node.getNode().getName()).toList();
    }

    private static SuggestionBox.Result parse(String input, PermissionSet permissions) {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        CommandDispatcher<CommandSourceStack> dispatcher = new CommandDispatcher<>();
        IrisModdedCommands.register(new NativeCommandRegistration(dispatcher));
        MinecraftServer server = mock(MinecraftServer.class);
        when(server.createCommandSourceStack()).thenReturn(mock(CommandSourceStack.class));
        SuggestionContext context = mock(SuggestionContext.class);
        when(context.server()).thenReturn(server);
        when(context.permissions()).thenReturn(permissions);
        return SuggestionBox.fromFullTree(dispatcher).parse(new StringReader(input), context);
    }
}
