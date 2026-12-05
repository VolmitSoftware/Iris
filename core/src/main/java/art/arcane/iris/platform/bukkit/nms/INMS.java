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

package art.arcane.iris.platform.bukkit.nms;

import java.util.function.Supplier;

/**
 * The NMS binding of the running Bukkit server. The Bukkit plugin installs it while it loads, once the native
 * providers are on the classpath and before any service or world can ask for it.
 */
public final class INMS {
    private static volatile Installation installation;

    private INMS() {
    }

    /**
     * Binds the result of {@code selection}. A selection that throws leaves Iris unbound and keeps the failure, so the
     * startup checks can report the real cause instead of a later {@link NoClassDefFoundError}.
     */
    public static void install(Supplier<INMSBinding> selection) {
        INMSBinding bound = null;
        Throwable failure = null;
        try {
            bound = selection.get();
        } catch (RuntimeException | LinkageError t) {
            failure = t;
        }
        installation = new Installation(bound, failure);
    }

    public static boolean isBound() {
        return installed().binding() != null;
    }

    public static Throwable bindFailure() {
        return installed().failure();
    }

    public static INMSBinding get() {
        Installation current = installed();
        if (current.binding() == null) {
            throw new IllegalStateException("Iris NMS binding is unavailable: "
                    + (current.failure() == null ? "unknown failure" : current.failure().getMessage()), current.failure());
        }
        return current.binding();
    }

    static void uninstall() {
        installation = null;
    }

    private static Installation installed() {
        Installation current = installation;
        if (current == null) {
            throw new IllegalStateException(
                    "Iris NMS binding was requested before the Bukkit plugin installed it; it is installed when the plugin loads.");
        }
        return current;
    }

    private record Installation(INMSBinding binding, Throwable failure) {
    }
}
