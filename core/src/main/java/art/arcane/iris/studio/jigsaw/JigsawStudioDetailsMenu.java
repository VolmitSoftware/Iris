package art.arcane.iris.studio.jigsaw;

import art.arcane.iris.localization.LegacyChatColor;
import art.arcane.volmlib.util.inventorygui.UIElement;
import art.arcane.volmlib.util.inventorygui.UIWindow;
import org.bukkit.Material;

import java.util.List;
import java.util.Objects;

import static art.arcane.iris.studio.jigsaw.JigsawStudioMenuController.CHANCE_STEP_PERCENTAGE_POINTS;
import static art.arcane.iris.studio.jigsaw.JigsawStudioMenuController.GRID_POSITIONS;
import static art.arcane.iris.studio.jigsaw.JigsawStudioMenuController.MEMBERSHIPS_PER_PAGE;
import static art.arcane.iris.studio.jigsaw.JigsawStudioMenuFormat.chance;
import static art.arcane.iris.studio.jigsaw.JigsawStudioMenuFormat.clampPage;
import static art.arcane.iris.studio.jigsaw.JigsawStudioMenuFormat.dimensions;
import static art.arcane.iris.studio.jigsaw.JigsawStudioMenuFormat.displayKey;
import static art.arcane.iris.studio.jigsaw.JigsawStudioMenuFormat.element;
import static art.arcane.iris.studio.jigsaw.JigsawStudioMenuFormat.evaluationElement;
import static art.arcane.iris.studio.jigsaw.JigsawStudioMenuFormat.maximumPlacements;
import static art.arcane.iris.studio.jigsaw.JigsawStudioMenuFormat.page;
import static art.arcane.iris.studio.jigsaw.JigsawStudioMenuFormat.pageCount;
import static art.arcane.iris.studio.jigsaw.JigsawStudioMenuFormat.safe;
import static art.arcane.iris.studio.jigsaw.JigsawStudioMenuFormat.themes;
import static art.arcane.iris.studio.jigsaw.JigsawStudioMenuFormat.yesNo;

final class JigsawStudioDetailsMenu {
    private final JigsawStudioMenuController controller;

    JigsawStudioDetailsMenu(JigsawStudioMenuController controller) {
        this.controller = Objects.requireNonNull(controller, "Jigsaw Studio menu controller");
    }

    void render(
            UIWindow window,
            JigsawStudioMenuState state,
            JigsawStudioMenuState.Workcell workcell,
            JigsawStudioMenuState.Variant variant,
            int requestedPage
    ) {
        int page = clampPage(requestedPage, variant.memberships().size(), MEMBERSHIPS_PER_PAGE);
        controller.confirmations.purgeExpired(window.getViewer().getUniqueId());
        window.batch(() -> {
            window.clearElements();
            addDetailsHeader(window, state, workcell, variant, page);
            addMemberships(window, state, workcell, variant, page);
            addDetailsFooter(window, state, workcell, variant, page);
        });
    }

    private void addDetailsHeader(
            UIWindow window,
            JigsawStudioMenuState state,
            JigsawStudioMenuState.Workcell workcell,
            JigsawStudioMenuState.Variant variant,
            int page
    ) {
        UIElement back = element("back", Material.ARROW, LegacyChatColor.YELLOW + "Back to Variants");
        back.onLeftClick(clicked -> controller.refreshMain(
                window.getViewer(), state.requestId(), workcell.stableId(), 0));
        window.setElement(-4, 0, back);

        UIElement identity = element("identity", Material.NAME_TAG, LegacyChatColor.AQUA + safe(variant.displayName()));
        identity.addLore(LegacyChatColor.DARK_GRAY + safe(variant.pieceKey()));
        identity.addLore(variant.owned()
                ? LegacyChatColor.GREEN + "Owned variant"
                : LegacyChatColor.GRAY + "Read-only variant");
        identity.addLore(variant.active()
                ? LegacyChatColor.GREEN + "Loaded in this workcell"
                : LegacyChatColor.GRAY + "Not currently loaded");
        identity.addLore(LegacyChatColor.GRAY + "Size: " + variant.dimensions()
                .map(JigsawStudioMenuFormat::dimensions)
                .orElse("Object missing"));
        identity.addLore(LegacyChatColor.GRAY + "Themes: " + themes(variant.themes()));
        identity.addLore(LegacyChatColor.GRAY + "Depth: " + variant.rules().minimumDepth()
                + "-" + variant.rules().maximumDepth());
        identity.addLore(LegacyChatColor.GRAY + "Placements: " + variant.rules().minimumPlacements()
                + "-" + maximumPlacements(variant.rules().maximumPlacements()));
        identity.addLore(LegacyChatColor.GRAY + "Terminal: " + yesNo(variant.rules().terminal()));
        identity.addLore(LegacyChatColor.GRAY + "Pool entries: " + variant.memberships().size());
        if (variant.owned()) {
            identity.addLore(LegacyChatColor.YELLOW + "Left-click for a rename stick");
            identity.addLore(LegacyChatColor.GRAY + "Rename that stick in an anvil, then right-click it.");
            identity.addLore(LegacyChatColor.GRAY + "Sneak-right-click the stick to reset this label.");
            identity.onLeftClick(clicked -> controller.actions.giveTool(
                    window.getViewer(),
                    JigsawStudioToolPayload.variant(
                            JigsawStudioToolAction.RENAME_VARIANT,
                            state.requestId(),
                            workcell.stableId(),
                            variant.pieceKey())));
        }
        window.setElement(0, 0, identity);

        boolean activeOwned = variant.active() && variant.owned();
        boolean irisRuleEditing = activeOwned && state.irisExtended();
        UIElement settings = element(
                "variant-settings",
                irisRuleEditing ? Material.COMPARATOR : Material.GRAY_DYE,
                irisRuleEditing
                        ? LegacyChatColor.GOLD + "Themes & Piece Rules"
                        : LegacyChatColor.GRAY + "Themes & Rules Unavailable");
        settings.addLore(irisRuleEditing
                ? LegacyChatColor.GRAY + "Edit this loaded variant's theme membership and placement rules."
                : state.irisExtended()
                        ? LegacyChatColor.GRAY + "Load an owned variant before editing its rules."
                        : LegacyChatColor.GRAY + "Vanilla-portable pieces cannot encode Iris theme or rule metadata.");
        if (irisRuleEditing) {
            settings.addLore(LegacyChatColor.YELLOW + "Left-click to edit");
            settings.onLeftClick(clicked -> controller.openVariantSettings(
                    window.getViewer(), state.requestId(), workcell.stableId(), variant.pieceKey(), 0));
        }
        window.setElement(-2, 0, settings);

        boolean rotationEditable = variant.active() && variant.rotationEditable();
        UIElement rotation = element(
                "rotation",
                rotationEditable ? Material.REPEATER : Material.BARRIER,
                rotationEditable
                        ? LegacyChatColor.LIGHT_PURPLE + "Toggle Rotation"
                        : LegacyChatColor.GRAY + "Rotation is Read-only");
        rotation.addLore(LegacyChatColor.GRAY + "Currently: " + (variant.rotatable() ? "Enabled" : "Disabled"));
        if (rotationEditable) {
            rotation.addLore(LegacyChatColor.YELLOW + "Left-click to toggle");
            rotation.onLeftClick(clicked -> controller.toggleRotation(
                    window.getViewer(), state.requestId(), workcell.stableId()));
        } else if (!variant.active()) {
            rotation.addLore(LegacyChatColor.GRAY + "Load this variant before editing rotation.");
        } else if (variant.owned() && variant.rotatable()) {
            rotation.addLore(LegacyChatColor.GRAY + "Vanilla-portable variants must remain rotatable.");
        }
        window.setElement(3, 0, rotation);

        boolean sizeEditable = variant.owned() && variant.dimensions().isPresent();
        UIElement size = element(
                "variant-size",
                sizeEditable ? Material.SCAFFOLDING : Material.BARRIER,
                sizeEditable
                        ? LegacyChatColor.GREEN + "Edit This Variant's Size"
                        : LegacyChatColor.GRAY + "Variant Size is Read-only");
        size.addLore(LegacyChatColor.GRAY + "Current: " + variant.dimensions()
                .map(JigsawStudioMenuFormat::dimensions)
                .orElse("Object missing"));
        size.addLore(LegacyChatColor.GRAY + "Workcell capacity: " + dimensions(workcell.capacity()));
        if (sizeEditable) {
            size.addLore(LegacyChatColor.YELLOW + "Left-click for width, height, and depth controls");
            size.onLeftClick(clicked -> controller.openVariantSizeSettings(
                    window.getViewer(), state.requestId(), workcell.stableId(), variant.pieceKey()));
            if (variant.resizableToCapacity()) {
                size.addLore(LegacyChatColor.YELLOW + "Shift-left: resize this variant to capacity");
                size.onShiftLeftClick(clicked -> controller.edits.resizeVariant(
                        window.getViewer(),
                        state.requestId(),
                        workcell.stableId(),
                        variant.pieceKey(),
                        workcell.capacity()));
            }
        }
        window.setElement(2, 0, size);

        boolean spatial = state.mode() == JigsawStudioMode.SPATIAL_JIGSAW;
        boolean lastVariant = spatial
                ? state.workcells().stream().mapToInt(cell -> cell.variants().size()).sum() <= 1
                : workcell.variants().size() <= 1;
        boolean deletionAvailable = state.canDeleteVariant(workcell, variant);
        boolean confirmed = deletionAvailable && controller.confirmations.isDeleteConfirmed(
                window.getViewer().getUniqueId(),
                state.requestId(),
                workcell.stableId(),
                variant.pieceKey());
        UIElement delete = element(
                "delete-variant",
                deletionAvailable ? confirmed ? Material.REDSTONE : Material.LAVA_BUCKET : Material.BARRIER,
                deletionAvailable
                        ? confirmed ? LegacyChatColor.RED + "Confirm Delete Variant" : LegacyChatColor.RED + "Delete Variant"
                        : !variant.owned()
                                ? LegacyChatColor.GRAY + "Deletion is Read-only"
                                : lastVariant
                                        ? LegacyChatColor.GRAY + "Last Variant Cannot Be Deleted"
                                        : LegacyChatColor.GRAY + "Loaded Variant Cannot Be Deleted")
                .setEnchanted(confirmed);
        if (deletionAvailable) {
            delete.addLore(confirmed
                    ? LegacyChatColor.RED + "Click again to permanently delete this owned variant."
                    : LegacyChatColor.RED + "Click twice within 10 seconds to confirm.");
            delete.onLeftClick(clicked -> controller.confirmOrDeleteVariant(
                    window.getViewer(),
                    state.requestId(),
                    workcell.stableId(),
                    variant.pieceKey(),
                    page));
        } else if (variant.owned() && lastVariant) {
            delete.addLore(LegacyChatColor.GRAY + "Create another variant before deleting this one.");
        } else if (variant.owned()) {
            delete.addLore(LegacyChatColor.GRAY + "Load another variant in this workcell first.");
        }
        window.setElement(4, 0, delete);
    }

    private void addMemberships(
            UIWindow window,
            JigsawStudioMenuState state,
            JigsawStudioMenuState.Workcell workcell,
            JigsawStudioMenuState.Variant variant,
            int page
    ) {
        List<JigsawStudioMenuState.Membership> memberships = page(
                variant.memberships(), page, MEMBERSHIPS_PER_PAGE);
        if (memberships.isEmpty()) {
            UIElement empty = element("no-memberships", Material.BARRIER, LegacyChatColor.RED + "No Pool Entries");
            empty.addLore(LegacyChatColor.GRAY + "This variant is not linked from an owned pool.");
            window.setElement(0, 2, empty);
            return;
        }

        for (int index = 0; index < memberships.size(); index++) {
            JigsawStudioMenuState.Membership membership = memberships.get(index);
            int position = GRID_POSITIONS[index % GRID_POSITIONS.length];
            int row = 1 + index / GRID_POSITIONS.length;
            boolean confirmed = variant.active() && variant.owned() && controller.confirmations.isUnlinkConfirmed(
                    window.getViewer().getUniqueId(),
                    state.requestId(),
                    workcell.stableId(),
                    variant.pieceKey(),
                    membership);
            UIElement element = element(
                    "membership-" + index,
                    confirmed ? Material.REDSTONE : Material.GOLD_NUGGET,
                    (confirmed ? LegacyChatColor.RED : LegacyChatColor.GOLD)
                            + safe(displayKey(membership.poolKey()))
                            + " [" + membership.entryIndex() + "]")
                    .setEnchanted(confirmed);
            element.addLore(LegacyChatColor.DARK_GRAY + safe(membership.poolKey()));
            element.addLore(LegacyChatColor.GRAY + "Exact entry: " + membership.entryIndex());
            element.addLore(LegacyChatColor.WHITE + "Weight: " + membership.weight());
            element.addLore((state.irisExtended() ? LegacyChatColor.WHITE : LegacyChatColor.GRAY)
                    + "Chance: " + chance(membership.chance())
                    + (state.irisExtended() ? "" : " (Iris only)"));
            if (variant.active() && variant.owned()) {
                element.addLore(LegacyChatColor.GREEN + "Left-click: weight +1");
                element.addLore(LegacyChatColor.YELLOW + "Right-click: weight -1");
                if (state.irisExtended()) {
                    element.addLore(LegacyChatColor.GREEN + "Shift-left: chance +"
                            + CHANCE_STEP_PERCENTAGE_POINTS + "%");
                    element.addLore(LegacyChatColor.YELLOW + "Shift-right: chance -"
                            + CHANCE_STEP_PERCENTAGE_POINTS + "%");
                } else {
                    element.addLore(LegacyChatColor.GRAY + "Vanilla-portable pool entries always have 100% chance.");
                }
                element.addLore(confirmed
                        ? LegacyChatColor.RED + "Middle-click again to unlink"
                        : LegacyChatColor.RED + "Middle-click twice to unlink");
                element.onLeftClick(clicked -> controller.edits.adjustMembershipWeight(
                        window.getViewer(), state.requestId(), workcell.stableId(), membership, 1));
                element.onRightClick(clicked -> controller.edits.adjustMembershipWeight(
                        window.getViewer(), state.requestId(), workcell.stableId(), membership, -1));
                if (state.irisExtended()) {
                    element.onShiftLeftClick(clicked -> controller.edits.adjustMembershipChance(
                            window.getViewer(),
                            state.requestId(),
                            workcell.stableId(),
                            membership,
                            CHANCE_STEP_PERCENTAGE_POINTS));
                    element.onShiftRightClick(clicked -> controller.edits.adjustMembershipChance(
                            window.getViewer(),
                            state.requestId(),
                            workcell.stableId(),
                            membership,
                            -CHANCE_STEP_PERCENTAGE_POINTS));
                }
                element.onMiddleClick(clicked -> controller.confirmOrUnlink(
                        window.getViewer(), state.requestId(), workcell.stableId(), membership, page));
            } else {
                element.addLore(variant.active()
                        ? LegacyChatColor.GRAY + "Read-only pool entry"
                        : LegacyChatColor.GRAY + "Load this variant to edit its pool entry");
            }
            window.setElement(position, row, element);
        }
    }

    private void addDetailsFooter(
            UIWindow window,
            JigsawStudioMenuState state,
            JigsawStudioMenuState.Workcell workcell,
            JigsawStudioMenuState.Variant variant,
            int page
    ) {
        UIElement back = element("footer-back", Material.ARROW, LegacyChatColor.YELLOW + "Back");
        back.onLeftClick(clicked -> controller.refreshMain(
                window.getViewer(), state.requestId(), workcell.stableId(), 0));
        window.setElement(-4, 5, back);

        int pageCount = pageCount(variant.memberships().size(), MEMBERSHIPS_PER_PAGE);
        if (page > 0) {
            UIElement previous = element("membership-previous", Material.ARROW, LegacyChatColor.YELLOW + "Previous Page");
            previous.onLeftClick(clicked -> controller.refreshDetails(
                    window.getViewer(),
                    state.requestId(),
                    workcell.stableId(),
                    variant.pieceKey(),
                    page - 1));
            window.setElement(-1, 5, previous);
        }
        UIElement indicator = element("membership-page", Material.BOOK, LegacyChatColor.WHITE + "Page "
                + (page + 1) + "/" + pageCount);
        indicator.addLore(LegacyChatColor.GRAY + "" + variant.memberships().size() + " exact pool entries");
        window.setElement(0, 5, indicator);
        if (page + 1 < pageCount) {
            UIElement next = element("membership-next", Material.ARROW, LegacyChatColor.YELLOW + "Next Page");
            next.onLeftClick(clicked -> controller.refreshDetails(
                    window.getViewer(),
                    state.requestId(),
                    workcell.stableId(),
                    variant.pieceKey(),
                    page + 1));
            window.setElement(1, 5, next);
        }
        window.setElement(2, 5, evaluationElement(state.evaluation()));

        UIElement toolbox = element("details-toolbox", Material.STICK, LegacyChatColor.AQUA + "Toolbox");
        toolbox.onLeftClick(clicked -> controller.openToolbox(
                window.getViewer(), state.requestId(), workcell.stableId(), 0));
        window.setElement(4, 5, toolbox);
    }
}
