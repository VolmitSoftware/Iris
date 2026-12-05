package art.arcane.iris.command.action;

import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.localization.IrisLanguage;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class SettingsReloadActionTest {
    @Test
    public void aLoadedLocaleIsReportedAsASuccess() {
        RecordingCaller caller = new RecordingCaller();

        assertTrue(SettingsReloadAction.reportLanguage(caller, true));

        assertEquals(List.of("SUCCESS Hotloaded settings and locale " + IrisLanguage.activeLocale() + "."), caller.replies);
    }

    @Test
    public void aRejectedLocaleIsReportedAsAWarningNamingTheFallback() {
        IrisSettings previous = IrisSettings.settings;
        IrisSettings.settings = IrisSettings.parseHotloadSnapshot("{\"general\":{\"language\":\"xx_XX\"}}");
        try {
            RecordingCaller caller = new RecordingCaller();

            assertFalse(SettingsReloadAction.reportLanguage(caller, false));

            assertEquals(List.of("WARNING Settings were reloaded, but locale xx_XX was rejected; continuing with "
                    + IrisLanguage.activeLocale() + "."), caller.replies);
        } finally {
            IrisSettings.settings = previous;
        }
    }
}
