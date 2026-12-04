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

import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.studio.map.components.MapTileRenderer;
import art.arcane.iris.studio.map.components.MapLabels;
import art.arcane.iris.studio.map.components.MapLayer;
import art.arcane.iris.studio.map.components.MapStyle;
import art.arcane.iris.studio.map.components.PickDisplay;
import art.arcane.iris.studio.map.components.TileType;
import art.arcane.iris.studio.view.GuiMarker;
import art.arcane.iris.studio.view.GuiOverlay;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.volmlib.util.format.Form;

import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import java.awt.EventQueue;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.RenderingHints;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * The tile map of the map window: draws the chosen view of the world and lets you drag, zoom and inspect it.
 */
final class MapCanvas extends JPanel {
    private static final long serialVersionUID = 2094606939770332040L;
    private static final int EMPTY_ICON_SIZE = 40;
    private static final double DEFAULT_BLOCKS_PER_PIXEL = 4D;
    private static final double WHEEL_ZOOM_EXPONENT = 0.08D;
    private static final double KEYBOARD_ZOOM_FACTOR = 1.189207115002721D;
    private static final int LEGEND_REFRESH_MILLIS = 200;

    private final UUID worldId;
    private final UUID openerId;
    private final Listener listener;
    private final VisionRenderController controller;
    private final StudioStatusBar statusBar = new StudioStatusBar();
    private final Runnable hotloadHook;
    private final Timer hoverTimer;
    private final Timer markerTimer;
    private final Timer notificationTimer;
    private final Timer provisionalTimer;
    private final Timer legendTimer;
    private final MapNotifications notifications = new MapNotifications();
    private final MapTileLayer tileLayer = new MapTileLayer();

    private Engine engine;
    private MapTileRenderer renderer;
    private GuiOverlay overlay;
    private boolean waterOverlay = true;
    private VisionRenderController.Frame renderFrame;
    private MapStyle style = MapStyle.PLAIN;
    private TileType currentType = TileType.BIOME;
    private String previewRegionKey;
    private PickDisplay pickDisplay = PickDisplay.PICKS;
    private String viewLabel = MapView.BIOMES.label();
    private List<GuiMarker> players = List.of();
    private List<GuiMarker> entities = List.of();
    private QuickHover quickHover;
    private MapHoverProbe.Details hoverDetails;
    private Point cursor;
    private Point dragOrigin;
    private double centerX;
    private double centerZ;
    private long contentRevision = 1L;
    private long previousPaintStartedNanos;
    private double blocksPerPixel = DEFAULT_BLOCKS_PER_PIXEL;
    private int paintCadenceFps;
    private boolean grid;
    private boolean entitiesVisible;
    private boolean follow;
    private boolean help;
    private int coveredLeftWidth;
    private boolean debug;
    private boolean detailedHover;
    private boolean active = true;
    private boolean closed;

    MapCanvas(Engine engine, UUID worldId, UUID openerId, Listener listener) {
        this.engine = Objects.requireNonNull(engine, "engine");
        this.worldId = worldId;
        this.openerId = openerId;
        this.listener = Objects.requireNonNull(listener, "listener");
        this.renderer = new MapTileRenderer(engine);
        this.overlay = MapHost.overlayFor(engine, openerId);
        this.controller = new VisionRenderController(this::onTilesChanged);
        this.hotloadHook = () -> EventQueue.invokeLater(this::refreshContent);

        setBackground(StudioTheme.EDITOR_BACKGROUND);
        setFocusable(true);
        installMouseHandlers();
        addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent event) {
                requestRender();
            }
        });

        this.hoverTimer = singleShotTimer(90, this::requestHover);
        this.legendTimer = singleShotTimer(LEGEND_REFRESH_MILLIS, this::publishLegend);
        this.markerTimer = new Timer(650, event -> refreshMarkers());
        this.markerTimer.setCoalesce(true);
        this.notificationTimer = new Timer(200, event -> expireNotifications());
        this.notificationTimer.setCoalesce(true);
        this.provisionalTimer = new Timer(500, event -> {
            if (!closed && active) {
                controller.retryProvisional(renderFrame);
            }
        });
        MapHost.registerHotloadHook(hotloadHook);
        markerTimer.start();
        notificationTimer.start();
        provisionalTimer.start();
    }

    StudioStatusBar statusBar() {
        return statusBar;
    }

    Engine engine() {
        return engine;
    }

    double centerX() {
        return centerX;
    }

    double centerZ() {
        return centerZ;
    }

    boolean isGridVisible() {
        return grid;
    }

    boolean areEntitiesVisible() {
        return entitiesVisible;
    }

    boolean isFollowing() {
        return follow;
    }

    MapStyle style() {
        return style;
    }

    void start() {
        refreshMarkers();
        requestRender();
    }

    void centerOn(double worldX, double worldZ) {
        centerX = worldX;
        centerZ = worldZ;
        requestRender();
    }

    void showView(MapView view) {
        if (!view.isTileMap()) {
            return;
        }
        viewLabel = view.label();
        TileType nextType = view == MapView.REGIONS && previewRegionKey != null ? TileType.REGION_PREVIEW : view.renderType();
        if (nextType == currentType) {
            return;
        }
        currentType = nextType;
        if (currentType != TileType.HEIGHT) {
            style = style.withHeightRange(null);
        }
        requestRender();
    }

    /**
     * Shows the given region's biomes everywhere in the region view, as if every spot belonged to it; null shows the
     * regions themselves again.
     */
    void previewRegion(String regionKey) {
        if (Objects.equals(regionKey, previewRegionKey)) {
            return;
        }
        previewRegionKey = regionKey;
        if (currentType.isRegionView()) {
            currentType = regionKey == null ? TileType.REGION : TileType.REGION_PREVIEW;
            requestRender();
        }
    }

    PickDisplay pickDisplay() {
        return pickDisplay;
    }

    /**
     * Draws the region or biome view's picks, the noise that picks them, or both.
     */
    void showPicksAs(PickDisplay display) {
        if (display == pickDisplay) {
            return;
        }
        pickDisplay = display;
        if (currentType.drawsPickNoise()) {
            requestRender();
        }
    }

    MapCensus.ViewArea viewArea() {
        return new MapCensus.ViewArea(screenToWorldX(0D), screenToWorldZ(0D), screenToWorldX(getWidth()),
                screenToWorldZ(getHeight()));
    }

    private MapLayer currentLayer() {
        return switch (currentType) {
            case BIOME -> MapLayer.biomes(pickDisplay, waterOverlay);
            case REGION -> MapLayer.regions(pickDisplay);
            case REGION_PREVIEW -> MapLayer.regionPreview(previewRegionKey, pickDisplay);
            default -> MapLayer.of(currentType);
        };
    }

    String legendTitle() {
        return currentType == TileType.REGION ? "Regions in view" : "Biomes in view";
    }

    // Tiles keep loading in the background only for the view on screen; a hidden canvas stops asking for new ones.
    void setActive(boolean nextActive) {
        if (closed || active == nextActive) {
            return;
        }
        active = nextActive;
        if (active) {
            markerTimer.start();
            provisionalTimer.start();
            requestRender();
        } else {
            controller.suspend();
            hoverTimer.stop();
            legendTimer.stop();
            markerTimer.stop();
            provisionalTimer.stop();
            clearHover();
        }
    }

    void refreshContent() {
        if (closed) {
            return;
        }
        if (!ensureEngine()) {
            notifyUser("No active Iris engine");
            return;
        }
        renderer = new MapTileRenderer(engine);
        overlay = MapHost.overlayFor(engine, openerId);
        contentRevision++;
        requestRender();
        notifyUser("Refreshing");
        listener.onTogglesChanged();
        listener.onContentRefreshed();
    }

    void toggleShading() {
        applyStyle(style.withShading(!style.shading()));
        notifyUser(style.shading() ? "Terrain shading on" : "Terrain shading off");
        listener.onTogglesChanged();
    }

    boolean isWaterOverlayEnabled() {
        return waterOverlay;
    }

    void toggleWaterOverlay() {
        waterOverlay = !waterOverlay;
        if (currentType == TileType.BIOME) {
            requestRender();
        }
        listener.onTogglesChanged();
    }

    void toggleRegionBorders() {
        applyStyle(style.withRegionBorders(!style.regionBorders()));
        notifyUser(style.regionBorders() ? "Region borders on" : "Region borders off");
        listener.onTogglesChanged();
    }

    /**
     * Highlights the biome or region, or clears the highlight when it is the one already highlighted.
     */
    void toggleHighlight(MapLabels.Label label) {
        if (label == null) {
            return;
        }
        MapStyle.Highlight current = style.highlight();
        if (current != null && current.kind() == label.kind() && current.key().equals(label.key())) {
            clearHighlight();
            return;
        }
        applyStyle(style.withHighlight(new MapStyle.Highlight(label.kind(), label.key(), label.name())));
        notifyUser("Highlighting " + label.name() + " · Esc clears");
    }

    void highlightUnderCursor() {
        VisionRenderController.TilePixel pixel = cursor == null ? null : tilePixelAt(cursor);
        if (pixel == null) {
            notifyUser("Point at the map to highlight what is there");
            return;
        }
        toggleHighlight(pixel.subject());
    }

    /**
     * Esc steps back one layer of emphasis: the highlight first, then the help.
     */
    void dismissEmphasis() {
        if (style.highlight() != null) {
            clearHighlight();
        } else if (help) {
            toggleHelp();
        }
    }

    private void clearHighlight() {
        applyStyle(style.withHighlight(null));
        notifyUser("Highlight cleared");
    }

    private void applyStyle(MapStyle next) {
        boolean heightsWereNeeded = needsHeights();
        style = next;
        if (needsHeights() != heightsWereNeeded) {
            requestRender();
        } else {
            tileLayer.invalidate();
            repaint();
        }
        scheduleLegendUpdate();
    }

    private boolean needsHeights() {
        return style.shading() || currentType == TileType.HEIGHT;
    }

    void toggleGrid() {
        grid = !grid;
        repaint();
        notifyUser(grid ? "Grid on" : "Grid off");
        listener.onTogglesChanged();
    }

    void toggleEntities() {
        entitiesVisible = !entitiesVisible;
        if (entitiesVisible) {
            refreshMarkers();
        } else {
            entities = List.of();
            repaint();
        }
        notifyUser(entitiesVisible ? "Entities on" : "Entities off");
        listener.onTogglesChanged();
    }

    void toggleFollow() {
        follow = !follow;
        if (follow && players.isEmpty()) {
            follow = false;
            notifyUser("No player in this world");
        } else if (follow) {
            GuiMarker player = players.get(0);
            centerOn(player.worldX(), player.worldZ());
            notifyUser("Following " + player.label());
        } else {
            notifyUser("Stopped following");
        }
        listener.onTogglesChanged();
    }

    /**
     * Keeps the help, debug and notification cards clear of a panel floating over the map's left side.
     */
    void setCoveredLeftWidth(int width) {
        if (width == coveredLeftWidth) {
            return;
        }
        coveredLeftWidth = width;
        repaint();
    }

    void toggleHelp() {
        help = !help;
        repaint();
    }

    void toggleDebug() {
        debug = !debug;
        repaint();
    }

    void setDetailedHover(boolean detailed) {
        if (detailedHover != detailed) {
            detailedHover = detailed;
            repaint();
        }
    }

    void zoomIn() {
        changeZoom(1D / KEYBOARD_ZOOM_FACTOR, cursor);
    }

    void zoomOut() {
        changeZoom(KEYBOARD_ZOOM_FACTOR, cursor);
    }

    void resetZoom() {
        changeZoom(DEFAULT_BLOCKS_PER_PIXEL / blocksPerPixel, null);
        notifyUser("Zoom reset");
    }

    void close() {
        if (closed) {
            return;
        }
        closed = true;
        hoverTimer.stop();
        legendTimer.stop();
        markerTimer.stop();
        notificationTimer.stop();
        provisionalTimer.stop();
        MapHost.unregisterHotloadHook(hotloadHook);
        controller.close();
    }

    private static Timer singleShotTimer(int delay, Runnable task) {
        Timer timer = new Timer(delay, event -> task.run());
        timer.setRepeats(false);
        timer.setCoalesce(true);
        return timer;
    }

    private void installMouseHandlers() {
        MouseAdapter handler = new MouseAdapter() {
            @Override
            public void mouseMoved(MouseEvent event) {
                cursor = event.getPoint();
                setDetailedHover(event.isShiftDown());
                showQuickHover();
                hoverTimer.restart();
                refreshStatus();
            }

            @Override
            public void mouseDragged(MouseEvent event) {
                cursor = event.getPoint();
                if (dragOrigin == null) {
                    return;
                }
                centerX += (dragOrigin.x - event.getX()) * blocksPerPixel;
                centerZ += (dragOrigin.y - event.getY()) * blocksPerPixel;
                dragOrigin = event.getPoint();
                stopFollowing();
                clearHover();
                requestRender();
            }

            @Override
            public void mouseWheelMoved(MouseWheelEvent event) {
                cursor = event.getPoint();
                changeZoom(Math.pow(2D, event.getPreciseWheelRotation() * WHEEL_ZOOM_EXPONENT), cursor);
                event.consume();
            }

            @Override
            public void mousePressed(MouseEvent event) {
                requestFocusInWindow();
                cursor = event.getPoint();
                if (event.isPopupTrigger()) {
                    showContextMenu(event);
                } else if (SwingUtilities.isLeftMouseButton(event)) {
                    dragOrigin = event.getPoint();
                }
            }

            @Override
            public void mouseReleased(MouseEvent event) {
                dragOrigin = null;
                if (event.isPopupTrigger()) {
                    showContextMenu(event);
                }
            }

            @Override
            public void mouseClicked(MouseEvent event) {
                cursor = event.getPoint();
                if (!SwingUtilities.isLeftMouseButton(event)) {
                    return;
                }
                if (event.isControlDown()) {
                    teleportTo(event.getPoint());
                } else if (event.isAltDown()) {
                    openInEditor(event.getPoint());
                } else if (event.getClickCount() == 2) {
                    showPalettesAt(event.getPoint());
                }
            }

            @Override
            public void mouseEntered(MouseEvent event) {
                cursor = event.getPoint();
            }

            @Override
            public void mouseExited(MouseEvent event) {
                cursor = null;
                clearHover();
                hoverTimer.stop();
                refreshStatus();
                repaint();
            }
        };
        addMouseListener(handler);
        addMouseMotionListener(handler);
        addMouseWheelListener(handler);
    }

    private void showContextMenu(MouseEvent event) {
        Point point = event.getPoint();
        int blockX = floorWorldCoordinate(screenToWorldX(point.x));
        int blockZ = floorWorldCoordinate(screenToWorldZ(point.y));
        JPopupMenu menu = new JPopupMenu();
        MapHighlightMenu.addHighlightItems(menu, tilePixelAt(point), style.highlight(), this::toggleHighlight,
                this::clearHighlight);
        menu.add(MapHighlightMenu.menuItem("Show palettes here", () -> showPalettesAt(point)));
        menu.add(MapHighlightMenu.menuItem("Teleport here", () -> teleportTo(point)));
        menu.add(MapHighlightMenu.menuItem(currentType == TileType.REGION ? "Open region file" : "Open biome file", () -> openInEditor(point)));
        menu.addSeparator();
        menu.add(MapHighlightMenu.menuItem("Copy coordinates (" + blockX + ", " + blockZ + ")", () -> copyCoordinates(blockX, blockZ)));
        menu.show(this, point.x, point.y);
    }

    private void copyCoordinates(int blockX, int blockZ) {
        Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(blockX + " " + blockZ), null);
        notifyUser("Copied " + blockX + ", " + blockZ);
    }

    private void showPalettesAt(Point point) {
        listener.onShowPalettesAt(screenToWorldX(point.x), screenToWorldZ(point.y));
    }

    void findSurfaceBiome(double worldX, double worldZ, Consumer<String> onFound) {
        Engine probeEngine = engine;
        controller.submitProbe(renderFrame, () -> {
            IrisBiome biome = probeEngine.getSurfaceBiome(floorWorldCoordinate(worldX), floorWorldCoordinate(worldZ));
            return biome == null ? null : biome.getLoadKey();
        }, onFound);
    }

    @Override
    protected void paintComponent(Graphics graphics) {
        long started = System.nanoTime();
        if (previousPaintStartedNanos > 0L) {
            long interval = started - previousPaintStartedNanos;
            paintCadenceFps = interval > 2_000_000_000L
                    ? 0
                    : (int) Math.min(240L, Math.round(1_000_000_000D / Math.max(1L, interval)));
        }
        previousPaintStartedNanos = started;
        super.paintComponent(graphics);
        Graphics2D canvas = (Graphics2D) graphics.create();
        try {
            canvas.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            if (showsRiversWithoutHydrology()) {
                renderNoHydrology(canvas);
                return;
            }
            renderTiles(canvas);
            MapProjection projection = projection();
            if (grid) {
                MapCanvasPainter.drawGrid(canvas, projection);
            }
            canvas.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            MapCanvasPainter.drawMarkers(canvas, projection, players, entities, entitiesVisible, detailedHover ? cursor : null);
            renderLegend(canvas);
            if (help) {
                MapCanvasPainter.drawHelp(canvas, coveredLeftWidth);
            } else if (debug) {
                renderDebug(canvas);
            }
            renderHover(canvas);
            MapCanvasPainter.drawNotifications(canvas, getWidth(), getHeight(), coveredLeftWidth, notifications.messages());
        } catch (Exception error) {
            IrisLogging.debug("Vision paint failed: " + error.getClass().getSimpleName() + ": " + error.getMessage());
        } finally {
            canvas.dispose();
        }
    }

    private boolean showsRiversWithoutHydrology() {
        return currentType == TileType.RIVER && !engine.getComplex().getHydrologyRuntime().enabled();
    }

    private void renderNoHydrology(Graphics2D canvas) {
        canvas.setColor(StudioTheme.EDITOR_BACKGROUND);
        canvas.fillRect(0, 0, getWidth(), getHeight());
        EmptyState empty = new EmptyState(MapViewIcon.large(MapView.RIVERS, EMPTY_ICON_SIZE), "No rivers planned",
                "Enable hydrology in", "dimensions/" + engine.getDimension().getLoadKey() + ".json",
                "They appear here once the pack reloads.");
        empty.paint(canvas, this, coveredLeftWidth + (getWidth() - coveredLeftWidth) / 2, getHeight() / 2);
    }

    private void renderTiles(Graphics2D canvas) {
        canvas.drawImage(tileLayer.current(projection(), controller, renderFrame, style), 0, 0, null);
    }

    // The theme changed: the cached layer holds the old theme's background. JPanel's constructor calls this before
    // the layer exists, and a new layer starts stale anyway.
    @Override
    public void updateUI() {
        super.updateUI();
        if (tileLayer != null) {
            tileLayer.invalidate();
        }
    }

    private MapProjection projection() {
        return new MapProjection(centerX, centerZ, blocksPerPixel, getWidth(), getHeight());
    }

    private void renderLegend(Graphics2D canvas) {
        switch (currentType) {
            case HEIGHT -> MapCanvasPainter.drawHeightKey(canvas, getWidth(), getHeight(), currentHeightRange());
            case RIVER -> MapCanvasPainter.drawRiverKey(canvas, getWidth(), getHeight());
            default -> {
            }
        }
    }

    private void renderHover(Graphics2D canvas) {
        QuickHover quick = quickHover;
        if (quick == null) {
            return;
        }
        MapHoverProbe.Details details = hoverDetails;
        MapHoverCard card = MapHoverCard.of(quick.subject(), quick.region(), details, currentType, detailedHover,
                quick.worldX(), quick.worldZ());
        int screenX = (int) Math.round(worldToScreenX(quick.worldX())) + StudioTheme.scale(16);
        int screenY = (int) Math.round(worldToScreenZ(quick.worldZ()));
        card.paint(canvas, screenX, screenY, getWidth(), getHeight());
    }

    private void renderDebug(Graphics2D canvas) {
        List<String> lines = MapCanvasPainter.debugLines(controller.progress(renderFrame), renderFrame, paintCadenceFps);
        MapCanvasPainter.drawDebug(canvas, getWidth(), getHeight(), coveredLeftWidth, lines);
    }

    private void onTilesChanged() {
        if (closed || !active) {
            return;
        }
        tileLayer.invalidate();
        repaint();
        refreshStatus();
        scheduleLegendUpdate();
        if (quickHover != null && quickHover.subject() == null) {
            showQuickHover();
        }
    }

    // At most one count per interval however fast tiles arrive, so the legend stays live without costing frames.
    private void scheduleLegendUpdate() {
        if (!legendTimer.isRunning()) {
            legendTimer.start();
        }
    }

    private void publishLegend() {
        if (closed || !active) {
            return;
        }
        MapTileRenderer legendRenderer = renderer;
        TileType type = currentType;
        MapCensus.ViewArea area = viewArea();
        List<MapCensus.Share> shares = MapCensus.count(renderFrame, area, label -> legendRenderer.legendColor(label, type));
        listener.onLegendChanged(legendTitle(), shares, style.highlight());
        if (type == TileType.HEIGHT) {
            fitHeightColorsToView(area);
        }
    }

    // The height colours stretch over the heights on screen, so plains and mountains don't share one shade of green.
    private void fitHeightColorsToView(MapCensus.ViewArea area) {
        MapStyle.HeightRange measured = MapCensus.heightRange(renderFrame, area, renderer.defaultHeightRange().seaLevel());
        if (measured != null && !measured.equals(style.heightRange())) {
            applyStyle(style.withHeightRange(measured));
        }
    }

    private MapStyle.HeightRange currentHeightRange() {
        return style.heightRange() == null ? renderer.defaultHeightRange() : style.heightRange();
    }

    private void requestRender() {
        tileLayer.invalidate();
        if (closed || !active || getWidth() < 1 || getHeight() < 1 || !ensureEngine()) {
            repaint();
            return;
        }
        clearHover();
        VisionRenderController.RenderSpec spec = new VisionRenderController.RenderSpec(
                renderer,
                currentLayer(),
                contentRevision,
                centerX,
                centerZ,
                blocksPerPixel,
                getWidth(),
                getHeight(),
                needsHeights()
        );
        renderFrame = controller.request(spec);
        repaint();
        refreshStatus();
        scheduleLegendUpdate();
    }

    private void refreshStatus() {
        int viewWidthBlocks = (int) (blocksPerPixel * getWidth());
        int viewHeightBlocks = (int) (blocksPerPixel * getHeight());
        statusBar.showSummary(viewLabel + "   " + formatScale(blocksPerPixel) + " blocks/px   "
                + Form.f(viewWidthBlocks) + " × " + Form.f(viewHeightBlocks) + " blocks");
        VisionRenderController.Progress progress = controller.progress(renderFrame);
        boolean drawing = progress.completion() < 1D;
        statusBar.showActivity(drawing ? "Drawing " + progress.ready() + " of " + progress.total() + " tiles" : "");
        statusBar.showProgress(progress.completion());
        Point point = cursor;
        double worldX = point == null ? centerX : screenToWorldX(point.x);
        double worldZ = point == null ? centerZ : screenToWorldZ(point.y);
        statusBar.showPosition("X " + Form.f(floorWorldCoordinate(worldX)) + "   Z " + Form.f(floorWorldCoordinate(worldZ)));
    }

    private static String formatScale(double blocksPerPixel) {
        if (blocksPerPixel >= 1D) {
            return Form.f(blocksPerPixel, 1);
        }
        return "1/" + String.format(Locale.ROOT, "%.0f", 1D / blocksPerPixel);
    }

    private boolean ensureEngine() {
        Engine activeEngine = engine;
        if (activeEngine != null && !activeEngine.isClosed() && activeEngine.getComplex() != null) {
            return true;
        }
        try {
            Engine reacquired = MapHost.findEngine(worldId);
            if (reacquired == null || reacquired.isClosed() || reacquired.getComplex() == null) {
                return false;
            }
            engine = reacquired;
            renderer = new MapTileRenderer(reacquired);
            overlay = MapHost.overlayFor(reacquired, openerId);
            contentRevision++;
            return true;
        } catch (Exception error) {
            IrisLogging.debug("Vision engine reacquisition failed: " + error.getClass().getSimpleName() + ": " + error.getMessage());
            return false;
        }
    }

    private void refreshMarkers() {
        if (closed || overlay == null) {
            return;
        }
        try {
            List<GuiMarker> nextPlayers = overlay.players();
            players = nextPlayers == null ? List.of() : List.copyOf(nextPlayers);
            if (entitiesVisible) {
                overlay.requestEntities(next -> EventQueue.invokeLater(() -> {
                    if (!closed && entitiesVisible) {
                        entities = next == null ? List.of() : List.copyOf(next);
                        repaint();
                    }
                }));
            } else if (!entities.isEmpty()) {
                entities = List.of();
            }
            if (follow && !players.isEmpty()) {
                GuiMarker player = players.get(0);
                if (Math.abs(centerX - player.worldX()) > 0.5D || Math.abs(centerZ - player.worldZ()) > 0.5D) {
                    centerOn(player.worldX(), player.worldZ());
                }
            }
            if (active) {
                repaint();
            }
        } catch (Exception error) {
            IrisLogging.debug("Vision marker refresh failed: " + error.getClass().getSimpleName() + ": " + error.getMessage());
        }
    }

    private void requestHover() {
        Point point = cursor;
        VisionRenderController.Frame frame = renderFrame;
        Engine probeEngine = engine;
        if (closed || !active || point == null || frame == null || probeEngine == null || probeEngine.getComplex() == null) {
            return;
        }
        double worldX = screenToWorldX(point.x);
        double worldZ = screenToWorldZ(point.y);
        controller.submitProbe(
                frame,
                () -> MapHoverProbe.sample(probeEngine, worldX, worldZ, previewedRegion(), hoverExplainsBiomePick()),
                details -> {
                    QuickHover quick = quickHover;
                    if (quick != null && quick.worldX() == details.worldX() && quick.worldZ() == details.worldZ()) {
                        hoverDetails = details;
                        repaint();
                    }
                }
        );
    }

    // These views' hover card names the surface biome, so the whole way to it is worth looking up.
    private boolean hoverExplainsBiomePick() {
        return currentType.drawsPickNoise() || currentType == TileType.HEIGHT;
    }

    private String previewedRegion() {
        return currentType == TileType.REGION_PREVIEW ? previewRegionKey : null;
    }

    // The drawn tiles already know the biome and region under the cursor, so the card follows the mouse without waiting.
    private void showQuickHover() {
        Point point = cursor;
        if (point == null || dragOrigin != null) {
            return;
        }
        double worldX = screenToWorldX(point.x);
        double worldZ = screenToWorldZ(point.y);
        VisionRenderController.TilePixel pixel = tilePixelAt(point);
        quickHover = new QuickHover(worldX, worldZ, pixel == null ? null : pixel.subject(), pixel == null ? null : pixel.region());
        repaint();
    }

    private void clearHover() {
        quickHover = null;
        hoverDetails = null;
    }

    private VisionRenderController.TilePixel tilePixelAt(Point point) {
        VisionRenderController.Frame frame = renderFrame;
        return frame == null ? null : frame.pixelAt(screenToWorldX(point.x), screenToWorldZ(point.y));
    }

    private void stopFollowing() {
        if (follow) {
            follow = false;
            listener.onTogglesChanged();
        }
    }

    private void notifyUser(String message) {
        notifications.post(message, System.currentTimeMillis());
        repaint();
    }

    private void expireNotifications() {
        if (notifications.expire(System.currentTimeMillis())) {
            repaint();
        }
    }

    private void changeZoom(double factor, Point anchor) {
        if (!Double.isFinite(factor) || factor <= 0D) {
            return;
        }
        Point effectiveAnchor = anchor == null ? new Point(getWidth() / 2, getHeight() / 2) : anchor;
        VisionViewport next = new VisionViewport(centerX, centerZ, blocksPerPixel).zoomAt(
                effectiveAnchor.x,
                effectiveAnchor.y,
                getWidth(),
                getHeight(),
                factor,
                VisionRenderController.MINIMUM_VIEW_BLOCKS_PER_PIXEL,
                VisionRenderController.MAXIMUM_BLOCKS_PER_PIXEL
        );
        if (next.blocksPerPixel() == blocksPerPixel) {
            return;
        }
        centerX = next.centerX();
        centerZ = next.centerZ();
        blocksPerPixel = next.blocksPerPixel();
        stopFollowing();
        clearHover();
        requestRender();
    }

    private double screenToWorldX(double screenX) {
        return centerX + (screenX - getWidth() * 0.5D) * blocksPerPixel;
    }

    private double screenToWorldZ(double screenY) {
        return centerZ + (screenY - getHeight() * 0.5D) * blocksPerPixel;
    }

    private double worldToScreenX(double worldX) {
        return getWidth() * 0.5D + (worldX - centerX) / blocksPerPixel;
    }

    private double worldToScreenZ(double worldZ) {
        return getHeight() * 0.5D + (worldZ - centerZ) / blocksPerPixel;
    }

    private void openInEditor(Point point) {
        Engine activeEngine = engine;
        if (activeEngine == null || point == null) {
            return;
        }
        double worldX = screenToWorldX(point.x);
        double worldZ = screenToWorldZ(point.y);
        MapLayer layer = currentLayer();
        controller.submitProbe(
                renderFrame,
                () -> PackFileOpener.openAt(activeEngine, worldX, worldZ, layer),
                opened -> opened.ifPresent(fileName -> notifyUser("Opened " + fileName))
        );
    }

    private void teleportTo(Point point) {
        if (overlay == null || point == null) {
            notifyUser("No player in this world");
            return;
        }
        int worldX = floorWorldCoordinate(screenToWorldX(point.x));
        int worldZ = floorWorldCoordinate(screenToWorldZ(point.y));
        overlay.teleport(worldX, worldZ);
        notifyUser("Teleporting to " + worldX + ", " + worldZ);
    }

    static int floorWorldCoordinate(double coordinate) {
        return (int) StrictMath.floor(coordinate);
    }

    interface Listener {
        void onTogglesChanged();

        void onContentRefreshed();

        void onShowPalettesAt(double worldX, double worldZ);

        void onLegendChanged(String title, List<MapCensus.Share> shares, MapStyle.Highlight highlight);
    }

    private record QuickHover(double worldX, double worldZ, MapLabels.Label subject, MapLabels.Label region) {
    }
}
