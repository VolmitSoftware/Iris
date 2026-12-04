package art.arcane.iris.world.safeguard;

import art.arcane.iris.diagnostics.splash.IrisSplashComposer;
import art.arcane.iris.diagnostics.splash.IrisSplashRenderer;
import art.arcane.iris.localization.LegacyChatColor;
import art.arcane.iris.localization.ConsoleGlyphs;

import java.util.List;
import java.util.Locale;

public enum Mode {
    STABLE(LegacyChatColor.IRIS, LegacyChatColor.AQUA),
    WARNING(LegacyChatColor.GOLD, LegacyChatColor.YELLOW),
    UNSTABLE(LegacyChatColor.RED, LegacyChatColor.GOLD);

    private final LegacyChatColor color;
    private final LegacyChatColor glow;
    private final String id;

    Mode(LegacyChatColor color, LegacyChatColor glow) {
        this.color = color;
        this.glow = glow;
        this.id = name().toLowerCase(Locale.ROOT);
    }

    public String getId() {
        return id;
    }

    public Mode highest(Mode mode) {
        if (mode.ordinal() > ordinal()) {
            return mode;
        }
        return this;
    }

    public String tag(String subTag) {
        if (subTag == null || subTag.isBlank()) {
            return wrap("Iris") + LegacyChatColor.GRAY + ": ";
        }
        return wrap("Iris") + " " + wrap(subTag) + LegacyChatColor.GRAY + ": ";
    }

    public String logTag() {
        return color.toString() + LegacyChatColor.BOLD + "Iris" + LegacyChatColor.RESET + LegacyChatColor.DARK_GRAY + " " + ConsoleGlyphs.BAR + " " + LegacyChatColor.RESET;
    }

    public String composeSplash(String irisVersion, String serverVersion, List<List<IrisSplashComposer.Detail>> detailRows) {
        String[] splash = IrisSplashRenderer.render(this::splashTone);
        String[] info = IrisSplashComposer.composeInfo(irisVersion, serverVersion, infoStyle(), detailRows);
        return IrisSplashComposer.compose(splash, info);
    }

    private IrisSplashComposer.InfoStyle infoStyle() {
        return new IrisSplashComposer.InfoStyle() {
            @Override
            public String linePrefix() {
                return " ".repeat(4);
            }

            @Override
            public String title(String text) {
                return color.toString() + LegacyChatColor.BOLD + text;
            }

            @Override
            public String subtitle(String text) {
                return LegacyChatColor.WHITE.toString() + LegacyChatColor.BOLD + text;
            }

            @Override
            public String tag(String text) {
                return LegacyChatColor.DARK_GRAY + text;
            }

            @Override
            public String label(String text) {
                return LegacyChatColor.GRAY + text;
            }

            @Override
            public String value(String text) {
                return LegacyChatColor.GRAY + text;
            }

            @Override
            public String headlineValue(String text) {
                return LegacyChatColor.WHITE + text;
            }
        };
    }

    private String splashTone(char glyph) {
        return switch (glyph) {
            case '=' -> LegacyChatColor.GRAY.toString();
            case '*' -> glow.toString();
            case '%', '@' -> color.toString();
            case '(', ')' -> LegacyChatColor.WHITE.toString();
            default -> LegacyChatColor.DARK_GRAY.toString();
        };
    }

    private String wrap(String tag) {
        return LegacyChatColor.DARK_GRAY.toString() + LegacyChatColor.BOLD + "[" + color + LegacyChatColor.BOLD + tag + LegacyChatColor.DARK_GRAY + LegacyChatColor.BOLD + "]" + LegacyChatColor.RESET;
    }
}
