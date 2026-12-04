package art.arcane.iris.studio.jigsaw;

import art.arcane.iris.localization.LegacyChatColor;
import art.arcane.iris.studio.jigsaw.JigsawStudioMenuFormat.DimensionAxis;
import art.arcane.iris.studio.jigsaw.JigsawStudioMenuFormat.RuleField;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import static art.arcane.iris.studio.jigsaw.JigsawStudioMenuFormat.activeVariant;
import static art.arcane.iris.studio.jigsaw.JigsawStudioMenuFormat.adjustedDimensions;
import static art.arcane.iris.studio.jigsaw.JigsawStudioMenuFormat.adjustedPositiveValue;
import static art.arcane.iris.studio.jigsaw.JigsawStudioMenuFormat.adjustedRules;
import static art.arcane.iris.studio.jigsaw.JigsawStudioMenuFormat.hasMembership;
import static art.arcane.iris.studio.jigsaw.JigsawStudioMenuFormat.nextThemeSetKey;
import static art.arcane.iris.studio.jigsaw.JigsawStudioMenuFormat.variant;

/**
 * The menu clicks that edit a piece or the structure's settings: each checks the menu still shows the current state,
 * applies the edit and closes the menu.
 */
final class JigsawStudioMenuEdits {
    private final JigsawStudioMenuActions actions;
    private final JigsawStudioMenuRequests requests;
    private final JigsawStudioMenuConfirmations confirmations;

    JigsawStudioMenuEdits(
            JigsawStudioMenuActions actions,
            JigsawStudioMenuRequests requests,
            JigsawStudioMenuConfirmations confirmations
    ) {
        this.actions = Objects.requireNonNull(actions, "Jigsaw Studio menu actions");
        this.requests = Objects.requireNonNull(requests, "Jigsaw Studio menu requests");
        this.confirmations = Objects.requireNonNull(confirmations, "Jigsaw Studio menu confirmations");
    }

    void resizeVariantAxis(
            Player player,
            UUID requestId,
            String workcellId,
            String pieceKey,
            DimensionAxis axis,
            int delta
    ) {
        Optional<JigsawStudioMenuState> current = requests.matching(player, requestId, true);
        if (current.isEmpty()) {
            return;
        }
        JigsawStudioMenuState.Workcell workcell = current.get().workcell(workcellId);
        JigsawStudioMenuState.Variant variant = variant(workcell, pieceKey);
        if (workcell == null || variant == null || !variant.owned() || variant.dimensions().isEmpty()) {
            requests.stale(player);
            return;
        }
        Optional<JigsawStudioCellDimensions> adjusted = adjustedDimensions(
                variant.dimensions().orElseThrow(), axis, delta);
        if (adjusted.isEmpty()) {
            JigsawStudioMenuRequests.send(player, LegacyChatColor.RED + "That variant size is outside Iris limits.");
            return;
        }
        resizeVariant(player, requestId, workcellId, pieceKey, adjusted.get());
    }

    void resizeVariant(
            Player player,
            UUID requestId,
            String workcellId,
            String pieceKey,
            JigsawStudioCellDimensions dimensions
    ) {
        Optional<JigsawStudioMenuState> current = requests.matching(player, requestId, true);
        if (current.isEmpty()) {
            return;
        }
        JigsawStudioMenuState.Workcell workcell = current.get().workcell(workcellId);
        JigsawStudioMenuState.Variant variant = variant(workcell, pieceKey);
        if (workcell == null || variant == null || !variant.owned()) {
            requests.stale(player);
            return;
        }
        if (dimensions.width() > workcell.capacity().width()
                || dimensions.height() > workcell.capacity().height()
                || dimensions.depth() > workcell.capacity().depth()) {
            JigsawStudioMenuRequests.send(player, LegacyChatColor.RED + "Increase this workcell's capacity before making the variant larger.");
            return;
        }
        if (actions.resizeVariant(player, workcellId, pieceKey, dimensions)) {
            requests.closeAfterAction(player);
        }
    }

    void setRequireCaps(Player player, UUID requestId, boolean requireCaps) {
        Optional<JigsawStudioMenuState> current = requests.matching(player, requestId, true);
        if (current.isEmpty()) {
            return;
        }
        if (!current.get().irisExtended()) {
            JigsawStudioMenuRequests.send(player, LegacyChatColor.YELLOW + "Mandatory caps require Iris compatibility.");
            return;
        }
        if (current.get().requireCaps() == requireCaps) {
            JigsawStudioMenuRequests.send(player, LegacyChatColor.YELLOW + "Mandatory caps are already "
                    + (requireCaps ? "enabled." : "disabled."));
            return;
        }
        if (actions.setRequireCaps(player, requireCaps)) {
            confirmations.clear(player.getUniqueId());
            requests.closeAfterAction(player);
        }
    }

    void duplicateActiveFamily(Player player, UUID requestId, String themeKey) {
        Optional<JigsawStudioMenuState> current = requests.matching(player, requestId, true);
        if (current.isEmpty()) {
            return;
        }
        if (!current.get().irisExtended()) {
            JigsawStudioMenuRequests.send(player, LegacyChatColor.YELLOW + "Theme sets require Iris compatibility.");
            return;
        }
        if (!nextThemeSetKey(current.get().themeSets()).equals(themeKey)) {
            requests.stale(player);
            return;
        }
        if (actions.duplicateActiveFamily(player, themeKey)) {
            confirmations.clear(player.getUniqueId());
            requests.closeAfterAction(player);
        }
    }

    void adjustThemeSetWeight(
            Player player,
            UUID requestId,
            JigsawStudioMenuState.ThemeSet expected,
            int delta
    ) {
        Optional<JigsawStudioMenuState> current = requests.matching(player, requestId, true);
        if (current.isEmpty()) {
            return;
        }
        if (!current.get().irisExtended()) {
            JigsawStudioMenuRequests.send(player, LegacyChatColor.YELLOW + "Theme weights require Iris compatibility.");
            return;
        }
        JigsawStudioMenuState.ThemeSet themeSet = current.get().themeSet(expected.key());
        if (!expected.equals(themeSet)) {
            requests.stale(player);
            return;
        }
        Optional<Integer> weight = adjustedPositiveValue(themeSet.weight(), delta);
        if (weight.isEmpty()) {
            JigsawStudioMenuRequests.send(player, LegacyChatColor.RED + "Theme weights must remain positive.");
            return;
        }
        if (actions.updateThemeSetWeight(player, themeSet.key(), weight.get())) {
            confirmations.clear(player.getUniqueId());
            requests.closeAfterAction(player);
        }
    }

    void adjustVariantRule(
            Player player,
            UUID requestId,
            JigsawStudioMenuState.Workcell workcell,
            JigsawStudioMenuState.Variant expected,
            RuleField field,
            int delta
    ) {
        Optional<JigsawStudioMenuState> current = requests.matching(player, requestId, true);
        if (current.isEmpty()) {
            return;
        }
        JigsawStudioMenuState.Variant variant = activeVariant(current.get(), workcell.stableId());
        if (variant == null || !variant.owned() || !variant.pieceKey().equals(expected.pieceKey())) {
            requests.stale(player);
            return;
        }
        Optional<JigsawStudioPieceRules> rules = adjustedRules(variant.rules(), field, delta);
        if (rules.isEmpty()) {
            JigsawStudioMenuRequests.send(player, LegacyChatColor.RED + "That piece rule value is outside Iris limits.");
            return;
        }
        updateVariantRules(
                player,
                requestId,
                workcell.stableId(),
                variant.pieceKey(),
                rules.get());
    }

    void updateVariantRules(
            Player player,
            UUID requestId,
            String workcellId,
            String pieceKey,
            JigsawStudioPieceRules rules
    ) {
        Optional<JigsawStudioMenuState> current = requests.matching(player, requestId, true);
        if (current.isEmpty()) {
            return;
        }
        if (!current.get().irisExtended()) {
            JigsawStudioMenuRequests.send(player, LegacyChatColor.YELLOW + "Piece rules require Iris compatibility.");
            return;
        }
        JigsawStudioMenuState.Variant variant = activeVariant(current.get(), workcellId);
        if (variant == null || !variant.owned() || !variant.pieceKey().equals(pieceKey)) {
            requests.stale(player);
            return;
        }
        if (actions.updateVariantRules(player, workcellId, pieceKey, rules)) {
            confirmations.clear(player.getUniqueId());
            requests.closeAfterAction(player);
        }
    }

    void toggleVariantTheme(
            Player player,
            UUID requestId,
            JigsawStudioMenuState.Workcell workcell,
            JigsawStudioMenuState.Variant expected,
            String themeKey
    ) {
        Optional<JigsawStudioMenuState> current = requests.matching(player, requestId, true);
        if (current.isEmpty()) {
            return;
        }
        if (!current.get().irisExtended()) {
            JigsawStudioMenuRequests.send(player, LegacyChatColor.YELLOW + "Theme membership requires Iris compatibility.");
            return;
        }
        JigsawStudioMenuState.Variant variant = activeVariant(current.get(), workcell.stableId());
        if (variant == null
                || !variant.owned()
                || !variant.pieceKey().equals(expected.pieceKey())
                || current.get().themeSet(themeKey) == null) {
            requests.stale(player);
            return;
        }
        List<String> themes = new ArrayList<>(variant.themes());
        if (!themes.remove(themeKey)) {
            themes.add(themeKey);
        }
        if (actions.updateVariantThemes(
                player,
                workcell.stableId(),
                variant.pieceKey(),
                List.copyOf(themes))) {
            confirmations.clear(player.getUniqueId());
            requests.closeAfterAction(player);
        }
    }

    void adjustMembershipWeight(
            Player player,
            UUID requestId,
            String workcellId,
            JigsawStudioMenuState.Membership membership,
            int delta
    ) {
        Optional<JigsawStudioMenuState> current = requests.matching(player, requestId, true);
        if (current.isEmpty() || !hasMembership(current.get(), workcellId, membership)) {
            requests.stale(player);
            return;
        }
        JigsawStudioMenuState.Variant active = activeVariant(current.get(), workcellId);
        if (active == null) {
            requests.stale(player);
            return;
        }
        if (actions.adjustVariantWeight(
                player,
                workcellId,
                active.pieceKey(),
                membership.poolKey(),
                membership.entryIndex(),
                delta)) {
            confirmations.clear(player.getUniqueId());
            requests.closeAfterAction(player);
        }
    }

    void adjustMembershipChance(
            Player player,
            UUID requestId,
            String workcellId,
            JigsawStudioMenuState.Membership membership,
            int deltaPercentagePoints
    ) {
        Optional<JigsawStudioMenuState> current = requests.matching(player, requestId, true);
        if (current.isEmpty() || !hasMembership(current.get(), workcellId, membership)) {
            requests.stale(player);
            return;
        }
        if (!current.get().irisExtended()) {
            JigsawStudioMenuRequests.send(player, LegacyChatColor.YELLOW + "Per-entry chance requires Iris compatibility.");
            return;
        }
        JigsawStudioMenuState.Variant active = activeVariant(current.get(), workcellId);
        if (active == null) {
            requests.stale(player);
            return;
        }
        if (actions.adjustVariantChance(
                player,
                workcellId,
                active.pieceKey(),
                membership.poolKey(),
                membership.entryIndex(),
                deltaPercentagePoints)) {
            confirmations.clear(player.getUniqueId());
            requests.closeAfterAction(player);
        }
    }
}
