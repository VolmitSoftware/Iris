package art.arcane.iris.diagnostics;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class BuildChannelTest {
    @Test
    public void onlyProductionBuildsAreReleases() {
        assertEquals(BuildChannel.RELEASE, BuildChannel.of("production"));
        assertEquals(BuildChannel.DEVELOPMENT, BuildChannel.of("development"));
        assertEquals(BuildChannel.DEVELOPMENT, BuildChannel.of("Argghh!"));
    }
}
