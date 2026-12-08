package dev.darkener;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.command.argument.EntityArgumentType;
import net.minecraft.server.command.CommandManager;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;

/**
 * Darkener mod. All gameplay lives in the bundled data (data/darkeners/function/**), which Fabric
 * loads automatically as an always-on built-in datapack. This class only adds the /darkener commands.
 */
public class DarkenerMod implements ModInitializer {
    private static final String TAG = "darkener";

    @Override
    public void onInitialize() {
        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> register(dispatcher));
    }

    private static void register(CommandDispatcher<ServerCommandSource> d) {
        d.register(CommandManager.literal("darkener")
            // /darkener become [player]
            .then(CommandManager.literal("become")
                .executes(c -> become(c.getSource(), c.getSource().getPlayerOrThrow()))
                .then(CommandManager.argument("player", EntityArgumentType.player())
                    .requires(s -> s.hasPermissionLevel(2))
                    .executes(c -> become(c.getSource(), EntityArgumentType.getPlayer(c, "player")))))
            // /darkener revert [player]
            .then(CommandManager.literal("revert")
                .executes(c -> revert(c.getSource(), c.getSource().getPlayerOrThrow()))
                .then(CommandManager.argument("player", EntityArgumentType.player())
                    .requires(s -> s.hasPermissionLevel(2))
                    .executes(c -> revert(c.getSource(), EntityArgumentType.getPlayer(c, "player")))))
            // /darkener menu [player]  (item picker)
            .then(CommandManager.literal("menu")
                .executes(c -> menu(c.getSource(), c.getSource().getPlayerOrThrow()))
                .then(CommandManager.argument("player", EntityArgumentType.player())
                    .requires(s -> s.hasPermissionLevel(2))
                    .executes(c -> menu(c.getSource(), EntityArgumentType.getPlayer(c, "player")))))
            // /darkener recover   (admin)
            .then(CommandManager.literal("recover")
                .requires(s -> s.hasPermissionLevel(2))
                .executes(c -> {
                    run(c.getSource(), "function darkeners:admin/recover_all");
                    c.getSource().sendFeedback(() -> Text.literal("Recovered all transformed Darkeners."), true);
                    return 1;
                }))
            // /darkener range <blocks>   (admin)
            .then(CommandManager.literal("range")
                .requires(s -> s.hasPermissionLevel(2))
                .then(CommandManager.argument("blocks", IntegerArgumentType.integer(1, 256))
                    .executes(c -> {
                        int n = IntegerArgumentType.getInteger(c, "blocks");
                        run(c.getSource(), "scoreboard players set #range dk_range " + n);
                        c.getSource().sendFeedback(() -> Text.literal("Darkener hand-off range set to " + n + " blocks."), true);
                        return n;
                    }))));
    }

    private static int become(ServerCommandSource src, ServerPlayerEntity target) {
        String id = target.getUuidAsString();
        run(src, "tag " + id + " add " + TAG);
        run(src, "execute as " + id + " at @s run function darkeners:gui/open");
        src.sendFeedback(() -> Text.literal(target.getName().getString() + " is now a Darkener."), true);
        return 1;
    }

    private static int revert(ServerCommandSource src, ServerPlayerEntity target) {
        run(src, "tag " + target.getUuidAsString() + " remove " + TAG);
        src.sendFeedback(() -> Text.literal(target.getName().getString() + " is no longer a Darkener."), true);
        return 1;
    }

    private static int menu(ServerCommandSource src, ServerPlayerEntity target) {
        if (!target.getCommandTags().contains(TAG)) {
            src.sendError(Text.literal(target.getName().getString() + " is not a Darkener. Use /darkener become first."));
            return 0;
        }
        run(src, "execute as " + target.getUuidAsString() + " at @s run function darkeners:gui/open");
        return 1;
    }

    /** Runs a command with elevated permissions, so normal players can use the player-facing subcommands. */
    private static void run(ServerCommandSource src, String command) {
        src.getServer().getCommandManager().executeWithPrefix(src.withLevel(4).withSilent(), command);
    }
}
