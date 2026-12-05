package art.arcane.iris.command.action;

import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.localization.IrisLanguage;
import art.arcane.iris.localization.IrisMessages;
import art.arcane.volmlib.util.localization.MessageArgument;

/**
 * Hotloads the settings file and the configured locale for {@code /iris reload}.
 */
public final class SettingsReloadAction {
    private SettingsReloadAction() {
    }

    public static void reloadSettings() {
        IrisSettings.invalidate();
        IrisSettings.get();
    }

    /**
     * Reloads the configured locale and tells the caller which locale is active.
     *
     * @return whether the configured locale loaded
     */
    public static boolean reloadLanguage(CommandCaller caller) {
        return reportLanguage(caller, IrisLanguage.reload());
    }

    static boolean reportLanguage(CommandCaller caller, boolean localeLoaded) {
        if (localeLoaded) {
            caller.reply(ReplyTone.SUCCESS, IrisMessages.COMMAND_RELOAD_SUCCESS,
                    MessageArgument.trusted("locale", IrisLanguage.activeLocale()));
            return true;
        }
        caller.reply(ReplyTone.WARNING, IrisMessages.COMMAND_RELOAD_FAILED,
                MessageArgument.untrusted("locale", IrisSettings.get().getGeneral().getLanguage()),
                MessageArgument.trusted("activeLocale", IrisLanguage.activeLocale()));
        return false;
    }
}
