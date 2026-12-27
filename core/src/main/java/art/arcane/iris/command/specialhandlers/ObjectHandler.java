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

package art.arcane.iris.command.specialhandlers;

import art.arcane.iris.generation.procedural.ProceduralObjectCatalog;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.loading.ObjectResourceLoader;
import art.arcane.iris.pack.PackDirectoryResolver;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.iris.command.DirectorParameterHandler;
import art.arcane.volmlib.util.director.exceptions.DirectorParsingException;

import java.util.List;
import java.util.Optional;

public class ObjectHandler implements DirectorParameterHandler<String> {
    @Override
    public KList<String> getPossibilities() {
        KList<String> keys = new KList<>();
        for (IrisData pack : packs()) {
            keys.add(pack.getObjectLoader().getPossibleKeys());
        }
        return keys;
    }

    private List<IrisData> packs() {
        IrisData data = data();
        return data != null ? List.of(data)
                : PackDirectoryResolver.listVisiblePackDirectories(IrisPlatforms.get().packsFolder()).stream().map(IrisData::get).toList();
    }

    @Override
    public String toString(String irisObject) {
        return irisObject;
    }

    @Override
    public String parse(String in, boolean force) throws DirectorParsingException {
        return listed(in).or(() -> variant(in))
                .orElseThrow(() -> new DirectorParsingException("Unable to find Object \"" + in + "\""));
    }

    private Optional<String> listed(String in) {
        return getPossibilities().stream().filter((String key) -> key.equalsIgnoreCase(in)).findFirst();
    }

    /** One variant of a listed recipe, which the list names only as a whole. */
    private Optional<String> variant(String in) {
        int separator = in.indexOf(ProceduralObjectCatalog.VARIANT_SEPARATOR);
        if (separator < 0) {
            return Optional.empty();
        }
        return listed(in.substring(0, separator)).map((String recipe) -> recipe + in.substring(separator))
                .filter((String key) -> packs().stream().anyMatch((IrisData pack) -> pack.getObjectLoader() instanceof ObjectResourceLoader objects
                        && objects.procedural().variants(key).isPresent()));
    }

    @Override
    public boolean supports(Class<?> type) {
        return type.equals(String.class);
    }

    @Override
    public String getRandomDefault() {
        String f = getPossibilities().getRandom();

        return f == null ? "object" : f;
    }
}
