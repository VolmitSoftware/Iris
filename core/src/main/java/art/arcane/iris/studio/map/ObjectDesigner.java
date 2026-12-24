package art.arcane.iris.studio.map;

import art.arcane.iris.generation.procedural.part.PartOutline;
import art.arcane.iris.generation.procedural.part.PartTrace;
import art.arcane.iris.generation.procedural.part.ResolvedProceduralObject;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.pack.loading.IrisData;
import com.google.gson.JsonObject;

import javax.swing.*;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeModel;
import javax.swing.tree.TreePath;
import java.awt.*;
import java.awt.datatransfer.StringSelection;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.IOException;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Supplier;

final class ObjectDesigner extends StudioInspector {
    private final JComboBox<String> recipes = new JComboBox<>();
    private final JTextField seed = new JTextField(12);
    private final JSpinner variant = new JSpinner();
    private final JTree tree = new JTree();
    private final Map<String, DefaultMutableTreeNode> nodes = new LinkedHashMap<>();
    private final JPanel properties = new JPanel(new BorderLayout());
    private final JCheckBox isolate = new JCheckBox("Only this subtree");
    private final OrbitViewport viewport = new OrbitViewport("Iris Object Designer", "Choose a recipe");
    private final JButton export = new JButton("Export JSON…");
    private final JButton copy = new JButton("Copy JSON");
    private final JButton reset = new JButton("Reload");
    private final Timer delay = new Timer(175, e -> preview());
    private final JLabel hint = new JLabel("Click a block to select its part", SwingConstants.CENTER);
    private RecipeDraft draft;
    private String key;
    private Preview shown;
    private boolean updating, dirty;

    ObjectDesigner(Supplier<Engine> engine) {
        super(engine);
        delay.setRepeats(false);
        recipes.setPreferredSize(StudioTheme.scaledSize(275, 28));
        recipes.addActionListener(e -> {
            if (updating) return;
            if (discard()) load();
            else {
                updating = true;
                recipes.setSelectedItem(key);
                updating = false;
            }
        });
        variant.addChangeListener(e -> { if (!updating) schedule(); });
        seed.setToolTipText("Press Enter to apply a preview seed");
        seed.addActionListener(e -> schedule());
        var fit = new JButton("Fit");
        fit.addActionListener(e -> viewport.resetCamera());
        reset.addActionListener(e -> { if (discard()) refresh(); });
        copy.addActionListener(e -> {
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(draft.output()), null);
            status.setText("Recipe copied · preview seed and variant stay in Studio");
        });
        export.addActionListener(e -> export());
        add(row(new JLabel("Recipe"), recipes, new JLabel("Preview seed"), seed, new JLabel("#"), variant,
                fit, reset, copy, export), BorderLayout.NORTH);
        tree.getSelectionModel().setSelectionMode(javax.swing.tree.TreeSelectionModel.SINGLE_TREE_SELECTION);
        tree.setRootVisible(false);
        tree.setShowsRootHandles(true);
        tree.setModel(null);
        tree.addTreeSelectionListener(e -> {
            if (!updating) {
                controls();
                if (isolate.isSelected()) schedule();
            }
        });
        var add = new JButton("Add");
        var move = new JButton("Move");
        var remove = new JButton("Remove");
        add.addActionListener(e -> insert());
        move.addActionListener(e -> move());
        remove.addActionListener(e -> remove());
        var left = new JPanel(new BorderLayout());
        left.add(row(add, move, remove), BorderLayout.NORTH);
        left.add(new JScrollPane(tree));
        left.add(isolate, BorderLayout.SOUTH);
        isolate.addActionListener(e -> schedule());
        var center = new JPanel(new BorderLayout());
        center.add(viewport);
        center.add(hint, BorderLayout.SOUTH);
        viewport.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) {
                if (shown == null || !SwingUtilities.isLeftMouseButton(e)) return;
                var hit = viewport.pickObject(e.getX(), e.getY());
                if (hit == null) return;
                int id = shown.trace().partAt(hit.x(), hit.y(), hit.z());
                if (id != PartOutline.NO_PART) select(shown.outline().pathOf(id));
                else hint.setText("Decoration · choose its supporting part in the tree");
            }
        });
        var right = new JScrollPane(properties);
        right.getVerticalScrollBar().setUnitIncrement(18);
        var content = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, center, right);
        content.setResizeWeight(1);
        content.setDividerLocation(StudioTheme.scale(470));
        var split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, left, content);
        split.setDividerLocation(StudioTheme.scale(245));
        add(split);
        ready(false);
    }

    private boolean discard() {
        if (dirty && JOptionPane.showConfirmDialog(this, "Discard the draft for " + key + "?",
                "Object designer", JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION) return false;
        dirty = false;
        return true;
    }

    @Override void refresh() {
        if (dirty) {
            schedule();
            hint.setText("Draft kept · Reload reads the current pack");
            return;
        }
        delay.stop();
        ready(false);
        compute("Reading recipes…", () -> Arrays.stream(engine.get().getData().getProceduralObjectLoader()
                .getPossibleKeys()).sorted().toArray(String[]::new), keys -> {
            updating = true;
            recipes.setModel(new DefaultComboBoxModel<>(keys));
            if (Arrays.asList(keys).contains(key)) recipes.setSelectedItem(key);
            updating = false;
            load();
        });
    }

    private void load() {
        delay.stop();
        cancel();
        updating = true;
        key = (String) recipes.getSelectedItem();
        draft = null;
        shown = null;
        nodes.clear();
        tree.setModel(null);
        properties.removeAll();
        properties.revalidate();
        properties.repaint();
        updating = false;
        ready(false);
        viewport.showMessage("Choose a recipe");
        if (key == null) {
            status.setText("This pack has no named procedural objects.");
            return;
        }
        String path = key;
        compute("Reading " + path + "…", () -> {
            var e = engine.get();
            try (var lease = e.acquireGenerationLease("studio_recipe")) {
                var data = e.getData();
                var recipe = RecipeDraft.read(data.getDataFolder().toPath(), path);
                var definition = RecipeDraft.validate(recipe.json, data.getGson());
                return new Loaded(recipe, definition.seed(), definition.variants());
            }
        }, result -> {
            updating = true;
            draft = result.draft();
            seed.setText(Long.toString(result.seed()));
            variant.setModel(new SpinnerNumberModel(0, 0, result.count() - 1, 1));
            updating = false;
            rebuild(draft.parts.getFirst().data);
        });
    }

    private void rebuild(JsonObject focus) {
        updating = true;
        var root = new DefaultMutableTreeNode();
        nodes.clear();
        for (var part : draft.parts) {
            var node = new DefaultMutableTreeNode(part);
            nodes.put(part.path, node);
            (part.parent == null ? root : nodes.get(part.parent.path)).add(node);
        }
        tree.setModel(new DefaultTreeModel(root));
        for (int i = 0; i < tree.getRowCount(); i++) tree.expandRow(i);
        select(draft.parts.stream().filter(p -> p.data == focus).findFirst().orElse(draft.parts.getFirst()).path);
        updating = false;
        controls();
        schedule();
    }

    private void select(String path) {
        var node = nodes.get(path);
        if (node == null) return;
        var target = new TreePath(node.getPath());
        tree.setSelectionPath(target);
        tree.scrollPathToVisible(target);
    }

    private RecipeDraft.Part selected() {
        var node = (DefaultMutableTreeNode) tree.getLastSelectedPathComponent();
        return node == null ? null : (RecipeDraft.Part) node.getUserObject();
    }

    private void controls() {
        properties.removeAll();
        var part = selected();
        if (part != null) {
            var fields = new PartControls(draft, part, () -> {
                dirty = true;
                ((DefaultTreeModel) tree.getModel()).nodeChanged(nodes.get(part.path));
                schedule();
            });
            fields.addPropertyChangeListener("refreshControls", e -> controls());
            properties.add(fields, BorderLayout.NORTH);
            hint.setText(part.path);
            hint.setToolTipText(part.path);
        }
        properties.revalidate();
        properties.repaint();
    }

    private void insert() {
        if (draft == null) return;
        var options = new JComboBox<>(RecipeDraft.NEW_SHAPES.toArray(String[]::new));
        var root = new JCheckBox("Add as a root", selected() == null);
        if (JOptionPane.showConfirmDialog(this, row(options, root), "Add part",
                JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION) return;
        JsonObject data = RecipeDraft.newPart((String) options.getSelectedItem());
        draft.append(root.isSelected() ? null : selected(), data);
        dirty = true;
        rebuild(data);
    }

    private void remove() {
        var part = selected();
        if (part == null) return;
        if (part.index < 0 || part.parent == null && draft.json.getAsJsonArray("parts").size() == 1) {
            status.setText("Keep at least one root and one copy per group. Remove the group to remove its copy.");
            return;
        }
        if (JOptionPane.showConfirmDialog(this, "Remove " + part.path + " and its children?",
                "Remove part", JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION) return;
        draft.remove(part);
        dirty = true;
        rebuild(part.parent == null ? null : part.parent.data);
    }

    private void move() {
        var part = selected();
        if (part == null) return;
        if (part.index < 0) {
            status.setText("Select the group to move its copies together.");
            return;
        }
        var parents = new LinkedHashMap<String, RecipeDraft.Part>();
        if (part.parent != null) parents.put("Root", null);
        for (var other : draft.parts) if (other != part.parent && !part.contains(other))
            parents.put(other.path + " · " + other, other);
        if (parents.isEmpty()) {
            status.setText("Add another part first.");
            return;
        }
        var target = JOptionPane.showInputDialog(this, "Attach to", "Move subtree", JOptionPane.PLAIN_MESSAGE,
                null, parents.keySet().toArray(), parents.keySet().iterator().next());
        if (target == null) return;
        draft.move(part, parents.get(target));
        dirty = true;
        rebuild(part.data);
    }

    private void ready(boolean ready) {
        copy.setEnabled(ready);
        export.setEnabled(ready);
    }

    private void schedule() {
        if (draft == null) return;
        cancel();
        ready(false);
        shown = null;
        status.setText("Preparing preview…");
        delay.restart();
    }

    private void preview() {
        var snapshot = draft.json.deepCopy();
        var value = seed.getText().trim();
        int index = (int) variant.getValue();
        String path = key;
        String focus = isolate.isSelected() && selected() != null ? selected().path : null;
        compute("Baking variant #" + index + "…", () -> {
            long number = Long.parseLong(value);
            var atlas = BlockTextures.shared().get();
            var e = engine.get();
            try (var lease = e.acquireGenerationLease("studio_designer")) {
                return render(e.getData(), path, snapshot, number, index, focus, atlas);
            }
        }, result -> {
            shown = result;
            if (result.mesh().isEmpty()) viewport.showMessage("No visible blocks in this selection");
            else viewport.replaceScene(result.mesh());
            ready(true);
            status.setText((dirty ? "Draft · " : "") + "Seed " + value + " · #" + index + " · "
                    + result.blocks() + " blocks shown · click a block to select its part");
        });
    }

    private static Preview render(IrisData data, String key, JsonObject snapshot, long seed,
                                  int index, String focus, BlockTextures atlas) {
        snapshot.addProperty("seed", seed);
        var definition = RecipeDraft.validate(snapshot, data.getGson());
        var recipe = new ResolvedProceduralObject(key, definition, data);
        var object = recipe.previewVariant(index).orElseThrow(() -> new IllegalArgumentException("Empty variant"));
        var blocks = ObjectExplorer.visibleBlocks(object);
        var trace = recipe.trace(object);
        var bounds = ObjectMesh.Bounds.of(blocks.keySet());
        if (focus != null) blocks.keySet().removeIf(pos -> {
            int id = trace.partAt(pos.getBlockX(), pos.getBlockY(), pos.getBlockZ());
            if (id == PartOutline.NO_PART) return true;
            String path = recipe.outline().pathOf(id);
            return !path.equals(focus) && !path.startsWith(focus + ".");
        });
        if ((long) bounds.sizeX() * bounds.sizeY() * bounds.sizeZ() > 16_000_000)
            throw new IllegalArgumentException("Parts too far apart for the 3D preview");
        var colors = atlas.biomeColors().vanilla("minecraft:plains");
        var models = new HashMap<String, BlockModel>();
        var mesh = ObjectMesh.build(blocks, block -> models.computeIfAbsent(block.key(), k ->
                atlas.model(block).map(m -> m.withTextures(t -> t.biomeTint() == null ? t
                        : t.tinted(colors.colorAt(t.biomeTint(), 0, 0)))).orElse(BlockModel.EMPTY)), bounds, b -> false);
        return new Preview(mesh, recipe.outline(), trace, blocks.size());
    }

    private void export() {
        var chooser = new JFileChooser();
        chooser.setSelectedFile(new java.io.File(key.substring(key.lastIndexOf('/') + 1) + "-draft.json"));
        if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) return;
        var file = chooser.getSelectedFile().toPath();
        if (!file.toString().endsWith(".json")) file = file.resolveSibling(file.getFileName() + ".json");
        try {
            draft.export(file);
            status.setText("Saved a copy to " + file);
        } catch (java.nio.file.FileAlreadyExistsException exists) {
            status.setText("Choose a new file name. The existing file is unchanged.");
        } catch (IOException ex) {
            status.setText("Could not export · " + ex.getMessage());
        }
    }

    @Override void close() {
        delay.stop();
        viewport.close();
        super.close();
    }

    private record Loaded(RecipeDraft draft, long seed, int count) {}
    private record Preview(ObjectMesh mesh, PartOutline outline, PartTrace trace, int blocks) {}
}
