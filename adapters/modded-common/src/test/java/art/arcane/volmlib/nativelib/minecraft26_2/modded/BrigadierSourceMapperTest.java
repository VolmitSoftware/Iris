package art.arcane.volmlib.nativelib.minecraft26_2.modded;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.ArgumentBuilder;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.tree.CommandNode;
import com.mojang.brigadier.tree.LiteralCommandNode;
import com.mojang.brigadier.tree.RootCommandNode;
import org.junit.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;

public class BrigadierSourceMapperTest {
    @Test
    public void preservesArgumentsSourceIdentityPermissionsAndAliasRedirects() throws Exception {
        CommandDispatcher<Object> dispatcher = new CommandDispatcher<>();
        Object allowed = new Object();
        List<Object> observed = new ArrayList<>();
        BrigadierSourceMapper<Source, Object> mapper = mapper(dispatcher);
        LiteralCommandNode<Source> root = mapper.register(LiteralArgumentBuilder.<Source>literal("terrain")
                .requires(source -> source.handle() == allowed)
                .then(RequiredArgumentBuilder.<Source, Integer>argument("count", IntegerArgumentType.integer())
                        .executes(context -> {
                            observed.add(context.getSource().handle());
                            assertEquals("count", context.getNodes().getLast().getNode().getName());
                            return IntegerArgumentType.getInteger(context, "count");
                        })));
        mapper.register(LiteralArgumentBuilder.<Source>literal("ter").redirect(root));

        assertEquals(7, dispatcher.execute("terrain 7", allowed));
        assertEquals(13, dispatcher.execute("ter 13", allowed));
        assertEquals(2, observed.size());
        assertSame(allowed, observed.getFirst());
        assertSame(allowed, observed.getLast());
        assertEquals(0, dispatcher.parse("terrain 7", new Object()).getContext().getNodes().size());
    }

    @Test
    public void mapsSuggestionsAndForkedSources() throws Exception {
        CommandDispatcher<Object> dispatcher = new CommandDispatcher<>();
        Object original = new Object();
        Object redirected = new Object();
        BrigadierSourceMapper<Source, Object> mapper = mapper(dispatcher);
        LiteralCommandNode<Source> root = mapper.register(LiteralArgumentBuilder.<Source>literal("terrain")
                .then(RequiredArgumentBuilder.<Source, String>argument("pack", StringArgumentType.word())
                        .suggests((context, builder) -> {
                            assertSame(original, context.getSource().handle());
                            return builder.suggest("forest").buildFuture();
                        })
                        .executes(context -> {
                            assertSame(redirected, context.getSource().handle());
                            assertEquals("forest", StringArgumentType.getString(context, "pack"));
                            return 3;
                        })));
        mapper.register(LiteralArgumentBuilder.<Source>literal("forked")
                .fork(root, context -> List.of(new Source(redirected))));

        Suggestions suggestions = dispatcher.getCompletionSuggestions(dispatcher.parse("terrain f", original)).get();
        assertEquals("forest", suggestions.getList().getFirst().getText());
        assertEquals(1, dispatcher.execute("forked forest", original));
    }

    @Test
    public void executesThroughACopyOfTheRegisteredTree() throws Exception {
        CommandDispatcher<Object> dispatcher = new CommandDispatcher<>();
        Object source = new Object();
        BrigadierSourceMapper<Source, Object> mapper = mapper(dispatcher);
        LiteralCommandNode<Source> root = mapper.register(LiteralArgumentBuilder.<Source>literal("terrain")
                .then(RequiredArgumentBuilder.<Source, Integer>argument("count", IntegerArgumentType.integer())
                        .executes(context -> {
                            assertSame(source, context.getSource().handle());
                            assertEquals("count", context.getNodes().getLast().getNode().getName());
                            return IntegerArgumentType.getInteger(context, "count");
                        })));
        mapper.register(LiteralArgumentBuilder.<Source>literal("ter").redirect(root));

        CommandDispatcher<Object> copy = new CommandDispatcher<>(copyRoot(dispatcher.getRoot()));
        assertEquals(7, copy.execute("terrain 7", source));
        assertEquals(9, copy.execute("ter 9", source));
    }

    /** Rebuilds a tree from fresh nodes, the way a server converts the registered tree into its own parse tree. */
    private static RootCommandNode<Object> copyRoot(RootCommandNode<Object> root) {
        RootCommandNode<Object> copy = new RootCommandNode<>();
        Map<CommandNode<Object>, CommandNode<Object>> copies = new HashMap<>();
        for (CommandNode<Object> child : root.getChildren()) {
            if (child.getRedirect() == null) {
                copy.addChild(copyNode(child, copies));
            }
        }
        for (CommandNode<Object> child : root.getChildren()) {
            if (child.getRedirect() != null) {
                ArgumentBuilder<Object, ?> builder = child.createBuilder();
                builder.redirect(copies.get(child.getRedirect()));
                copy.addChild(builder.build());
            }
        }
        return copy;
    }

    private static CommandNode<Object> copyNode(CommandNode<Object> node, Map<CommandNode<Object>, CommandNode<Object>> copies) {
        ArgumentBuilder<Object, ?> builder = node.createBuilder();
        for (CommandNode<Object> child : node.getChildren()) {
            builder.then(copyNode(child, copies));
        }
        CommandNode<Object> copy = builder.build();
        copies.put(node, copy);
        return copy;
    }

    private static BrigadierSourceMapper<Source, Object> mapper(CommandDispatcher<Object> dispatcher) {
        return new BrigadierSourceMapper<>(dispatcher,
                new BrigadierSourceMapper.SourceMapping<>(Source::new, Source::handle,
                        BrigadierSourceMapper.RequirementMapping.direct(), BrigadierSourceMapper.SuggestionMapping.direct()));
    }

    private record Source(Object handle) {
    }
}
