package art.arcane.iris.command;

import art.arcane.iris.Iris;
import art.arcane.volmlib.util.director.compat.DirectorEngineFactory;
import art.arcane.volmlib.util.director.runtime.DirectorRuntimeEngine;
import art.arcane.volmlib.util.director.runtime.DirectorInvocation;
import art.arcane.volmlib.util.director.runtime.DirectorSender;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;

public class CommandDeveloperContractTest {
    @Test
    public void formerNamesAndShortcutsRouteToCanonicalCommands() {
        DirectorRuntimeEngine engine;
        try (var iris = mockStatic(Iris.class)) {
            engine = DirectorEngineFactory.create(new CommandIris());
        }
        var sender = mock(DirectorSender.class);
        for (String[] pair : List.of(new String[]{"engine-status", "enginestatus"},
                new String[]{"pack-benchmark", "packbenchmark"}, new String[]{"gen-hash", "genhash"},
                new String[]{"golden-hash", "goldenhash"}, new String[]{"golden-hash", "gold"},
                new String[]{"regen", "rg"}, new String[]{"mca", "mca"})) {
            var route = engine.route(new DirectorInvocation(sender, "iris", List.of("developer", pair[0])));
            assertTrue(pair[0], route.invocable());
            assertSame(route.node(), engine.route(new DirectorInvocation(sender, "iris", List.of("dev", pair[1]))).node());
        }
        var regen = engine.route(new DirectorInvocation(sender, "iris", List.of("studio", "regen")));
        assertTrue(regen.invocable());
        assertSame(regen.node(), engine.route(new DirectorInvocation(sender, "iris", List.of("std", "rg"))).node());
        assertTrue(engine.route(new DirectorInvocation(sender, "iris", List.of("std", "regen-stop"))).invocable());
        var hash = engine.route(new DirectorInvocation(sender, "iris", List.of("dev", "genhash")));
        assertTrue(CommandSVC.usage(hash).contains("center-x="));
        assertTrue(hash.node().getParameters().stream().anyMatch(parameter ->
                parameter.getDescriptor().getAliases().contains("centerX")));
        var cleanup = engine.route(new DirectorInvocation(sender, "iris", List.of("pack", "cleanup")));
        assertTrue(CommandSVC.usage(cleanup).contains("preview|apply"));
    }
}
