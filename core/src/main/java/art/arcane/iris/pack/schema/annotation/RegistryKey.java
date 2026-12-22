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

package art.arcane.iris.pack.schema.annotation;

import java.lang.annotation.Retention;
import java.lang.annotation.Target;

import static java.lang.annotation.ElementType.FIELD;
import static java.lang.annotation.RetentionPolicy.RUNTIME;

/** Unlike the RegistryList annotations, this never makes the content gate drop or exclude anything. */
@Retention(RUNTIME)
@Target(FIELD)
public @interface RegistryKey {
    String value();

    /** The start of a key selects every key that goes on with a slash or underscore, or after a final colon, slash or underscore. */
    boolean prefixes() default false;

    /** A namespace with its colon selects every key of that namespace. */
    boolean namespaces() default false;

    /** A name without a namespace stands for a Minecraft key. Iris compares the written text where this is false. */
    boolean shortNames() default true;

    /** A tag of the same registry is accepted too, written with a leading #. */
    boolean tags() default false;
}
