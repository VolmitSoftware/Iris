package art.arcane.iris.world.safeguard;

import art.arcane.iris.diagnostics.BuildChannel;
import art.arcane.iris.diagnostics.splash.IrisSplashComposer;
import art.arcane.iris.diagnostics.splash.IrisSplashRenderer;
import art.arcane.iris.platform.bukkit.BukkitPlatform;
import art.arcane.iris.localization.C;
import art.arcane.iris.localization.ConsoleGlyphs;
import org.bukkit.Bukkit;

import java.util.List;
import java.util.Locale;

public enum Mode {
    STABLE(C.IRIS, C.AQUA),
    WARNING(C.GOLD, C.YELLOW),
    UNSTABLE(C.RED, C.GOLD);

    private static final C RELEASE_FIN_SHADE = C.DARK_GRAY;
    private static final C RELEASE_FIN_HIGHLIGHT = C.GRAY;
    private static final C DEVELOPMENT_FIN_SHADE = C.DARK_PURPLE;
    private static final C DEVELOPMENT_FIN_HIGHLIGHT = C.LIGHT_PURPLE;

    private final C color;
    private final C glow;
    private final String id;

    Mode(C color, C glow) {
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
            return wrap("Iris") + C.GRAY + ": ";
        }
        return wrap("Iris") + " " + wrap(subTag) + C.GRAY + ": ";
    }

    public String logTag() {
        return color.toString() + C.BOLD + "Iris" + C.RESET + C.DARK_GRAY + " " + ConsoleGlyphs.BAR + " " + C.RESET;
    }

    public String composeSplash(List<List<IrisSplashComposer.Detail>> detailRows) {
        String version = BukkitPlatform.plugin().getDescription().getVersion();
        String[] splash = IrisSplashRenderer.render(this::splashTone);
        String[] info = IrisSplashComposer.composeInfo(version, getServerVersion(), infoStyle(), detailRows);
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
                return color.toString() + C.BOLD + text;
            }

            @Override
            public String subtitle(String text) {
                return C.WHITE.toString() + C.BOLD + text;
            }

            @Override
            public String tag(String text) {
                return C.DARK_GRAY + text;
            }

            @Override
            public String label(String text) {
                return C.GRAY + text;
            }

            @Override
            public String value(String text) {
                return C.GRAY + text;
            }

            @Override
            public String headlineValue(String text) {
                return C.WHITE + text;
            }
        };
    }

    private String splashTone(char glyph) {
        boolean development = BuildChannel.current().isDevelopment();
        return switch (glyph) {
            case '*' -> glow.toString();
            case '%', '@' -> color.toString();
            case '(', ')' -> C.WHITE.toString();
            case '=' -> (development ? DEVELOPMENT_FIN_HIGHLIGHT : RELEASE_FIN_HIGHLIGHT).toString();
            default -> (development ? DEVELOPMENT_FIN_SHADE : RELEASE_FIN_SHADE).toString();
        };
    }

    private String wrap(String tag) {
        return C.DARK_GRAY.toString() + C.BOLD + "[" + color + C.BOLD + tag + C.DARK_GRAY + C.BOLD + "]" + C.RESET;
    }

    private String getServerVersion() {
        String version = Bukkit.getVersion();
        int marker = version.indexOf(" (MC:");
        if (marker != -1) {
            return version.substring(0, marker);
        }
        return version;
    }
}
