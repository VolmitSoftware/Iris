package art.arcane.iris.integration;

import art.arcane.volmlib.util.collection.KMap;
import art.arcane.volmlib.util.collection.Pair;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class BlockStateIdentifiersTest {
    @Test
    public void malformedStateSuffixesAreRejected() {
        for (String state : List.of("wood[", "wood]", "wood[a=b]tail", "wood[a=b,]", "wood[a=b,a=c]", "wood[[a=b]]", "wood[a]", "[a=b]")) {
            Identifier id = new Identifier("example", state);
            assertThrows(state, IllegalArgumentException.class, () -> BlockStateIdentifiers.parseState(id));
        }
    }

    @Test
    public void identifierWithoutStateIsReturnedUnchanged() {
        Identifier id = Identifier.fromString("example:wood");

        Pair<Identifier, KMap<String, String>> parsed = BlockStateIdentifiers.parseState(id);

        assertSame(id, parsed.getA());
        assertTrue(parsed.getB().isEmpty());
        assertSame(id, BlockStateIdentifiers.buildState(id, new KMap<>()));
    }

    @Test
    public void emptyStateSuffixParsesToNoProperties() {
        Pair<Identifier, KMap<String, String>> parsed = BlockStateIdentifiers.parseState(Identifier.fromString("example:wood[]"));

        assertEquals(Identifier.fromString("example:wood"), parsed.getA());
        assertTrue(parsed.getB().isEmpty());
    }

    @Test
    public void stateParserPreservesDecimalsAndTrimsProperties() {
        Pair<Identifier, KMap<String, String>> parsed = BlockStateIdentifiers.parseState(
                Identifier.fromString("craftengine:example/chair[ yaw = 22.5 ]"));

        assertEquals(Identifier.fromString("craftengine:example/chair"), parsed.getA());
        assertEquals("22.5", parsed.getB().get("yaw"));
        assertEquals("craftengine:example/chair[yaw=22.5]", BlockStateIdentifiers.buildState(parsed.getA(), parsed.getB()).toString());
    }
}
