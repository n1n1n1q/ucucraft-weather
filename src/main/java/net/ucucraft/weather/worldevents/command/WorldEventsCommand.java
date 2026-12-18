package net.ucucraft.weather.worldevents.command;

import java.util.logging.Level;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.tree.LiteralCommandNode;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import net.ucucraft.weather.worldevents.WorldEvents;
import net.ucucraft.weather.worldevents.lang.Msg;

@SuppressWarnings("UnstableApiUsage")
public final class WorldEventsCommand {

    private WorldEventsCommand() {
    }

    public static LiteralCommandNode<CommandSourceStack> build(WorldEvents plugin) {
        return Commands.literal("worldevent")
                .requires(source -> source.getSender().hasPermission(CommandSupport.PERMISSION))
                .executes(context -> help(plugin, context.getSource()))
                .then(Commands.literal("help").executes(context -> help(plugin, context.getSource())))
                .then(QueryCommands.list(plugin))
                .then(QueryCommands.info(plugin))
                .then(LifecycleCommands.start(plugin))
                .then(LifecycleCommands.stop(plugin))
                .then(ScheduleCommands.schedule(plugin))
                .then(ScheduleCommands.cancel(plugin))
                .then(ScheduleCommands.time(plugin))
                .then(reload(plugin))
                .build();
    }

    private static int help(WorldEvents plugin, CommandSourceStack source) {
        var sender = source.getSender();
        plugin.lang().send(sender, Msg.HELP_HEADER);
        for (Msg line : java.util.List.of(Msg.HELP_LIST, Msg.HELP_INFO, Msg.HELP_START, Msg.HELP_STOP,
                Msg.HELP_SCHEDULE, Msg.HELP_CANCEL, Msg.HELP_TIME, Msg.HELP_RELOAD)) {
            plugin.lang().sendRaw(sender, line);
        }
        return Command.SINGLE_SUCCESS;
    }

    private static LiteralArgumentBuilder<CommandSourceStack> reload(WorldEvents plugin) {
        return Commands.literal("reload")
                .requires(CommandSupport.permission("reload"))
                .executes(context -> {
                    try {
                        plugin.reload();
                        plugin.lang().send(context.getSource().getSender(), Msg.RELOAD_SUCCESS);
                    } catch (RuntimeException e) {
                        plugin.getLogger().log(Level.SEVERE, "Reload failed", e);
                        plugin.lang().send(context.getSource().getSender(), Msg.RELOAD_FAILED);
                    }
                    return Command.SINGLE_SUCCESS;
                });
    }
}
