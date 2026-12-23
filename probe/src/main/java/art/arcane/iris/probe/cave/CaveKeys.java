package art.arcane.iris.probe.cave;

import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/** Small ids for names shared by all sampling threads. Id 0 is the empty name. */
public final class CaveKeys {
    private final ConcurrentHashMap<String, Integer> ids = new ConcurrentHashMap<>();
    private final List<String> names = new CopyOnWriteArrayList<>();

    public CaveKeys() {
        id("");
    }

    public int id(String name) {
        Integer known = ids.get(name);
        if (known != null) {
            return known;
        }
        synchronized (names) {
            return ids.computeIfAbsent(name, (String added) -> {
                names.add(added);
                return names.size() - 1;
            });
        }
    }

    public String name(int id) {
        return names.get(id);
    }

    public int size() {
        return names.size();
    }
}
