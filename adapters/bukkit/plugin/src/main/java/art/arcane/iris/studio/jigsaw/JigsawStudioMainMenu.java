package art.arcane.iris.studio.jigsaw;

import art.arcane.iris.localization.LegacyChatColor;
import art.arcane.iris.world.task.RegionScheduler;
import art.arcane.volmlib.util.inventorygui.UIElement;
import art.arcane.volmlib.util.inventorygui.UIWindow;
import org.bukkit.Material;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import static art.arcane.iris.studio.jigsaw.JigsawStudioMenuController.GRID_POSITIONS;
import static art.arcane.iris.studio.jigsaw.JigsawStudioMenuController.VARIANTS_PER_PAGE;
import static art.arcane.iris.studio.jigsaw.JigsawStudioMenuFormat.clampPage;
import static art.arcane.iris.studio.jigsaw.JigsawStudioMenuFormat.compatibilityName;
import static art.arcane.iris.studio.jigsaw.JigsawStudioMenuFormat.dimensions;
import static art.arcane.iris.studio.jigsaw.JigsawStudioMenuFormat.element;
import static art.arcane.iris.studio.jigsaw.JigsawStudioMenuFormat.evaluationElement;
import static art.arcane.iris.studio.jigsaw.JigsawStudioMenuFormat.nextThemeSetKey;
import static art.arcane.iris.studio.jigsaw.JigsawStudioMenuFormat.page;
import static art.arcane.iris.studio.jigsaw.JigsawStudioMenuFormat.pageCount;
import static art.arcane.iris.studio.jigsaw.JigsawStudioMenuFormat.safe;
import static art.arcane.iris.studio.jigsaw.JigsawStudioMenuFormat.themes;
import static art.arcane.iris.studio.jigsaw.JigsawStudioMenuFormat.variantMaterial;
import static art.arcane.iris.studio.jigsaw.JigsawStudioMenuFormat.workcellMaterial;
import static art.arcane.iris.studio.jigsaw.JigsawStudioMenuFormat.workcellStatus;
import static art.arcane.iris.studio.jigsaw.JigsawStudioMenuFormat.yesNo;

final class JigsawStudioMainMenu {
    static final int WORKCELL_ROW_CAPACITY = 6;
    static final int WORKCELLS_PER_PAGE = 5;

    private final JigsawStudioMenuController controller;
    private final RegionScheduler scheduler;

    JigsawStudioMainMenu(JigsawStudioMenuController controller, RegionScheduler scheduler) {
        this.controller = Objects.requireNonNull(controller, "Jigsaw Studio menu controller");
        this.scheduler = Objects.requireNonNull(scheduler, "Jigsaw Studio scheduler");
    }

    void render(
            UIWindow window,
            JigsawStudioMenuState state,
            JigsawStudioMenuState.Workcell selected,
            int requestedPage
    ) {
        int page = clampPage(requestedPage, selected.variants().size(), VARIANTS_PER_PAGE);
        window.batch(() -> {
            window.clearElements();
            addWorkcells(window, state, selected.stableId());
            addFamilyControl(window, state);
            addStructureControl(window, state, selected.stableId());
            addVariants(window, state, selected, page);
            addMainActions(window, state, selected, page);
        });
    }

    private void addFamilyControl(UIWindow window, JigsawStudioMenuState state) {
        String nextThemeKey = nextThemeSetKey(state.themeSets());
        boolean available = state.irisExtended() && state.workcells().stream()
                .filter(JigsawStudioMenuState.Workcell::enabled)
                .allMatch(workcell -> workcell.activeVariant() != null && workcell.activeVariant().owned());
        UIElement family = element(
                "duplicate-family",
                available ? Material.PURPLE_DYE : Material.GRAY_DYE,
                available
                        ? LegacyChatColor.LIGHT_PURPLE + "Duplicate All Enabled Cells as Family"
                        : LegacyChatColor.GRAY + "Duplicate All Enabled Cells as Family");
        family.addLore(LegacyChatColor.GRAY + "Copies each enabled cell's loaded variant into one coherent family.");
        family.addLore(LegacyChatColor.GRAY + "New family: " + safe(nextThemeKey));
        if (available) {
            family.addLore(LegacyChatColor.YELLOW + "Left-click to duplicate the complete family atomically");
            family.onLeftClick(clicked -> controller.edits.duplicateActiveFamily(
                    window.getViewer(), state.requestId(), nextThemeKey));
        } else if (!state.irisExtended()) {
            family.addLore(LegacyChatColor.GRAY + "Coherent families require Iris compatibility.");
        } else {
            family.addLore(LegacyChatColor.GRAY + "Load an owned variant in every enabled workcell first.");
        }
        window.setElement(3, 0, family);
    }

    private void addStructureControl(
            UIWindow window,
            JigsawStudioMenuState state,
            String selectedWorkcellId
    ) {
        UIElement structure = element(
                "structure-rules",
                state.irisExtended()
                        ? state.requireCaps() ? Material.IRON_BARS : Material.TRIPWIRE_HOOK
                        : Material.BARRIER,
                LegacyChatColor.LIGHT_PURPLE + "Structure Rules");
        structure.addLore(LegacyChatColor.GRAY + "Mandatory caps: " + yesNo(state.requireCaps()));
        structure.addLore(LegacyChatColor.GRAY + "Theme sets: " + state.themeSets().size());
        structure.addLore(LegacyChatColor.GRAY + "Compatibility: " + compatibilityName(state.compatibilityTarget()));
        structure.addLore(LegacyChatColor.YELLOW + "Left-click for themes and rules");
        structure.addLore(state.irisExtended()
                ? LegacyChatColor.YELLOW + "Right-click to toggle mandatory caps"
                : LegacyChatColor.GRAY + "Mandatory caps and themes require Iris compatibility");
        structure.onLeftClick(clicked -> controller.openStructureSettings(
                window.getViewer(), state.requestId(), selectedWorkcellId, 0));
        if (state.irisExtended()) {
            structure.onRightClick(clicked -> controller.edits.setRequireCaps(
                    window.getViewer(), state.requestId(), !state.requireCaps()));
        }
        window.setElement(4, 0, structure);
    }

    private void addWorkcells(UIWindow window, JigsawStudioMenuState state, String selectedWorkcellId) {
        List<JigsawStudioMenuState.Workcell> workcells = state.workcells();
        int viewedIndex = 0;
        for (int index = 0; index < workcells.size(); index++) {
            if (workcells.get(index).stableId().equals(selectedWorkcellId)) {
                viewedIndex = index;
            }
        }
        WorkcellRow row = workcellRow(workcells.size(), viewedIndex);
        for (int position = 0; position < row.indices().size(); position++) {
            int index = row.indices().get(position);
            JigsawStudioMenuState.Workcell workcell = workcells.get(index);
            window.setElement(row.slots().get(position), 0, workcellElement(
                    window,
                    state,
                    workcell,
                    index,
                    workcell.stableId().equals(selectedWorkcellId)));
        }
        if (row.previousTarget() >= 0) {
            JigsawStudioMenuState.Workcell target = workcells.get(row.previousTarget());
            UIElement previous = element("workcells-previous", Material.ARROW, LegacyChatColor.YELLOW + "Previous Workcells");
            previous.addLore(LegacyChatColor.GRAY + "Workcells " + (row.previousTarget() + 1) + "-"
                    + (row.previousTarget() + WORKCELLS_PER_PAGE) + " of " + workcells.size());
            previous.onLeftClick(clicked -> controller.refreshMain(
                    window.getViewer(), state.requestId(), target.stableId(), 0));
            window.setElement(-4, 0, previous);
        }
        if (row.nextTarget() >= 0) {
            JigsawStudioMenuState.Workcell target = workcells.get(row.nextTarget());
            UIElement next = element("workcells-next", Material.ARROW, LegacyChatColor.YELLOW + "Next Workcells");
            next.addLore(LegacyChatColor.GRAY + "Workcells " + (row.nextTarget() + 1) + "-"
                    + Math.min(workcells.size(), row.nextTarget() + WORKCELLS_PER_PAGE)
                    + " of " + workcells.size());
            next.onLeftClick(clicked -> controller.refreshMain(
                    window.getViewer(), state.requestId(), target.stableId(), 0));
            window.setElement(2, 0, next);
        }
    }

    static WorkcellRow workcellRow(int count, int viewedIndex) {
        List<Integer> indices = new ArrayList<>(Math.min(count, WORKCELL_ROW_CAPACITY));
        List<Integer> slots = new ArrayList<>(Math.min(count, WORKCELL_ROW_CAPACITY));
        if (count <= WORKCELL_ROW_CAPACITY) {
            int start = count == 1 ? 0 : -(count / 2);
            for (int index = 0; index < count; index++) {
                indices.add(index);
                slots.add(start + index);
            }
            return new WorkcellRow(indices, slots, -1, -1);
        }
        int page = Math.max(0, Math.min(viewedIndex, count - 1)) / WORKCELLS_PER_PAGE;
        int first = page * WORKCELLS_PER_PAGE;
        for (int offset = 0; offset < WORKCELLS_PER_PAGE && first + offset < count; offset++) {
            indices.add(first + offset);
            slots.add(-3 + offset);
        }
        int previous = page == 0 ? -1 : first - WORKCELLS_PER_PAGE;
        int next = first + WORKCELLS_PER_PAGE < count ? first + WORKCELLS_PER_PAGE : -1;
        return new WorkcellRow(indices, slots, previous, next);
    }

    private UIElement workcellElement(
            UIWindow window,
            JigsawStudioMenuState state,
            JigsawStudioMenuState.Workcell workcell,
            int index,
            boolean selected
    ) {
        UIElement element = element(
                "workcell-" + index,
                workcellMaterial(workcell, selected),
                (selected ? LegacyChatColor.AQUA : workcell.enabled() ? LegacyChatColor.WHITE : LegacyChatColor.GRAY)
                        + safe(workcell.displayName()))
                .setEnchanted(selected);
        element.addLore(workcell.enabled()
                ? LegacyChatColor.GREEN + "Enabled"
                : LegacyChatColor.RED + "Disabled for assembly and export");
        if (!workcell.canonicalName().equals(workcell.displayName())) {
            element.addLore(LegacyChatColor.GRAY + "Solver role: " + safe(workcell.canonicalName()));
        }
        element.addLore(LegacyChatColor.GRAY + "Capacity: " + dimensions(workcell.capacity()));
        element.addLore(LegacyChatColor.GRAY + "Variants: " + workcell.variants().size());
        JigsawStudioMenuState.Variant active = workcell.activeVariant();
        element.addLore(LegacyChatColor.GRAY + "Loaded: "
                + (active == null ? "None" : safe(active.displayName())));
        element.addLore(workcellStatus(workcell));
        element.addLore(LegacyChatColor.GRAY + "Connector blocks: "
                + (workcell.connectorsVisible() ? "Visible" : "Hidden"));
        element.addLore(LegacyChatColor.YELLOW + "Left-click to select and teleport");
        element.addLore(LegacyChatColor.YELLOW + "Right-click for workcell settings");
        if (workcell.dirty() && !workcell.saving()) {
            element.addLore(LegacyChatColor.GOLD + "Shift-left: Flush Autosave Now");
            element.onShiftLeftClick(clicked -> controller.flushNow(
                    window.getViewer(), state.requestId(), workcell.stableId()));
        }
        element.onLeftClick(clicked -> controller.selectWorkcell(
                window.getViewer(),
                state.requestId(),
                workcell.stableId()));
        element.onRightClick(clicked -> scheduler.runEntity(
                window.getViewer(),
                () -> controller.openWorkcellSettings(
                        window.getViewer(),
                        state.requestId(),
                        workcell.stableId()),
                1));
        return element;
    }

    private void addVariants(
            UIWindow window,
            JigsawStudioMenuState state,
            JigsawStudioMenuState.Workcell workcell,
            int page
    ) {
        List<JigsawStudioMenuState.Variant> variants = page(
                workcell.variants(), page, VARIANTS_PER_PAGE);
        if (variants.isEmpty()) {
            UIElement empty = element("no-variants", Material.BARRIER, LegacyChatColor.RED + "No variants");
            empty.addLore(LegacyChatColor.GRAY + "Create a variant to begin authoring this workcell.");
            window.setElement(0, 2, empty);
            return;
        }

        for (int index = 0; index < variants.size(); index++) {
            JigsawStudioMenuState.Variant variant = variants.get(index);
            int position = GRID_POSITIONS[index % GRID_POSITIONS.length];
            int row = 1 + index / GRID_POSITIONS.length;
            UIElement element = element(
                    "variant-" + index,
                    variantMaterial(variant),
                    (variant.active() ? LegacyChatColor.GREEN : LegacyChatColor.WHITE)
                            + safe(variant.displayName())
                            + (variant.active() ? LegacyChatColor.AQUA + " [Loaded]" : ""))
                    .setEnchanted(variant.active());
            element.addLore(LegacyChatColor.DARK_GRAY + safe(variant.pieceKey()));
            element.addLore(variant.owned()
                    ? LegacyChatColor.GREEN + "Owned"
                    : LegacyChatColor.GRAY + "Read-only");
            element.addLore(LegacyChatColor.GRAY + "Rotation: " + (variant.rotatable() ? "Enabled" : "Disabled"));
            element.addLore(LegacyChatColor.GRAY + "Size: " + variant.dimensions()
                    .map(JigsawStudioMenuFormat::dimensions)
                    .orElse("Object missing"));
            element.addLore(LegacyChatColor.GRAY + "Themes: " + themes(variant.themes()));
            element.addLore(LegacyChatColor.GRAY + "Pool entries: " + variant.memberships().size());
            element.addLore(variant.active()
                    ? LegacyChatColor.YELLOW + "Loaded; right-click for details"
                    : LegacyChatColor.YELLOW + "Left-click to load");
            if (!variant.active()) {
                element.addLore(LegacyChatColor.YELLOW + "Right-click for details or deletion");
            }
            element.onLeftClick(clicked -> controller.switchVariant(
                    window.getViewer(),
                    state.requestId(),
                    workcell.stableId(),
                    variant.pieceKey()));
            element.onRightClick(clicked -> scheduler.runEntity(
                    window.getViewer(),
                    () -> controller.openDetails(
                            window.getViewer(),
                            state.requestId(),
                            workcell.stableId(),
                            variant.pieceKey(),
                            0),
                    1));
            window.setElement(position, row, element);
        }
    }

    private void addMainActions(
            UIWindow window,
            JigsawStudioMenuState state,
            JigsawStudioMenuState.Workcell workcell,
            int page
    ) {
        UIElement create = element("create", Material.NETHER_STAR, LegacyChatColor.GREEN + "New Blank Variant");
        create.addLore(LegacyChatColor.GRAY + "Create an empty owned variant with this cell's current size.");
        create.onLeftClick(clicked -> controller.createVariant(
                window.getViewer(), state.requestId(), workcell.stableId(), false));
        window.setElement(-4, 5, create);

        JigsawStudioMenuState.Variant active = workcell.activeVariant();
        boolean duplicateAvailable = active != null && active.owned();
        UIElement duplicate = element(
                "duplicate",
                duplicateAvailable ? Material.PAPER : Material.GRAY_DYE,
                duplicateAvailable
                        ? LegacyChatColor.AQUA + "Duplicate This Cell's Variant"
                        : active == null
                        ? LegacyChatColor.GRAY + "Duplicate This Cell's Variant"
                        : LegacyChatColor.GRAY + "Duplicate This Cell's Variant");
        duplicate.addLore(duplicateAvailable
                ? LegacyChatColor.GRAY + "Clone the loaded variant into an owned variant."
                : active == null
                        ? LegacyChatColor.GRAY + "Load a variant before duplicating it."
                        : LegacyChatColor.GRAY + "Adopt the read-only graph before duplicating it.");
        if (duplicateAvailable) {
            duplicate.onLeftClick(clicked -> controller.createVariant(
                    window.getViewer(), state.requestId(), workcell.stableId(), true));
        }
        window.setElement(-3, 5, duplicate);

        UIElement settings = element("settings", Material.CRAFTING_TABLE, LegacyChatColor.GOLD + "Workcell Settings");
        settings.addLore(LegacyChatColor.GRAY + "Enabled: " + yesNo(workcell.enabled()));
        settings.addLore(LegacyChatColor.GRAY + "Capacity: " + dimensions(workcell.capacity()));
        settings.onLeftClick(clicked -> controller.openWorkcellSettings(
                window.getViewer(), state.requestId(), workcell.stableId()));
        window.setElement(-2, 5, settings);

        int pageCount = pageCount(workcell.variants().size(), VARIANTS_PER_PAGE);
        if (page > 0) {
            UIElement previous = element("previous", Material.ARROW, LegacyChatColor.YELLOW + "Previous Page");
            previous.onLeftClick(clicked -> controller.refreshMain(
                    window.getViewer(), state.requestId(), workcell.stableId(), page - 1));
            window.setElement(-1, 5, previous);
        }

        UIElement pageIndicator = element("page", Material.BOOK, LegacyChatColor.WHITE + "Page "
                + (page + 1) + "/" + pageCount);
        pageIndicator.addLore(LegacyChatColor.GRAY + "" + workcell.variants().size() + " variants");
        window.setElement(0, 5, pageIndicator);

        if (page + 1 < pageCount) {
            UIElement next = element("next", Material.ARROW, LegacyChatColor.YELLOW + "Next Page");
            next.onLeftClick(clicked -> controller.refreshMain(
                    window.getViewer(), state.requestId(), workcell.stableId(), page + 1));
            window.setElement(1, 5, next);
        }

        window.setElement(2, 5, evaluationElement(state.evaluation()));

        UIElement preview = element("preview", Material.ENDER_EYE, LegacyChatColor.LIGHT_PURPLE + "Go to Preview");
        preview.addLore(LegacyChatColor.GRAY + "Open the deterministic assembly preview.");
        preview.onLeftClick(clicked -> controller.goToPreview(window.getViewer(), state.requestId()));
        window.setElement(3, 5, preview);

        UIElement toolbox = element("toolbox", Material.STICK, LegacyChatColor.AQUA + "Toolbox");
        toolbox.addLore(LegacyChatColor.GRAY + "Take named sticks bound to this Studio session.");
        toolbox.onLeftClick(clicked -> controller.openToolbox(
                window.getViewer(), state.requestId(), workcell.stableId(), 0));
        window.setElement(4, 5, toolbox);
    }

    record WorkcellRow(List<Integer> indices, List<Integer> slots, int previousTarget, int nextTarget) {
        WorkcellRow {
            indices = List.copyOf(indices);
            slots = List.copyOf(slots);
        }
    }
}
