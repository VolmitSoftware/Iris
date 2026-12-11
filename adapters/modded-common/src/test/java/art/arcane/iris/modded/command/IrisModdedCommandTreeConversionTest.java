package art.arcane.iris.modded.command;

import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeCommandRegistration;
import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.SharedConstants;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.Bootstrap;
import org.junit.Test;

import java.lang.reflect.InvocationTargetException;
import java.util.List;

import static org.junit.Assert.assertNotNull;

/**
 * From 26.4 the server converts its command tree into parse and suggestion trees when it builds Commands, and refuses
 * any raw Brigadier argument type, suggestion provider or requirement. The tree classes are probed by name so the test
 * compiles on every target and only converts where the version has them.
 */
public class IrisModdedCommandTreeConversionTest {
    @Test
    public void fullIrisTreeSurvivesTheServerTreeConversion() throws ReflectiveOperationException {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        CommandDispatcher<CommandSourceStack> dispatcher = new CommandDispatcher<>();
        IrisModdedCommands.register(new NativeCommandRegistration(dispatcher));
        assertNotNull(dispatcher.getRoot().getChild("iris"));

        for (String box : List.of("net.minecraft.commands.ParseBox", "net.minecraft.commands.SuggestionBox")) {
            Class<?> type;
            try {
                type = Class.forName(box);
            } catch (ClassNotFoundException olderVersion) {
                continue;
            }
            try {
                type.getMethod("fromFullTree", CommandDispatcher.class).invoke(null, dispatcher);
            } catch (InvocationTargetException refused) {
                throw new AssertionError(box + " refused the Iris command tree", refused.getCause());
            }
        }
    }
}
