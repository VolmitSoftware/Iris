package art.arcane.iris.modded.command;

import art.arcane.iris.localization.IrisLanguage;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeCommandRegistration;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.suggestion.Suggestion;
import com.mojang.brigadier.suggestion.Suggestions;
import net.minecraft.SharedConstants;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.Bootstrap;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;

/** Suggestions as these versions compute them: straight from the registered tree for the command source. */
public class IrisModdedCommandSuggestionTest {
    @Test
    public void localeSuggestionsRunOnTheRegisteredTree() throws Exception {
        List<String> locales = suggestions("iris language self ");
        assertTrue(locales.containsAll(IrisLanguage.availableLocales()));
        assertFalse(locales.isEmpty());
        assertTrue(suggestions("ir language self ").containsAll(locales));
    }

    private static List<String> suggestions(String input) throws Exception {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        CommandDispatcher<CommandSourceStack> dispatcher = new CommandDispatcher<>();
        IrisModdedCommands.register(new NativeCommandRegistration(dispatcher));
        CommandSourceStack source = mock(CommandSourceStack.class);
        Suggestions suggestions = dispatcher.getCompletionSuggestions(dispatcher.parse(input, source)).get();
        return suggestions.getList().stream().map(Suggestion::getText).toList();
    }
}
