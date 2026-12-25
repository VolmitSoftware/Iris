package art.arcane.iris.modded.command;

import art.arcane.iris.localization.IrisLanguage;
import art.arcane.volmlib.util.localization.TextKey;
import org.junit.Test;
import org.mockito.MockedStatic;

import java.util.Set;
import java.util.TreeSet;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mockStatic;

public class ModdedCommandHelpTest {
    @Test
    public void everyHelpTextIsInTheMessageCatalog() {
        Set<String> catalog = IrisLanguage.catalog().ids();
        Set<String> shown = new TreeSet<>();
        try (MockedStatic<IrisLanguage> language = mockStatic(IrisLanguage.class)) {
            language.when(() -> IrisLanguage.plain(any(TextKey.class))).thenAnswer(call -> {
                String id = call.getArgument(0, TextKey.class).id();
                shown.add(id);
                return id;
            });
            for (String line : ModdedCommandHelp.consoleLines("")) {
                ModdedCommandHelp.consoleLines(line.split(" ")[1]);
            }
        }

        assertTrue(shown.toString(), shown.contains("iris.modded.help.entry.command.structure"));
        shown.removeAll(catalog);
        assertEquals(Set.of(), shown);
    }
}
