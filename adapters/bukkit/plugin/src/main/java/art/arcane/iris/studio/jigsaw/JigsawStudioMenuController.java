package art.arcane.iris.studio.jigsaw;

import art.arcane.iris.localization.LegacyChatColor;
import art.arcane.iris.world.task.RegionScheduler;
import art.arcane.volmlib.util.inventorygui.UIPaneDecorator;
import art.arcane.volmlib.util.inventorygui.UIWindow;
import art.arcane.volmlib.util.inventorygui.WindowResolution;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import static art.arcane.iris.studio.jigsaw.JigsawStudioMenuFormat.activeVariant;
import static art.arcane.iris.studio.jigsaw.JigsawStudioMenuFormat.hasMembership;
import static art.arcane.iris.studio.jigsaw.JigsawStudioMenuFormat.title;
import static art.arcane.iris.studio.jigsaw.JigsawStudioMenuFormat.variant;

public final class JigsawStudioMenuController implements JigsawStudioService.Menus {
    static final int VARIANTS_PER_PAGE = 28;
    static final int MEMBERSHIPS_PER_PAGE = 28;
    static final int THEME_SETS_PER_PAGE = 21;
    static final int TOOLS_PER_PAGE = 28;
    static final int CHANCE_STEP_PERCENTAGE_POINTS = 5;

    static final int[] GRID_POSITIONS = {-3, -2, -1, 0, 1, 2, 3};

    private final JavaPlugin plugin;
    private final RegionScheduler scheduler;
    final JigsawStudioMenuActions actions;
    final Map<UUID, UIWindow> windows = new ConcurrentHashMap<>();
    final JigsawStudioMenuConfirmations confirmations = new JigsawStudioMenuConfirmations();
    final JigsawStudioMenuRequests requests;
    final JigsawStudioMenuEdits edits;
    private final JigsawStudioMainMenu mainMenu;
    private final JigsawStudioWorkcellMenu workcellMenu;
    private final JigsawStudioStructureMenu structureMenu;
    private final JigsawStudioDetailsMenu detailsMenu;
    private final JigsawStudioVariantMenu variantMenu;
    private final JigsawStudioToolboxMenu toolboxMenu;

    public JigsawStudioMenuController(JavaPlugin plugin, JigsawStudioMenuActions actions, RegionScheduler scheduler) {
        this.plugin = Objects.requireNonNull(plugin, "Jigsaw Studio menu plugin");
        this.actions = Objects.requireNonNull(actions, "Jigsaw Studio menu actions");
        this.scheduler = Objects.requireNonNull(scheduler, "Jigsaw Studio scheduler");
        requests = new JigsawStudioMenuRequests(this.actions, this::close, scheduler);
        edits = new JigsawStudioMenuEdits(this.actions, requests, confirmations);
        mainMenu = new JigsawStudioMainMenu(this, scheduler);
        workcellMenu = new JigsawStudioWorkcellMenu(this, scheduler);
        structureMenu = new JigsawStudioStructureMenu(this);
        detailsMenu = new JigsawStudioDetailsMenu(this);
        variantMenu = new JigsawStudioVariantMenu(this);
        toolboxMenu = new JigsawStudioToolboxMenu(this);
    }

    @Override
    public boolean open(Player player) {
        if (player == null) {
            return false;
        }
        if (!scheduler.isOwnedByCurrentRegion(player)) {
            return scheduler.runEntity(player, () -> open(player));
        }

        Optional<JigsawStudioMenuState> available = actions.menuState(player);
        if (available.isEmpty()) {
            close(player);
            JigsawStudioMenuRequests.send(player, LegacyChatColor.RED + "Iris Jigsaw Studio is not active in this world.");
            return false;
        }
        JigsawStudioMenuState state = available.get();
        if (state.workcells().isEmpty()) {
            close(player);
            JigsawStudioMenuRequests.send(player, LegacyChatColor.RED + "This Jigsaw Studio has no workcells.");
            return false;
        }

        JigsawStudioMenuState.Workcell selected = state.selectedWorkcell();
        if (selected == null) {
            String firstWorkcellId = state.workcells().getFirst().stableId();
            if (!actions.selectWorkcell(player, firstWorkcellId)) {
                return false;
            }
            Optional<JigsawStudioMenuState> selectedState = requests.matching(player, state.requestId(), false);
            if (selectedState.isEmpty()) {
                return false;
            }
            state = selectedState.get();
            selected = state.selectedWorkcell();
            if (selected == null) {
                return false;
            }
        }

        close(player);
        UUID playerId = player.getUniqueId();
        UIWindow window = new UIWindow(plugin, player);
        window.setResolution(WindowResolution.W9_H6);
        window.setViewportHeight(6);
        window.setDecorator(new UIPaneDecorator(Material.BLACK_STAINED_GLASS_PANE));
        window.setTitle(title(state.structureKey()));
        window.onClosed(closed -> {
            windows.remove(playerId, window);
            confirmations.clear(playerId);
            workcellMenu.clearStagedResize(playerId);
        });
        windows.put(playerId, window);
        confirmations.clear(playerId);
        workcellMenu.clearStagedResize(playerId);
        mainMenu.render(window, state, selected, 0);
        window.open();
        return true;
    }

    @Override
    public boolean openWorkcellSettings(Player player, String workcellId) {
        if (player == null || workcellId == null || workcellId.isBlank()) {
            return false;
        }
        if (!scheduler.isOwnedByCurrentRegion(player)) {
            return scheduler.runEntity(player, () -> openWorkcellSettings(player, workcellId));
        }
        if (!open(player)) {
            return false;
        }
        Optional<JigsawStudioMenuState> current = actions.menuState(player);
        if (current.isEmpty() || current.get().workcell(workcellId) == null) {
            requests.stale(player);
            return false;
        }
        openWorkcellSettings(player, current.get().requestId(), workcellId);
        return true;
    }

    @Override
    public boolean openVariantSettings(Player player, String workcellId, String pieceKey) {
        if (player == null
                || workcellId == null
                || workcellId.isBlank()
                || pieceKey == null
                || pieceKey.isBlank()) {
            return false;
        }
        if (!scheduler.isOwnedByCurrentRegion(player)) {
            return scheduler.runEntity(player, () -> openVariantSettings(player, workcellId, pieceKey));
        }
        if (!open(player)) {
            return false;
        }
        Optional<JigsawStudioMenuState> current = actions.menuState(player);
        if (current.isEmpty()) {
            requests.stale(player);
            return false;
        }
        JigsawStudioMenuState.Workcell workcell = current.get().workcell(workcellId);
        JigsawStudioMenuState.Variant variant = variant(workcell, pieceKey);
        if (variant == null || !variant.active() || !variant.owned()) {
            requests.stale(player);
            return false;
        }
        if (!current.get().irisExtended()) {
            JigsawStudioMenuRequests.send(player, LegacyChatColor.YELLOW
                    + "Vanilla-portable pieces cannot encode Iris theme or piece-rule metadata.");
            close(player);
            return false;
        }
        openVariantSettings(player, current.get().requestId(), workcellId, pieceKey, 0);
        return true;
    }

    @Override
    public boolean openVariantSizeSettings(Player player, String workcellId, String pieceKey) {
        if (player == null || workcellId == null || workcellId.isBlank()
                || pieceKey == null || pieceKey.isBlank()) {
            return false;
        }
        if (!scheduler.isOwnedByCurrentRegion(player)) {
            return scheduler.runEntity(player, () -> openVariantSizeSettings(player, workcellId, pieceKey));
        }
        if (!open(player)) {
            return false;
        }
        Optional<JigsawStudioMenuState> current = actions.menuState(player);
        if (current.isEmpty()) {
            requests.stale(player);
            return false;
        }
        JigsawStudioMenuState.Workcell workcell = current.get().workcell(workcellId);
        JigsawStudioMenuState.Variant variant = variant(workcell, pieceKey);
        if (workcell == null || variant == null || !variant.owned() || variant.dimensions().isEmpty()) {
            requests.stale(player);
            return false;
        }
        UIWindow window = windows.get(player.getUniqueId());
        if (window == null) {
            return false;
        }
        workcellMenu.renderSize(window, current.get(), workcell, variant);
        return true;
    }

    public boolean openStructureSettings(Player player) {
        if (player == null) {
            return false;
        }
        if (!scheduler.isOwnedByCurrentRegion(player)) {
            return scheduler.runEntity(player, () -> openStructureSettings(player));
        }
        if (!open(player)) {
            return false;
        }
        Optional<JigsawStudioMenuState> current = actions.menuState(player);
        if (current.isEmpty() || current.get().selectedWorkcell() == null) {
            requests.stale(player);
            return false;
        }
        openStructureSettings(
                player,
                current.get().requestId(),
                current.get().selectedWorkcellId(),
                0);
        return true;
    }

    @Override
    public void close(Player player) {
        if (player == null) {
            return;
        }
        UUID playerId = player.getUniqueId();
        UIWindow window = windows.remove(playerId);
        confirmations.clear(playerId);
        if (window == null) {
            return;
        }
        if (scheduler.isOwnedByCurrentRegion(player)) {
            window.close();
            return;
        }
        scheduler.runEntity(player, window::close);
    }

    @Override
    public void closeAll() {
        List<UIWindow> activeWindows = new ArrayList<>(windows.values());
        windows.clear();
        confirmations.clearAll();
        workcellMenu.clearStagedResizes();
        for (UIWindow window : activeWindows) {
            Player player = window.getViewer();
            if (scheduler.isOwnedByCurrentRegion(player)) {
                window.close();
            } else {
                scheduler.runEntity(player, window::close);
            }
        }
    }

    void selectWorkcell(Player player, UUID requestId, String workcellId) {
        if (requests.matching(player, requestId, true).isEmpty()) {
            return;
        }
        if (actions.teleportToWorkcell(player, workcellId)) {
            confirmations.clear(player.getUniqueId());
            requests.closeAfterAction(player);
        }
    }

    void toggleConnectorBlocks(
            Player player,
            UUID requestId,
            String workcellId,
            boolean visible
    ) {
        Optional<JigsawStudioMenuState> current = requests.matching(player, requestId, true);
        if (current.isEmpty() || current.get().workcell(workcellId) == null) {
            return;
        }
        if (actions.setConnectorBlocksVisible(player, workcellId, visible)) {
            requests.closeAfterAction(player);
        }
    }

    void resetConnectorBlocks(Player player, UUID requestId, String workcellId) {
        Optional<JigsawStudioMenuState> current = requests.matching(player, requestId, true);
        if (current.isEmpty() || current.get().workcell(workcellId) == null) {
            return;
        }
        if (actions.resetConnectorBlocks(player, workcellId)) {
            requests.closeAfterAction(player);
        }
    }

    void undoAutosave(Player player, UUID requestId) {
        if (requests.matching(player, requestId, true).isEmpty()) {
            return;
        }
        if (actions.undoAutosave(player)) {
            requests.closeAfterAction(player);
        }
    }

    void switchVariant(Player player, UUID requestId, String workcellId, String pieceKey) {
        Optional<JigsawStudioMenuState> current = requests.matching(player, requestId, true);
        if (current.isEmpty()) {
            return;
        }
        JigsawStudioMenuState.Workcell workcell = current.get().workcell(workcellId);
        JigsawStudioMenuState.Variant variant = variant(workcell, pieceKey);
        if (variant == null) {
            requests.stale(player);
            return;
        }
        if (variant.active()) {
            JigsawStudioMenuRequests.send(player, LegacyChatColor.YELLOW + "That variant is already loaded. Right-click it for details.");
            return;
        }
        if (actions.switchVariant(player, workcellId, pieceKey, false)) {
            requests.closeAfterAction(player);
        }
    }

    void openDetails(
            Player player,
            UUID requestId,
            String workcellId,
            String pieceKey,
            int page
    ) {
        Optional<JigsawStudioMenuState> current = requests.matching(player, requestId, true);
        if (current.isEmpty()) {
            return;
        }
        JigsawStudioMenuState.Workcell workcell = current.get().workcell(workcellId);
        JigsawStudioMenuState.Variant variant = variant(workcell, pieceKey);
        if (variant == null) {
            requests.stale(player);
            return;
        }
        UIWindow window = windows.get(player.getUniqueId());
        if (window != null) {
            detailsMenu.render(window, current.get(), workcell, variant, page);
        }
    }

    void openWorkcellSettings(Player player, UUID requestId, String workcellId) {
        Optional<JigsawStudioMenuState> current = requests.matching(player, requestId, true);
        if (current.isEmpty()) {
            return;
        }
        JigsawStudioMenuState.Workcell workcell = current.get().workcell(workcellId);
        UIWindow window = windows.get(player.getUniqueId());
        if (workcell == null || window == null) {
            requests.stale(player);
            return;
        }
        workcellMenu.render(window, current.get(), workcell);
    }

    void openStructureSettings(
            Player player,
            UUID requestId,
            String selectedWorkcellId,
            int page
    ) {
        Optional<JigsawStudioMenuState> current = requests.matching(player, requestId, true);
        if (current.isEmpty()) {
            return;
        }
        UIWindow window = windows.get(player.getUniqueId());
        if (current.get().workcell(selectedWorkcellId) == null || window == null) {
            requests.stale(player);
            return;
        }
        structureMenu.render(window, current.get(), selectedWorkcellId, page);
    }

    void openVariantSettings(
            Player player,
            UUID requestId,
            String workcellId,
            String pieceKey,
            int page
    ) {
        Optional<JigsawStudioMenuState> current = requests.matching(player, requestId, true);
        if (current.isEmpty()) {
            return;
        }
        JigsawStudioMenuState.Workcell workcell = current.get().workcell(workcellId);
        JigsawStudioMenuState.Variant variant = variant(workcell, pieceKey);
        UIWindow window = windows.get(player.getUniqueId());
        if (workcell == null || variant == null || window == null) {
            requests.stale(player);
            return;
        }
        if (!variant.active() || !variant.owned()) {
            JigsawStudioMenuRequests.send(player, LegacyChatColor.YELLOW + "Load an owned variant before editing its rules.");
            return;
        }
        if (!current.get().irisExtended()) {
            JigsawStudioMenuRequests.send(player, LegacyChatColor.YELLOW
                    + "Vanilla-portable pieces cannot encode Iris theme or piece-rule metadata.");
            return;
        }
        variantMenu.render(window, current.get(), workcell, variant, page);
    }

    void openVariantSizeSettings(
            Player player,
            UUID requestId,
            String workcellId,
            String pieceKey
    ) {
        Optional<JigsawStudioMenuState> current = requests.matching(player, requestId, true);
        if (current.isEmpty()) {
            return;
        }
        JigsawStudioMenuState.Workcell workcell = current.get().workcell(workcellId);
        JigsawStudioMenuState.Variant variant = variant(workcell, pieceKey);
        UIWindow window = windows.get(player.getUniqueId());
        if (workcell == null || variant == null || !variant.owned()
                || variant.dimensions().isEmpty() || window == null) {
            requests.stale(player);
            return;
        }
        workcellMenu.renderSize(window, current.get(), workcell, variant);
    }

    void openToolbox(Player player, UUID requestId, String workcellId, int page) {
        Optional<JigsawStudioMenuState> current = requests.matching(player, requestId, true);
        if (current.isEmpty()) {
            return;
        }
        JigsawStudioMenuState.Workcell workcell = current.get().workcell(workcellId);
        UIWindow window = windows.get(player.getUniqueId());
        if (workcell == null || window == null) {
            requests.stale(player);
            return;
        }
        toolboxMenu.render(window, current.get(), workcell, page);
    }

    void createVariant(
            Player player,
            UUID requestId,
            String workcellId,
            boolean duplicateActive
    ) {
        if (requests.matching(player, requestId, true).isEmpty()) {
            return;
        }
        if (actions.createVariant(player, workcellId, duplicateActive)) {
            requests.closeAfterAction(player);
        }
    }

    void setWorkcellEnabled(
            Player player,
            UUID requestId,
            String workcellId,
            boolean enabled
    ) {
        Optional<JigsawStudioMenuState> current = requests.matching(player, requestId, true);
        if (current.isEmpty()) {
            return;
        }
        if (current.get().workcell(workcellId) == null) {
            requests.stale(player);
            return;
        }
        if (actions.setWorkcellEnabled(player, workcellId, enabled)) {
            requests.closeAfterAction(player);
        }
    }

    void flushNow(Player player, UUID requestId, String workcellId) {
        Optional<JigsawStudioMenuState> current = requests.matching(player, requestId, true);
        if (current.isEmpty()) {
            return;
        }
        JigsawStudioMenuState.Workcell workcell = current.get().workcell(workcellId);
        if (workcell == null) {
            requests.stale(player);
            return;
        }
        if (!workcell.dirty()) {
            JigsawStudioMenuRequests.send(player, LegacyChatColor.YELLOW + "This workcell has no pending changes to flush.");
            return;
        }
        if (actions.flushAutosave(player, workcellId)) {
            requests.closeAfterAction(player);
        }
    }

    void goToPreview(Player player, UUID requestId) {
        if (requests.matching(player, requestId, true).isPresent()
                && actions.goToPreview(player)) {
            requests.closeAfterAction(player);
        }
    }

    void toggleRotation(Player player, UUID requestId, String workcellId) {
        Optional<JigsawStudioMenuState> current = requests.matching(player, requestId, true);
        if (current.isEmpty() || activeVariant(current.get(), workcellId) == null) {
            return;
        }
        if (actions.toggleVariantRotatable(player, workcellId)) {
            requests.closeAfterAction(player);
        }
    }

    void confirmOrUnlink(
            Player player,
            UUID requestId,
            String workcellId,
            JigsawStudioMenuState.Membership membership,
            int page
    ) {
        Optional<JigsawStudioMenuState> current = requests.matching(player, requestId, true);
        if (current.isEmpty() || !hasMembership(current.get(), workcellId, membership)) {
            requests.stale(player);
            return;
        }

        UUID playerId = player.getUniqueId();
        JigsawStudioMenuState.Variant active = activeVariant(current.get(), workcellId);
        if (active == null || !active.owned()) {
            requests.stale(player);
            return;
        }
        if (!confirmations.isUnlinkConfirmed(playerId, requestId, workcellId, active.pieceKey(), membership)) {
            confirmations.requestUnlink(playerId, requestId, workcellId, active.pieceKey(), membership);
            scheduler.runEntity(player, () -> refreshDetails(player, requestId, workcellId, page), 1);
            return;
        }

        if (actions.unlinkVariantMembership(
                player,
                workcellId,
                active.pieceKey(),
                membership.poolKey(),
                membership.entryIndex())) {
            confirmations.clear(playerId);
            requests.closeAfterAction(player);
        }
    }

    void confirmOrDeleteVariant(
            Player player,
            UUID requestId,
            String workcellId,
            String pieceKey,
            int page
    ) {
        Optional<JigsawStudioMenuState> current = requests.matching(player, requestId, true);
        if (current.isEmpty()) {
            return;
        }
        JigsawStudioMenuState.Workcell workcell = current.get().workcell(workcellId);
        JigsawStudioMenuState.Variant target = variant(workcell, pieceKey);
        if (!current.get().canDeleteVariant(workcell, target)) {
            requests.stale(player);
            return;
        }

        UUID playerId = player.getUniqueId();
        if (!confirmations.isDeleteConfirmed(playerId, requestId, workcellId, pieceKey)) {
            confirmations.requestVariantDelete(playerId, requestId, workcellId, pieceKey);
            scheduler.runEntity(player, () -> refreshDetails(
                    player, requestId, workcellId, pieceKey, page), 1);
            return;
        }

        if (actions.deleteVariant(player, workcellId, pieceKey)) {
            confirmations.clear(playerId);
            requests.closeAfterAction(player);
        }
    }

    void confirmOrDeleteProject(
            Player player,
            UUID requestId,
            String selectedWorkcellId,
            int page
    ) {
        Optional<JigsawStudioMenuState> current = requests.matching(player, requestId, true);
        if (current.isEmpty()) {
            return;
        }
        UUID playerId = player.getUniqueId();
        if (!confirmations.isProjectDeleteConfirmed(playerId, requestId)) {
            confirmations.requestProjectDelete(playerId, requestId);
            scheduler.runEntity(player, () -> openStructureSettings(
                    player, requestId, selectedWorkcellId, page), 1);
            return;
        }
        if (actions.deleteProject(player)) {
            confirmations.clear(playerId);
            requests.closeAfterAction(player);
        }
    }

    void giveTool(Player player, UUID requestId, JigsawStudioToolPayload payload) {
        if (requests.matching(player, requestId, true).isEmpty()) {
            return;
        }
        if (!payload.requestId().equals(requestId)) {
            requests.stale(player);
            return;
        }
        actions.giveTool(player, payload);
    }

    void refreshMain(Player player, UUID requestId, String workcellId, int page) {
        Optional<JigsawStudioMenuState> current = requests.matching(player, requestId, true);
        if (current.isEmpty()) {
            return;
        }
        JigsawStudioMenuState.Workcell workcell = current.get().workcell(workcellId);
        UIWindow window = windows.get(player.getUniqueId());
        if (workcell == null || window == null) {
            requests.stale(player);
            return;
        }
        mainMenu.render(window, current.get(), workcell, page);
    }

    void refreshDetails(Player player, UUID requestId, String workcellId, int page) {
        Optional<JigsawStudioMenuState> current = requests.matching(player, requestId, true);
        if (current.isEmpty()) {
            return;
        }
        JigsawStudioMenuState.Variant active = activeVariant(current.get(), workcellId);
        if (active == null) {
            requests.stale(player);
            return;
        }
        refreshDetails(player, requestId, workcellId, active.pieceKey(), page);
    }

    void refreshDetails(
            Player player,
            UUID requestId,
            String workcellId,
            String pieceKey,
            int page
    ) {
        Optional<JigsawStudioMenuState> current = requests.matching(player, requestId, true);
        if (current.isEmpty()) {
            return;
        }
        JigsawStudioMenuState.Workcell workcell = current.get().workcell(workcellId);
        JigsawStudioMenuState.Variant variant = variant(workcell, pieceKey);
        UIWindow window = windows.get(player.getUniqueId());
        if (workcell == null || variant == null || window == null) {
            requests.stale(player);
            return;
        }
        detailsMenu.render(window, current.get(), workcell, variant, page);
    }

    void refreshVariantSettings(
            Player player,
            UUID requestId,
            String workcellId,
            String pieceKey,
            int page
    ) {
        Optional<JigsawStudioMenuState> current = requests.matching(player, requestId, true);
        if (current.isEmpty()) {
            return;
        }
        JigsawStudioMenuState.Workcell workcell = current.get().workcell(workcellId);
        JigsawStudioMenuState.Variant variant = variant(workcell, pieceKey);
        UIWindow window = windows.get(player.getUniqueId());
        if (workcell == null || variant == null || window == null) {
            requests.stale(player);
            return;
        }
        variantMenu.render(window, current.get(), workcell, variant, page);
    }
}
