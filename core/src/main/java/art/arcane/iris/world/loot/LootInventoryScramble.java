package art.arcane.iris.world.loot;

import art.arcane.volmlib.util.math.RNG;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

/** Spreads stacked loot into empty slots and shuffles it, so a filled container does not look machine-packed. */
public final class LootInventoryScramble {
    private LootInventoryScramble() {
    }

    public static void scramble(Inventory inventory, RNG rng) {
        ItemStack[] items = inventory.getContents();
        ItemStack[] nitems = new ItemStack[inventory.getSize()];
        System.arraycopy(items, 0, nitems, 0, items.length);
        boolean packedFull = false;

        splitting:
        for (int i = 0; i < nitems.length; i++) {
            ItemStack is = nitems[i];

            if (is != null && is.getAmount() > 1 && !packedFull) {
                for (int j = 0; j < nitems.length; j++) {
                    if (nitems[j] == null) {
                        int take = rng.nextInt(is.getAmount());
                        take = take == 0 ? 1 : take;
                        is.setAmount(is.getAmount() - take);
                        nitems[j] = is.clone();
                        nitems[j].setAmount(take);
                        continue splitting;
                    }
                }

                packedFull = true;
            }
        }

        for (int i = nitems.length; i > 1; i--) {
            int j = rng.nextInt(i);
            ItemStack tmp = nitems[i - 1];
            nitems[i - 1] = nitems[j];
            nitems[j] = tmp;
        }

        inventory.setContents(nitems);
    }
}
