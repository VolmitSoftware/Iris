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

package art.arcane.iris.generation.stage;

import java.util.Arrays;

final class CarveColumnMask {
    private long[] words = new long[8];
    private int maxWord = -1;

    void add(int y) {
        if (y < 0) {
            return;
        }

        int wordIndex = y >> 6;
        if (wordIndex >= words.length) {
            words = Arrays.copyOf(words, Math.max(words.length << 1, wordIndex + 1));
        }

        words[wordIndex] |= 1L << (y & 63);
        if (wordIndex > maxWord) {
            maxWord = wordIndex;
        }
    }

    int nextSetBit(int fromBit) {
        if (maxWord < 0) {
            return -1;
        }

        int startBit = Math.max(0, fromBit);
        int wordIndex = startBit >> 6;
        if (wordIndex > maxWord) {
            return -1;
        }

        long word = words[wordIndex] & (-1L << (startBit & 63));
        while (true) {
            if (word != 0L) {
                return (wordIndex << 6) + Long.numberOfTrailingZeros(word);
            }

            wordIndex++;
            if (wordIndex > maxWord) {
                return -1;
            }
            word = words[wordIndex];
        }
    }

    int nextClearBit(int fromBit) {
        int startBit = Math.max(0, fromBit);
        int wordIndex = startBit >> 6;
        if (wordIndex > maxWord) {
            return startBit;
        }

        long word = ~words[wordIndex] & (-1L << (startBit & 63));
        while (true) {
            if (word != 0L) {
                return (wordIndex << 6) + Long.numberOfTrailingZeros(word);
            }

            wordIndex++;
            if (wordIndex > maxWord) {
                return wordIndex << 6;
            }
            word = ~words[wordIndex];
        }
    }

    boolean isEmpty() {
        return maxWord < 0;
    }

    void collectWalls(CarveColumnMask own, CarveColumnMask first, CarveColumnMask second,
                      CarveColumnMask third, CarveColumnMask fourth) {
        int top = Math.max(Math.max(topWord(first), topWord(second)), Math.max(topWord(third), topWord(fourth)));
        clear();
        if (top < 0) {
            return;
        }
        if (top >= words.length) {
            words = Arrays.copyOf(words, top + 1);
        }
        for (int index = 0; index <= top; index++) {
            long walls = (word(first, index) | word(second, index) | word(third, index) | word(fourth, index))
                    & ~word(own, index);
            words[index] = walls;
            if (walls != 0L) {
                maxWord = index;
            }
        }
    }

    private static int topWord(CarveColumnMask mask) {
        return mask == null ? -1 : mask.maxWord;
    }

    private static long word(CarveColumnMask mask, int index) {
        return mask == null || index > mask.maxWord ? 0L : mask.words[index];
    }

    boolean contains(int y) {
        if (y < 0) {
            return false;
        }

        int wordIndex = y >> 6;
        if (wordIndex > maxWord) {
            return false;
        }

        return (words[wordIndex] & (1L << (y & 63))) != 0L;
    }

    void clear() {
        if (maxWord < 0) {
            return;
        }

        for (int index = 0; index <= maxWord; index++) {
            words[index] = 0L;
        }
        maxWord = -1;
    }
}
