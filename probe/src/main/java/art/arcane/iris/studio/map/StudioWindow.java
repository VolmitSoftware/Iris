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

package art.arcane.iris.studio.map;

import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.GenerationSessionLease;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.studio.view.GuiHost;

import javax.imageio.ImageIO;
import javax.swing.Action;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JOptionPane;
import javax.swing.JPopupMenu;
import javax.swing.JToggleButton;
import javax.swing.JToolBar;
import java.awt.Component;
import java.awt.Container;
import java.awt.EventQueue;
import java.awt.Frame;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.event.ActionEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Base64;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Opens the map window of {@code /iris studio ui} on a private copy of a draft pack, with an editor menu for Iris Studio.
 */
public final class StudioWindow {
    private static final String REVIEWED_FILES = "(?:(?:dimensions|image-maps|procedural)/.+[.]json|images/.+[.]png)";
    private static final long SETTLE_MILLIS = 1600L;

    private final Engine engine;
    private final String dimension;
    private final Path pack;
    private final CountDownLatch closed = new CountDownLatch(1);
    private final AtomicBoolean exporting = new AtomicBoolean();
    private JFrame frame;
    private MapCanvas canvas;

    public StudioWindow(Engine engine, String dimension, Path pack) {
        this.engine = engine;
        this.dimension = dimension;
        this.pack = pack;
    }

    public void show(int x, int z, String view, boolean dark, boolean check) throws Exception {
        if (!GuiHost.isAvailable()) {
            throw new IOException("A desktop display is required for Iris Studio");
        }
        GuiHost.set(new GuiHost.Provider() {
            @Override
            public Engine findActiveEngine() {
                return engine;
            }
        });
        String source = System.getProperty("iris.studio.textures");
        Map<String, byte[]> images = source == null ? Map.of() : StudioTexturePack.read(Path.of(source));
        BlockTextures.initializePreview(new StudioAssets(images, () -> {
            throw new IOException("Studio received no Minecraft textures");
        }));
        IrisSettings.get().getGui().setTheme((dark ? StudioTheme.Mode.DARK : StudioTheme.Mode.LIGHT).settingName());
        try {
            MapWindow.openStudio(new PaletteExplorerStart(engine, null, null, null, x, z));
            EventQueue.invokeAndWait(() -> connect(view));
            System.out.println("STUDIO_READY");
            if (check) {
                verify();
            }
            Thread.startVirtualThread(this::closeWithParent);
            closed.await();
        } finally {
            GuiHost.shutdown();
        }
    }

    // Studio sends a byte or closes the pipe when the application exits.
    private void closeWithParent() {
        try {
            System.in.read();
        } catch (IOException ignored) {
            // A broken pipe also means the parent is gone.
        } finally {
            EventQueue.invokeLater(frame::dispose);
        }
    }

    private static <T> T find(Component component, Class<T> type) {
        if (type.isInstance(component)) {
            return type.cast(component);
        }
        if (component instanceof Container container) {
            for (Component child : container.getComponents()) {
                T found = find(child, type);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private void connect(String requested) {
        frame = Arrays.stream(Frame.getFrames())
                .filter(candidate -> candidate instanceof JFrame && candidate.isShowing())
                .map(JFrame.class::cast)
                .filter(candidate -> find(candidate, MapCanvas.class) != null)
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("Iris could not open the Studio map"));
        canvas = find(frame, MapCanvas.class);
        frame.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosed(WindowEvent event) {
                closed.countDown();
            }
        });
        frame.setTitle("Iris Studio  ·  " + dimension + "  ·  Local snapshot");
        JToolBar toolbar = find(frame, JToolBar.class);
        toolbar.add(editorButton(), 1);
        for (Component component : toolbar.getComponents()) {
            if (component instanceof JToggleButton toggle
                    && ("Entities".equals(toggle.getText()) || "Follow".equals(toggle.getText()))) {
                toggle.setEnabled(false);
                toggle.setToolTipText("Requires a player in a running world");
            }
        }
        frame.validate();
        select(requested);
    }

    private JButton editorButton() {
        JButton edit = StudioToolbar.toolbarButton("Editor", "Edit a resource in the local draft");
        edit.addActionListener(event -> {
            JPopupMenu menu = new JPopupMenu();
            item(menu, "Edit biome at pin or center", () -> editAt("biome"));
            item(menu, "Edit region at pin or center", () -> editAt("region"));
            item(menu, "Edit cave biome at pin or center", () -> editAt("cave"));
            item(menu, "Edit dimension", () -> send("dimensions/" + dimension + ".json"));
            menu.addSeparator();
            item(menu, "Review snapshot changes…", this::review);
            menu.show(edit, 0, edit.getHeight());
        });
        return edit;
    }

    private void select(String label) {
        for (MapView view : MapView.values()) {
            if (view.label().equals(label) && view != MapView.BIOMES && view != MapView.PREGEN) {
                Action action = frame.getRootPane().getActionMap().get("view-" + view.name());
                if (action != null) {
                    action.actionPerformed(new ActionEvent(frame, ActionEvent.ACTION_PERFORMED, label));
                }
                return;
            }
        }
    }

    private static void item(JPopupMenu menu, String label, Runnable action) {
        menu.add(label).addActionListener(event -> action.run());
    }

    private void editAt(String target) {
        Point point = canvas.inspectionPoint();
        Thread.startVirtualThread(() -> {
            try (GenerationSessionLease lease = engine.acquireGenerationLease("studio_editor")) {
                IrisComplex terrain = engine.getComplex();
                if (target.equals("region")) {
                    IrisRegion region = terrain.getRegionStream().get(point.x, point.y);
                    if (region == null) {
                        throw new IllegalStateException("No region here");
                    }
                    send("regions/" + region.getLoadKey() + ".json");
                    return;
                }
                IrisBiome biome = (target.equals("cave") ? terrain.getCaveBiomeStream() : terrain.getTrueBiomeStream())
                        .get(point.x, point.y);
                if (biome == null) {
                    throw new IllegalStateException("No " + target + " biome here");
                }
                send("biomes/" + biome.getLoadKey() + ".json");
            } catch (Exception error) {
                alert(error.toString());
            }
        });
    }

    private void send(String name) {
        System.out.println("STUDIO_EDIT " + Base64.getEncoder().encodeToString(name.getBytes(StandardCharsets.UTF_8)));
        EventQueue.invokeLater(frame::toBack);
    }

    private void alert(String message) {
        EventQueue.invokeLater(() -> JOptionPane.showMessageDialog(frame, message, "Local snapshot",
                JOptionPane.INFORMATION_MESSAGE));
    }

    private void review() {
        if (!exporting.compareAndSet(false, true)) {
            return;
        }
        Thread.startVirtualThread(() -> {
            try {
                Path file = Files.createTempFile(Path.of("."), "review-", ".zip");
                if (writeChanges(file) == 0) {
                    Files.delete(file);
                    alert("No image map, dimension or procedural files have changed in this snapshot.");
                } else {
                    System.out.println("STUDIO_REVIEW " + file.getFileName());
                    EventQueue.invokeLater(frame::toBack);
                }
            } catch (IOException error) {
                alert(error.toString());
            } finally {
                exporting.set(false);
            }
        });
    }

    private int writeChanges(Path file) throws IOException {
        int count = 0;
        try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(file));
             Stream<Path> paths = Files.walk(pack)) {
            for (Path path : paths.filter(candidate -> Files.isRegularFile(candidate, LinkOption.NOFOLLOW_LINKS)).toList()) {
                String key = pack.relativize(path).toString().replace('\\', '/');
                if (!key.matches(REVIEWED_FILES)) {
                    continue;
                }
                Path old = Path.of("input").resolve(key);
                if (Files.exists(old) && Files.mismatch(old, path) == -1) {
                    continue;
                }
                out.putNextEntry(new ZipEntry(key));
                Files.copy(path, out);
                out.closeEntry();
                count++;
            }
        }
        return count;
    }

    private void verify() throws Exception {
        Thread.sleep(SETTLE_MILLIS);
        EventQueue.invokeAndWait(() -> {
            if (!frame.isShowing() || !frame.isDisplayable()) {
                throw new IllegalStateException("Studio window closed");
            }
            BufferedImage image = new BufferedImage(frame.getWidth(), frame.getHeight(), BufferedImage.TYPE_INT_RGB);
            Graphics2D graphics = image.createGraphics();
            try {
                frame.printAll(graphics);
                ImageIO.write(image, "png", Path.of("window.png").toFile());
            } catch (IOException error) {
                throw new UncheckedIOException(error);
            } finally {
                graphics.dispose();
            }
            editAt("biome");
            editAt("region");
        });
        System.out.println("STUDIO_CAPTURE");
    }
}
