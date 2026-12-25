package art.arcane.iris.localization;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.attribute.FileTime;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class IrisLanguageGuideTest {
    @Rule
    public TemporaryFolder temporary = new TemporaryFolder();

    @Test
    public void replacesTheGuideAndKeepsEverythingAroundIt() throws Exception {
        String note = "# Local operator note\r\n";
        String body = "\r\n# Keep this explanation\r\n[iris.command]\r\nunknown = 'Custom answer'\r\n";
        File file = temporary.newFile("de_DE.toml");
        Files.writeString(file.toPath(), note + "# === Iris language guide ===\r\n# Old words\r\n"
                + "# === End Iris language guide ===\r\n" + body);

        IrisLanguageGuide.refresh(file, "de_DE");

        assertArrayEquals((note + IrisLanguageGuide.header("de_DE") + body).getBytes(StandardCharsets.UTF_8),
                Files.readAllBytes(file.toPath()));
    }

    @Test
    public void leavesAFileWithoutAGuideUntouched() throws Exception {
        String custom = "# My own notes\n[iris.command]\nunknown = 'Custom answer'\n";
        File file = temporary.newFile("en_US.toml");
        Files.writeString(file.toPath(), custom);
        FileTime originalTime = FileTime.fromMillis(123_456L);
        Files.setLastModifiedTime(file.toPath(), originalTime);

        IrisLanguageGuide.refresh(file, "en_US");

        assertArrayEquals(custom.getBytes(StandardCharsets.UTF_8), Files.readAllBytes(file.toPath()));
        assertEquals(originalTime, Files.getLastModifiedTime(file.toPath()));
    }

    @Test
    public void englishLocationIsRelativeToThePlatformDataFolder() {
        String header = IrisLanguageGuide.englishHeader("en_US");

        assertTrue(header.contains("# languages/en_US.toml\n"));
        assertFalse(header.contains("# plugins/Iris/languages/en_US.toml"));
    }
}
