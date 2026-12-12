package art.arcane.iris.structure.object;

import art.arcane.iris.pack.validation.ContentGate;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.StringJoiner;
import java.util.TreeMap;

/**
 * The ground whitelist and blacklist of an object placement. An entry is a block ID, a block state
 * such as {@code minecraft:farmland[moisture=7]} (listed properties must match), or a block tag
 * written as {@code #minecraft:dirt}.
 */
public final class ObjectGroundFilter {
    private static final ObjectGroundFilter NONE = new ObjectGroundFilter(List.of(), List.of());

    static final int RESTS_ON_FLOOR = 1;
    static final int RESTS_ON_FLUID = 2;

    private final Matcher whitelist;
    private final Matcher blacklist;
    private volatile int audited;

    private ObjectGroundFilter(List<Rule> whitelist, List<Rule> blacklist) {
        this.whitelist = new Matcher(whitelist);
        this.blacklist = new Matcher(blacklist);
    }

    public static ObjectGroundFilter of(List<String> whitelist, List<String> blacklist) {
        List<Rule> allowed = parse(whitelist);
        List<Rule> denied = parse(blacklist);
        return allowed.isEmpty() && denied.isEmpty() ? NONE : new ObjectGroundFilter(allowed, denied);
    }

    public static List<Rule> parse(List<String> entries) {
        List<Rule> rules = new ArrayList<>();
        if (entries == null) {
            return rules;
        }
        for (String entry : entries) {
            Rule rule = Rule.parse(entry);
            if (rule != null && !rules.contains(rule)) {
                rules.add(rule);
            }
        }
        return rules;
    }

    public boolean isEmpty() {
        return whitelist.rules.isEmpty() && blacklist.rules.isEmpty();
    }

    /**
     * Claims the one audit of this filter for a way of resting, once fluids can be told apart.
     *
     * @param resting {@link #RESTS_ON_FLOOR} or {@link #RESTS_ON_FLUID}
     */
    boolean claimAudit(int resting) {
        int done = audited;
        if ((done & resting) != 0 || !IrisPlatforms.isBound()) {
            return false;
        }
        audited = done | resting;
        return true;
    }

    public List<Rule> whitelist() {
        return whitelist.rules;
    }

    /** True when the whitelist has entries and each one is a fluid block. */
    public boolean whitelistOnlyFluids() {
        return !whitelist.rules.isEmpty() && whitelist.rules.stream().allMatch(rule -> kind(rule) == Kind.FLUID);
    }

    /** True when the whitelist has entries and each one is a known block that is not a fluid. */
    public boolean whitelistWithoutFluids() {
        return !whitelist.rules.isEmpty() && whitelist.rules.stream().allMatch(rule -> kind(rule) == Kind.OTHER);
    }

    public List<Rule> blacklistedFluids() {
        return blacklist.rules.stream().filter(rule -> kind(rule) == Kind.FLUID).toList();
    }

    // Tags and blocks this platform does not know may name anything, so they count as unknown.
    private static Kind kind(Rule rule) {
        if (rule.tag() || !IrisPlatforms.isBound()) {
            return Kind.UNKNOWN;
        }
        NativeBlockState state = IrisPlatforms.get().registries().blockOrNull(rule.key(), false);
        if (state == null) {
            return Kind.UNKNOWN;
        }
        return state.isFluid() ? Kind.FLUID : Kind.OTHER;
    }

    private enum Kind {
        FLUID,
        OTHER,
        UNKNOWN
    }

    /**
     * @param ground the block under the object, or null when the column has no ground there
     */
    public boolean accepts(NativeBlockState ground) {
        if (ground == null) {
            return whitelist.rules.isEmpty();
        }
        String key = ground.key();
        String material = material(ground, key);
        return (whitelist.rules.isEmpty() || whitelist.matches(material, key)) && !blacklist.matches(material, key);
    }

    private static String material(NativeBlockState state, String key) {
        String memoized = state.materialKey();
        if (memoized != null) {
            return memoized;
        }
        int bracket = key.indexOf('[');
        return bracket < 0 ? key : key.substring(0, bracket);
    }

    /**
     * @param tag        true when {@code key} names a block tag
     * @param properties block state properties that must match; empty for a tag or a bare block ID
     */
    public record Rule(boolean tag, String key, Map<String, String> properties) {
        static Rule parse(String entry) {
            if (entry == null) {
                return null;
            }
            String trimmed = entry.trim();
            if (trimmed.startsWith("#")) {
                String tag = trimmed.substring(1).trim().toLowerCase(Locale.ROOT);
                if (tag.isEmpty()) {
                    return null;
                }
                return new Rule(true, tag.indexOf(':') < 0 ? "minecraft:" + tag : tag, Map.of());
            }
            String state = ContentGate.normalizeState(trimmed);
            if (state == null) {
                return null;
            }
            return new Rule(false, ContentGate.baseKey(state), stateProperties(state));
        }

        @Override
        public String toString() {
            if (tag) {
                return "#" + key;
            }
            if (properties.isEmpty()) {
                return key;
            }
            StringJoiner joined = new StringJoiner(",", key + "[", "]");
            new TreeMap<>(properties).forEach((name, value) -> joined.add(name + "=" + value));
            return joined.toString();
        }
    }

    static Map<String, String> stateProperties(String state) {
        int open = state.indexOf('[');
        int close = state.lastIndexOf(']');
        if (open < 0 || close <= open + 1) {
            return Map.of();
        }
        Map<String, String> properties = new LinkedHashMap<>();
        for (String pair : state.substring(open + 1, close).split(",")) {
            int equals = pair.indexOf('=');
            if (equals > 0) {
                properties.put(pair.substring(0, equals).trim().toLowerCase(Locale.ROOT),
                        pair.substring(equals + 1).trim().toLowerCase(Locale.ROOT));
            }
        }
        return Map.copyOf(properties);
    }

    private static final class Matcher {
        private final List<Rule> rules;
        private final Set<String> blocks = new HashSet<>();
        private final List<Rule> states = new ArrayList<>();
        private final List<String> tags = new ArrayList<>();
        private volatile Set<String> tagMembers;

        private Matcher(List<Rule> rules) {
            this.rules = List.copyOf(rules);
            for (Rule rule : rules) {
                if (rule.tag()) {
                    tags.add(rule.key());
                } else if (rule.properties().isEmpty()) {
                    blocks.add(rule.key());
                } else {
                    states.add(rule);
                }
            }
        }

        private boolean matches(String material, String key) {
            if (blocks.contains(material) || (!tags.isEmpty() && tagMembers().contains(material))) {
                return true;
            }
            if (states.isEmpty()) {
                return false;
            }
            Map<String, String> actual = null;
            for (Rule rule : states) {
                if (!rule.key().equals(material)) {
                    continue;
                }
                if (actual == null) {
                    actual = stateProperties(key.toLowerCase(Locale.ROOT));
                }
                if (actual.entrySet().containsAll(rule.properties().entrySet())) {
                    return true;
                }
            }
            return false;
        }

        // Tags resolve on first use because placements are built before the platform registries load.
        private Set<String> tagMembers() {
            Set<String> members = tagMembers;
            if (members != null) {
                return members;
            }
            if (!IrisPlatforms.isBound()) {
                return Set.of();
            }
            members = new HashSet<>();
            for (String tag : tags) {
                Set<String> resolved = IrisPlatforms.get().registries().blockTagMembers(tag);
                if (resolved == null) {
                    IrisLogging.warn("Ground filter tag #" + tag + " has no blocks on this platform");
                } else {
                    members.addAll(resolved);
                }
            }
            tagMembers = members;
            return members;
        }
    }
}
