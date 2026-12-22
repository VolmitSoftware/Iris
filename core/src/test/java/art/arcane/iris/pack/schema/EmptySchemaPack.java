/*
 * Iris is a World Generator for Minecraft Servers
 * Copyright (c) 2026 Arcane Arts (Volmit Software)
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

package art.arcane.iris.pack.schema;

import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.testsupport.CompatTestPlatform;
import org.junit.rules.ExternalResource;
import org.junit.rules.TemporaryFolder;

import java.util.List;

/** An empty pack with its real loaders, on a platform whose registries have no keys. */
final class EmptySchemaPack extends ExternalResource {
    private final TemporaryFolder folder = new TemporaryFolder();
    private CompatTestPlatform platform;
    private IrisSettings previousSettings;
    private IrisData data;

    IrisData data() {
        return data;
    }

    @Override
    protected void before() throws Throwable {
        folder.create();
        previousSettings = IrisSettings.settings;
        IrisSettings.settings = new IrisSettings();
        platform = CompatTestPlatform.bind(folder.getRoot(), List.of());
        data = IrisData.get(folder.newFolder("pack"));
    }

    @Override
    protected void after() {
        data.close();
        platform.unbind();
        IrisSettings.settings = previousSettings;
        folder.delete();
    }
}
