package art.arcane.iris.studio.map;

import art.arcane.iris.generation.mantle.CavePreview;
import art.arcane.iris.generation.mantle.CavePreview.Cell;
import art.arcane.iris.generation.runtime.Engine;

import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

import static art.arcane.iris.generation.mantle.CavePreview.SIZE;

final class CaveInspector extends StudioInspector {
    private final Supplier<Point> location;
    private final JComboBox<String> design = new JComboBox<>();
    private final JComboBox<String> view = new JComboBox<>(new String[]{"Across X · Y up", "Across Z · Y up", "From above", "3D cutaway"});
    private final JComboBox<String> color = new JComboBox<>(new String[]{"Geometry", "Biome", "Density", "Compare loaded"});
    private final JTextField x = new JTextField(7), y = new JTextField("-32", 5), z = new JTextField(7);
    private final JTextField offset = new JTextField("0", 5);
    private final JSlider slice = new JSlider(0, SIZE-1, SIZE/2);
    private final JLabel position = new JLabel();
    private final JLabel legend = new JLabel();
    private final Picture picture = new Picture();
    private CavePreview sample;
    private int rotation;
    private boolean updating;

    CaveInspector(Supplier<Engine> engine, Supplier<Point> location) {
        super(engine);
        this.location = location;
        useLocation();
        design.setPreferredSize(new Dimension(380, 28));
        var top = new JPanel(new GridLayout(0,1));
        top.add(row(design, new JLabel("Shape seed offset"), offset,
                StudioToolbar.button("Use map point", "Use the selected block or map center", () -> { useLocation(); load(); }),
                StudioToolbar.button("Sample", "Rebuild the 64 block cube", this::load)));
        top.add(row(new JLabel("X"), x, new JLabel("Y"), y, new JLabel("Z"), z, view, color, slice, position,
                StudioToolbar.button("Turn", "Rotate the cutaway", () -> { rotation = (rotation+1)%4; redraw(); })));
        top.add(row(legend));
        add(top, BorderLayout.NORTH);
        add(picture);
        picture.setToolTipText("");
        design.addActionListener(e -> { if (!updating) load(); });
        for (var field : List.of(x,y,z,offset)) field.addActionListener(e -> load());
        view.addActionListener(e -> redraw());
        color.addActionListener(e -> redraw());
        slice.addChangeListener(e -> redraw());
    }

    private void useLocation() {
        Point p = location.get();
        x.setText(String.valueOf(p.x));
        z.setText(String.valueOf(p.y));
    }

    @Override void refresh() {
        String previous = (String) design.getSelectedItem();
        compute("Reading cave designs…", () -> {
            var e = engine.get();
            var data = e.getData();
            var keys = new ArrayList<String>();
            keys.add(CavePreview.COMBINED);
            for (String key : data.getCaveLoader().getPossibleKeys()) keys.add("caves/" + key);
            var dimension = e.getDimension();
            if (dimension.getCaveProfile().isEnabled() && dimension.getCaveBindings().noise() == null)
                keys.add("dimensions/" + dimension.getLoadKey());
            for (var region : dimension.getAllRegions(e)) {
                if (region.getCaveProfile().isEnabled() && region.getCaveBindings().noise() == null)
                    keys.add("regions/" + region.getLoadKey());
            }
            for (var biome : dimension.getReachableBiomes(e)) {
                if (biome.getCaveProfile().isEnabled() && biome.getCaveBindings().noise() == null)
                    keys.add("biomes/" + biome.getLoadKey());
            }
            keys.subList(1, keys.size()).sort(null);
            return keys;
        }, keys -> {
            updating = true;
            design.setModel(new DefaultComboBoxModel<>(keys.toArray(String[]::new)));
            if (keys.contains(previous)) design.setSelectedItem(previous);
            updating = false;
            load();
        });
    }

    private void load() {
        String key = (String) design.getSelectedItem();
        if (key == null) return;
        try {
            int wx = coordinate(x), wy = coordinate(y), wz = coordinate(z);
            long delta = Long.parseLong(offset.getText().trim());
            long start = System.nanoTime();
            sample = null;
            picture.repaint();
            compute("Sampling " + key + "…", () -> CavePreview.sample(engine.get(), wx, wy, wz, key, delta), result -> {
                sample = result;
                if (!result.hasDensity() && color.getSelectedIndex() == 2) color.setSelectedIndex(0);
                status.setText(key + "  ·  seed " + sample.seed() + "  ·  " + (System.nanoTime()-start)/1_000_000
                        + " ms  ·  " + (result.hasDensity() ? "Raw profile density available" : "Carving before decoration"));
                redraw();
            });
        } catch (NumberFormatException invalid) {
            status.setText("Enter integer coordinates within the world border and a whole seed offset.");
        }
    }

    private static int coordinate(JTextField field) {
        int v = Integer.parseInt(field.getText().trim());
        if (Math.abs((long)v) > 30_000_000L) throw new NumberFormatException();
        return v;
    }

    private void redraw() {
        if (sample == null) return;
        legend.setText(switch (color.getSelectedIndex()) {
            case 1 -> "Each underground biome has a color. Hover a slice for the key.";
            case 2 -> "Raw density before thresholds and surface limits · blue low, red high";
            case 3 -> "Gray · unavailable     Mint · shared opening     Gold · preview only     Pink · loaded only";
            default -> "Mint · opening     Gold · pillar     Blue · water     Purple · palette fluid     Orange · lava     Pink · rejected pocket";
        });
        int i = slice.getValue();
        position.setText(switch (view.getSelectedIndex()) {
            case 0 -> "Z " + (sample.z0()+i);
            case 1 -> "X " + (sample.x0()+i);
            default -> "Y " + (sample.y0()+i);
        });
        picture.repaint();
    }

    private static final Color ROCK = new Color(0x192739);
    private static final Color[] COLORS = {ROCK, new Color(0x83ebcf), new Color(0xefb669), new Color(0x489bff),
            new Color(0xff6935), new Color(0xc690ff), new Color(0xff81ac)};

    private final class Picture extends JPanel {
        private Color at(int x, int y, int z) {
            if (color.getSelectedIndex() == 3) return switch (sample.comparison(x,y,z)) {
                case UNAVAILABLE -> Color.GRAY;
                case PREVIEW_ONLY -> COLORS[Cell.PILLAR.ordinal()];
                case LOADED_ONLY -> COLORS[Cell.REJECTED.ordinal()];
                case SAME -> sample.cell(x,y,z) == Cell.ROCK || sample.cell(x,y,z) == Cell.PILLAR
                        ? ROCK : COLORS[Cell.OPEN.ordinal()];
            };
            if (color.getSelectedIndex() == 2 && sample.hasDensity()) {
                float f = Math.clamp(.5f + sample.density(x,y,z), 0f, 1f);
                return new Color(f, .3f, 1f-f);
            }
            String key = sample.biome(x,y,z);
            if (color.getSelectedIndex() == 1 && key != null && !key.isEmpty()) {
                return Color.getHSBColor((key.hashCode() & 0xffff)/65536f, .54f, .93f);
            }
            return COLORS[sample.cell(x,y,z).ordinal()];
        }

        private int side() { return Math.min(getWidth(),getHeight()); }
        private int left() { return (getWidth()-side())/2; }

        @Override protected void paintComponent(Graphics graphics) {
            super.paintComponent(graphics);
            if (sample == null) return;
            Graphics2D g = (Graphics2D) graphics.create();
            try {
                int mode = view.getSelectedIndex();
                if (color.getSelectedIndex() == 2 && !sample.hasDensity()) {
                    g.drawString("Choose a noise profile to see its density field.", 20, 30);
                } else if (mode == 3) {
                    cutaway(g);
                } else {
                    int n = side(), i = slice.getValue();
                    for (int u = 0; u < SIZE; u++) for (int v = 0; v < SIZE; v++) {
                        g.setColor(at(mode == 1 ? i : u, mode == 2 ? i : SIZE-1-v, mode == 0 ? i : mode == 1 ? u : v));
                        g.fillRect(left()+u*n/SIZE, v*n/SIZE, n/SIZE+1, n/SIZE+1);
                    }
                }
            } finally { g.dispose(); }
        }

        @Override public String getToolTipText(MouseEvent e) {
            int mode = view.getSelectedIndex(), n = side();
            if (sample == null || mode == 3 || n == 0 || e.getX() < left()) return null;
            int u = (e.getX()-left())*SIZE/n, v = e.getY()*SIZE/n, i = slice.getValue();
            if (u >= SIZE || v >= SIZE) return null;
            int x = mode == 1 ? i : u, y = mode == 2 ? i : SIZE-1-v, z = mode == 0 ? i : mode == 1 ? u : v;
            String biome = sample.biome(x,y,z);
            return (sample.x0()+x) + " " + (sample.y0()+y) + " " + (sample.z0()+z) + " · " + sample.cell(x,y,z)
                    + (color.getSelectedIndex() == 3 ? " · " + sample.comparison(x,y,z) : "")
                    + (biome == null ? "" : " · " + biome) + (sample.hasDensity() ? " · density " + sample.density(x,y,z) : "");
        }

        private boolean visible(int a, int h, int b) {
            if (a >= SIZE || b >= SIZE) return false;
            int x = switch(rotation) {case 0 -> a; case 1 -> b; case 2 -> SIZE-1-a; default -> SIZE-1-b;};
            int z = switch(rotation) {case 0 -> b; case 1 -> SIZE-1-a; case 2 -> SIZE-1-b; default -> a;};
            return sample.cell(x,h,z) != Cell.ROCK || (color.getSelectedIndex() == 3
                    && sample.comparison(x,h,z) == CavePreview.Comparison.LOADED_ONLY);
        }

        private void cutaway(Graphics2D g) {
            g.setColor(ROCK);
            g.fillRect(0,0,getWidth(),getHeight());
            double scale = Math.min(getWidth()/136d,getHeight()/136d);
            g.translate(getWidth()/2d, getHeight()/2d);
            g.scale(scale/2,scale/2);
            int[] px = {0,2,0,-2}, py = {-1,0,1,0};
            int[] lx = {-2,0,0,-2}, ly = {0,1,3,2}, rx = {0,2,2,0}, ry = {1,0,2,3};
            int cut = slice.getValue();
            for (int h = 0; h <= cut; h++) for (int a = 0; a < SIZE; a++) for (int b = 0; b < SIZE; b++) {
                int x = switch(rotation) {case 0 -> a; case 1 -> b; case 2 -> SIZE-1-a; default -> SIZE-1-b;};
                int z = switch(rotation) {case 0 -> b; case 1 -> SIZE-1-a; case 2 -> SIZE-1-b; default -> a;};
                if (!visible(a,h,b)) continue;
                boolean left = !visible(a,h,b+1), right = !visible(a+1,h,b);
                boolean top = h == cut || !visible(a,h+1,b);
                if (!left && !right && !top) continue;
                int dx = (a-b)*2, dy = a+b-2*h+cut-SIZE;
                Color base = at(x,h,z);
                g.translate(dx,dy);
                if (left) { g.setColor(base.darker()); g.fillPolygon(lx,ly,4); }
                if (right) { g.setColor(base.darker().darker()); g.fillPolygon(rx,ry,4); }
                if (top) { g.setColor(base); g.fillPolygon(px,py,4); }
                g.translate(-dx,-dy);
            }
        }
    }
}
