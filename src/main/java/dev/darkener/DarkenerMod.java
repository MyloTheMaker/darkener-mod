package dev.darkener;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import dev.darkener.DarkenerData.Profile;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerBlockEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.command.CommandSource;
import net.minecraft.command.argument.EntityArgumentType;
import net.minecraft.command.argument.IdentifierArgumentType;
import net.minecraft.inventory.SimpleInventory;
import net.minecraft.registry.Registries;
import net.minecraft.screen.SimpleNamedScreenHandlerFactory;
import net.minecraft.server.command.CommandManager;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.world.GameMode;

public class DarkenerMod implements ModInitializer {
    @Override
    public void onInitialize() {
        ServerTickEvents.END_SERVER_TICK.register(Manager::tick);
        ServerBlockEntityEvents.BLOCK_ENTITY_LOAD.register((be, world) -> Manager.trackBlockEntity(be));
        ServerBlockEntityEvents.BLOCK_ENTITY_UNLOAD.register((be, world) -> Manager.untrackBlockEntity(be));
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> Manager.forget(handler.getPlayer().getUuid()));
        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> register(dispatcher));
    }

    private static void register(CommandDispatcher<ServerCommandSource> d) {
        d.register(CommandManager.literal("darkener")
            .then(CommandManager.literal("become")
                .executes(c -> become(c.getSource(), c.getSource().getPlayerOrThrow()))
                .then(CommandManager.argument("player", EntityArgumentType.player())
                    .requires(s -> s.hasPermissionLevel(2))
                    .executes(c -> become(c.getSource(), EntityArgumentType.getPlayer(c, "player")))))
            .then(CommandManager.literal("revert")
                .executes(c -> revert(c.getSource(), c.getSource().getPlayerOrThrow()))
                .then(CommandManager.argument("player", EntityArgumentType.player())
                    .requires(s -> s.hasPermissionLevel(2))
                    .executes(c -> revert(c.getSource(), EntityArgumentType.getPlayer(c, "player")))))
            .then(CommandManager.literal("menu")
                .executes(c -> menu(c.getSource(), c.getSource().getPlayerOrThrow(), ""))
                .then(CommandManager.argument("player", EntityArgumentType.player())
                    .requires(s -> s.hasPermissionLevel(2))
                    .executes(c -> menu(c.getSource(), EntityArgumentType.getPlayer(c, "player"), ""))))
            .then(CommandManager.literal("search")
                .then(CommandManager.argument("text", StringArgumentType.greedyString())
                    .executes(c -> menu(c.getSource(), c.getSource().getPlayerOrThrow(), StringArgumentType.getString(c, "text")))))
            .then(CommandManager.literal("pick")
                .then(CommandManager.argument("item", IdentifierArgumentType.identifier())
                    .suggests((c, b) -> CommandSource.suggestIdentifiers(Registries.ITEM.getIds(), b))
                    .executes(c -> {
                        ServerPlayerEntity p = c.getSource().getPlayerOrThrow();
                        Identifier id = IdentifierArgumentType.getIdentifier(c, "item");
                        if (!Registries.ITEM.containsId(id)) {
                            c.getSource().sendError(Text.literal("Unknown item " + id));
                            return 0;
                        }
                        setItem(p, id.toString());
                        return 1;
                    })))
            .then(CommandManager.literal("recover")
                .requires(s -> s.hasPermissionLevel(2))
                .executes(c -> {
                    int n = Manager.recoverAll(c.getSource().getServer());
                    c.getSource().sendFeedback(() -> Text.literal("Recreated " + n + " Darkener item(s)."), true);
                    return n;
                }))
            .then(CommandManager.literal("range")
                .requires(s -> s.hasPermissionLevel(2))
                .then(CommandManager.argument("blocks", IntegerArgumentType.integer(1, 256))
                    .executes(c -> {
                        int n = IntegerArgumentType.getInteger(c, "blocks");
                        DarkenerData data = DarkenerData.get(c.getSource().getServer());
                        data.range = n;
                        data.markDirty();
                        c.getSource().sendFeedback(() -> Text.literal("Darkener pickup range set to " + n + " blocks."), true);
                        return n;
                    }))));
    }

    private static int become(ServerCommandSource src, ServerPlayerEntity target) {
        DarkenerData data = DarkenerData.get(src.getServer());
        Profile pr = data.profile(target.getUuid());
        pr.enabled = true;
        data.markDirty();
        src.sendFeedback(() -> Text.literal(target.getName().getString() + " is now a Darkener."), true);
        openMenu(target, "");
        return 1;
    }

    private static int revert(ServerCommandSource src, ServerPlayerEntity target) {
        DarkenerData data = DarkenerData.get(src.getServer());
        Profile pr = data.profile(target.getUuid());
        pr.enabled = false;
        if (pr.transformed) Manager.cancel(data, target, pr);
        data.markDirty();
        src.sendFeedback(() -> Text.literal(target.getName().getString() + " is no longer a Darkener."), true);
        return 1;
    }

    private static int menu(ServerCommandSource src, ServerPlayerEntity target, String query) {
        DarkenerData data = DarkenerData.get(src.getServer());
        Profile pr = data.profiles.get(target.getUuid());
        if (pr == null || !pr.enabled) {
            src.sendError(Text.literal(target.getName().getString() + " is not a Darkener. Use /darkener become first."));
            return 0;
        }
        openMenu(target, query);
        return 1;
    }

    public static void openMenu(ServerPlayerEntity p, String query) {
        DarkenerData data = DarkenerData.get(p.getServer());
        Profile pr = data.profile(p.getUuid());
        // Spectators cannot click container slots, so a transformed Darkener is briefly switched to Survival.
        if (pr.transformed && p.isSpectator()) p.changeGameMode(GameMode.SURVIVAL);
        p.openHandledScreen(new SimpleNamedScreenHandlerFactory(
            (syncId, inv, pl) -> new MenuHandler(syncId, inv, new SimpleInventory(54), (ServerPlayerEntity) pl, query),
            Text.literal("Choose your lightworld object")));
    }

    public static void setItem(ServerPlayerEntity p, String itemId) {
        DarkenerData data = DarkenerData.get(p.getServer());
        Profile pr = data.profile(p.getUuid());
        pr.item = itemId;
        Manager.refreshItem(data, p, pr);
        data.markDirty();
        Manager.message(p, "Your lightworld object is now " + itemId);
    }
}
