package art.arcane.volmlib.nativelib.minecraft26_2.modded;

import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.server.rcon.RconConsoleSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.CommandBlockEntity;

import java.net.SocketAddress;
import java.util.UUID;

import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.RETURNS_DEFAULTS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** The command sources one Minecraft server creates for its console, players, command blocks, functions and RCON. */
public final class NativeCommandSources {
    public static final UUID PLAYER = UUID.fromString("0f6c1f0e-3c5a-4b1e-9a51-2f6f0f3f7a10");
    private final ServerLevel level = mock(ServerLevel.class, RETURNS_DEEP_STUBS);
    private final MinecraftServer server = mock(MinecraftServer.class, call -> switch (call.getMethod().getName()) {
        case "createCommandSourceStack" -> call.callRealMethod();
        case "findRespawnDimension", "overworld" -> level;
        case "getRespawnData" -> mock(call.getMethod().getReturnType(), RETURNS_DEEP_STUBS);
        default -> RETURNS_DEFAULTS.answer(call);
    });
    private final ServerPlayer player = mock(ServerPlayer.class);

    public NativeCommandSources() {
        when(level.getServer()).thenReturn(server);
        CommandSource chat = mock(CommandSource.class);
        when(player.commandSource()).thenReturn(chat);
        when(player.getUUID()).thenReturn(PLAYER);
        when(player.level()).thenReturn(level);
        player.connection = mock(ServerGamePacketListenerImpl.class);
        when(player.getName()).thenReturn(Component.literal("Player"));
        when(player.getDisplayName()).thenReturn(Component.literal("Player"));
    }

    /** Where the player connects from. */
    public void address(SocketAddress address) {
        when(player.connection.getRemoteAddress()).thenReturn(address);
    }

    public NativeCommandSource console() {
        return new NativeCommandSource(server.createCommandSourceStack());
    }

    /** The console running {@code execute as <player>}. */
    public NativeCommandSource consoleAsPlayer() {
        return new NativeCommandSource(server.createCommandSourceStack().withEntity(player));
    }

    /** A function in the {@code tick} or {@code load} tag. */
    public NativeCommandSource function() {
        return new NativeCommandSource(silent());
    }

    public NativeCommandSource functionAsPlayer() {
        return new NativeCommandSource(silent().withEntity(player));
    }

    public NativeCommandSource remoteConsole() {
        return new NativeCommandSource(new RconConsoleSource(server).createCommandSourceStack());
    }

    public NativeCommandSource commandBlock() {
        return new NativeCommandSource(block());
    }

    public NativeCommandSource commandBlockAsPlayer() {
        return new NativeCommandSource(block().withEntity(player));
    }

    public NativeCommandSource player() {
        return new NativeCommandSource(chat().withEntity(player));
    }

    /** A function a player starts without typing it, such as an advancement reward. */
    public NativeCommandSource playerFunction() {
        return new NativeCommandSource(chat().withEntity(player).withSuppressedOutput());
    }

    /** A player running {@code execute as <another entity>}. */
    public NativeCommandSource playerAsEntity() {
        Entity entity = mock(Entity.class);
        when(entity.getName()).thenReturn(Component.literal("Pig"));
        when(entity.getDisplayName()).thenReturn(Component.literal("Pig"));
        return new NativeCommandSource(chat().withEntity(entity));
    }

    /** Another player running {@code execute as <player>}. */
    public NativeCommandSource playerAsOtherPlayer() {
        return new NativeCommandSource(server.createCommandSourceStack().withSource(mock(CommandSource.class)).withEntity(player));
    }

    private CommandSourceStack chat() {
        return server.createCommandSourceStack().withSource(player.commandSource());
    }

    private CommandSourceStack silent() {
        return server.createCommandSourceStack().withSuppressedOutput();
    }

    private CommandSourceStack block() {
        CommandBlockEntity block = new CommandBlockEntity(BlockPos.ZERO, Blocks.COMMAND_BLOCK.defaultBlockState());
        block.setLevel(level);
        return block.getCommandBlock().createCommandSourceStack(level, mock(CommandSource.class));
    }
}
