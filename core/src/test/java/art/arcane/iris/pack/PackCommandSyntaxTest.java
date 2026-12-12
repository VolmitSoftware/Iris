package art.arcane.iris.pack;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class PackCommandSyntaxTest {
    @Test
    public void bukkitCommandsKeyThePack() {
        assertEquals("/iris pack validate pack=overworld", PackCommandSyntax.KEYED.validate("overworld"));
        assertEquals("/iris pack compat pack=overworld", PackCommandSyntax.KEYED.compat("overworld"));
    }

    @Test
    public void moddedCommandsTakeThePackPositionally() {
        assertEquals("/iris pack validate overworld", PackCommandSyntax.POSITIONAL.validate("overworld"));
        assertEquals("/iris pack compat overworld", PackCommandSyntax.POSITIONAL.compat("overworld"));
    }
}
