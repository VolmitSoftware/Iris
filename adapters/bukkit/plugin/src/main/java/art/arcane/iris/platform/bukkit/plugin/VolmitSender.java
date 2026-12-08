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

package art.arcane.iris.platform.bukkit.plugin;

import art.arcane.iris.platform.bukkit.BukkitPlatform;
import art.arcane.iris.world.task.Scheduler;
import art.arcane.iris.configuration.IrisSettings;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.hud.HudPriority;
import art.arcane.volmlib.util.hud.HudSegment;
import art.arcane.volmlib.util.hud.HudSlot;
import art.arcane.volmlib.util.plugin.ComponentMessenger;
import art.arcane.volmlib.util.plugin.ComponentText;
import art.arcane.iris.localization.LegacyChatColor;
import art.arcane.iris.localization.LegacyMarkup;
import art.arcane.iris.localization.ChatReport;
import art.arcane.iris.localization.ConsoleGlyphs;
import art.arcane.iris.localization.PlayerIdentity;
import art.arcane.iris.localization.ProgressFeedback;
import art.arcane.iris.localization.ProgressLaneStyle;
import art.arcane.iris.localization.IrisLanguage;
import art.arcane.iris.localization.RuntimeUiMessages;
import art.arcane.volmlib.util.localization.MessageArgument;
import art.arcane.volmlib.util.format.Form;
import art.arcane.volmlib.util.math.M;
import lombok.Getter;
import lombok.Setter;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Server;
import org.bukkit.Sound;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.permissions.Permission;
import org.bukkit.permissions.PermissionAttachment;
import org.bukkit.permissions.PermissionAttachmentInfo;
import org.jetbrains.annotations.NotNull;
import org.bukkit.plugin.Plugin;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Represents a volume sender. A command sender with extra crap in it
 *
 * @author cyberpwn
 */
public class VolmitSender implements CommandSender, ProgressFeedback {
    private final CommandSender s;
    private String tag;
    @Getter
    @Setter
    private String command;

    /**
     * Wrap a command sender
     *
     * @param s the command sender
     */
    public VolmitSender(CommandSender s) {
        tag = "";
        this.s = s;
    }

    public VolmitSender(CommandSender s, String tag) {
        this.tag = tag;
        this.s = s;
    }

    public static <T> KList<T> paginate(KList<T> all, int linesPerPage, int page, AtomicBoolean hasNext) {
        int totalPages = (int) Math.ceil((double) all.size() / linesPerPage);
        page = page < 0 ? 0 : page >= totalPages ? totalPages - 1 : page;
        hasNext.set(page < totalPages - 1);
        KList<T> d = new KList<>();

        for (int i = linesPerPage * page; i < Math.min(all.size(), linesPerPage * (page + 1)); i++) {
            d.add(all.get(i));
        }

        return d;
    }

    /**
     * Get the command tag
     *
     * @return the command tag
     */
    public String getTag() {
        return tag;
    }

    /**
     * Set a command tag (prefix for sendMessage)
     *
     * @param tag the tag
     */
    public void setTag(String tag) {
        this.tag = tag;
    }

    /**
     * Is this sender a player?
     *
     * @return true if it is
     */
    @Override
    public boolean isPlayer() {
        return getS() instanceof Player;
    }

    /**
     * Force cast to player (be sure to check first)
     *
     * @return a casted player
     */
    public Player player() {
        return (Player) getS();
    }

    /**
     * Get the origin sender this object is wrapping
     *
     * @return the command sender
     */
    public CommandSender getS() {
        return s;
    }

    @Override
    public boolean isPermissionSet(String name) {
        return s.isPermissionSet(name);
    }

    @Override
    public boolean isPermissionSet(Permission perm) {
        return s.isPermissionSet(perm);
    }

    @Override
    public boolean hasPermission(String name) {
        return s.hasPermission(name);
    }

    @Override
    public boolean hasPermission(Permission perm) {
        return s.hasPermission(perm);
    }

    @Override
    public PermissionAttachment addAttachment(Plugin plugin, String name, boolean value) {
        return s.addAttachment(plugin, name, value);
    }

    @Override
    public PermissionAttachment addAttachment(Plugin plugin) {
        return s.addAttachment(plugin);
    }

    @Override
    public PermissionAttachment addAttachment(Plugin plugin, String name, boolean value, int ticks) {
        return s.addAttachment(plugin, name, value, ticks);
    }

    @Override
    public PermissionAttachment addAttachment(Plugin plugin, int ticks) {
        return s.addAttachment(plugin, ticks);
    }

    @Override
    public void removeAttachment(PermissionAttachment attachment) {
        s.removeAttachment(attachment);
    }

    @Override
    public void recalculatePermissions() {
        s.recalculatePermissions();
    }

    @Override
    public Set<PermissionAttachmentInfo> getEffectivePermissions() {
        return s.getEffectivePermissions();
    }

    @Override
    public boolean isOp() {
        return s.isOp();
    }

    @Override
    public void setOp(boolean value) {
        s.setOp(value);
    }

    public void hr() {
        ComponentMessenger.sendLiteral(s, "========================================================");
    }

    @Override
    public void sendProgress(double percent, String thing) {
        int l = 44;
        int g = (int) ((percent < 0 ? 1D : percent) * l);
        sendActionNoProcessing("" + "" + LegacyMarkup.pulse("#00ff80", "#00373d", 1D) + "<underlined> " + Form.repeat(" ", g) + "<reset>" + Form.repeat(" ", l - g));
    }

    @Override
    public Optional<PlayerIdentity> viewer() {
        if (!isPlayer()) {
            return Optional.empty();
        }
        Player player = player();
        return Optional.of(new PlayerIdentity(player.getUniqueId(), player.getName()));
    }

    @Override
    public boolean runOnViewerThread(Runnable update) {
        return Scheduler.runEntity(player(), update);
    }

    @Override
    public boolean runOnViewerThreadLater(Runnable update, int delayTicks, Runnable whenViewerGone) {
        return Scheduler.runEntity(player(), update, delayTicks, whenViewerGone);
    }

    @Override
    public boolean showsProgressLanes() {
        return isPlayer() && BukkitPlatform.hasHud();
    }

    @Override
    public void showProgressLane(
            String laneId,
            String title,
            double progress,
            ProgressLaneStyle style,
            long staleMillis
    ) {
        BukkitPlatform.showProgressLane(player(), laneId, title, progress, style, staleMillis);
    }

    @Override
    public void hideProgressLane(String laneId) {
        BukkitPlatform.hudLanes().hide(player(), laneId);
    }

    @Override
    public void retireProgressLane(String laneId) {
        BukkitPlatform.hudLanes().retire(player().getUniqueId(), laneId);
    }

    @Override
    public void sendAction(String action) {
        try {
            deliverAction(createNoPrefixComponent(action));
        } catch (RuntimeException ignored) {
        }
    }

    public void sendActionNoProcessing(String action) {
        try {
            deliverAction(createNoPrefixComponentNoProcessing(action));
        } catch (RuntimeException ignored) {
        }
    }

    private void deliverAction(ComponentText message) {
        Player player = player();
        if (BukkitPlatform.hasHud()) {
            String legacy = message.legacy();
            if (legacy.isBlank()) {
                BukkitPlatform.hudBar().clear(player, "iris:action");
            } else {
                BukkitPlatform.hudBar().publish(player, new HudSegment("iris:action", HudPriority.PROGRESS, 3000L, java.util.List.of(HudSlot.CENTER, HudSlot.LEFT), legacy));
            }
            return;
        }
        ComponentMessenger.sendActionBar(player, message);
    }

    private ComponentText createNoPrefixComponent(String rawMessage) {
        String message = fitForRecipient(rawMessage);
        if (!IrisSettings.get().getGeneral().canUseCustomColors(isPlayer())) {
            String t = LegacyChatColor.translateAlternateColorCodes('&', MiniMessage.miniMessage().stripTags(message));
            return ComponentText.markup(LegacyMarkup.mini(t));
        }

        String t = LegacyChatColor.translateAlternateColorCodes('&', message);
        String a = LegacyMarkup.aura(t, IrisSettings.get().getGeneral().getSpinh(), IrisSettings.get().getGeneral().getSpins(), IrisSettings.get().getGeneral().getSpinb(), 0.36);
        return ComponentText.markup(a);
    }

    private ComponentText createNoPrefixComponentNoProcessing(String message) {
        return ComponentText.markup(LegacyMarkup.mini(fitForRecipient(message)));
    }

    private ComponentText createComponent(String message) {
        if (!IrisSettings.get().getGeneral().canUseCustomColors(isPlayer())) {
            String t = LegacyChatColor.translateAlternateColorCodes('&', MiniMessage.miniMessage().stripTags(taggedForRecipient(message)));
            return ComponentText.markup(LegacyMarkup.mini(t));
        }

        String t = LegacyChatColor.translateAlternateColorCodes('&', taggedForRecipient(message));
        String a = LegacyMarkup.aura(t, IrisSettings.get().getGeneral().getSpinh(), IrisSettings.get().getGeneral().getSpins(), IrisSettings.get().getGeneral().getSpinb());
        return ComponentText.markup(a);
    }

    private ComponentText createComponentRaw(String message) {
        if (!IrisSettings.get().getGeneral().canUseCustomColors(isPlayer())) {
            String t = LegacyChatColor.translateAlternateColorCodes('&', MiniMessage.miniMessage().stripTags(taggedForRecipient(message)));
            return ComponentText.markup(LegacyMarkup.mini(t));
        }

        String t = LegacyChatColor.translateAlternateColorCodes('&', taggedForRecipient(message));
        return ComponentText.markup(LegacyMarkup.mini(t));
    }

    @Override
    public void sendMessage(String message) {
        if ((!IrisSettings.get().getGeneral().isUseCustomColorsIngame() && s instanceof Player) || !IrisSettings.get().getGeneral().isUseConsoleCustomColors()) {
            sendSection(LegacyChatColor.translateAlternateColorCodes('&', taggedForRecipient(message)));
            return;
        }

        if (message.contains("<NOMINI>")) {
            sendSection(LegacyChatColor.translateAlternateColorCodes('&', taggedForRecipient(message).replace("<NOMINI>", "")));
            return;
        }

        deliver(createComponent(message));
    }

    @Override
    public void sendSuccess(String message) {
        sendToned(ChatReport.Tone.SUCCESS, message);
    }

    @Override
    public void sendInfo(String message) {
        sendToned(ChatReport.Tone.INFO, message);
    }

    @Override
    public void sendWarning(String message) {
        sendToned(ChatReport.Tone.WARNING, message);
    }

    @Override
    public void sendError(String message) {
        sendToned(ChatReport.Tone.ERROR, message);
    }

    private void sendToned(ChatReport.Tone tone, String message) {
        sendMessage(isPlayer() ? tone.paint(message) : tone.marked(tone.consolePaint(message)));
    }

    @Override
    public void sendReport(ChatReport report) {
        if (!isPlayer()) {
            report.consoleLines().forEach(this::sendMessage);
            return;
        }
        sendUntagged(ChatReport.SPACER);
        sendMessage(report.titleLine().text());
        for (ChatReport.Line line : report.bodyLines(true)) {
            sendUntagged(line);
        }
    }

    private void sendUntagged(ChatReport.Line line) {
        if (!rendersMarkup()) {
            sendSection(line.text());
            return;
        }
        String text = line.clickable() && isPlayer() ? clickable(line) : line.text();
        deliver(createNoPrefixComponent(text));
    }

    private String clickable(ChatReport.Line line) {
        String command = line.command().replace("'", "\\'");
        String hover = ChatReport.clean(IrisLanguage.plain(RuntimeUiMessages.REPORT_CLICK_TO_INSERT,
                MessageArgument.untrusted("command", line.command()))).replace("'", "\\'");
        return "<click:suggest_command:'" + command + "'><hover:show_text:'" + hover + "'>"
                + line.text() + "</hover></click>";
    }

    private boolean rendersMarkup() {
        boolean playerWithoutColors = !IrisSettings.get().getGeneral().isUseCustomColorsIngame() && s instanceof Player;
        return !playerWithoutColors && IrisSettings.get().getGeneral().isUseConsoleCustomColors();
    }

    public void sendMessageBasic(String message) {
        sendSection(LegacyChatColor.translateAlternateColorCodes('&', taggedForRecipient(message)));
    }

    public void sendMessageRaw(String message) {
        if ((!IrisSettings.get().getGeneral().isUseCustomColorsIngame() && s instanceof Player) || !IrisSettings.get().getGeneral().isUseConsoleCustomColors()) {
            sendSection(LegacyChatColor.translateAlternateColorCodes('&', message));
            return;
        }

        if (message.contains("<NOMINI>")) {
            sendSection(message.replace("<NOMINI>", ""));
            return;
        }

        deliver(createComponentRaw(message));
    }

    public void sendComponent(Component component) {
        deliver(ComponentText.component(component));
    }

    private void sendSection(String text) {
        ComponentMessenger.sendSection(s, fitForRecipient(text));
    }

    private String taggedForRecipient(String message) {
        return fitForRecipient(getTag() + message);
    }

    private String fitForRecipient(String text) {
        if (s instanceof Player) {
            return text;
        }
        return ConsoleGlyphs.console().fit(text);
    }

    private void deliver(ComponentText message) {
        ComponentMessenger.send(s, message);
    }

    @Override
    public void sendMessage(String... messages) {
        for (String str : messages)
            sendMessage(str);
    }

    @Override
    @Deprecated
    public void sendMessage(UUID uuid, String message) {
        sendMessage(message);
    }

    @Override
    @Deprecated
    public void sendMessage(UUID uuid, String... messages) {
        sendMessage(messages);
    }

    @Override
    public Server getServer() {
        return s.getServer();
    }

    @Override
    public String getName() {
        return s.getName();
    }

    @NotNull
    @Override
    public Component name() {
        return Component.text(getName());
    }

    @Override
    public Spigot spigot() {
        return s.spigot();
    }

    public void playSound(Sound sound, float volume, float pitch) {
        if (isPlayer()) {
            player().playSound(player().getLocation(), sound, volume, pitch);
        }
    }
}
