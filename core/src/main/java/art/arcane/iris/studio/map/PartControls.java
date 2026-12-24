package art.arcane.iris.studio.map;

import art.arcane.iris.generation.procedural.part.*;
import com.google.gson.*;

import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.function.DoubleConsumer;

/** Controls edit only touched properties. Missing defaults stay absent from exported JSON. */
final class PartControls extends JPanel {
    private final Runnable changed;

    PartControls(RecipeDraft draft, RecipeDraft.Part part, Runnable changed) {
        super(new GridBagLayout());
        this.changed = changed;
        JsonObject data = part.data;
        JsonObject shape = data.get(part.kind) instanceof JsonObject settings ? settings : new JsonObject();
        var roles = new ArrayList<String>();
        roles.add("Inherit");
        for (var value : draft.json.getAsJsonArray("materials")) {
            var role = value.getAsJsonObject().get("role");
            roles.add(role == null ? "main" : role.getAsString());
        }
        choice(data, "role", roles.toArray());
        if (!part.kind.equals("branches")) {
            if (part.parent != null && part.index >= 0) scalar(data, "at", 1, 0, 1, .05);
            for (String axis : new String[]{"x", "y", "z"})
                scalar(data, "offset." + axis, 0, -128, 128, 1);
        }
        switch (part.kind) {
            case "stem" -> {
                scalar(shape, "length", 8, 0, 256, 1);
                scalar(shape, "radius", .5, 0, 16, .1);
                curve(shape, "taper");
                for (String field : new String[]{"lean", "bend", "sway", "droop"})
                    scalar(shape, field, 0, -90, 90, .25);
                if (shape.has("pitch")) scalar(shape, "pitch", 0, -90, 90, 1);
                choice(shape, "section", PartSection.values());
            }
            case "blob" -> {
                scalar(shape, "radius", 2, 0, 32, .25);
                for (String field : new String[]{"height", "depth"}) {
                    if (shape.has(field)) scalar(shape, field, 2, 0, 32, .25);
                    else enable(shape, field, "Use custom " + field, new JsonPrimitive(2));
                }
                scalar(shape, "shell", 0, 0, 32, .25);
                curve(shape, "profile");
                choice(shape, "section", PartSection.values());
            }
            case "branches" -> {
                if (shape.has("chance")) scalar(shape, "chance", 1, 0, 1, .05);
                else scalar(shape, "count", 4, 0, 128, 1);
                scalar(shape, "along.from", 0, 0, 1, .05);
                scalar(shape, "along.to", 1, 0, 1, .05);
                scalar(shape, "pitch", 0, -90, 90, 1);
                choice(shape, "azimuth", BranchAzimuth.values());
                scalar(shape, "azimuthOffset", 0, -360, 360, 5);
                scalar(shape, "depth", 1, 1, 6, 1);
            }
            case "cluster" -> {
                scalar(shape, "count", 5, 0, 128, 1);
                scalar(shape, "radius", 2, 0, 64, .25);
                scalar(shape, "tilt", 0, -180, 180, 1);
                choice(shape, "layout", ClusterLayout.values());
            }
            case "colony" -> {
                scalar(shape, "radius", 6, 1, 96, .5);
                scalar(shape, "height", 8, 1, 128, .5);
                choice(shape, "crown", ColonyCrown.values());
                scalar(shape, "trunk", 4, 0, 128, 1);
                scalar(shape, "trunkRadius", .5, 0, 16, .1);
                scalar(shape, "points", 80, 1, 2000, 10);
                scalar(shape, "spacing", 2, 1, 16, .25);
                scalar(shape, "droop", 0, -4, 4, .1);
                scalar(shape, "gnarl", .15, 0, 1, .05);
            }
            case "field" -> {
                scalar(shape, "radius", 6, .5, 96, .5);
                scalar(shape, "height", 8, -128, 128, 1);
                scalar(shape, "erosion", .4, 0, 1, .05);
                scalar(shape, "scale", 5, 1, 32, .5);
                for (String field : new String[]{"ledges", "holes", "undercut"}) scalar(shape, field, 0, 0, 1, .05);
                scalar(shape, "facets", 0, 0, 24, 1);
                scalar(shape, "cracks", 0, 0, 12, 1);
                curve(shape, "profile");
            }
        }
        if (part.kind.equals("stem") || part.kind.equals("blob")) {
            choice(data, "mode", PartMode.values());
            scalar(data, "density", 1, 0, 1, .05);
            scalar(shape, "roughness", 0, 0, 1, .05);
            scalar(shape, "jitter", 0, 0, 1, .05);
        }
    }

    private void field(String key, Component value) {
        var c = new GridBagConstraints();
        c.gridy = getComponentCount() / 2;
        c.insets = new Insets(3, 4, 3, 4);
        c.anchor = GridBagConstraints.WEST;
        add(new JLabel(key.replace('.', ' ')), c);
        c.weightx = 1;
        c.fill = GridBagConstraints.HORIZONTAL;
        add(value, c);
    }

    private void choice(JsonObject parent, String key, Object[] options) {
        var combo = new JComboBox<>(java.util.Arrays.stream(options).map(Object::toString).toArray(String[]::new));
        if (parent.has(key)) combo.setSelectedItem(parent.get(key).getAsString());
        combo.addActionListener(e -> {
            if (key.equals("role") && combo.getSelectedIndex() == 0) parent.remove(key);
            else parent.addProperty(key, (String) combo.getSelectedItem());
            changed.run();
        });
        field(key, combo);
    }

    private void enable(JsonObject parent, String key, String text, JsonElement initial) {
        JButton button = new JButton(text);
        button.addActionListener(e -> {
            parent.add(key, initial);
            changed.run();
            button.setEnabled(false);
            button.setText("Added");
            firePropertyChange("refreshControls", false, true);
        });
        field(key, button);
    }

    private void curve(JsonObject parent, String key) {
        if (parent.has(key)) scalar(parent, key, 1, 0, 3, .05);
        else enable(parent, key, "Add curve", JsonParser.parseString("[[0,1],[0.5,0.8],[1,0.2]]"));
    }

    private void scalar(JsonObject parent, String path, double fallback, double min, double max, double step) {
        int dot = path.indexOf('.');
        String group = dot < 0 ? null : path.substring(0, dot);
        String key = path.substring(dot + 1);
        JsonObject owner = group == null ? parent : parent.has(group) ? parent.getAsJsonObject(group) : new JsonObject();
        JsonElement item = owner.get(key);
        if (item == null || item.isJsonPrimitive()) {
            field(path, spinner(item == null ? fallback : item.getAsDouble(), min, max, step, value -> {
                if (group != null && !parent.has(group)) parent.add(group, owner);
                (group == null ? parent : parent.getAsJsonObject(group)).addProperty(key, value);
            }));
        } else if (item.isJsonArray()) {
            var array = item.getAsJsonArray();
            if (array.size() == 2 && array.get(0).isJsonPrimitive()) {
                JPanel range = new JPanel(new GridLayout(1, 2, 3, 0));
                for (int i = 0; i < 2; i++) {
                    int index = i;
                    range.add(spinner(array.get(i).getAsDouble(), min, max, step, v -> array.set(index, new JsonPrimitive(v))));
                }
                field(path, range);
            } else field(path, new Curve(array, min, max, changed));
        } else {
            var object = item.getAsJsonObject();
            for (var entry : object.entrySet()) {
                var v = entry.getValue();
                if (v.isJsonPrimitive() && v.getAsJsonPrimitive().isNumber()) {
                    field(path + " " + entry.getKey(), spinner(v.getAsDouble(), min, max, step,
                            x -> object.addProperty(entry.getKey(), x)));
                }
            }
        }
    }

    private JSpinner spinner(double value, double min, double max, double step, DoubleConsumer set) {
        var spin = new JSpinner(new SpinnerNumberModel(value, Math.min(min, value), Math.max(max, value), step));
        ((JSpinner.DefaultEditor) spin.getEditor()).getTextField().setColumns(4);
        spin.addChangeListener(e -> {
            set.accept(((Number) spin.getValue()).doubleValue());
            changed.run();
        });
        return spin;
    }

    private static final class Curve extends JPanel {
        private final JsonArray points;
        private final double low, high;
        private int active = -1;

        Curve(JsonArray points, double min, double max, Runnable changed) {
            this.points = points;
            double bottom = 0, top = 1;
            for (var p : points) {
                double v = p.getAsJsonArray().get(1).getAsDouble();
                bottom = Math.min(bottom, v);
                top = Math.max(top, v);
            }
            low = Math.min(bottom, Math.max(min, bottom - .5));
            high = Math.max(top, Math.min(max, top * 1.3));
            setPreferredSize(StudioTheme.scaledSize(144, 100));
            setToolTipText("Drag a point to change position and value");
            var drag = new MouseAdapter() {
                @Override public void mousePressed(MouseEvent e) {
                    for (int i = 0; i < points.size(); i++) {
                        if (e.getPoint().distance(position(i)) < 10) {
                            active = i;
                            break;
                        }
                    }
                }
                @Override public void mouseReleased(MouseEvent e) { active = -1; }
                @Override public void mouseDragged(MouseEvent e) {
                    if (active < 0) return;
                    var pair = points.get(active).getAsJsonArray();
                    double t = (e.getX() - 7.0) / (getWidth() - 14);
                    double value = high - (e.getY() - 7.0) * (high - low) / (getHeight() - 14);
                    if (active > 0 && active + 1 < points.size()) {
                        double left = at(active - 1, 0) + .01, right = at(active + 1, 0) - .01;
                        if (left <= right) pair.set(0, new JsonPrimitive(Math.clamp(round(t), left, right)));
                    }
                    pair.set(1, new JsonPrimitive(Math.clamp(round(value), low, high)));
                    setToolTipText(pair.toString());
                    repaint();
                    changed.run();
                }
            };
            addMouseListener(drag);
            addMouseMotionListener(drag);
        }

        private static double round(double value) { return Math.round(value * 100) / 100.0; }
        private double at(int i, int j) { return points.get(i).getAsJsonArray().get(j).getAsDouble(); }
        private Point position(int i) {
            return new Point(7 + (int) (at(i, 0) * (getWidth() - 14)),
                    7 + (int) ((high - at(i, 1)) / (high - low) * (getHeight() - 14)));
        }
        @Override protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            g.setColor(StudioTheme.ACCENT);
            for (int i = 0; i < points.size(); i++) {
                Point p = position(i);
                if (i > 0) {
                    Point last = position(i - 1);
                    g.drawLine(last.x, last.y, p.x, p.y);
                }
                g.fillOval(p.x - 4, p.y - 4, 9, 9);
            }
        }
    }
}
