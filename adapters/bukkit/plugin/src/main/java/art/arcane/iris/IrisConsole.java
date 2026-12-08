/*
 * Iris is a World Generator for Minecraft Servers
 * Copyright (c) 2026 Arcane Arts (Volmit Software)
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package art.arcane.iris;

import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.localization.LegacyChatColor;
import art.arcane.iris.localization.LegacyMarkup;
import art.arcane.iris.localization.ChatReport;
import art.arcane.iris.localization.ConsoleGlyphs;
import art.arcane.iris.localization.ConsoleLayout;
import art.arcane.iris.platform.bukkit.plugin.VolmitSender;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.spi.LogLevel;
import art.arcane.iris.world.safeguard.IrisSafeguard;
import art.arcane.volmlib.util.plugin.ComponentLog;
import art.arcane.volmlib.util.plugin.ComponentText;
import org.bukkit.Bukkit;
import java.util.Set;
import java.util.logging.Level;
import java.util.logging.Logger;

/** Writes Iris console and log output for the Bukkit plugin. */
final class IrisConsole {
    private static final StackWalker DEBUG_STACK_WALKER = StackWalker.getInstance();
    private static final Set<String> DEBUG_FORWARDERS = Set.of(
            Iris.class.getName(), IrisPluginRuntime.class.getName(), IrisRuntime.class.getName(),
            IrisConsole.class.getName());
    private static VolmitSender sender;

    private IrisConsole() {
    }

    static void releaseSender() {
        sender = null;
    }

    static VolmitSender getSender() {
        VolmitSender current = sender;
        if (current == null) {
            current = new VolmitSender(Bukkit.getConsoleSender());
            current.setTag(logPrefix());
            sender = current;
        }
        return current;
    }

    static void msg(String string) {
        try {
            Iris plugin = Iris.instance;
            String markup = ConsoleGlyphs.console().fit(ConsoleLayout.onGutter(ChatReport.Tone.INFO, string));
            if (shadesConsole()) {
                logShaded(Level.INFO, logPrefix() + markup);
                return;
            }
            ComponentLog.logMarkup(
                    plugin,
                    Logger.getLogger("Iris"),
                    logPrefix(),
                    Level.INFO,
                    markup,
                    null);
        } catch (Throwable e) {
            try {
                String plainPrefix = ComponentText.legacy(logPrefix()).plain();
                Logger.getLogger("Iris").log(Level.INFO, plainPrefix + IrisLogging.clean(string));
            } catch (Throwable inner) {
                System.err.println("[Iris] Failed to emit log message: " + inner.getMessage());
                inner.printStackTrace(System.err);
            }
        }
    }

    /**
     * A warning raised here is the same kind of thing as one raised in core, so it takes the same route: the
     * plugin logger at WARNING, where a log scan of logs/latest.log finds it.
     */
    static void warn(String format, Object... objs) {
        diagnostic(Level.WARNING, safeFormat(format, objs));
    }

    static void error(String format, Object... objs) {
        diagnostic(Level.SEVERE, safeFormat(format, objs));
    }

    static void debug(String string) {
        if (!IrisSettings.get().getGeneral().isDebug()) {
            return;
        }

        StackWalker.StackFrame frame;
        try {
            frame = DEBUG_STACK_WALKER.walk(stream -> stream.dropWhile(IrisConsole::isDebugForwarder)
                    .findFirst().orElse(null));
        } catch (Throwable unavailable) {
            frame = null;
        }

        if (frame == null) {
            Iris.debug("Origin", -1, string);
            return;
        }

        String className = frame.getClassName();
        String[] cc = className == null ? new String[0] : className.split("\\Q.\\E");
        int line = frame.getLineNumber();

        if (cc.length > 5) {
            Iris.debug(cc[3] + "/" + cc[4] + "/" + cc[cc.length - 1], line, string);
            return;
        }

        if (cc.length > 4) {
            Iris.debug(cc[3] + "/" + cc[4], line, string);
            return;
        }

        if (cc.length > 0) {
            Iris.debug(cc[cc.length - 1], line, string);
            return;
        }

        Iris.debug("Origin", line, string);
    }

    private static boolean isDebugForwarder(StackWalker.StackFrame frame) {
        String method = frame.getMethodName();
        return DEBUG_FORWARDERS.contains(frame.getClassName()) && (method.equals("debug") || method.equals("verbose"));
    }

    static void debug(String category, int line, String string) {
        if (!IrisSettings.get().getGeneral().isDebug()) {
            return;
        }
        if (IrisSettings.get().getGeneral().isUseConsoleCustomColors()) {
            Iris.msg("<gradient:#095fe0:#a848db>" + category + " <#bf3b76>" + line + "<reset> " + LegacyChatColor.LIGHT_PURPLE + string.replaceAll("\\Q<\\E", "[").replaceAll("\\Q>\\E", "]"));
        } else {
            Iris.msg(LegacyChatColor.BLUE + category + ":" + LegacyChatColor.AQUA + line + LegacyChatColor.RESET + LegacyChatColor.LIGHT_PURPLE + " " + string.replaceAll("\\Q<\\E", "[").replaceAll("\\Q>\\E", "]"));

        }
    }

    static void verbose(String string) {
        Iris.debug(string);
    }

    static void success(String string) {
        Iris.msg(ChatReport.Tone.SUCCESS.marked(ChatReport.Tone.SUCCESS.consolePaint(string)));
    }

    static void info(String format, Object... args) {
        Iris.msg(safeFormat(format, args));
    }

    private static String safeFormat(String format, Object... args) {
        return IrisLogging.format(format, args);
    }

    static void bridgeLog(LogLevel level, String message) {
        LogLevel target = level == null ? LogLevel.INFO : level;
        Level diagnostic = diagnosticLevel(target);
        if (diagnostic != null) {
            diagnostic(diagnostic, message);
            return;
        }
        if (target == LogLevel.DEBUG) {
            Iris.debug(message);
            return;
        }
        Iris.info(message);
    }

    /**
     * The java.util.logging level a message keeps, or null when it belongs on the console sender path.
     * <p>
     * Core states a severity and every other adapter honours it; on Bukkit a coloured line through the
     * console sender reaches the terminal but not the instance's logs/latest.log, so a WARN-level scan of
     * that file never saw a single core warning. Diagnostics go to the plugin logger at their own level
     * instead, and NOTICE carries the handful of lifecycle lines that have to land there too. Player-facing
     * text still goes through {@code IrisLogging.msg}.
     */
    static Level diagnosticLevel(LogLevel level) {
        return switch (level) {
            case NOTICE -> Level.INFO;
            case WARN -> Level.WARNING;
            case ERROR -> Level.SEVERE;
            case DEBUG, INFO -> null;
        };
    }

    private static void diagnostic(Level level, String rawMessage) {
        String message = ConsoleGlyphs.console().fit(ConsoleLayout.onGutter(diagnosticTone(level), rawMessage));
        if (shadesConsole()) {
            logShaded(level, logPrefix() + LegacyChatColor.escapeTags(message));
            return;
        }
        Iris plugin = Iris.instance;
        ComponentLog.logLegacy(
                plugin,
                Logger.getLogger("Iris"),
                logPrefix(),
                level,
                message,
                null);
    }

    private static ChatReport.Tone diagnosticTone(Level level) {
        if (level == Level.SEVERE) {
            return ChatReport.Tone.ERROR;
        }
        return level == Level.WARNING ? ChatReport.Tone.WARNING : ChatReport.Tone.INFO;
    }

    static boolean shadesConsole() {
        return IrisPlatforms.isBound() && IrisSettings.get().getGeneral().isUseConsoleCustomColors();
    }

    private static void logShaded(Level level, String prefixedLine) {
        IrisSettings.IrisSettingsGeneral general = IrisSettings.get().getGeneral();
        String shaded = LegacyMarkup.aura(prefixedLine, general.getSpinh(), general.getSpins(), general.getSpinb());
        ComponentLog.logMarkup(Iris.instance, Logger.getLogger("Iris"), "", level, shaded, null);
    }

    static String logPrefix() {
        return ConsoleGlyphs.console().fit(IrisSafeguard.mode().logTag());
    }

    static String tag(String subTag) {
        return IrisSafeguard.mode().tag(subTag);
    }
}
