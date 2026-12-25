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

package art.arcane.iris.generation.biome;

import art.arcane.volmlib.util.documentation.Description;
import art.arcane.iris.pack.schema.annotation.MaxNumber;
import art.arcane.iris.pack.schema.annotation.MinNumber;
import art.arcane.iris.pack.schema.annotation.RegistryKey;
import art.arcane.iris.pack.schema.annotation.Required;
import art.arcane.iris.pack.schema.annotation.Snippet;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

@Snippet("custom-biome-particle")
@Accessors(chain = true)
@NoArgsConstructor
@AllArgsConstructor
@Description("A custom biome ambient particle")
@Data
public class IrisBiomeCustomParticle {
    @Required
    @RegistryKey("particle_type")
    @Description("The biome's particle type")
    private String particle = "minecraft:flash";

    @MinNumber(1)
    @MaxNumber(10000)
    @Description("The rarity")
    private int rarity = 35;

    /**
     * The authored particle key with its namespace. Datapacks need it, while {@link #getParticle()} may lack one.
     */
    public String getParticleKey() {
        if (particle == null || particle.isEmpty()) {
            return null;
        }
        return particle.indexOf(':') >= 0 ? particle : "minecraft:" + particle;
    }
}
