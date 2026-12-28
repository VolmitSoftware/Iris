package net.milkbowl.vault.permission;

import org.bukkit.OfflinePlayer;

/** The two methods of Vault's service that Iris calls by name. */
public abstract class Permission {
    public abstract boolean isEnabled();

    public abstract boolean playerHas(String world, OfflinePlayer player, String permission);
}
