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

package art.arcane.iris.pack.validation;

import art.arcane.iris.platform.bukkit.BukkitBlockResolution;

import art.arcane.iris.spi.IrisLogging;
import com.google.gson.Gson;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.io.IO;
import art.arcane.volmlib.util.json.JSONObject;
import art.arcane.iris.world.task.J;
import lombok.Data;
import org.bukkit.block.data.BlockData;

import java.io.File;
import java.io.IOException;
import java.util.TreeMap;

@Data
public class IrisCompat {
    private KList<IrisCompatabilityBlockFilter> blockFilters;

    public IrisCompat() {
        blockFilters = getDefaultBlockCompatabilityFilters();
    }

    public static IrisCompat configured(File f) {
        IrisCompat def = new IrisCompat();
        String defa = new JSONObject(new Gson().toJson(def)).toString(4);
        J.attemptAsync(() -> IO.writeAll(new File(f.getParentFile(), "compat.default.json"), defa));


        if (!f.exists()) {
            J.a(() -> {
                try {
                    IO.writeAll(f, defa);
                } catch (IOException e) {
                    IrisLogging.error("Failed to writeNodeData to compat file");
                    IrisLogging.reportError(e);
                }
            });
        } else {
            // If the file doesn't exist, no additional mappings are present outside default
            // so we shouldn't try getting them
            try {
                IrisCompat rea = new Gson().fromJson(IO.readAll(f), IrisCompat.class);

                for (IrisCompatabilityBlockFilter i : rea.getBlockFilters()) {
                    def.getBlockFilters().add(i);
                }
            } catch (Throwable e) {
                IrisLogging.reportError(e);
            }
        }

        return def;
    }

    private static KList<IrisCompatabilityBlockFilter> getDefaultBlockCompatabilityFilters() {
        KList<IrisCompatabilityBlockFilter> filters = new KList<>();
        new TreeMap<>(LegacyBlockRenames.names()).forEach((name, other) ->
                filters.add(new IrisCompatabilityBlockFilter(name.substring(name.indexOf(':') + 1), other, false)));
        return filters;
    }

    public BlockData getBlock(String n) {
        String buf = n;
        int err = 16;

        BlockData tx = BukkitBlockResolution.getOrNull(buf, false);

        if (tx != null) {
            return tx;
        }

        searching:
        while (true) {
            if (err-- <= 0) {
                IrisLogging.warnOnce("compat-block:" + n, "Can't find block data for " + n + "; using STONE.");
                return BukkitBlockResolution.getNoCompat("STONE");
            }
            String m = buf;
            if (m.contains("[")) {
                m = m.split("\\Q[\\E")[0];
            }
            if (m.contains(":")) {
                m = m.split("\\Q:\\E", 2)[1];
            }

            for (IrisCompatabilityBlockFilter i : blockFilters) {
                if (i.getWhen().equalsIgnoreCase(i.isExact() ? buf : m)) {
                    BlockData b = i.getReplace();

                    if (b != null) {
                        return b;
                    }

                    buf = i.getSupplement();
                    continue searching;
                }
            }

            IrisLogging.warnOnce("compat-block:" + n, "Can't find block data for " + n + "; using STONE.");
            return BukkitBlockResolution.getNoCompat("STONE");
        }
    }
}
