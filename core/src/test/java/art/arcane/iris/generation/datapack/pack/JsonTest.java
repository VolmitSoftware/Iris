package art.arcane.iris.generation.datapack.pack;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertThrows;

public class JsonTest {
    @Test
    public void floatsAreReadFromTheirDigits() {
        String digits = "1.00000017881393432617187499";
        float direct = Float.parseFloat(digits);

        assertNotEquals("the digits must tell both ways apart", direct, (float) Double.parseDouble(digits), 0F);
        assertEquals(direct, Json.parse(digits).asFloat(), 0F);
        assertEquals(-3, Json.parse("-3.9").asInt());
    }

    @Test
    public void whatIsWrittenReadsBackTheSame() {
        Json json = Json.parse("{\"a\": [1, 2.5e-3, true, null], \"b\": {\"c\": \"x \\\"y\\\" \\n\"}}");

        assertEquals(json, Json.parse(json.toString()));
        assertEquals(json, json.copy());
    }

    @Test
    public void brokenTextIsRefused() {
        for (String text : new String[]{"", "{", "{\"a\": 1, \"a\": 2}", "[1] 2", "{a: 1}", "NaN"}) {
            assertThrows(text, IllegalArgumentException.class, () -> Json.parse(text));
        }
    }
}
