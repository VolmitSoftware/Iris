/*
 * Iris is a World Generator for Minecraft Bukkit Servers
 * Copyright (c) 2022 Arcane Arts (Volmit Software)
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

import art.arcane.iris.generation.runtime.PackRuntime;
import com.formdev.flatlaf.FlatClientProperties;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.noise.IrisGenerator;
import art.arcane.volmlib.util.function.NoiseProvider;
import art.arcane.volmlib.util.math.RNG;

import javax.swing.ButtonGroup;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.JToggleButton;
import javax.swing.JToolBar;
import javax.swing.Timer;
import java.awt.BorderLayout;
import java.awt.EventQueue;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.RenderingHints;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.DoubleUnaryOperator;
import java.util.function.LongFunction;

public final class NoiseExplorerGUI extends JPanel {
    private static final long serialVersionUID = 2094606939770332040L;
    private static final int REFINEMENT_DELAY_MILLIS = 180;
    private static final long DEFAULT_SEED = 12345L;
    private static final double TEXTURE_PIXELS_MAX_BLOCKS_PER_PIXEL = 0.25D;
    private static final int FULL_DETAIL_SAMPLE_STEP = 1;
    private static final double PALETTE_START_BLOCKS_PER_PIXEL = 1D / 16D;
    private static final int RESIZE_SETTLE_MILLIS = 45;
    private static final int MOST_TERRAIN_WORKERS = 8;
    private static final String TERRAIN_CAMERA_HINT = "Drag to orbit · Right-drag to pan · Scroll to zoom · R resets";
    private final ExplorerMode mode;
    private final PaletteExplorerStart paletteStart;
    private final NoiseViewport initialViewport;
    private volatile Engine activeEngine;
    private final LongFunction<NoiseProvider> customFactory;
    private final String customName;
    private final List<NoiseSource> fixedSources;
    private final ThreadPoolExecutor sourceExecutor;
    private final ThreadPoolExecutor catalogExecutor;
    private final NoiseRenderCoordinator renderCoordinator;
    private final NoiseSampleBudget renderBudget;
    private final Timer refinementTimer;
    private final Timer resizeTimer;
    private final FrameCrossfade crossfade;
    private final AtomicLong sourceLoadRevision = new AtomicLong();
    private final AtomicLong catalogLoadRevision = new AtomicLong();
    private final Runnable hotloadHook = this::handleHotload;
    private final NoiseViewportMouse viewportMouse = new NoiseViewportMouse(new ViewportMouseListener());
    private final NoiseSourceList sourceList = new NoiseSourceList(this::selectSource, this::populateSourceList);
    private final JTextField seedField = new JTextField(9);
    private final JLabel selectedLabel = new JLabel("No source selected");
    private final JLabel catalogLabel = new JLabel("Pack catalog waiting");
    private final JComboBox<NoisePalette> palettePicker = new JComboBox<>(NoisePalette.values());
    private final StudioStatusBar statusBar = new StudioStatusBar();
    private final PaletteInspectorPanel paletteInspector = new PaletteInspectorPanel(new PaletteInspectorListener());
    private final PaletteNavigator paletteNavigator;
    private final OrbitViewport terrainViewport = new OrbitViewport("Iris Noise Terrain Viewer", null);
    private final int terrainWorkerCount = Math.min(MOST_TERRAIN_WORKERS, Math.max(1, Runtime.getRuntime().availableProcessors() / 2));
    private final ThreadPoolExecutor terrainWorkers;
    private final ThreadPoolExecutor terrainSamplers;
    private final NoiseTerrainView terrainView;
    private final Map<NoiseDisplay, JToggleButton> displayButtons = new EnumMap<>(NoiseDisplay.class);
    private final TerrainHeightSlider heightSlider = new TerrainHeightSlider(heightBlocks -> requestTerrain());
    private final JComponent terrainPane = heightSlider.floatingOver(terrainViewport);
    private PlayerLocationTracker locationTracker;
    private volatile BlockTextures blockTextures;

    private List<NoiseSource> packSources = List.of();
    private NoiseViewport viewport;
    private NoisePalette palette;
    private NoiseSource selectedSource;
    private NoiseProvider sampler;
    private NoiseSource.BlockRange samplerBlockRange;
    private NoiseDisplay display = NoiseDisplay.FLAT;
    private PaletteLayerPreview palettePreview;
    private int paletteDepth;
    private NoiseRenderCoordinator.Result renderResult;
    private NoiseRenderCoordinator.Result lastTimedFrame;
    private NoiseRenderCoordinator.Request interactiveFrame;
    private boolean interactiveFramePending;
    private long seed;
    private long viewRevision;
    private boolean catalogLoading;
    private boolean sourceLoading;
    private boolean rendering;
    private boolean disposed;
    private boolean awaitingInitialPackSource;
    private String requestedPaletteBiome;
    private String errorMessage;

    private NoiseExplorerGUI(ExplorerMode mode, Engine engine, String customGeneratorKey, IrisGenerator fallbackGenerator,
                             String customName, long initialSeed, PaletteExplorerStart paletteStart) {
        this.mode = mode;
        this.paletteStart = paletteStart;
        this.paletteNavigator = new PaletteNavigator(this::selectPalette);
        this.awaitingInitialPackSource = mode == ExplorerMode.PALETTES;
        this.requestedPaletteBiome = mode == ExplorerMode.PALETTES && paletteStart != null ? paletteStart.biomeKey() : null;
        this.initialViewport = mode != ExplorerMode.PALETTES || paletteStart == null
                ? new NoiseViewport(0D, 0D, 1D)
                : new NoiseViewport(paletteStart.centerX(), paletteStart.centerZ(), PALETTE_START_BLOCKS_PER_PIXEL);
        this.viewport = initialViewport;
        this.activeEngine = engine;
        this.customFactory = fallbackGenerator == null
                ? null
                : sourceSeed -> createGeneratorSampler(customGeneratorKey, fallbackGenerator, sourceSeed);
        this.customName = customName;
        this.seed = initialSeed;
        this.seedField.setText(Long.toString(initialSeed));
        this.palette = IrisSettings.get().getGui().colorMode && mode == ExplorerMode.NOISE ? NoisePalette.TERRAIN : NoisePalette.GRAYSCALE;
        this.sourceExecutor = ExplorerWorkers.latestOnly("Iris Noise Source Loader");
        this.catalogExecutor = ExplorerWorkers.latestOnly("Iris Noise Catalog Loader");
        this.renderCoordinator = new NoiseRenderCoordinator(new RenderListener());
        this.renderBudget = mode == ExplorerMode.PALETTES ? NoiseSampleBudget.forPalettes() : NoiseSampleBudget.forNoise();
        this.terrainWorkers = ExplorerWorkers.workers("Iris Noise Terrain Worker", terrainWorkerCount);
        this.terrainSamplers = ExplorerWorkers.workers("Iris Noise Terrain Sampler", terrainWorkerCount);
        this.terrainView = new NoiseTerrainView(terrainViewport, terrainWorkers, terrainSamplers, terrainWorkerCount);
        this.terrainView.onProgress(this::refreshStatus);
        MapHost.interruptOnPluginShutdown(sourceExecutor);
        MapHost.interruptOnPluginShutdown(catalogExecutor);
        MapHost.interruptOnPluginShutdown(terrainWorkers);
        MapHost.interruptOnPluginShutdown(terrainSamplers);
        this.refinementTimer = new Timer(REFINEMENT_DELAY_MILLIS, event -> requestRefinement());
        this.refinementTimer.setRepeats(false);
        this.resizeTimer = new Timer(RESIZE_SETTLE_MILLIS, event -> requestPreview());
        this.resizeTimer.setRepeats(false);
        this.crossfade = new FrameCrossfade(this::repaint);
        this.fixedSources = buildFixedSources();
        setBackground(StudioTheme.EDITOR_BACKGROUND);
        setFocusable(true);
        setLayout(new BorderLayout());
        terrainPane.setVisible(false);
        add(terrainPane, BorderLayout.CENTER);
        installInputHandlers();
        catalogLabel.setFont(StudioTheme.smallFont());
        catalogLabel.setForeground(StudioTheme.SECONDARY_TEXT);
        statusBar.showActivity(mode == ExplorerMode.PALETTES ? "Opening palettes..." : "Opening noise explorer...");
        MapHost.registerHotloadHook(hotloadHook);
    }

    // The palette explorer has no window of its own: the map window shows it as its Palettes view.
    static NoiseExplorerGUI createPaletteExplorer(PaletteExplorerStart start) {
        return new NoiseExplorerGUI(ExplorerMode.PALETTES, start.engine(), null, null, null, DEFAULT_SEED, start);
    }

    // The map window shows the noise explorer as its Noise view.
    static NoiseExplorerGUI createNoiseExplorer(PaletteExplorerStart start) {
        return new NoiseExplorerGUI(ExplorerMode.NOISE, start == null ? null : start.engine(), null, null, null, DEFAULT_SEED, start);
    }

    static NoiseExplorerGUI createGeneratorExplorer(PaletteExplorerStart start, MapWindow.NoiseSelection selection) {
        String generatorKey = selection.generatorKey();
        String displayName = generatorKey == null || generatorKey.isBlank() ? "Custom Generator" : generatorKey;
        return new NoiseExplorerGUI(ExplorerMode.NOISE, start.engine(), generatorKey, selection.generator(), displayName,
                selection.seed(), start);
    }

    List<JComponent> noiseControls() {
        selectedLabel.setFont(StudioTheme.boldFont());
        selectedLabel.setBorder(StudioTheme.emptyBorder(0, 4, 0, 10));
        seedField.setMaximumSize(seedField.getPreferredSize());
        seedField.addActionListener(event -> applySeed());
        palettePicker.setSelectedItem(palette);
        palettePicker.setMaximumSize(palettePicker.getPreferredSize());
        palettePicker.addActionListener(event -> {
            NoisePalette nextPalette = (NoisePalette) palettePicker.getSelectedItem();
            if (nextPalette != null && nextPalette != palette) {
                palette = nextPalette;
                requestPreview();
            }
        });
        List<JComponent> controls = new ArrayList<>(List.of(
                selectedLabel,
                new JToolBar.Separator(),
                StudioToolbar.label("Seed"),
                seedField,
                StudioToolbar.button("Apply", "Use this seed", this::applySeed),
                new JToolBar.Separator(),
                StudioToolbar.label("Colours"),
                palettePicker,
                new JToolBar.Separator()
        ));
        controls.addAll(displayButtons());
        refreshTerrainControls();
        return controls;
    }

    private List<JToggleButton> displayButtons() {
        ButtonGroup group = new ButtonGroup();
        for (NoiseDisplay choice : NoiseDisplay.values()) {
            JToggleButton button = StudioToolbar.toggle(choice.label(), choice.description());
            button.setSelected(choice == display);
            button.addActionListener(event -> showAs(choice));
            group.add(button);
            displayButtons.put(choice, button);
        }
        return List.copyOf(displayButtons.values());
    }

    // Noise already measured in blocks keeps its own heights, so only the 3D views of other noise can be raised.
    private void refreshTerrainControls() {
        heightSlider.setUsable(samplerBlockRange == null);
    }

    JComponent noiseSidebar() {
        JComponent sidebar = sourceList.sidebar(catalogLabel);
        populateSourceList();
        return sidebar;
    }

    JComponent paletteSidebar() {
        JPanel sidebar = new JPanel(new BorderLayout());
        sidebar.add(paletteNavigator, BorderLayout.CENTER);
        sidebar.add(StudioToolbar.padded(catalogLabel, 6, 12, 8, 12), BorderLayout.SOUTH);
        return sidebar;
    }

    PaletteInspectorPanel paletteInspector() {
        return paletteInspector;
    }

    StudioStatusBar statusBar() {
        return statusBar;
    }

    double centerX() {
        return viewport.centerX();
    }

    double centerZ() {
        return viewport.centerZ();
    }

    void centerOn(double worldX, double worldZ) {
        viewport = new NoiseViewport(worldX, worldZ, viewport.blocksPerPixel());
        requestPreview();
    }

    // Jumps to a spot and opens the palette of the biome there, once the catalog has loaded if it hasn't yet.
    void showPalettesAt(double worldX, double worldZ, String biomeKey) {
        centerOn(worldX, worldZ);
        if (biomeKey == null) {
            return;
        }
        requestedPaletteBiome = biomeKey;
        NoiseSource firstPalette = NoiseSource.firstPaletteOf(biomeKey, packSources);
        if (firstPalette != null && firstPalette != selectedSource) {
            selectSource(firstPalette);
        }
    }

    void openViewer() {
        loadCatalog();
        if (mode == ExplorerMode.PALETTES) {
            loadBlockTextures();
            if (paletteStart != null && paletteStart.playerId() != null) {
                locationTracker = PlayerLocationTracker.follow(() -> activeEngine,
                        MapHost.overlayFor(activeEngine, paletteStart.playerId()), paletteNavigator::showLocation);
            } else {
                paletteNavigator.showUntracked();
            }
        }
        NoiseSource initial = NoiseSourceCatalog.initialSource(fixedSources, customFactory != null);
        if (initial != null && !sourceList.select(initial.id())) {
            selectSource(initial);
        }
    }

    private List<NoiseSource> buildFixedSources() {
        return mode == ExplorerMode.PALETTES ? List.of() : NoiseSourceCatalog.fixed(customFactory, customName);
    }

    private void loadCatalog() {
        if (disposed) {
            return;
        }
        long revision = catalogLoadRevision.incrementAndGet();
        catalogLoading = true;
        catalogLabel.setForeground(StudioTheme.SECONDARY_TEXT);
        catalogLabel.setText("Loading pack catalog...");
        ExplorerWorkers.submitLatest(catalogExecutor, () -> {
            try {
                Engine engine = resolveEngine();
                List<NoiseSource> loadedSources = loadPackSources(engine);
                PaletteCatalog paletteCatalog = mode == ExplorerMode.PALETTES && engine != null ? PaletteCatalog.load(engine) : null;
                EventQueue.invokeLater(() -> applyCatalog(revision, loadedSources, paletteCatalog, null));
            } catch (Throwable error) {
                IrisLogging.reportError(error);
                EventQueue.invokeLater(() -> applyCatalog(revision, List.of(), null, error));
            }
        });
    }

    private Engine resolveEngine() {
        Engine engine = activeEngine;
        return engine != null && !engine.isClosed() ? engine : null;
    }

    private NoiseProvider createGeneratorSampler(String generatorKey, IrisGenerator fallback, long sourceSeed) {
        IrisGenerator generator = fallback;
        Engine engine = resolveEngine();
        if (engine != null && generatorKey != null && !generatorKey.isBlank()) {
            IrisGenerator refreshedGenerator = engine.getData().getGeneratorLoader().load(generatorKey);
            if (refreshedGenerator != null) {
                generator = refreshedGenerator;
            }
        }
        long mixedSeed = new RNG(sourceSeed).nextParallelRNG(NoiseSourceCatalog.GENERATOR_SEED_SALT).lmax();
        IrisGenerator selectedGenerator = generator;
        PackRuntime runtime = PackRuntime.of(engine, selectedGenerator.getLoader());
        return (x, z) -> selectedGenerator.getHeight(runtime, x, z, mixedSeed);
    }

    private List<NoiseSource> loadPackSources(Engine engine) {
        if (engine == null) {
            return List.of();
        }
        return switch (mode) {
            case NOISE -> NoiseSourceCatalog.packGenerators(engine);
            case PALETTES -> NoiseSourceCatalog.packPalettes(engine, () -> blockTextures);
        };
    }

    private void selectPalette(BiomePalette palette) {
        NoiseSource source = NoiseSource.findById(palette.id(), packSources);
        if (source != null && source != selectedSource) {
            selectSource(source);
        }
    }

    private void loadBlockTextures() {
        statusBar.showActivity(MinecraftClientJar.isCached() ? "Loading block textures..." : "Downloading block textures...");
        BlockTextures.shared().whenComplete((textures, error) -> EventQueue.invokeLater(() -> applyBlockTextures(textures, error)));
    }

    private void applyBlockTextures(BlockTextures textures, Throwable error) {
        if (disposed) {
            return;
        }
        if (error != null) {
            Throwable reason = error.getCause() == null ? error : error.getCause();
            statusBar.showError("Block textures unavailable: " + NoiseExplorerText.readableError(reason));
            return;
        }
        blockTextures = textures;
        statusBar.showActivity("");
        // The first layer may still be loading without textures, so it has to be reloaded even before it shows.
        if (selectedSource != null) {
            loadSelectedSource();
        }
    }

    private void applyCatalog(long revision, List<NoiseSource> sources, PaletteCatalog paletteCatalog, Throwable error) {
        if (disposed || revision != catalogLoadRevision.get()) {
            return;
        }
        catalogLoading = false;
        packSources = sources;
        if (paletteCatalog != null) {
            paletteNavigator.showCatalog(paletteCatalog);
        }
        if (error != null) {
            catalogLabel.setForeground(StudioTheme.ERROR);
            catalogLabel.setText("Pack catalog unavailable");
        } else {
            catalogLabel.setForeground(StudioTheme.SECONDARY_TEXT);
            catalogLabel.setText(catalogSummary(sources));
        }
        boolean reloadSelectedPack = false;
        if (error == null
                && selectedSource != null
                && selectedSource.category().isFromPack()) {
            NoiseSource replacement = NoiseSource.findById(selectedSource.id(), sources);
            if (replacement == null) {
                failRemovedPackSource(selectedSource);
            } else {
                selectedSource = replacement;
                reloadSelectedPack = true;
            }
        }
        populateSourceList();
        if (reloadSelectedPack) {
            loadSelectedSource();
        }
        if (error == null && awaitingInitialPackSource && !sources.isEmpty()) {
            awaitingInitialPackSource = false;
            selectInitialPackSource(sources);
        }
    }

    private void selectInitialPackSource(List<NoiseSource> sources) {
        NoiseSource requested = requestedPaletteBiome == null ? null : NoiseSource.firstPaletteOf(requestedPaletteBiome, sources);
        NoiseSource initial = requested == null ? sources.get(0) : requested;
        if (!sourceList.select(initial.id())) {
            selectSource(initial);
        }
    }

    private String catalogSummary(List<NoiseSource> sources) {
        if (mode == ExplorerMode.NOISE) {
            return sources.isEmpty() ? "No active pack generators" : sources.size() + " pack generators";
        }
        if (resolveEngine() == null) {
            return "Open a studio world to see its palettes";
        }
        long biomes = sources.stream().map(NoiseSource::rawName).distinct().count();
        return sources.size() + " palettes in " + biomes + " biomes";
    }

    private void failRemovedPackSource(NoiseSource removedSource) {
        sourceLoadRevision.incrementAndGet();
        refinementTimer.stop();
        viewRevision++;
        renderCoordinator.cancel(viewRevision);
        selectedSource = null;
        clearSampler();
        renderResult = null;
        crossfade.clear();
        sourceLoading = false;
        rendering = false;
        errorMessage = "Pack source removed during hotload: " + removedSource.text();
        selectedLabel.setText("No source selected");
        sourceList.clearSelection();
        refreshStatus();
        repaint();
    }

    private void populateSourceList() {
        if (!EventQueue.isDispatchThread()) {
            EventQueue.invokeLater(this::populateSourceList);
            return;
        }
        if (mode == ExplorerMode.PALETTES) {
            return;
        }
        sourceList.show(fixedSources, packSources, selectedSource == null ? null : selectedSource.id());
    }

    private void selectSource(NoiseSource source) {
        if (disposed || source == null || (source == selectedSource && (sampler != null || sourceLoading))) {
            return;
        }
        selectedSource = source;
        paletteDepth = 0;
        selectedLabel.setText(source.selectionLabel());
        if (source.isPalette()) {
            paletteNavigator.markSelected(source.palette());
        }
        loadSelectedSource();
    }

    private void loadSelectedSource() {
        NoiseSource source = selectedSource;
        if (disposed || source == null) {
            return;
        }
        long revision = sourceLoadRevision.incrementAndGet();
        long requestedSeed = seed;
        int requestedDepth = paletteDepth;
        refinementTimer.stop();
        viewRevision++;
        renderCoordinator.cancel(viewRevision);
        sampler = null;
        crossfade.hold(renderResult);
        renderResult = null;
        sourceLoading = true;
        rendering = false;
        errorMessage = null;
        if (display.showsTerrain()) {
            terrainView.hide();
            terrainViewport.showLoading("Loading " + source.text());
        }
        refreshStatus();
        repaint();
        ExplorerWorkers.submitLatest(sourceExecutor, () -> {
            try {
                NoiseSource.Loaded loaded = source.factory().create(requestedSeed, requestedDepth);
                if (loaded == null || loaded.sampler() == null) {
                    throw new IllegalStateException("Noise source returned no sampler: " + source.rawName());
                }
                EventQueue.invokeLater(() -> applyLoadedSource(revision, source, loaded));
            } catch (Throwable error) {
                IrisLogging.reportError(error);
                EventQueue.invokeLater(() -> applySourceError(revision, source, error));
            }
        });
    }

    private void applyLoadedSource(long revision, NoiseSource source, NoiseSource.Loaded loaded) {
        if (disposed || revision != sourceLoadRevision.get() || selectedSource != source) {
            return;
        }
        sampler = loaded.sampler();
        samplerBlockRange = loaded.blockRange();
        palettePreview = loaded.palettePreview();
        refreshTerrainControls();
        showPaletteInspector();
        sourceLoading = false;
        errorMessage = null;
        renderResult = null;
        refreshStatus();
        requestPreview();
    }

    private void applySourceError(long revision, NoiseSource source, Throwable error) {
        if (disposed || revision != sourceLoadRevision.get() || selectedSource != source) {
            return;
        }
        clearSampler();
        crossfade.clear();
        sourceLoading = false;
        rendering = false;
        errorMessage = NoiseExplorerText.readableError(error);
        if (display.showsTerrain()) {
            terrainViewport.showMessage("Could not load " + source.text());
        }
        refreshStatus();
        repaint();
    }

    private void clearSampler() {
        sampler = null;
        samplerBlockRange = null;
        palettePreview = null;
        refreshTerrainControls();
        showPaletteInspector();
    }

    private void showPaletteInspector() {
        if (palettePreview == null) {
            paletteInspector.hideInspector();
        } else {
            paletteInspector.showPreview(palettePreview);
        }
        if (paletteInspector.getParent() != null) {
            paletteInspector.getParent().revalidate();
        }
    }

    private NoiseColorScale activeColorScale() {
        return activeColorScale(FULL_DETAIL_SAMPLE_STEP);
    }

    // A coarse frame's sample stands for a whole square of pixels, so texture pixels would show magnified there.
    private NoiseColorScale activeColorScale(int sampleStep) {
        PaletteLayerPreview preview = palettePreview;
        if (preview == null) {
            NoiseSource.BlockRange blockRange = samplerBlockRange;
            return blockRange == null ? palette : new BlockHeightColorScale(palette, blockRange.lowest(), blockRange.highest());
        }
        boolean showTexturePixels = viewport.blocksPerPixel() * sampleStep <= TEXTURE_PIXELS_MAX_BLOCKS_PER_PIXEL;
        return new PaletteLayerScale(paletteInspector.selectedView(), preview, palette, showTexturePixels);
    }

    private void applySeed() {
        String rawSeed = seedField.getText().trim();
        try {
            long nextSeed = Long.parseLong(rawSeed);
            seedField.putClientProperty(FlatClientProperties.OUTLINE, null);
            if (nextSeed == seed) {
                return;
            }
            seed = nextSeed;
            if (selectedSource != null && selectedSource.usesSeed()) {
                loadSelectedSource();
            }
        } catch (NumberFormatException error) {
            seedField.putClientProperty(FlatClientProperties.OUTLINE, FlatClientProperties.OUTLINE_ERROR);
            statusBar.showError("Seed must be a whole number");
        }
    }

    private void requestPreview() {
        if (display.showsTerrain()) {
            requestTerrain();
            return;
        }
        if (disposed || sampler == null || getWidth() < 1 || renderHeight() < 1) {
            repaint();
            return;
        }
        refinementTimer.stop();
        viewRevision++;
        int sampleStep = NoiseRenderCoordinator.sampleStepForBudget(
                getWidth(),
                renderHeight(),
                renderBudget.interactive(lastTimedFrame, getWidth(), renderHeight())
        );
        interactiveFrame = requestRender(sampleStep);
    }

    private void showAs(NoiseDisplay nextDisplay) {
        if (nextDisplay == display) {
            return;
        }
        display = nextDisplay;
        displayButtons.get(nextDisplay).setSelected(true);
        terrainPane.setVisible(nextDisplay.showsTerrain());
        refreshTerrainControls();
        revalidate();
        if (!nextDisplay.showsTerrain()) {
            terrainView.hide();
            requestFocusInWindow();
            requestPreview();
            refreshStatus();
            return;
        }
        // Turns around the middle of the flat view, so switching to 3D shows the same stretch of noise.
        terrainView.centerOn(viewport.centerX(), viewport.centerZ());
        requestTerrain();
        terrainViewport.requestFocusInWindow();
        refreshStatus();
    }

    private void requestTerrain() {
        NoiseProvider terrainNoise = sampler;
        if (disposed || !display.showsTerrain() || terrainNoise == null) {
            return;
        }
        double waterLevel = samplerBlockRange == null ? Double.NaN : 0D;
        TerrainSampling sampling = TerrainSampling.ofNoise(terrainNoise, terrainHeights(), activeColorScale(), waterLevel);
        if (!terrainViewport.isShowingScene()) {
            terrainViewport.showLoading("Sampling " + (selectedSource == null ? "noise" : selectedSource.text()));
        }
        terrainView.show(sampling);
    }

    // Noise measured in blocks is its own height; any other noise is stretched from its colour range up to the chosen height.
    private DoubleUnaryOperator terrainHeights() {
        if (samplerBlockRange != null) {
            return value -> value;
        }
        NoiseColorScale colorScale = activeColorScale();
        double lowest = colorScale.minimum();
        double span = colorScale.maximum() - lowest;
        double heightBlocks = heightSlider.blocks();
        return value -> (value - lowest) / span * heightBlocks;
    }

    /**
     * Keeps the 3D views clear of a panel floating over the explorer's left side.
     */
    void setCoveredLeftWidth(int width) {
        terrainViewport.setCoveredLeftWidth(width);
    }

    // Draws one frame at a time while the view moves, so each frame finishes and the next one starts from where the view is by then.
    private void requestInteractiveFrame() {
        repaint();
        if (isInteractiveFrameInFlight()) {
            interactiveFramePending = true;
            return;
        }
        requestPreview();
    }

    private boolean isInteractiveFrameInFlight() {
        return interactiveFrame != null && interactiveFrame.revision() == viewRevision;
    }

    private void requestRefinement() {
        if (disposed || sampler == null || getWidth() < 1 || renderHeight() < 1) {
            return;
        }
        NoiseRenderCoordinator.Result currentResult = renderResult;
        if (currentResult == null || currentResult.request().revision() != viewRevision) {
            return;
        }
        long sampleBudget = renderBudget.refined(currentResult, getWidth(), renderHeight());
        int sampleStep = NoiseRenderCoordinator.nextRefinementStep(
                getWidth(),
                renderHeight(),
                currentResult.request().sampleStep(),
                sampleBudget
        );
        if (sampleStep >= currentResult.request().sampleStep()) {
            return;
        }
        requestRender(sampleStep);
    }

    private NoiseRenderCoordinator.Request requestRender(int sampleStep) {
        NoiseRenderCoordinator.Request request = new NoiseRenderCoordinator.Request(
                viewRevision,
                sampler,
                viewport,
                activeColorScale(sampleStep),
                getWidth(),
                renderHeight(),
                sampleStep
        );
        renderCoordinator.request(request);
        return request;
    }

    private void installInputHandlers() {
        addMouseListener(viewportMouse);
        addMouseMotionListener(viewportMouse);
        addMouseWheelListener(viewportMouse);
        addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent event) {
                resizeTimer.restart();
            }
        });
    }

    // A hotload replaces the engine; the explorer stays on the world it was opened for.
    private Engine engineAfterHotload() {
        return MapHost.findEngine(paletteStart == null ? null : paletteStart.worldId());
    }

    void resetViewport() {
        if (display.showsTerrain()) {
            terrainViewport.resetCamera();
            return;
        }
        viewport = initialViewport;
        requestPreview();
    }

    private void handleHotload() {
        Engine refreshedEngine = engineAfterHotload();
        EventQueue.invokeLater(() -> {
            if (disposed) {
                return;
            }
            if (refreshedEngine != null && !refreshedEngine.isClosed()) {
                activeEngine = refreshedEngine;
            }
            loadCatalog();
            if (selectedSource != null && selectedSource.category() == NoiseCategory.CUSTOM) {
                loadSelectedSource();
            }
        });
    }

    void close() {
        if (disposed) {
            return;
        }
        disposed = true;
        if (locationTracker != null) {
            locationTracker.stop();
        }
        refinementTimer.stop();
        resizeTimer.stop();
        crossfade.clear();
        MapHost.unregisterHotloadHook(hotloadHook);
        sourceLoadRevision.incrementAndGet();
        catalogLoadRevision.incrementAndGet();
        sourceExecutor.shutdownNow();
        catalogExecutor.shutdownNow();
        renderCoordinator.close();
        terrainView.close();
        terrainWorkers.shutdownNow();
        terrainSamplers.shutdownNow();
        terrainViewport.close();
    }

    @Override
    protected void paintComponent(Graphics graphics) {
        super.paintComponent(graphics);
        Graphics2D canvas = (Graphics2D) graphics.create();
        try {
            canvas.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            canvas.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            int renderHeight = renderHeight();
            NoiseExplorerOverlay.drawEmptyState(canvas, getWidth(), renderHeight);
            if (renderResult != null) {
                NoiseFramePainter.drawLatestFrame(canvas, renderResult, viewport, getWidth(), renderHeight, mode == ExplorerMode.PALETTES);
            }
            NoiseFramePainter.drawOutgoingFrame(canvas, crossfade, viewport, getWidth(), renderHeight, mode == ExplorerMode.PALETTES);
            NoiseExplorerOverlay.drawCrosshair(canvas, getWidth(), renderHeight);
            NoiseExplorerOverlay.drawLegend(canvas, getWidth(), activeColorScale());
        } finally {
            canvas.dispose();
        }
    }

    // Returns true when the view moved while the frame rendered, after starting the frame for where it is now.
    private boolean finishInteractiveFrame(NoiseRenderCoordinator.Request finishedRequest) {
        if (finishedRequest != interactiveFrame) {
            return false;
        }
        interactiveFrame = null;
        if (!interactiveFramePending) {
            return false;
        }
        interactiveFramePending = false;
        requestPreview();
        return true;
    }

    private void refreshStatus() {
        if (errorMessage != null) {
            statusBar.showError("Error: " + errorMessage);
        } else {
            statusBar.showSummary(primaryStatus());
        }
        refreshPointerStatus();
    }

    // Only the status bar changes when the pointer moves, so moving the mouse never redraws the map.
    private void refreshPointerStatus() {
        if (display.showsTerrain()) {
            statusBar.showPosition(TERRAIN_CAMERA_HINT);
            statusBar.showActivity(NoiseExplorerText.terrainActivity(terrainView.pendingTiles()));
            return;
        }
        int renderHeight = renderHeight();
        Point currentPointer = viewportMouse.pointer();
        double screenX = currentPointer == null ? getWidth() / 2D : currentPointer.getX();
        double screenZ = currentPointer == null ? renderHeight / 2D : Math.min(currentPointer.getY(), renderHeight);
        double worldX = viewport.worldX(screenX, getWidth());
        double worldZ = viewport.worldZ(screenZ, renderHeight);
        statusBar.showPosition(String.format(Locale.ROOT, "X %.1f  Z %.1f   %s blocks/px", worldX, worldZ,
                NoiseExplorerText.formatScale(viewport.blocksPerPixel())));
        statusBar.showActivity(pointerDetail(worldX, worldZ));
    }

    private String pointerDetail(double worldX, double worldZ) {
        if (catalogLoading && renderResult == null) {
            return "Loading catalog...";
        }
        return NoiseExplorerText.flatPointerDetail(renderResult, palettePreview, worldX, worldZ);
    }

    private String primaryStatus() {
        if (display.showsTerrain()) {
            return NoiseExplorerText.terrainSummary(selectedSource, seed, sourceLoading, terrainView.detailStep());
        }
        return NoiseExplorerText.flatSummary(selectedSource, seed, sourceLoading, rendering, renderResult);
    }

    private int renderHeight() {
        return Math.max(1, getHeight());
    }

    private final class PaletteInspectorListener implements PaletteInspectorPanel.Listener {
        @Override
        public void onViewChanged(PaletteLayerScale.View view) {
            requestPreview();
        }

        @Override
        public void onDepthChanged(int depth) {
            if (depth == paletteDepth) {
                return;
            }
            paletteDepth = depth;
            loadSelectedSource();
        }
    }

    private final class ViewportMouseListener implements NoiseViewportMouse.Listener {
        @Override
        public void pressed() {
            requestFocusInWindow();
        }

        @Override
        public void panned(double deltaX, double deltaZ) {
            viewport = viewport.panPixels(deltaX, deltaZ);
        }

        @Override
        public void zoomed(int screenX, int screenZ, double factor) {
            viewport = viewport.zoomAt(screenX, Math.min(screenZ, renderHeight()), getWidth(), renderHeight(), factor);
        }

        @Override
        public void redrawNeeded() {
            requestInteractiveFrame();
        }

        @Override
        public void pointerMoved() {
            refreshPointerStatus();
        }
    }

    private final class RenderListener implements NoiseRenderCoordinator.Listener {
        @Override
        public void onRenderStarted(NoiseRenderCoordinator.Request request) {
            EventQueue.invokeLater(() -> {
                if (!disposed && request.revision() == viewRevision) {
                    rendering = true;
                    refreshStatus();
                }
            });
        }

        @Override
        public void onRenderCompleted(NoiseRenderCoordinator.Result result) {
            EventQueue.invokeLater(() -> {
                if (disposed || result.request().revision() != viewRevision) {
                    return;
                }
                rendering = false;
                errorMessage = null;
                renderResult = result;
                lastTimedFrame = result;
                crossfade.reveal();
                repaint();
                refreshStatus();
                if (finishInteractiveFrame(result.request())) {
                    return;
                }
                if (result.request().sampleStep() <= 1) {
                    return;
                }
                long nextBudget = renderBudget.refined(result, getWidth(), renderHeight());
                int nextStep = NoiseRenderCoordinator.nextRefinementStep(
                        result.request().width(),
                        result.request().height(),
                        result.request().sampleStep(),
                        nextBudget
                );
                if (nextStep < result.request().sampleStep()) {
                    refinementTimer.restart();
                }
            });
        }

        @Override
        public void onRenderFailed(NoiseRenderCoordinator.Request request, Throwable error) {
            IrisLogging.reportError(error);
            EventQueue.invokeLater(() -> {
                if (disposed || request.revision() != viewRevision) {
                    return;
                }
                if (request == interactiveFrame) {
                    interactiveFrame = null;
                    interactiveFramePending = false;
                }
                rendering = false;
                errorMessage = NoiseExplorerText.readableError(error);
                repaint();
                refreshStatus();
            });
        }
    }

    private enum ExplorerMode {
        NOISE,
        PALETTES
    }
}
