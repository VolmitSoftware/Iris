package terrablender.api;

import java.util.function.UnaryOperator;

/** Stand-in with the names that {@code LandPlacement} looks for. */
public final class MaterialRuleManager {
    public enum RuleCategory { OVERWORLD, NETHER, END }

    public static UnaryOperator<Object> mods = UnaryOperator.identity();

    private MaterialRuleManager() {
    }

    public static Object getNamespacedRules(RuleCategory category, Object fallback) {
        return category == RuleCategory.OVERWORLD ? mods.apply(fallback) : fallback;
    }
}
