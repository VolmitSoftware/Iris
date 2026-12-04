package art.arcane.iris.studio.jigsaw;

import art.arcane.iris.localization.LegacyChatColor;
import art.arcane.volmlib.util.inventorygui.UIElement;
import art.arcane.volmlib.util.inventorygui.UIWindow;
import org.bukkit.Material;

import java.util.List;
import java.util.Objects;

import static art.arcane.iris.studio.jigsaw.JigsawStudioMenuController.GRID_POSITIONS;
import static art.arcane.iris.studio.jigsaw.JigsawStudioMenuController.THEME_SETS_PER_PAGE;
import static art.arcane.iris.studio.jigsaw.JigsawStudioMenuFormat.clampPage;
import static art.arcane.iris.studio.jigsaw.JigsawStudioMenuFormat.compatibilityName;
import static art.arcane.iris.studio.jigsaw.JigsawStudioMenuFormat.element;
import static art.arcane.iris.studio.jigsaw.JigsawStudioMenuFormat.evaluationElement;
import static art.arcane.iris.studio.jigsaw.JigsawStudioMenuFormat.nextThemeSetKey;
import static art.arcane.iris.studio.jigsaw.JigsawStudioMenuFormat.page;
import static art.arcane.iris.studio.jigsaw.JigsawStudioMenuFormat.pageCount;
import static art.arcane.iris.studio.jigsaw.JigsawStudioMenuFormat.safe;
import static art.arcane.iris.studio.jigsaw.JigsawStudioMenuFormat.themeSelectionPercent;

final class JigsawStudioStructureMenu {
    private final JigsawStudioMenuController controller;

    JigsawStudioStructureMenu(JigsawStudioMenuController controller) {
        this.controller = Objects.requireNonNull(controller, "Jigsaw Studio menu controller");
    }

    void render(
            UIWindow window,
            JigsawStudioMenuState state,
            String selectedWorkcellId,
            int requestedPage
    ) {
        int page = clampPage(requestedPage, state.themeSets().size(), THEME_SETS_PER_PAGE);
        controller.confirmations.purgeExpired(window.getViewer().getUniqueId());
        window.batch(() -> {
            window.clearElements();

            UIElement back = element("structure-back", Material.ARROW, LegacyChatColor.YELLOW + "Back to Variants");
            back.onLeftClick(clicked -> controller.refreshMain(
                    window.getViewer(), state.requestId(), selectedWorkcellId, 0));
            window.setElement(-4, 0, back);

            UIElement identity = element(
                    "structure-identity",
                    Material.JIGSAW,
                    LegacyChatColor.LIGHT_PURPLE + "Structure Themes & Caps");
            identity.addLore(LegacyChatColor.DARK_GRAY + safe(state.structureKey()));
            identity.addLore(LegacyChatColor.GRAY + "Compatibility: " + compatibilityName(state.compatibilityTarget()));
            identity.addLore(LegacyChatColor.GRAY + "Theme sets select one coherent variant family per assembly.");
            identity.addLore(LegacyChatColor.GRAY + "Empty piece themes remain available to every family.");
            window.setElement(0, 0, identity);
            window.setElement(4, 0, evaluationElement(state.evaluation()));

            UIElement requireCaps = element(
                    "require-caps",
                    state.irisExtended()
                            ? state.requireCaps() ? Material.IRON_BARS : Material.TRIPWIRE_HOOK
                            : Material.BARRIER,
                    !state.irisExtended()
                            ? LegacyChatColor.GRAY + "Mandatory Caps Require Iris Compatibility"
                            : state.requireCaps()
                            ? LegacyChatColor.GREEN + "Mandatory Caps Enabled"
                            : LegacyChatColor.YELLOW + "Mandatory Caps Disabled");
            requireCaps.addLore(!state.irisExtended()
                    ? LegacyChatColor.GRAY + "Vanilla-portable export rejects Iris mandatory-cap metadata."
                    : state.requireCaps()
                    ? LegacyChatColor.GRAY + "Every open connector must close with a terminal piece."
                    : LegacyChatColor.GRAY + "Assembly may leave an open connector when no cap can fit.");
            if (state.irisExtended()) {
                requireCaps.addLore(LegacyChatColor.YELLOW + "Left-click to toggle");
                requireCaps.onLeftClick(clicked -> controller.edits.setRequireCaps(
                        window.getViewer(), state.requestId(), !state.requireCaps()));
            }
            window.setElement(-3, 1, requireCaps);

            String nextThemeKey = nextThemeSetKey(state.themeSets());
            boolean themeEditingAvailable = state.irisExtended();
            UIElement createTheme = element(
                    "new-theme-set",
                    themeEditingAvailable ? Material.NETHER_STAR : Material.BARRIER,
                    themeEditingAvailable
                            ? LegacyChatColor.GREEN + "Duplicate All Enabled Cells as Family: " + safe(nextThemeKey)
                            : LegacyChatColor.GRAY + "Theme Sets Require Iris Compatibility");
            if (themeEditingAvailable) {
                createTheme.addLore(LegacyChatColor.GRAY + "Creates one new owned variant for every enabled workcell.");
                createTheme.addLore(LegacyChatColor.GRAY + "All created variants join " + safe(nextThemeKey) + ".");
                createTheme.addLore(LegacyChatColor.GRAY + "One family is selected for the complete assembly.");
                createTheme.addLore(LegacyChatColor.YELLOW + "Left-click to create the complete set");
                createTheme.onLeftClick(clicked -> controller.edits.duplicateActiveFamily(
                        window.getViewer(), state.requestId(), nextThemeKey));
            } else {
                createTheme.addLore(LegacyChatColor.GRAY + "Vanilla jigsaw resources cannot encode Iris theme metadata.");
            }
            window.setElement(0, 1, createTheme);

            boolean deleteConfirmed = controller.confirmations.isProjectDeleteConfirmed(
                    window.getViewer().getUniqueId(), state.requestId());
            UIElement deleteProject = element(
                    "delete-project",
                    deleteConfirmed ? Material.REDSTONE : Material.LAVA_BUCKET,
                    deleteConfirmed
                            ? LegacyChatColor.RED + "Confirm Delete Jigsaw"
                            : LegacyChatColor.RED + "Delete Jigsaw")
                    .setEnchanted(deleteConfirmed);
            deleteProject.addLore(deleteConfirmed
                    ? LegacyChatColor.RED + "Click again to delete this entire managed project."
                    : LegacyChatColor.RED + "Click twice within 10 seconds to confirm.");
            deleteProject.onLeftClick(clicked -> controller.confirmOrDeleteProject(
                    window.getViewer(), state.requestId(), selectedWorkcellId, page));
            window.setElement(3, 1, deleteProject);

            addThemeSets(window, state, page);

            UIElement footerBack = element("structure-footer-back", Material.ARROW, LegacyChatColor.YELLOW + "Back");
            footerBack.onLeftClick(clicked -> controller.refreshMain(
                    window.getViewer(), state.requestId(), selectedWorkcellId, 0));
            window.setElement(-4, 5, footerBack);

            int pageCount = pageCount(state.themeSets().size(), THEME_SETS_PER_PAGE);
            if (page > 0) {
                UIElement previous = element(
                        "theme-previous",
                        Material.ARROW,
                        LegacyChatColor.YELLOW + "Previous Page");
                previous.onLeftClick(clicked -> controller.openStructureSettings(
                        window.getViewer(), state.requestId(), selectedWorkcellId, page - 1));
                window.setElement(-1, 5, previous);
            }
            UIElement indicator = element(
                    "theme-page",
                    Material.BOOK,
                    LegacyChatColor.WHITE + "Page " + (page + 1) + "/" + pageCount);
            indicator.addLore(LegacyChatColor.GRAY + "" + state.themeSets().size() + " theme sets");
            window.setElement(0, 5, indicator);
            if (page + 1 < pageCount) {
                UIElement next = element("theme-next", Material.ARROW, LegacyChatColor.YELLOW + "Next Page");
                next.onLeftClick(clicked -> controller.openStructureSettings(
                        window.getViewer(), state.requestId(), selectedWorkcellId, page + 1));
                window.setElement(1, 5, next);
            }
            window.setElement(4, 5, evaluationElement(state.evaluation()));
        });
    }

    private void addThemeSets(
            UIWindow window,
            JigsawStudioMenuState state,
            int page
    ) {
        List<JigsawStudioMenuState.ThemeSet> themeSets = page(
                state.themeSets(), page, THEME_SETS_PER_PAGE);
        if (themeSets.isEmpty()) {
            UIElement empty = element(
                    "no-theme-sets",
                    Material.GRAY_DYE,
                    LegacyChatColor.GRAY + "Implicit Unthemed Assembly");
            empty.addLore(LegacyChatColor.GRAY + "Create variant-1 to begin coherent theme selection.");
            window.setElement(0, 3, empty);
            return;
        }
        for (int index = 0; index < themeSets.size(); index++) {
            JigsawStudioMenuState.ThemeSet themeSet = themeSets.get(index);
            int position = GRID_POSITIONS[index % GRID_POSITIONS.length];
            int row = 2 + index / GRID_POSITIONS.length;
            UIElement element = element(
                    "theme-set-" + index,
                    state.irisExtended() ? Material.PURPLE_DYE : Material.GRAY_DYE,
                    (state.irisExtended() ? LegacyChatColor.LIGHT_PURPLE : LegacyChatColor.GRAY) + safe(themeSet.key()));
            element.addLore(LegacyChatColor.WHITE + "Selection weight: " + themeSet.weight());
            element.addLore(LegacyChatColor.WHITE + "Whole-assembly chance: "
                    + themeSelectionPercent(state.themeSets(), themeSet));
            if (state.irisExtended()) {
                element.addLore(LegacyChatColor.GREEN + "Left-click: weight +1");
                element.addLore(LegacyChatColor.YELLOW + "Right-click: weight -1");
                element.addLore(LegacyChatColor.GREEN + "Shift-left: weight +8");
                element.addLore(LegacyChatColor.YELLOW + "Shift-right: weight -8");
                element.onLeftClick(clicked -> controller.edits.adjustThemeSetWeight(
                        window.getViewer(), state.requestId(), themeSet, 1));
                element.onRightClick(clicked -> controller.edits.adjustThemeSetWeight(
                        window.getViewer(), state.requestId(), themeSet, -1));
                element.onShiftLeftClick(clicked -> controller.edits.adjustThemeSetWeight(
                        window.getViewer(), state.requestId(), themeSet, 8));
                element.onShiftRightClick(clicked -> controller.edits.adjustThemeSetWeight(
                        window.getViewer(), state.requestId(), themeSet, -8));
            } else {
                element.addLore(LegacyChatColor.GRAY + "Theme metadata is unavailable for vanilla-portable graphs.");
            }
            window.setElement(position, row, element);
        }
    }
}
