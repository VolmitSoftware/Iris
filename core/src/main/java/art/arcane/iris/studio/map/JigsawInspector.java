package art.arcane.iris.studio.map;

import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.structure.graph.StructureGraphCompiler;
import art.arcane.iris.structure.graph.StructureGraphResolver;
import art.arcane.iris.structure.jigsaw.IrisJigsawConnector;
import art.arcane.iris.structure.jigsaw.IrisJigsawPiece;
import art.arcane.iris.structure.object.IrisObject;

import javax.swing.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.function.Supplier;

/** Top views use the piece's local coordinates, with north at the top. */
final class JigsawInspector extends StudioInspector {
    private final JComboBox<String> pieces = new JComboBox<>();
    private final JList<String> connectors = new JList<>();
    private final JLabel outline = new JLabel("", SwingConstants.CENTER);
    private final JPanel candidates = new JPanel(new GridLayout(0, 2, 6, 6));
    private final JLabel pool = new JLabel();
    private boolean updating;

    JigsawInspector(Supplier<Engine> engine) {
        super(engine);
        pieces.setPreferredSize(StudioTheme.scaledSize(450, 28));
        add(row(new JLabel("Piece"), pieces, new JLabel("North up · lighter blocks are higher")), BorderLayout.NORTH);
        connectors.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        var left = new JSplitPane(JSplitPane.VERTICAL_SPLIT, StudioToolbar.scroll(outline), StudioToolbar.scroll(connectors));
        left.setDividerLocation(340);
        var right = new JPanel(new BorderLayout());
        right.add(pool, BorderLayout.NORTH);
        right.add(StudioToolbar.scroll(candidates));
        var split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, left, right);
        split.setDividerLocation(410);
        add(split);
        pieces.addActionListener(e -> {
            if (updating) return;
            connectors.setListData(new String[0]);
            load(0);
        });
        connectors.addListSelectionListener(e -> {
            if (!updating && !e.getValueIsAdjusting() && connectors.getSelectedIndex() >= 0) load(connectors.getSelectedIndex());
        });
    }

    @Override void refresh() {
        Object previous = pieces.getSelectedItem();
        int index = connectors.getSelectedIndex();
        compute("Reading jigsaw pieces…", () -> Arrays.stream(engine.get().getData().getJigsawPieceLoader()
                .getPossibleKeys()).sorted().toArray(String[]::new), keys -> {
            updating = true;
            pieces.setModel(new DefaultComboBoxModel<>(keys));
            if (Arrays.asList(keys).contains(previous)) pieces.setSelectedItem(previous);
            updating = false;
            load(previous != null && previous.equals(pieces.getSelectedItem()) ? index : 0);
        });
    }

    private void load(int index) {
        String key = (String) pieces.getSelectedItem();
        outline.setIcon(null);
        candidates.removeAll();
        candidates.revalidate();
        candidates.repaint();
        pool.setText(" ");
        if (key == null) {
            connectors.setListData(new String[0]);
            status.setText("This pack has no jigsaw pieces.");
            return;
        }
        compute("Reading " + key + "…", () -> {
            var e = engine.get();
            try (var lease = e.acquireGenerationLease("studio_jigsaw_preview")) {
                return inspect(StructureGraphResolver.forData(e.getData()), key, index);
            }
        }, result -> {
            updating = true;
            connectors.setListData(result.labels().toArray(String[]::new));
            connectors.setSelectedIndex(result.selected());
            updating = false;
            outline.setIcon(result.image());
            pool.setText(result.heading());
            pool.setToolTipText(result.heading());
            for (var entry : result.entries()) {
                var card = new JPanel(new BorderLayout());
                var title = new JLabel(entry.key(), SwingConstants.CENTER);
                title.setToolTipText(entry.key());
                card.add(title, BorderLayout.NORTH);
                card.add(new JLabel(entry.image()));
                var detail = new JLabel(entry.detail(), SwingConstants.CENTER);
                detail.setToolTipText(entry.detail());
                card.add(detail, BorderLayout.SOUTH);
                card.setBorder(BorderFactory.createLineBorder(StudioTheme.SEPARATOR));
                candidates.add(card);
            }
            candidates.revalidate();
            candidates.repaint();
            status.setText(result.status());
        });
    }

    record Entry(String key, ImageIcon image, String detail) {}
    record Result(ImageIcon image, List<String> labels, int selected, String heading, List<Entry> entries, String status) {}

    static Result inspect(StructureGraphResolver resolver, String key, int index) {
        var piece = resolver.loadPiece(key);
        if (piece == null) throw new IllegalArgumentException("Missing piece " + key);
        var object = object(resolver, piece);
        List<String> labels = new ArrayList<>();
        List<Entry> entries = new ArrayList<>();
        var sockets = piece.getConnectors();
        if (sockets != null) for (var c : sockets) {
            var p = c == null ? null : c.getPosition();
            labels.add((labels.size() + 1) + "   " + (valid(c, object)
                    ? c.getDirection() + " (" + p.getX() + ", " + p.getY() + ", " + p.getZ() + ") → " + c.getPool()
                    : "Invalid connector or missing object"));
        }
        int selected = labels.isEmpty() ? -1 : Math.max(0, Math.min(index, labels.size() - 1));
        var source = selected < 0 ? null : sockets.get(selected);
        var image = object == null ? null : draw(object, piece, selected, 310);
        String heading = "No connectors";
        String status = null;
        if (object == null) status = "Missing object " + piece.getObject();
        else if (selected >= 0 && !valid(source, object)) status = "Check connector position, name, direction, channel, top and joint.";
        else if (selected >= 0) {
            String poolKey = source.getPool();
            heading = "Pool " + poolKey + "   ·   target " + source.getTargetName() + "   ·   channel " + source.getChannel();
            if (poolKey == null || poolKey.isBlank()) status = "Missing target pool";
            var visited = new HashSet<String>();
            while (poolKey != null && !poolKey.isBlank()) {
                if (!visited.add(poolKey)) {
                    status = "Fallback loop at " + poolKey;
                    break;
                }
                var pool = resolver.loadPool(poolKey);
                if (pool == null || pool.getPieces() == null) {
                    status = "Missing or unreadable pool " + poolKey;
                    break;
                }
                String prefix = visited.size() == 1 ? "" : "Fallback " + poolKey + " · ";
                for (var entry : pool.getPieces()) {
                    if (Thread.currentThread().isInterrupted()) throw new CancellationException();
                    if (entry == null) {
                        entries.add(new Entry(prefix + "Invalid entry", null, "No piece"));
                        continue;
                    }
                    String odds = " · weight " + entry.getWeight() + " · chance " + entry.getChance();
                    if (entry.isEmpty()) {
                        entries.add(new Entry(prefix + "Empty", null, "Ends branch" + odds));
                        continue;
                    }
                    String targetKey = entry.getPiece();
                    var target = targetKey == null || targetKey.isBlank() ? null : resolver.loadPiece(targetKey);
                    var model = target == null ? null : object(resolver, target);
                    String fit = target == null ? "Missing piece" : model == null ? "Missing object"
                            : match(source, target, model);
                    entries.add(new Entry(prefix + targetKey, model == null ? null : draw(model, target, -1, 155), fit + odds));
                }
                poolKey = pool.getFallback();
            }
            if (entries.isEmpty() && status == null) status = "Pool has no entries";
        }
        if (status == null) status = "Checks physical fit only. Themes, limits and collisions can still prevent placement.";
        return new Result(image, labels, selected, heading, entries, status);
    }

    private static IrisObject object(StructureGraphResolver resolver, IrisJigsawPiece piece) {
        String key = piece.getObject();
        return key == null || key.isBlank() ? null : resolver.loadObject(key);
    }

    private static boolean valid(IrisJigsawConnector c, IrisObject object) {
        if (object == null || c == null || c.getPosition() == null || c.getDirection() == null || c.getTop() == null
                || c.getName() == null || c.getTargetName() == null || c.getChannel() == null || c.getJoint() == null) return false;
        var p = c.getPosition();
        return p.getX() >= 0 && p.getX() < object.getW() && p.getY() >= 0 && p.getY() < object.getH()
                && p.getZ() >= 0 && p.getZ() < object.getD();
    }

    private static String match(IrisJigsawConnector source, IrisJigsawPiece piece, IrisObject object) {
        if (piece.getConnectors() != null) {
            for (int rotation = 0; rotation < (piece.isRotatable() ? 360 : 90); rotation += 90) {
                int index = 0;
                for (var connector : piece.getConnectors()) {
                    index++;
                    if (valid(connector, object) && StructureGraphCompiler.fits(source, 0, connector, rotation))
                        return "Fits #" + index + " at " + rotation + "°";
                }
            }
        }
        return "No matching connector";
    }

    private static ImageIcon draw(IrisObject object, IrisJigsawPiece piece, int selected, int size) {
        BufferedImage view = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = view.createGraphics();
        try {
            int w = object.getW(), d = object.getD();
            double scale = (size - 48D) / Math.max(1, Math.max(w, d));
            int left = (int) ((size - w * scale) / 2), top = (int) ((size - d * scale) / 2);
            int[] elevation = new int[size * size];
            var center = object.getCenter();
            object.getBlocks().forEach((pos, block) -> {
                if (block.isAir()) return;
                int x = left + (int) ((pos.getBlockX() + center.getBlockX()) * scale);
                int z = top + (int) ((pos.getBlockZ() + center.getBlockZ()) * scale);
                int y = pos.getBlockY() + center.getBlockY() + 1;
                int endX = Math.min(size, x + (int) Math.ceil(scale)), endZ = Math.min(size, z + (int) Math.ceil(scale));
                for (int u = Math.max(0, x); u < endX; u++) for (int v = Math.max(0, z); v < endZ; v++)
                    elevation[v * size + u] = Math.max(y, elevation[v * size + u]);
            });
            for (int i = 0; i < elevation.length; i++) if (elevation[i] > 0)
                view.setRGB(i % size, i / size, 0xff000000 | BlockPreviewColors.shade(0x94d6ff, .3 + .7 * elevation[i] / object.getH()));
            g.setColor(Color.GRAY);
            g.drawRect(left, top, (int) (w * scale), (int) (d * scale));
            if (piece.getConnectors() != null) {
                int index = -1;
                for (var c : piece.getConnectors()) {
                    index++;
                    if (!valid(c, object)) continue;
                    int x = left + (int) ((c.getPosition().getX() + .5) * scale);
                    int z = top + (int) ((c.getPosition().getZ() + .5) * scale);
                    int dx = c.getDirection().x(), dz = c.getDirection().z();
                    g.setColor(index == selected ? Color.ORANGE : new Color(0xe34973));
                    g.fillOval(x - 4, z - 4, 8, 8);
                    if (c.getDirection().isVertical()) {
                        g.drawString(c.getDirection().y() > 0 ? "Up" : "Dn", x + 4, z);
                    } else {
                        int endX = x + dx * 16, endZ = z + dz * 16;
                        g.setStroke(new BasicStroke(2));
                        g.drawLine(x, z, endX, endZ);
                        for (int sign : new int[]{-1, 1})
                            g.drawLine(endX, endZ, endX - dx * 5 + sign * dz * 4, endZ - dz * 5 + sign * dx * 4);
                    }
                }
            }
        } finally {
            g.dispose();
        }
        return new ImageIcon(view);
    }
}
