package art.arcane.iris.platform.bukkit;

import java.util.List;
import art.arcane.iris.spi.LogLevel;
import art.arcane.iris.testsupport.LogCapture;
import org.bukkit.Bukkit;
import org.junit.Test;
import org.mockito.MockedStatic;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.times;

public class BukkitServerRestartTest {
    @Test
    public void startupBoundaryRestartsImmediatelyAndStopsIfRestartReturns() {
        try (MockedStatic<Bukkit> bukkit = mockStatic(Bukkit.class);
             LogCapture logs = LogCapture.open()) {
            BukkitServerRestart.restartAtStartupBoundary(" updated external datapacks ");

            bukkit.verify(Bukkit::restart, times(1));
            bukkit.verify(Bukkit::shutdown, times(1));
            assertEquals(List.of(
                    new LogCapture.Line(LogLevel.WARN,
                            "updated external datapacks Restarting server before default worlds are loaded."),
                    new LogCapture.Line(LogLevel.ERROR,
                            "The immediate Iris startup restart returned unexpectedly; stopping the server instead.")),
                    logs.lines());
        }
    }

    @Test
    public void startupBoundaryStopsWhenImmediateRestartThrows() {
        IllegalStateException failure = new IllegalStateException("restart unavailable");
        try (MockedStatic<Bukkit> bukkit = mockStatic(Bukkit.class);
             LogCapture logs = LogCapture.open()) {
            bukkit.when(Bukkit::restart).thenThrow(failure);

            BukkitServerRestart.restartAtStartupBoundary(null);

            bukkit.verify(Bukkit::restart, times(1));
            bukkit.verify(Bukkit::shutdown, times(1));
            assertTrue(logs.reported("Unable to restart the server at the Iris startup boundary.", failure));
        }
    }

    @Test
    public void immediateRestartCapabilityIsOptional() throws ReflectiveOperationException {
        RestartCapableApi.restarted = false;

        assertTrue(BukkitServerRestart.invokeImmediateRestartIfSupported(RestartCapableApi.class));
        assertTrue(RestartCapableApi.restarted);
        assertFalse(BukkitServerRestart.invokeImmediateRestartIfSupported(ShutdownOnlyApi.class));
    }

    @Test
    public void productionBytecodeDoesNotLinkBukkitRestartDirectly() throws Exception {
        AtomicBoolean directRestartInvocation = new AtomicBoolean(false);
        ClassReader reader = new ClassReader(BukkitServerRestart.class.getName());
        reader.accept(new ClassVisitor(Opcodes.ASM9) {
            @Override
            public MethodVisitor visitMethod(
                    int access,
                    String name,
                    String descriptor,
                    String signature,
                    String[] exceptions
            ) {
                return new MethodVisitor(Opcodes.ASM9) {
                    @Override
                    public void visitMethodInsn(
                            int opcode,
                            String owner,
                            String methodName,
                            String methodDescriptor,
                            boolean isInterface
                    ) {
                        if ("org/bukkit/Bukkit".equals(owner) && "restart".equals(methodName)) {
                            directRestartInvocation.set(true);
                        }
                    }
                };
            }
        }, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);

        assertFalse(directRestartInvocation.get());
    }

    public static final class RestartCapableApi {
        private static boolean restarted;

        public static void restart() {
            restarted = true;
        }
    }

    public static final class ShutdownOnlyApi {
    }
}
