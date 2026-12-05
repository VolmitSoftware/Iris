package art.arcane.iris.command;

import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.Iris;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.junit.Test;

import java.util.List;
import art.arcane.iris.testsupport.CommandTrees;

import static org.junit.Assert.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class CommandLanguageRoutingTest {
    private final Iris plugin = mock(Iris.class);

    @Test
    public void forwardsEveryLanguageArgumentBeforeCheckingTheAdminRootPermission() {
        Player player = mock(Player.class);
        String[] arguments = {"language", "self", "de_DE"};

        new CommandService(IrisSettings::new, CommandTrees.root(), plugin).executeRoot(player, "iris", arguments);

        verify(plugin).selectLanguage(player, new String[]{"self", "de_DE"});
        verify(player, never()).hasPermission("iris.all");
    }

    @Test
    public void forwardsLanguageTabArgumentsToTheSharedCompletionService() {
        CommandSender sender = mock(CommandSender.class);
        String[] arguments = {"language", "self", "de"};
        String[] languageArguments = {"self", "de"};
        when(plugin.completeLanguage(sender, languageArguments)).thenReturn(List.of("de_DE"));

        assertEquals(List.of("de_DE"), new CommandService(IrisSettings::new, CommandTrees.root(), plugin).tabCompleteRoot(sender, "iris", arguments));
        verify(plugin).completeLanguage(sender, languageArguments);
    }
}
