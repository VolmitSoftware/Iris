package art.arcane.iris.command.specialhandlers;

import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;

public class OpenSuggestionHandlerTest {
    @Test
    public void wildcardsAreNeverOfferedAsResourceNames() {
        OpenSuggestionHandler handler = new OpenSuggestionHandler() {
            @Override
            protected List<String> suggestions() {
                return List.of("*", "demo", "");
            }
        };
        assertEquals(List.of("demo"), handler.getPossibilities());
    }

    @Test
    public void subterrainSuggestsFamiliesButAcceptsFeatureIds() throws Exception {
        SubterrainFeatureHandler handler = new SubterrainFeatureHandler();
        assertEquals(List.of("tectonic_fault", "cenote", "lava_tube", "travertine_terraces", "gallery"), handler.getPossibilities());
        assertEquals("my_feature:room", handler.parse(" my_feature:room ", false));
        assertEquals("", handler.parse(null, false));
    }
}
