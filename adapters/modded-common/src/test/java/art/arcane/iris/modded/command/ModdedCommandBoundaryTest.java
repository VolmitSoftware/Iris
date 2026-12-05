package art.arcane.iris.modded.command;

import art.arcane.iris.testsupport.LogCapture;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeCommandRegistration;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeCommandSource;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeCommandText;
import com.mojang.brigadier.Command;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.tree.CommandNode;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import org.junit.BeforeClass;
import org.junit.Test;
import org.mockito.invocation.InvocationOnMock;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;

public class ModdedCommandBoundaryTest {
    private static final String COMMAND = "boundary";

    @BeforeClass
    public static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    public void anErrorFromACommandBodyIsReportedToTheSenderAndTheLogAndStopsThere() throws Exception {
        LinkageError failure = new NoClassDefFoundError("optional/mod/Api");
        List<String> failures = new ArrayList<>();
        NativeCommandSource source = sourceCollectingFailures(failures);

        int result;
        try (LogCapture logs = LogCapture.open()) {
            result = dispatcherRunning(context -> {
                throw failure;
            }).execute(COMMAND, source);
            assertTrue(logs.reported("/" + COMMAND, failure));
        }

        assertEquals(ModdedCommandBoundary.COMMAND_FAILED, result);
        assertEquals(1, failures.size());
        assertTrue(failures.getFirst(), failures.getFirst().contains("/" + COMMAND));
        assertTrue(failures.getFirst(), failures.getFirst().contains("optional/mod/Api"));
    }

    @Test
    public void aVirtualMachineErrorIsReportedAndLeavesTheCommand() {
        OutOfMemoryError exhausted = new OutOfMemoryError("expected by the test");
        NativeCommandSource source = sourceCollectingFailures(new ArrayList<>());

        try (LogCapture logs = LogCapture.open()) {
            CommandDispatcher<NativeCommandSource> dispatcher = dispatcherRunning(context -> {
                throw exhausted;
            });
            OutOfMemoryError thrown = assertThrows(OutOfMemoryError.class, () -> dispatcher.execute(COMMAND, source));
            assertSame(exhausted, thrown);
            assertTrue(logs.reported("/" + COMMAND, exhausted));
        }
    }

    @Test
    public void everyIrisCommandRunsInsideTheBoundary() {
        List<String> unguarded = new ArrayList<>();
        collectUnguardedCommands(new ModdedCommandTree().rootTree().build(), "/iris", unguarded);

        assertTrue("commands registered without ModdedCommandBoundary.guard:\n  " + String.join("\n  ", unguarded),
                unguarded.isEmpty());
    }

    private static void collectUnguardedCommands(CommandNode<NativeCommandSource> node, String path, List<String> unguarded) {
        Command<NativeCommandSource> command = node.getCommand();
        if (command != null && !(command instanceof ModdedCommandBoundary.GuardedCommand)) {
            unguarded.add(path);
        }
        for (CommandNode<NativeCommandSource> child : node.getChildren()) {
            collectUnguardedCommands(child, path + " " + child.getName(), unguarded);
        }
    }

    private static CommandDispatcher<NativeCommandSource> dispatcherRunning(Command<NativeCommandSource> body) {
        CommandDispatcher<NativeCommandSource> dispatcher = new CommandDispatcher<>();
        dispatcher.register(NativeCommandRegistration.literal(COMMAND).executes(ModdedCommandBoundary.guard(body)));
        return dispatcher;
    }

    private static NativeCommandSource sourceCollectingFailures(List<String> failures) {
        NativeCommandSource source = mock(NativeCommandSource.class);
        doAnswer((InvocationOnMock invocation) -> {
            NativeCommandText text = invocation.getArgument(0);
            failures.add(text.getString());
            return null;
        }).when(source).sendFailure(any());
        return source;
    }
}
