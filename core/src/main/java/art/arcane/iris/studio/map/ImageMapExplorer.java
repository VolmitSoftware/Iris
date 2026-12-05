package art.arcane.iris.studio.map;

import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.localization.DesktopUiMessages;
import art.arcane.iris.localization.IrisLanguage;
import art.arcane.iris.studio.workspace.ImageMapStudioExporter;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.image.IrisImageMap;
import art.arcane.iris.generation.image.IrisImageMapAlpha;
import art.arcane.iris.generation.image.IrisImageMapApplication;
import art.arcane.iris.generation.image.IrisImageMapBinding;
import art.arcane.iris.generation.image.IrisImageMapMask;
import art.arcane.iris.generation.image.IrisImageMapMaskOperation;
import art.arcane.iris.generation.image.IrisImageMapOrigin;
import art.arcane.iris.generation.image.IrisImageMapOutOfBounds;
import art.arcane.iris.generation.image.IrisImageMapRotation;
import art.arcane.iris.generation.image.IrisImageMapSampling;
import art.arcane.iris.generation.image.IrisImageMapType;
import art.arcane.iris.generation.image.IrisImageMapUnknownColor;
import art.arcane.iris.world.IrisWorldBoundary;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.volmlib.util.collection.KMap;
import art.arcane.volmlib.util.localization.TextKey;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.DefaultComboBoxModel;
import javax.swing.DefaultCellEditor;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JFileChooser;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.SwingWorker;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.table.DefaultTableModel;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.GridLayout;
import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.function.DoubleBinaryOperator;

/**
 * The map window's Image maps view: turns a PNG into terrain height, biomes or a mask, previews it on the world and
 * exports it into the pack.
 */
final class ImageMapExplorer {
    private static final int EDITOR_WIDTH = 470;
    private static final int OVERLAY_COLUMNS = 2;
    private static final int TABLE_ROW_HEIGHT = 23;
    private static final String STATUS_SEPARATOR = " · ";

    private final Engine engine;
    private final File packFolder;
    private final String dimensionKey;
    private final ImageMapStudioPreviewPanel previewPanel = new ImageMapStudioPreviewPanel();
    private final StudioStatusBar statusBar = new StudioStatusBar();
    private final List<JComponent> controls = new ArrayList<>();
    private final JSplitPane view;
    private final JComboBox<String> presetPicker = new JComboBox<>();
    private final JTextField bindingKeyField = ImageMapWidgets.field("image-map");
    private final JTextField mapKeyField = ImageMapWidgets.field("image-map");
    private final JTextField imageKeyField = ImageMapWidgets.field("image-map");
    private final JComboBox<IrisImageMapType> typePicker = ImageMapWidgets.combo(IrisImageMapType.values());
    private final JComboBox<IrisImageMapApplication> applicationPicker = ImageMapWidgets.combo(IrisImageMapApplication.values());
    private final JTextField blocksPerPixelField = ImageMapWidgets.field("1");
    private final JTextField originXField = ImageMapWidgets.field("0");
    private final JTextField originZField = ImageMapWidgets.field("0");
    private final JTextField sourceOriginXField = ImageMapWidgets.field("0");
    private final JTextField sourceOriginZField = ImageMapWidgets.field("0");
    private final JComboBox<IrisImageMapRotation> rotationPicker = ImageMapWidgets.combo(IrisImageMapRotation.values());
    private final JCheckBox mirrorXCheck = ImageMapWidgets.check();
    private final JCheckBox mirrorZCheck = ImageMapWidgets.check();
    private final JComboBox<IrisImageMapSampling> samplingPicker = ImageMapWidgets.combo(IrisImageMapSampling.values());
    private final JComboBox<IrisImageMapOutOfBounds> outOfBoundsPicker = ImageMapWidgets.combo(IrisImageMapOutOfBounds.values());
    private final JTextField fallbackValueField = ImageMapWidgets.field("0");
    private final JTextField fallbackTargetField = ImageMapWidgets.field("");
    private final JComboBox<IrisImageMapAlpha> alphaPicker = ImageMapWidgets.combo(IrisImageMapAlpha.values());
    private final JTextField minimumHeightField = ImageMapWidgets.field("-64");
    private final JTextField maximumHeightField = ImageMapWidgets.field("320");
    private final JTextField verticalOffsetField = ImageMapWidgets.field("0");
    private final JCheckBox clampCheck = ImageMapWidgets.check();
    private final JCheckBox heightInvertedCheck = ImageMapWidgets.check();
    private final JTextField heightCurveExponentField = ImageMapWidgets.field("1");
    private final JTextField heightSmoothingRadiusField = ImageMapWidgets.field("0");
    private final JCheckBox maskInvertedCheck = ImageMapWidgets.check();
    private final JTextField maskCurveExponentField = ImageMapWidgets.field("1");
    private final JTextField maskSmoothingRadiusField = ImageMapWidgets.field("0");
    private final JTextField thresholdField = ImageMapWidgets.field("0.5");
    private final JTextField falloffField = ImageMapWidgets.field("0");
    private final JTextField toleranceField = ImageMapWidgets.field("0");
    private final JComboBox<IrisImageMapUnknownColor> unknownColorPicker = ImageMapWidgets.combo(IrisImageMapUnknownColor.values());
    private final DefaultTableModel legendModel = new DefaultTableModel(new Object[]{"#RRGGBB", "Target"}, 0);
    private final JTable legendTable = new JTable(legendModel);
    private final DefaultTableModel composedMaskModel = new DefaultTableModel(
            new Object[]{"Binding", "Operation", "Invert", "Threshold", "Falloff"}, 0
    ) {
        @Override
        public Class<?> getColumnClass(int columnIndex) {
            return columnIndex == 2 ? Boolean.class : Object.class;
        }
    };
    private final JTable composedMaskTable = new JTable(composedMaskModel);
    private final JPanel typeCards = new JPanel(new CardLayout());
    private final JTextArea metadataArea = ImageMapWidgets.area(3);
    private final JTextArea diagnosticsArea = ImageMapWidgets.area(5);
    private final JCheckBox chunksOverlay = ImageMapWidgets.selectedCheck();
    private final JCheckBox regionsOverlay = ImageMapWidgets.selectedCheck();
    private final JCheckBox boundaryOverlay = ImageMapWidgets.selectedCheck();
    private final JCheckBox coverageOverlay = ImageMapWidgets.selectedCheck();
    private Path sourcePath;
    private IrisWorldBoundary boundary;
    private boolean controlsUpdating;

    ImageMapExplorer(Engine engine) {
        this.engine = Objects.requireNonNull(engine, "Image Map Studio engine");
        this.packFolder = engine.getPackSource().toFile();
        this.dimensionKey = engine.getDimension().getLoadKey();
        this.boundary = engine.getDimension().getWorldBoundary() == null
                ? null
                : IrisWorldBoundary.snapshot(engine.getDimension().getWorldBoundary());
        buildControls();
        this.view = buildWorkspace();
        setStatus(DesktopUiMessages.IMAGEMAP_READY);
        configureControls();
        refreshPresets();
    }

    static void reloadActiveEngine(Engine engine) {
        engine.hotloadSilently();
    }

    JComponent view() {
        return view;
    }

    JComponent statusBar() {
        return statusBar;
    }

    /**
     * Starts the editor right of the floating view list instead of under it.
     */
    void setCoveredLeftWidth(int width) {
        view.setBorder(BorderFactory.createEmptyBorder(0, width, 0, 0));
        view.setDividerLocation(width + StudioTheme.scale(EDITOR_WIDTH));
        view.revalidate();
    }

    /**
     * The toolbar buttons that belong to this view.
     */
    List<JComponent> controls() {
        return controls;
    }

    /**
     * Loads the first preset, once the view is on screen for the first time.
     */
    void open() {
        String selected = (String) presetPicker.getSelectedItem();
        if (selected != null && !selected.isBlank()) {
            loadPreset(selected);
        }
    }

    void close() {
        previewPanel.close();
    }

    private void configureControls() {
        clampCheck.setSelected(true);
        typePicker.setSelectedItem(IrisImageMapType.GRAYSCALE_HEIGHT);
        applicationPicker.setSelectedItem(IrisImageMapApplication.TERRAIN_HEIGHT);
        samplingPicker.setSelectedItem(IrisImageMapSampling.NEAREST);
        outOfBoundsPicker.setSelectedItem(IrisImageMapOutOfBounds.FALLBACK);
        alphaPicker.setSelectedItem(IrisImageMapAlpha.IGNORE);
        unknownColorPicker.setSelectedItem(IrisImageMapUnknownColor.ERROR);
        typePicker.addActionListener(event -> updateTypeControls());
        for (JCheckBox overlay : List.of(chunksOverlay, regionsOverlay, boundaryOverlay, coverageOverlay)) {
            overlay.addActionListener(event -> updateOverlays());
        }
        previewPanel.setDiagnosticConsumer(this::appendDiagnostic);
        configureComposedMaskTable();
        updateTypeControls();
        updateOverlays();
    }

    private void buildControls() {
        presetPicker.setPrototypeDisplayValue("terrain/example-long-preset");
        presetPicker.setToolTipText("Image maps already in the pack");
        presetPicker.setFocusable(false);
        presetPicker.setMaximumSize(presetPicker.getPreferredSize());
        controls.add(StudioToolbar.label(text(DesktopUiMessages.IMAGEMAP_PRESET)));
        controls.add(presetPicker);
        controls.add(StudioToolbar.button(text(DesktopUiMessages.IMAGEMAP_LOAD), "Load the chosen image map", () -> {
            String selected = (String) presetPicker.getSelectedItem();
            if (selected != null) {
                loadPreset(selected);
            }
        }));
        controls.add(StudioToolbar.button(text(DesktopUiMessages.IMAGEMAP_IMPORT_PNG), "Start a new image map from a PNG",
                () -> chooseSource(false)));
        controls.add(StudioToolbar.button(text(DesktopUiMessages.IMAGEMAP_REPLACE_PNG), "Swap the PNG behind this image map",
                () -> chooseSource(true)));
        controls.add(StudioToolbar.button(text(DesktopUiMessages.IMAGEMAP_PREVIEW), "Preview the image map on the world",
                this::preview));
        controls.add(StudioToolbar.button(text(DesktopUiMessages.IMAGEMAP_EXPORT), "Write the image map into the pack and hotload",
                this::export));
    }

    private JSplitPane buildWorkspace() {
        JScrollPane editorScroll = new JScrollPane(buildEditor());
        editorScroll.setBorder(BorderFactory.createEmptyBorder());
        editorScroll.getVerticalScrollBar().setUnitIncrement(StudioTheme.scale(18));
        editorScroll.setPreferredSize(StudioTheme.scaledSize(EDITOR_WIDTH, 760));
        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, editorScroll, previewPanel);
        split.setBorder(BorderFactory.createEmptyBorder());
        split.setResizeWeight(0D);
        split.setDividerLocation(StudioTheme.scale(EDITOR_WIDTH));
        split.putClientProperty("FlatLaf.style", "style: grip");
        return split;
    }

    private JPanel buildEditor() {
        JPanel editor = new ViewportWidthPanel();
        editor.setLayout(new BoxLayout(editor, BoxLayout.Y_AXIS));
        editor.setBackground(StudioTheme.PANEL_BACKGROUND);
        editor.setBorder(StudioTheme.emptyBorder(10, 10, 10, 10));
        editor.add(ImageMapWidgets.section(DesktopUiMessages.IMAGEMAP_METADATA, metadataPanel()));
        editor.add(Box.createVerticalStrut(StudioTheme.scale(9)));
        editor.add(ImageMapWidgets.section(DesktopUiMessages.IMAGEMAP_RESOURCE, resourcePanel()));
        editor.add(Box.createVerticalStrut(StudioTheme.scale(9)));
        editor.add(ImageMapWidgets.section(DesktopUiMessages.IMAGEMAP_COORDINATES, coordinatePanel()));
        editor.add(Box.createVerticalStrut(StudioTheme.scale(9)));
        typeCards.add(heightPanel(), "HEIGHT");
        typeCards.add(colorPanel(), "COLOR");
        typeCards.add(maskPanel(), "MASK");
        typeCards.setOpaque(false);
        typeCards.setAlignmentX(Component.LEFT_ALIGNMENT);
        editor.add(typeCards);
        editor.add(Box.createVerticalStrut(StudioTheme.scale(9)));
        editor.add(ImageMapWidgets.section(DesktopUiMessages.IMAGEMAP_COMPOSED_MASKS, composedMaskPanel()));
        editor.add(Box.createVerticalStrut(StudioTheme.scale(9)));
        editor.add(ImageMapWidgets.section(DesktopUiMessages.IMAGEMAP_OVERLAYS, overlayPanel()));
        editor.add(Box.createVerticalStrut(StudioTheme.scale(9)));
        editor.add(ImageMapWidgets.section(DesktopUiMessages.IMAGEMAP_DIAGNOSTICS, diagnosticsPanel()));
        return editor;
    }

    private JPanel metadataPanel() {
        metadataArea.setText(text(DesktopUiMessages.IMAGEMAP_NO_SOURCE));
        return ImageMapWidgets.single(metadataArea);
    }

    private JPanel resourcePanel() {
        JPanel panel = ImageMapWidgets.form();
        ImageMapWidgets.addRow(panel, 0, DesktopUiMessages.IMAGEMAP_BINDING_KEY, bindingKeyField);
        ImageMapWidgets.addRow(panel, 1, DesktopUiMessages.IMAGEMAP_MAP_KEY, mapKeyField);
        ImageMapWidgets.addRow(panel, 2, DesktopUiMessages.IMAGEMAP_IMAGE_KEY, imageKeyField);
        ImageMapWidgets.addRow(panel, 3, DesktopUiMessages.IMAGEMAP_TYPE, typePicker);
        ImageMapWidgets.addRow(panel, 4, DesktopUiMessages.IMAGEMAP_APPLICATION, applicationPicker);
        return panel;
    }

    private JPanel coordinatePanel() {
        JPanel panel = ImageMapWidgets.form();
        ImageMapWidgets.addRow(panel, 0, DesktopUiMessages.IMAGEMAP_BLOCKS_PER_PIXEL, blocksPerPixelField);
        ImageMapWidgets.addRow(panel, 1, DesktopUiMessages.IMAGEMAP_ORIGIN_X, originXField);
        ImageMapWidgets.addRow(panel, 2, DesktopUiMessages.IMAGEMAP_ORIGIN_Z, originZField);
        ImageMapWidgets.addRow(panel, 3, DesktopUiMessages.IMAGEMAP_SOURCE_ORIGIN_X, sourceOriginXField);
        ImageMapWidgets.addRow(panel, 4, DesktopUiMessages.IMAGEMAP_SOURCE_ORIGIN_Z, sourceOriginZField);
        ImageMapWidgets.addRow(panel, 5, DesktopUiMessages.IMAGEMAP_ROTATION, rotationPicker);
        ImageMapWidgets.addRow(panel, 6, DesktopUiMessages.IMAGEMAP_MIRROR_X, mirrorXCheck);
        ImageMapWidgets.addRow(panel, 7, DesktopUiMessages.IMAGEMAP_MIRROR_Z, mirrorZCheck);
        ImageMapWidgets.addRow(panel, 8, DesktopUiMessages.IMAGEMAP_SAMPLING, samplingPicker);
        ImageMapWidgets.addRow(panel, 9, DesktopUiMessages.IMAGEMAP_OUT_OF_BOUNDS, outOfBoundsPicker);
        ImageMapWidgets.addRow(panel, 10, DesktopUiMessages.IMAGEMAP_ALPHA, alphaPicker);
        ImageMapWidgets.addRow(panel, 11, DesktopUiMessages.IMAGEMAP_FALLBACK_VALUE, fallbackValueField);
        ImageMapWidgets.addRow(panel, 12, DesktopUiMessages.IMAGEMAP_FALLBACK_TARGET, fallbackTargetField);
        return panel;
    }

    private JPanel heightPanel() {
        JPanel panel = ImageMapWidgets.form();
        ImageMapWidgets.addRow(panel, 0, DesktopUiMessages.IMAGEMAP_MINIMUM_HEIGHT, minimumHeightField);
        ImageMapWidgets.addRow(panel, 1, DesktopUiMessages.IMAGEMAP_MAXIMUM_HEIGHT, maximumHeightField);
        ImageMapWidgets.addRow(panel, 2, DesktopUiMessages.IMAGEMAP_VERTICAL_OFFSET, verticalOffsetField);
        ImageMapWidgets.addRow(panel, 3, DesktopUiMessages.IMAGEMAP_CLAMP, clampCheck);
        ImageMapWidgets.addRow(panel, 4, DesktopUiMessages.IMAGEMAP_INVERTED, heightInvertedCheck);
        ImageMapWidgets.addRow(panel, 5, DesktopUiMessages.IMAGEMAP_CURVE_EXPONENT, heightCurveExponentField);
        ImageMapWidgets.addRow(panel, 6, DesktopUiMessages.IMAGEMAP_SMOOTHING_RADIUS, heightSmoothingRadiusField);
        return ImageMapWidgets.section(DesktopUiMessages.IMAGEMAP_HEIGHT, panel);
    }

    private JPanel maskPanel() {
        JPanel panel = ImageMapWidgets.form();
        ImageMapWidgets.addRow(panel, 0, DesktopUiMessages.IMAGEMAP_THRESHOLD, thresholdField);
        ImageMapWidgets.addRow(panel, 1, DesktopUiMessages.IMAGEMAP_FALLOFF, falloffField);
        ImageMapWidgets.addRow(panel, 2, DesktopUiMessages.IMAGEMAP_INVERTED, maskInvertedCheck);
        ImageMapWidgets.addRow(panel, 3, DesktopUiMessages.IMAGEMAP_CURVE_EXPONENT, maskCurveExponentField);
        ImageMapWidgets.addRow(panel, 4, DesktopUiMessages.IMAGEMAP_SMOOTHING_RADIUS, maskSmoothingRadiusField);
        return ImageMapWidgets.section(DesktopUiMessages.IMAGEMAP_MASK, panel);
    }

    private JPanel colorPanel() {
        JPanel panel = new JPanel(new BorderLayout(0, StudioTheme.scale(7)));
        panel.setOpaque(false);
        JPanel settings = ImageMapWidgets.form();
        ImageMapWidgets.addRow(settings, 0, DesktopUiMessages.IMAGEMAP_COLOR_TOLERANCE, toleranceField);
        ImageMapWidgets.addRow(settings, 1, DesktopUiMessages.IMAGEMAP_UNKNOWN_COLOR, unknownColorPicker);
        panel.add(settings, BorderLayout.NORTH);
        configureTable(legendTable);
        panel.add(tableScroll(legendTable, 160), BorderLayout.CENTER);
        JPanel actions = new JPanel(new FlowLayout(FlowLayout.LEFT, StudioTheme.scale(6), 0));
        actions.setOpaque(false);
        JButton add = ImageMapWidgets.button(DesktopUiMessages.IMAGEMAP_ADD_COLOR);
        add.addActionListener(event -> legendModel.addRow(new Object[]{"#000000", "iris:"}));
        actions.add(add);
        JButton remove = ImageMapWidgets.button(DesktopUiMessages.IMAGEMAP_REMOVE_COLOR);
        remove.addActionListener(event -> removeLegendRows());
        actions.add(remove);
        panel.add(actions, BorderLayout.SOUTH);
        return ImageMapWidgets.section(DesktopUiMessages.IMAGEMAP_COLOR_MAP, panel);
    }

    private JPanel overlayPanel() {
        JPanel panel = new JPanel(new GridLayout(0, OVERLAY_COLUMNS, StudioTheme.scale(9), StudioTheme.scale(2)));
        panel.setOpaque(false);
        chunksOverlay.setText(text(DesktopUiMessages.IMAGEMAP_CHUNKS));
        regionsOverlay.setText(text(DesktopUiMessages.IMAGEMAP_REGIONS));
        boundaryOverlay.setText(text(DesktopUiMessages.IMAGEMAP_BOUNDARY));
        coverageOverlay.setText(text(DesktopUiMessages.IMAGEMAP_COVERAGE));
        panel.add(chunksOverlay);
        panel.add(regionsOverlay);
        panel.add(boundaryOverlay);
        panel.add(coverageOverlay);
        return panel;
    }

    private JPanel composedMaskPanel() {
        JPanel panel = new JPanel(new BorderLayout(0, StudioTheme.scale(7)));
        panel.setOpaque(false);
        panel.add(tableScroll(composedMaskTable, 120), BorderLayout.CENTER);
        JPanel actions = new JPanel(new FlowLayout(FlowLayout.LEFT, StudioTheme.scale(6), 0));
        actions.setOpaque(false);
        JButton add = ImageMapWidgets.button(DesktopUiMessages.IMAGEMAP_ADD_MASK);
        add.addActionListener(event -> composedMaskModel.addRow(new Object[]{
                "", IrisImageMapMaskOperation.MULTIPLY, false, "0", "0"
        }));
        actions.add(add);
        JButton remove = ImageMapWidgets.button(DesktopUiMessages.IMAGEMAP_REMOVE_COLOR);
        remove.addActionListener(event -> removeRows(composedMaskTable, composedMaskModel));
        actions.add(remove);
        panel.add(actions, BorderLayout.SOUTH);
        return panel;
    }

    private JPanel diagnosticsPanel() {
        diagnosticsArea.setText(text(DesktopUiMessages.IMAGEMAP_READY));
        return ImageMapWidgets.single(diagnosticsArea);
    }

    private void refreshPresets() {
        IrisData data = IrisData.openRuntime(packFolder);
        try {
            String[] keys = data.getImageMapLoader().getPossibleKeys();
            Arrays.sort(keys);
            presetPicker.setModel(new DefaultComboBoxModel<>(keys));
        } finally {
            data.close();
        }
    }

    private void loadPreset(String key) {
        setStatus(DesktopUiMessages.IMAGEMAP_LOADING);
        new SwingWorker<PresetState, Void>() {
            @Override
            protected PresetState doInBackground() throws Exception {
                IrisData data = IrisData.openRuntime(packFolder);
                try {
                    IrisImageMap loaded = data.getImageMapLoader().load(key);
                    if (loaded == null) {
                        throw new IllegalArgumentException("Image-map preset '" + key + "' could not be loaded");
                    }
                    IrisImageMap definition = data.getGson().fromJson(data.getGson().toJson(loaded), IrisImageMap.class);
                    IrisDimension dimension = data.getDimensionLoader().load(dimensionKey);
                    String bindingKey = key;
                    IrisImageMapApplication application = suggestedApplication(definition.getType());
                    List<IrisImageMapMask> masks = List.of();
                    if (dimension != null) {
                        for (IrisImageMapBinding binding : dimension.getImageMaps()) {
                            if (binding != null && key.equals(binding.getMap())) {
                                bindingKey = binding.getKey();
                                application = binding.getApplication();
                                masks = binding.getMasks() == null
                                        ? List.of()
                                        : List.copyOf(binding.getMasks());
                                break;
                            }
                        }
                    }
                    File image = data.getImageLoader().findFile(definition.getSource());
                    if (image == null || !image.isFile()) {
                        throw new IllegalArgumentException("Preset source PNG is missing: " + definition.getSource());
                    }
                    IrisWorldBoundary loadedBoundary = dimension == null || dimension.getWorldBoundary() == null
                            ? null
                            : IrisWorldBoundary.snapshot(dimension.getWorldBoundary());
                    return new PresetState(
                            definition, image.toPath(), key, bindingKey, application, masks, loadedBoundary
                    );
                } finally {
                    data.close();
                }
            }

            @Override
            protected void done() {
                try {
                    PresetState state = get();
                    boundary = state.boundary();
                    sourcePath = state.source();
                    controlsUpdating = true;
                    applyDefinition(state.definition());
                    mapKeyField.setText(state.mapKey());
                    bindingKeyField.setText(state.bindingKey());
                    applicationPicker.setSelectedItem(state.application());
                    applyMasks(state.masks());
                    controlsUpdating = false;
                    preview();
                } catch (Exception exception) {
                    controlsUpdating = false;
                    showFailure(text(DesktopUiMessages.IMAGEMAP_LOAD_FAILED), exception);
                }
            }
        }.execute();
    }

    private void chooseSource(boolean replacement) {
        JFileChooser chooser = new JFileChooser(sourcePath == null ? packFolder : sourcePath.toFile().getParentFile());
        chooser.setDialogTitle(text(replacement
                ? DesktopUiMessages.IMAGEMAP_REPLACE_PNG
                : DesktopUiMessages.IMAGEMAP_IMPORT_PNG));
        chooser.setFileFilter(new FileNameExtensionFilter("PNG", "png"));
        if (chooser.showOpenDialog(view) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        sourcePath = chooser.getSelectedFile().toPath().toAbsolutePath().normalize();
        if (!replacement) {
            String key = ImageMapStudioModel.safeKey(chooser.getSelectedFile().getName());
            bindingKeyField.setText(key);
            mapKeyField.setText(key);
            imageKeyField.setText(key);
        }
        inspectSourceAndPreview();
    }

    private void inspectSourceAndPreview() {
        Path inspectedPath = sourcePath;
        setStatus(DesktopUiMessages.IMAGEMAP_PREVIEWING);
        new SwingWorker<ImageMapStudioExporter.SourceInspection, Void>() {
            @Override
            protected ImageMapStudioExporter.SourceInspection doInBackground() throws Exception {
                return ImageMapStudioExporter.inspectSource(inspectedPath);
            }

            @Override
            protected void done() {
                try {
                    ImageMapStudioExporter.SourceInspection inspection = get();
                    ImageMapStudioModel.SourceMetadata metadata = ImageMapStudioModel.inspect(
                            inspectedPath,
                            inspection.source(),
                            inspection.format(),
                            inspection.colorProfile(),
                            inspection.minimumAlpha(),
                            inspection.maximumAlpha()
                    );
                    metadataArea.setText(metadata.path() + "\n" + metadata.summary());
                    previewPanel.setSource(inspection.source());
                    preview();
                } catch (Exception exception) {
                    showFailure(text(DesktopUiMessages.IMAGEMAP_PREVIEW_FAILED), exception);
                }
            }
        }.execute();
    }

    private void preview() {
        IrisImageMap definition;
        List<IrisImageMapMask> currentMasks;
        try {
            definition = readDefinition();
            requireSource();
            currentMasks = readMasks();
            validateMaskApplication(currentMasks);
        } catch (RuntimeException exception) {
            showFailure(text(DesktopUiMessages.IMAGEMAP_PREVIEW_FAILED), exception);
            return;
        }
        setStatus(DesktopUiMessages.IMAGEMAP_PREVIEWING);
        diagnosticsArea.setText("");
        Path currentSource = sourcePath;
        IrisImageMapApplication currentApplication = ImageMapFieldValues.selected(applicationPicker, "application");
        DoubleBinaryOperator proceduralHeightSampler = null;
        if (currentApplication == IrisImageMapApplication.TERRAIN_HEIGHT
                && !engine.isClosed()
                && engine.getComplex() != null) {
            proceduralHeightSampler = (worldX, worldZ) -> engine.getComplex()
                    .sampleProceduralTerrainHeight(worldX, worldZ);
        }
        DoubleBinaryOperator currentProceduralHeightSampler = proceduralHeightSampler;
        new SwingWorker<ImageMapStudioExporter.PreviewResult, Void>() {
            @Override
            protected ImageMapStudioExporter.PreviewResult doInBackground() throws Exception {
                return ImageMapStudioExporter.preview(
                        currentSource, definition, packFolder, dimensionKey, currentMasks
                );
            }

            @Override
            protected void done() {
                try {
                    ImageMapStudioExporter.PreviewResult result = get();
                    ImageMapStudioModel.SourceMetadata metadata = ImageMapStudioModel.inspect(
                            currentSource,
                            result.source(),
                            result.compiled().getSourceMetadata().format(),
                            result.colorProfile(),
                            result.compiled().getSourceMetadata().minimumAlpha(),
                            result.compiled().getSourceMetadata().maximumAlpha()
                    );
                    metadataArea.setText(metadata.path() + "\n" + metadata.summary());
                    previewPanel.setPreview(
                            result.source(), result.compiled(), result.maskSampler(), boundary,
                            currentApplication, engine.getMinHeight(), currentProceduralHeightSampler
                    );
                    List<String> warnings = ImageMapStudioModel.warnings(
                            definition, metadata.width(), metadata.height(), boundary
                    );
                    warnings = new ArrayList<>(warnings);
                    if (result.compiled().getClippedPixelCount() > 0) {
                        warnings.add(result.compiled().getClippedPixelCount()
                                + " source height pixel(s) are clipped to the configured vertical range.");
                    }
                    if (result.compiled().getUnknownColorPixelCount() > 0) {
                        warnings.add(result.compiled().getUnknownColorPixelCount()
                                + " source color pixel(s) are absent from the legend and use the unknown-color policy.");
                    }
                    diagnosticsArea.setText(warnings.isEmpty()
                            ? text(DesktopUiMessages.IMAGEMAP_PREVIEW_VALID)
                            : String.join("\n", warnings));
                    diagnosticsArea.setForeground(warnings.isEmpty() ? StudioTheme.SUCCESS : StudioTheme.TEXT);
                    setStatus(DesktopUiMessages.IMAGEMAP_READY);
                } catch (Exception exception) {
                    showFailure(text(DesktopUiMessages.IMAGEMAP_PREVIEW_FAILED), exception);
                }
            }
        }.execute();
    }

    private void export() {
        IrisImageMap definition;
        List<IrisImageMapMask> masks;
        try {
            definition = readDefinition();
            requireSource();
            masks = readMasks();
            validateMaskApplication(masks);
        } catch (RuntimeException exception) {
            showFailure(text(DesktopUiMessages.IMAGEMAP_EXPORT_FAILED), exception);
            return;
        }
        String bindingKey = bindingKeyField.getText().trim();
        String mapKey = mapKeyField.getText().trim();
        String imageKey = imageKeyField.getText().trim();
        IrisImageMapApplication application = ImageMapFieldValues.selected(applicationPicker, "application");
        ImageMapStudioExporter.ExportRequest request = new ImageMapStudioExporter.ExportRequest(
                packFolder,
                dimensionKey,
                bindingKey,
                application,
                mapKey,
                imageKey,
                definition,
                sourcePath,
                masks
        );
        setStatus(DesktopUiMessages.IMAGEMAP_EXPORTING);
        new SwingWorker<ImageMapStudioExporter.ExportResult, Void>() {
            @Override
            protected ImageMapStudioExporter.ExportResult doInBackground() throws Exception {
                ImageMapStudioExporter.ExportResult result = ImageMapStudioExporter.export(request);
                reloadActiveEngine(engine);
                return result;
            }

            @Override
            protected void done() {
                try {
                    ImageMapStudioExporter.ExportResult result = get();
                    StringBuilder message = new StringBuilder(text(DesktopUiMessages.IMAGEMAP_EXPORTED));
                    message.append('\n').append(result.imageMapFile());
                    message.append('\n').append(result.imageFile());
                    message.append('\n').append(result.dimensionFile());
                    for (String warning : result.warnings()) {
                        message.append('\n').append(warning);
                    }
                    diagnosticsArea.setForeground(StudioTheme.SUCCESS);
                    diagnosticsArea.setText(message.toString());
                    setStatus(DesktopUiMessages.IMAGEMAP_EXPORTED);
                    refreshPresets();
                    presetPicker.setSelectedItem(mapKey);
                } catch (Exception exception) {
                    showFailure(text(DesktopUiMessages.IMAGEMAP_EXPORT_FAILED), exception);
                }
            }
        }.execute();
    }

    private IrisImageMap readDefinition() {
        IrisImageMapType type = ImageMapFieldValues.selected(typePicker, "type");
        IrisImageMap defaults = new IrisImageMap();
        boolean heightType = type == IrisImageMapType.GRAYSCALE_HEIGHT || type == IrisImageMapType.RGB_HEIGHT;
        boolean maskType = type == IrisImageMapType.BINARY_MASK
                || type == IrisImageMapType.GRAYSCALE_MASK
                || type == IrisImageMapType.ALPHA_MASK;
        boolean colorType = type == IrisImageMapType.COLOR_MAP;
        IrisImageMap definition = new IrisImageMap()
                .setSource(ImageMapFieldValues.requiredText(imageKeyField, "Image key"))
                .setType(type)
                .setBlocksPerPixel(ImageMapFieldValues.number(blocksPerPixelField, "Blocks per pixel"))
                .setOrigin(new IrisImageMapOrigin(
                        ImageMapFieldValues.number(originXField, "Origin X"),
                        ImageMapFieldValues.number(originZField, "Origin Z")
                ))
                .setSourceOrigin(new IrisImageMapOrigin(
                        ImageMapFieldValues.number(sourceOriginXField, "Source origin X"),
                        ImageMapFieldValues.number(sourceOriginZField, "Source origin Z")
                ))
                .setRotation(ImageMapFieldValues.selected(rotationPicker, "rotation"))
                .setMirrorX(mirrorXCheck.isSelected())
                .setMirrorZ(mirrorZCheck.isSelected())
                .setSampling(ImageMapFieldValues.selected(samplingPicker, "sampling"))
                .setOutOfBounds(ImageMapFieldValues.selected(outOfBoundsPicker, "out-of-bounds policy"))
                .setFallbackValue(ImageMapFieldValues.number(fallbackValueField, "Fallback value"))
                .setFallbackTarget(fallbackTargetField.getText().trim())
                .setAlpha(ImageMapFieldValues.selected(alphaPicker, "alpha policy"))
                .setMinimumHeight(heightType
                        ? ImageMapFieldValues.number(minimumHeightField, "Minimum height") : defaults.getMinimumHeight())
                .setMaximumHeight(heightType
                        ? ImageMapFieldValues.number(maximumHeightField, "Maximum height") : defaults.getMaximumHeight())
                .setVerticalOffset(heightType
                        ? ImageMapFieldValues.number(verticalOffsetField, "Vertical offset") : defaults.getVerticalOffset())
                .setClamp(heightType ? clampCheck.isSelected() : defaults.isClamp())
                .setInverted(heightType
                        ? heightInvertedCheck.isSelected()
                        : maskType && maskInvertedCheck.isSelected())
                .setCurveExponent(heightType
                        ? ImageMapFieldValues.number(heightCurveExponentField, "Curve exponent")
                        : maskType
                        ? ImageMapFieldValues.number(maskCurveExponentField, "Curve exponent")
                        : defaults.getCurveExponent())
                .setSmoothingRadius(heightType
                        ? ImageMapFieldValues.integer(heightSmoothingRadiusField, "Smoothing radius")
                        : maskType
                        ? ImageMapFieldValues.integer(maskSmoothingRadiusField, "Smoothing radius")
                        : defaults.getSmoothingRadius())
                .setThreshold(type == IrisImageMapType.BINARY_MASK
                        ? ImageMapFieldValues.number(thresholdField, "Threshold") : defaults.getThreshold())
                .setFalloff(type == IrisImageMapType.BINARY_MASK
                        ? ImageMapFieldValues.number(falloffField, "Falloff") : defaults.getFalloff())
                .setColorTolerance(colorType
                        ? ImageMapFieldValues.number(toleranceField, "Color tolerance") : defaults.getColorTolerance())
                .setUnknownColor(colorType
                        ? ImageMapFieldValues.selected(unknownColorPicker, "unknown-color policy")
                        : defaults.getUnknownColor());
        if (colorType) {
            List<ImageMapStudioModel.LegendRow> rows = new ArrayList<>();
            for (int row = 0; row < legendModel.getRowCount(); row++) {
                rows.add(new ImageMapStudioModel.LegendRow(
                        String.valueOf(legendModel.getValueAt(row, 0)),
                        String.valueOf(legendModel.getValueAt(row, 1))
                ));
            }
            KMap<String, String> colors = ImageMapStudioModel.legend(rows);
            definition.setColors(colors);
        }
        ImageMapFieldValues.requiredText(bindingKeyField, "Binding key");
        ImageMapFieldValues.requiredText(mapKeyField, "Image-map key");
        return ImageMapStudioModel.normalizeTypeSettings(definition);
    }

    private void applyDefinition(IrisImageMap definition) {
        imageKeyField.setText(definition.getSource());
        typePicker.setSelectedItem(definition.getType());
        blocksPerPixelField.setText(Double.toString(definition.getBlocksPerPixel()));
        originXField.setText(Double.toString(definition.getOrigin().getX()));
        originZField.setText(Double.toString(definition.getOrigin().getZ()));
        sourceOriginXField.setText(Double.toString(definition.getSourceOrigin().getX()));
        sourceOriginZField.setText(Double.toString(definition.getSourceOrigin().getZ()));
        rotationPicker.setSelectedItem(definition.getRotation());
        mirrorXCheck.setSelected(definition.isMirrorX());
        mirrorZCheck.setSelected(definition.isMirrorZ());
        samplingPicker.setSelectedItem(definition.getSampling());
        outOfBoundsPicker.setSelectedItem(definition.getOutOfBounds());
        fallbackValueField.setText(Double.toString(definition.getFallbackValue()));
        fallbackTargetField.setText(definition.getFallbackTarget());
        alphaPicker.setSelectedItem(definition.getAlpha());
        minimumHeightField.setText(Double.toString(definition.getMinimumHeight()));
        maximumHeightField.setText(Double.toString(definition.getMaximumHeight()));
        verticalOffsetField.setText(Double.toString(definition.getVerticalOffset()));
        clampCheck.setSelected(definition.isClamp());
        heightInvertedCheck.setSelected(definition.isInverted());
        heightCurveExponentField.setText(Double.toString(definition.getCurveExponent()));
        heightSmoothingRadiusField.setText(Integer.toString(definition.getSmoothingRadius()));
        maskInvertedCheck.setSelected(definition.isInverted());
        maskCurveExponentField.setText(Double.toString(definition.getCurveExponent()));
        maskSmoothingRadiusField.setText(Integer.toString(definition.getSmoothingRadius()));
        thresholdField.setText(Double.toString(definition.getThreshold()));
        falloffField.setText(Double.toString(definition.getFalloff()));
        toleranceField.setText(Double.toString(definition.getColorTolerance()));
        unknownColorPicker.setSelectedItem(definition.getUnknownColor());
        legendModel.setRowCount(0);
        for (ImageMapStudioModel.LegendRow row : ImageMapStudioModel.legendRows(definition)) {
            legendModel.addRow(new Object[]{row.color(), row.target()});
        }
        updateTypeControls();
    }

    private void updateTypeControls() {
        IrisImageMapType type = (IrisImageMapType) typePicker.getSelectedItem();
        if (type == null) {
            return;
        }
        CardLayout layout = (CardLayout) typeCards.getLayout();
        layout.show(typeCards, typeCard(type));
        thresholdField.setEnabled(type == IrisImageMapType.BINARY_MASK);
        falloffField.setEnabled(type == IrisImageMapType.BINARY_MASK);
        if (controlsUpdating) {
            return;
        }
        if (type == IrisImageMapType.COLOR_MAP || type == IrisImageMapType.BINARY_MASK) {
            samplingPicker.setSelectedItem(IrisImageMapSampling.NEAREST);
        }
        if (type == IrisImageMapType.ALPHA_MASK) {
            alphaPicker.setSelectedItem(IrisImageMapAlpha.IGNORE);
        }
        applicationPicker.setSelectedItem(suggestedApplication(type));
    }

    private static IrisImageMapApplication suggestedApplication(IrisImageMapType type) {
        if (type == null) {
            return IrisImageMapApplication.CUSTOM;
        }
        return switch (type) {
            case GRAYSCALE_HEIGHT, RGB_HEIGHT -> IrisImageMapApplication.TERRAIN_HEIGHT;
            case COLOR_MAP -> IrisImageMapApplication.BIOME;
            case BINARY_MASK, GRAYSCALE_MASK, ALPHA_MASK -> IrisImageMapApplication.MASK;
        };
    }

    private static String typeCard(IrisImageMapType type) {
        return switch (type) {
            case GRAYSCALE_HEIGHT, RGB_HEIGHT -> "HEIGHT";
            case COLOR_MAP -> "COLOR";
            case BINARY_MASK, GRAYSCALE_MASK, ALPHA_MASK -> "MASK";
        };
    }

    private void updateOverlays() {
        previewPanel.setOverlays(
                chunksOverlay.isSelected(),
                regionsOverlay.isSelected(),
                boundaryOverlay.isSelected(),
                coverageOverlay.isSelected()
        );
    }

    private static void configureTable(JTable table) {
        table.setRowHeight(StudioTheme.scale(TABLE_ROW_HEIGHT));
        table.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
    }

    private void configureComposedMaskTable() {
        configureTable(composedMaskTable);
        composedMaskTable.getColumnModel().getColumn(1).setCellEditor(
                new DefaultCellEditor(new JComboBox<>(IrisImageMapMaskOperation.values()))
        );
    }

    private static JScrollPane tableScroll(JTable table, int height) {
        JScrollPane scroll = new JScrollPane(table);
        scroll.setPreferredSize(StudioTheme.scaledSize(390, height));
        scroll.setBorder(BorderFactory.createLineBorder(StudioTheme.CONTROL_BORDER));
        return scroll;
    }

    private void removeLegendRows() {
        removeRows(legendTable, legendModel);
    }

    private static void removeRows(JTable table, DefaultTableModel model) {
        int[] selected = table.getSelectedRows();
        for (int index = selected.length - 1; index >= 0; index--) {
            model.removeRow(selected[index]);
        }
    }

    private List<IrisImageMapMask> readMasks() {
        List<ImageMapStudioModel.MaskRow> rows = new ArrayList<>();
        for (int row = 0; row < composedMaskModel.getRowCount(); row++) {
            rows.add(ImageMapStudioModel.maskRow(
                    String.valueOf(composedMaskModel.getValueAt(row, 0)),
                    composedMaskModel.getValueAt(row, 1),
                    Boolean.TRUE.equals(composedMaskModel.getValueAt(row, 2)),
                    composedMaskModel.getValueAt(row, 3),
                    composedMaskModel.getValueAt(row, 4)
            ));
        }
        return ImageMapStudioModel.masks(rows);
    }

    private void applyMasks(List<IrisImageMapMask> masks) {
        composedMaskModel.setRowCount(0);
        for (ImageMapStudioModel.MaskRow row : ImageMapStudioModel.maskRows(masks)) {
            composedMaskModel.addRow(new Object[]{
                    row.map(), row.operation(), row.inverted(), row.threshold(), row.falloff()
            });
        }
    }

    private void validateMaskApplication(List<IrisImageMapMask> masks) {
        if (ImageMapFieldValues.selected(applicationPicker, "application") == IrisImageMapApplication.MASK && !masks.isEmpty()) {
            throw new IllegalArgumentException("A MASK binding cannot reference composed masks");
        }
    }

    private void appendDiagnostic(String diagnostic) {
        if (diagnostic == null || diagnostic.isBlank()) {
            return;
        }
        String current = diagnosticsArea.getText();
        diagnosticsArea.setForeground(StudioTheme.ERROR);
        diagnosticsArea.setText(current.isBlank() ? diagnostic : current + "\n" + diagnostic);
    }

    private void showFailure(String prefix, Exception exception) {
        Throwable cause = exception;
        while (cause.getCause() != null && cause != cause.getCause()) {
            cause = cause.getCause();
        }
        if (!(cause instanceof IllegalArgumentException)) {
            IrisLogging.reportError(cause);
        }
        diagnosticsArea.setForeground(StudioTheme.ERROR);
        diagnosticsArea.setText(prefix + ": " + String.valueOf(cause.getMessage()));
        statusBar.showError(prefix);
    }

    private void setStatus(TextKey key) {
        statusBar.showSummary(packFolder.getName() + STATUS_SEPARATOR + dimensionKey + STATUS_SEPARATOR + text(key));
    }

    private void requireSource() {
        if (sourcePath == null) {
            throw new IllegalArgumentException(text(DesktopUiMessages.IMAGEMAP_NO_SOURCE));
        }
    }

    private static String text(TextKey key) {
        return IrisLanguage.plain(key);
    }

    private record PresetState(
            IrisImageMap definition,
            Path source,
            String mapKey,
            String bindingKey,
            IrisImageMapApplication application,
            List<IrisImageMapMask> masks,
            IrisWorldBoundary boundary
    ) {
    }
}
