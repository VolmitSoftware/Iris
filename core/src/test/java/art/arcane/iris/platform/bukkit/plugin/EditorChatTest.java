package art.arcane.iris.platform.bukkit.plugin;

import art.arcane.iris.studio.editor.IrisEditorCommands;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;

public class EditorChatTest {
    private static final String LINK = "https://iris.volmitsoftware.com/#/pair/IRS1.x";
    private final VolmitSender sender = mock(VolmitSender.class);
    private final List<Component> heard = new ArrayList<>();

    @Before
    public void prepare() {
        doAnswer(call -> heard.add(call.getArgument(0))).when(sender).sendComponent(any());
    }

    private String last() {
        return PlainTextComponentSerializer.plainText().serialize(heard.getLast());
    }

    @Test
    public void buttonsDoWhatTheySay() {
        EditorChat.offer(sender, IrisEditorCommands.Tone.GOOD, "Link ready", List.of(
                new IrisEditorCommands.Button("Open editor", "Open in your browser", IrisEditorCommands.Press.OPEN, LINK),
                new IrisEditorCommands.Button("Copy", "Copy the link", IrisEditorCommands.Press.COPY, LINK),
                new IrisEditorCommands.Button("Revoke", "Cancel this link", IrisEditorCommands.Press.SUGGEST, "/iris editor revoke tok_a"),
                new IrisEditorCommands.Button("Page 1/2", "/iris editor tokens page=2", IrisEditorCommands.Press.RUN, "/iris editor tokens page=2"),
                new IrisEditorCommands.Button("Details", "one\ntwo", IrisEditorCommands.Press.NONE, "")));
        assertEquals("Link ready [Open editor] [Copy] [Revoke] [Page 1/2] [Details]", last());
        List<ClickEvent> clicks = heard.getLast().children().stream().map(Component::clickEvent).filter(click -> click != null).toList();
        assertEquals(List.of(ClickEvent.openUrl(LINK), ClickEvent.copyToClipboard(LINK), ClickEvent.suggestCommand("/iris editor revoke tok_a"),
                ClickEvent.runCommand("/iris editor tokens page=2")), clicks);
    }

    @Test
    public void namesOfBrowsersAreNeverReadAsFormatting() {
        String name = "<click:run_command:/op x>&claptop";
        EditorChat.tell(sender, IrisEditorCommands.Tone.INFO, name);
        assertEquals(name, ((TextComponent) heard.getLast()).content());
        EditorChat.notice(sender, name);
        assertEquals("Iris: " + name, last());
    }
}
