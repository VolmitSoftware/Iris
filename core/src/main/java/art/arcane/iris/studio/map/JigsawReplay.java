package art.arcane.iris.studio.map;

import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.structure.graph.StructureGraphCatalog;
import art.arcane.iris.structure.layout.LayoutPlacer;
import art.arcane.iris.structure.placement.AssemblyReplay;
import art.arcane.iris.structure.placement.AssemblyReplay.Action;
import art.arcane.iris.structure.placement.AssemblyReplay.Footprint;
import art.arcane.iris.structure.placement.AssemblyReplay.Step;
import art.arcane.iris.structure.placement.StructureAssembler;

import javax.swing.*;
import java.awt.*;
import java.util.Arrays;
import java.util.List;
import java.util.function.Supplier;

final class JigsawReplay extends StudioInspector {
    private final JComboBox<String> structures = new JComboBox<>();
    private final JTextField seed = new JTextField("1337", 13);
    private final JList<String> timeline = new JList<>();
    private final LayoutView map = new LayoutView();
    private final JTextArea detail = new JTextArea(5, 20);
    private final JSlider scrub = new JSlider(0, 0, 0);
    private boolean updating;

    JigsawReplay(Supplier<Engine> engine) {
        super(engine);
        structures.setPreferredSize(StudioTheme.scaledSize(285, 28));
        var run = new JButton("Assemble");
        add(row(new JLabel("Structure"), structures, new JLabel("Seed"), seed, run), BorderLayout.NORTH);
        structures.addActionListener(e -> { if (!updating) load(); });
        run.addActionListener(e -> load());
        seed.addActionListener(e -> load());
        timeline.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        timeline.setFixedCellWidth(StudioTheme.scale(380));
        timeline.setFixedCellHeight(StudioTheme.scale(24));
        timeline.addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) showStep(timeline.getSelectedIndex());
        });
        scrub.addChangeListener(e -> select(scrub.getValue()));
        var back = new JButton("Previous");
        var next = new JButton("Next");
        var reject = new JButton("Next rejection");
        var place = new JButton("Next piece");
        var end = new JButton("Final layout");
        back.addActionListener(e -> select(map.index - 1));
        next.addActionListener(e -> select(map.index + 1));
        end.addActionListener(e -> select(map.steps.size() - 1));
        place.addActionListener(e -> seek(Action.PLACE));
        reject.addActionListener(e -> seek(Action.REJECT));
        map.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override public void mouseClicked(java.awt.event.MouseEvent event) {
                select(map.pieceAt(event.getPoint()));
            }
        });
        map.setToolTipText("Click a footprint to jump to its placement");

        var right = new JPanel(new BorderLayout());
        right.add(new JLabel("North up    ·    Teal placed    ·    Blue current    ·    Red rejected    ·    Gold connector"), BorderLayout.NORTH);
        right.add(map);
        var controls = new JPanel(new BorderLayout());
        controls.add(scrub, BorderLayout.NORTH);
        controls.add(row(back, next, place, reject, end));
        detail.setEditable(false);
        detail.setLineWrap(true);
        detail.setWrapStyleWord(true);
        controls.add(StudioToolbar.scroll(detail), BorderLayout.SOUTH);
        right.add(controls, BorderLayout.SOUTH);
        var split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, new JScrollPane(timeline), right);
        split.setDividerLocation(StudioTheme.scale(275));
        add(split);
    }

    @Override void refresh() {
        Object previous = structures.getSelectedItem();
        compute("Reading structures…", () -> Arrays.stream(engine.get().getData().getStructureLoader().getPossibleKeys())
                .sorted().toArray(String[]::new), keys -> {
            updating = true;
            structures.setModel(new DefaultComboBoxModel<>(keys));
            if (Arrays.asList(keys).contains(previous)) structures.setSelectedItem(previous);
            updating = false;
            load();
        });
    }

    private void load() {
        String key = (String) structures.getSelectedItem();
        String input = seed.getText().trim();
        display(new AssemblyReplay(List.of(), "", 0));
        status.setToolTipText(null);
        if (key == null) {
            status.setText("This pack has no Iris structures.");
            return;
        }
        compute("Assembling " + key + "…", () -> {
            long value = Long.parseLong(input);
            var e = engine.get();
            try (var lease = e.acquireGenerationLease("studio_replay")) {
                var data = e.getData();
                var structure = data.getStructureLoader().load(key, false);
                if (structure == null) throw new IllegalArgumentException("Missing structure " + key);
                return structure.getLayout() != null ? LayoutPlacer.replay(LayoutPlacer.sample(data, structure, value))
                        : StructureAssembler.replay(StructureGraphCatalog.compile(data, structure), value);
            }
        }, this::display);
    }

    void display(AssemblyReplay replay) {
        map.setSteps(replay.steps());
        detail.setText(replay.outcome());
        String omitted = replay.omitted() == 0 ? "" : " · " + replay.omitted() + " detailed steps omitted";
        status.setText(replay.outcome().split(" · ", 3)[0] + " · " + AssemblyReplay.counted(map.placed.size()) + " · "
                + replay.steps().size() + " steps" + omitted + " · click a piece to see when it was placed");
        status.setToolTipText(replay.outcome());
        String[] labels = new String[map.steps.size()];
        for (int i = 0; i < labels.length; i++) {
            Step step = map.steps.get(i);
            String name = String.valueOf(step.key());
            name = name.substring(name.lastIndexOf('/') + 1);
            if (name.length() > 22) name = "…" + name.substring(name.length() - 21);
            labels[i] = (i + 1) + "   " + step.action() + "   " + name;
        }
        timeline.setListData(labels);
        scrub.setMaximum(Math.max(0, labels.length - 1));
        select(labels.length - 1);
    }

    private void seek(Action action) {
        for (int i = 1; i <= map.steps.size(); i++) {
            int index = (map.index + i) % map.steps.size();
            if (map.steps.get(index).action() == action) {
                select(index);
                return;
            }
        }
        if (!map.steps.isEmpty()) detail.setText("No " + action + " steps in this replay.");
    }

    private void select(int index) {
        if (index < 0 || index >= map.steps.size()) return;
        timeline.setSelectedIndex(index);
        timeline.ensureIndexIsVisible(index);
    }

    private void showStep(int index) {
        if (index < 0 || index >= map.steps.size()) return;
        map.index = index;
        map.repaint();
        scrub.setValue(index);
        var step = map.steps.get(index);
        var c = step.socket();
        var b = step.bounds();
        detail.setText((index == map.steps.size() - 1 ? status.getToolTipText() + "\n" : "")
                + (index + 1) + " / " + map.steps.size() + "    " + step.action() + "   " + step.key()
                + "\n" + step.reason()
                + (c == null ? "" : "\n" + c.pool() + " → " + c.target() + "   (" + c.x() + ", " + c.y() + ", " + c.z() + ")  " + c.direction())
                + (b == null ? "" : "\nX " + b.minX() + "…" + b.maxX() + "    Y " + b.minY() + "…" + b.maxY() + "    Z " + b.minZ() + "…" + b.maxZ()));
        detail.setCaretPosition(0);
    }

    /** Keep one scale and origin throughout playback so failed attempts do not shift the drawing. */
    private static final class LayoutView extends JPanel {
        private List<Step> steps = List.of();
        private List<Integer> placed = List.of();
        private int index = -1;
        private int minX, minZ, maxX, maxZ;
        private final java.util.Map<Integer, Shape> targets = new java.util.LinkedHashMap<>();

        int pieceAt(Point point) {
            int found = -1;
            for (var entry : targets.entrySet()) if (entry.getValue().contains(point)) found = entry.getKey();
            return found;
        }

        void setSteps(List<Step> value) {
            targets.clear();
            steps = value;
            index = -1;
            minX = minZ = maxX = maxZ = 0;
            placed = java.util.stream.IntStream.range(0, steps.size())
                    .filter(i -> steps.get(i).action() == Action.PLACE).boxed().toList();
            for (var step : value) {
                Footprint b = step.bounds();
                if (b == null) continue;
                minX = Math.min(minX, b.minX());
                minZ = Math.min(minZ, b.minZ());
                maxX = Math.max(maxX, b.maxX());
                maxZ = Math.max(maxZ, b.maxZ());
            }
            repaint();
        }

        @Override protected void paintComponent(Graphics graphics) {
            super.paintComponent(graphics);
            targets.clear();
            if (index < 0) return;
            int width = maxX - minX + 1, height = maxZ - minZ + 1;
            double scale = Math.min((getWidth() - 40.0) / width, (getHeight() - 40.0) / height);
            if (scale <= 0) return;
            Graphics2D g = (Graphics2D) graphics.create();
            try {
                double x = (getWidth() - width * scale) / 2 - minX * scale;
                double z = (getHeight() - height * scale) / 2 - minZ * scale;
                g.translate(x, z);
                var translate = java.awt.geom.AffineTransform.getTranslateInstance(x, z);
                for (int i : placed) {
                    if (i >= index) break;
                    var rect = draw(g, scale, steps.get(i).bounds(), new Color(0x28877e));
                    targets.put(i, translate.createTransformedShape(rect));
                }
                var step = steps.get(index);
                if (step.bounds() != null) draw(g, scale, step.bounds(),
                        step.action() == Action.REJECT ? new Color(0xd44252) : StudioTheme.ACCENT);
                var c = step.socket();
                if (c != null) {
                    g.setColor(new Color(0xe49e1d));
                    g.fillOval((int) Math.round((c.x() + .5) * scale) - 5,
                            (int) Math.round((c.z() + .5) * scale) - 5, 10, 10);
                }
            } finally {
                g.dispose();
            }
        }

        private static Shape draw(Graphics2D g, double scale, Footprint b, Color color) {
            var rect = new java.awt.geom.Rectangle2D.Double(b.minX() * scale, b.minZ() * scale,
                    (b.maxX() - b.minX() + 1) * scale, (b.maxZ() - b.minZ() + 1) * scale);
            g.setColor(new Color(color.getRGB() & 0xffffff | 0x80000000, true));
            g.fill(rect);
            g.setColor(color);
            g.draw(rect);
            return rect;
        }
    }
}
