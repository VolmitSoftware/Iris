package art.arcane.iris.studio.map;

import art.arcane.iris.spi.IrisLogging;
import art.arcane.volmlib.util.io.AtomicFileIO;

import javax.imageio.ImageIO;
import javax.swing.JButton;
import javax.swing.JFileChooser;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPopupMenu;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.EventQueue;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.zip.ZipFile;

/** A local operator selection. Neither the archive nor its contents enter the classpath. */
final class StudioTexturePack {
    private static final String CONFIG = "studio-textures.txt";
    private static final String BLOCKS = "assets/minecraft/textures/block/";
    private static final Pattern PNG = Pattern.compile("assets/minecraft/textures/blocks?/([a-z0-9_]+)\\.png");
    private static final int MAX_IMAGE = 4 * 1024 * 1024;

    private StudioTexturePack() {
    }

    static Map<String, byte[]> selected(Path data) {
        Path config = data.resolve(CONFIG);
        try {
            if (Files.isRegularFile(config)) {
                String file = Files.readString(config).strip();
                if (!file.isEmpty()) return read(data.resolve(file));
            }
        } catch (IOException | RuntimeException error) {
            IrisLogging.warn("Studio could not read the selected textures (%s). Using Minecraft textures.", error.getMessage());
        }
        return Map.of();
    }

    static Map<String, byte[]> read(Path path) throws IOException {
        Map<String, byte[]> images = new HashMap<>();
        int remaining = 64 * 1024 * 1024;
        try (ZipFile file = new ZipFile(path.toFile())) {
            var entries = file.entries();
            while (entries.hasMoreElements()) {
                var entry = entries.nextElement();
                var match = PNG.matcher(entry.getName());
                if (!match.matches() || entry.getSize() < 24 || entry.getSize() > MAX_IMAGE) continue;
                if (entry.getSize() > remaining) throw new IOException("Block images exceed 64 MiB");
                byte[] png;
                try (var input = file.getInputStream(entry)) {
                    png = input.readNBytes((int) entry.getSize() + 1);
                }
                if (png.length != entry.getSize()) throw new IOException("Invalid texture size");
                remaining -= png.length;
                if (visible(png)) images.put(BLOCKS + match.group(1) + ".png", png);
            }
        }
        if (images.isEmpty()) throw new IOException("No usable Minecraft block PNGs in this file");
        aliases(images);
        return images;
    }

    /** Names that changed between Minecraft versions resolve to whichever image exists. */
    static void aliases(Map<String, byte[]> images) {
        for (String pillar : new String[]{"purpur_pillar", "quartz_pillar"}) {
            alias(images, pillar, pillar + "_side");
        }
        alias(images, "iron_chain", "chain");
        alias(images, "chain", "iron_chain");
    }

    private static void alias(Map<String, byte[]> images, String name, String alternative) {
        byte[] png = images.get(BLOCKS + alternative + ".png");
        if (png != null) images.putIfAbsent(BLOCKS + name + ".png", png);
    }

    private static boolean visible(byte[] png) {
        var header = ByteBuffer.wrap(png);
        int width = header.getInt(16), height = header.getInt(20);
        if (header.getLong(0) != 0x89504e470d0a1a0aL || width < 1 || height < width
                || height % width != 0 || (long) width * height > MAX_IMAGE) return false;
        try {
            var image = ImageIO.read(new ByteArrayInputStream(png));
            if (image == null) return false;
            for (int y = 0; y < width; y++) {
                for (int x = 0; x < width; x++) {
                    if ((image.getRGB(x, y) >>> 24) != 0) return true;
                }
            }
        } catch (IOException | RuntimeException ignored) {
            // A broken image should fall back without disabling the other textures.
        }
        return false;
    }

    static JButton button(Path data) {
        var button = StudioToolbar.toolbarButton("Textures", "Select local preview artwork");
        button.addActionListener(event -> {
            var menu = new JPopupMenu();
            var choose = new JMenuItem("Choose resource pack or Minecraft client…");
            choose.addActionListener(click -> {
                var picker = new JFileChooser();
                picker.setFileFilter(new FileNameExtensionFilter("Resource pack ZIP or client JAR", "zip", "jar"));
                if (picker.showOpenDialog(button) == JFileChooser.APPROVE_OPTION) {
                    select(button, data, picker.getSelectedFile().toPath());
                }
            });
            var reset = new JMenuItem("Use Minecraft textures");
            reset.addActionListener(click -> select(button, data, null));
            menu.add(choose);
            menu.add(reset);
            menu.show(button, 0, button.getHeight());
        });
        return button;
    }

    private static void select(JButton button, Path data, Path file) {
        button.setEnabled(false);
        Thread.startVirtualThread(() -> {
            String message;
            try {
                save(data, file);
                BlockTextures.reset();
                SurfaceAtlas.reset();
                message = (file == null ? "Minecraft textures" : file.getFileName()) +
                        " selected. Reopen Studio to refresh existing previews.";
            } catch (IOException | RuntimeException error) {
                message = "Could not change textures. " + error.getMessage();
            }
            String result = message;
            EventQueue.invokeLater(() -> {
                button.setEnabled(true);
                JOptionPane.showMessageDialog(button, result);
            });
        });
    }

    static void save(Path data, Path file) throws IOException {
        if (file != null) read(file);
        AtomicFileIO.writeString(data.resolve(CONFIG), file == null ? "" : file.toAbsolutePath().toString());
    }
}
