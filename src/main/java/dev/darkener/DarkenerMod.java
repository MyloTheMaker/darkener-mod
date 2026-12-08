package dev.darkener;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import dev.darkener.DarkenerData.Profile;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerBlockEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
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
        ServerEntityEvents.ENTITY_LOAD.register((entity, world) -> Manager.entityLoaded(entity));
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> Manager.forget(handler.getPlayer().getUuid()));
        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> register(dispatcher));
    }

    private static void register(CommandDispatcher<ServerCommandSource> d) {
        com.mojang.brigadier.tree.LiteralCommandNode<ServerCommandSource> root = d.register(CommandManager.literal("darkner")
            .then(CommandManager.literal("become")
                .executes(c -> become(c.getSource(), c.getSource().getPlayerOrThrow()))
                .then(CommandManager.argument("player", EntityArgumentType.player())
                    .requires(s -> s.hasPermissionLevel(2))
                    .executes(c -> become(c.getSource(), EntityArgumentType.getPlayer(c, "player")))))
            .then(CommandManager.literal("plantner")
                .executes(c -> becomePlantner(c.getSource(), c.getSource().getPlayerOrThrow()))
                .then(CommandManager.argument("player", EntityArgumentType.player())
                    .requires(s -> s.hasPermissionLevel(2))
                    .executes(c -> becomePlantner(c.getSource(), EntityArgumentType.getPlayer(c, "player")))))
            .then(CommandManager.literal("lightlimit")
                .requires(s -> s.hasPermissionLevel(2))
                .then(CommandManager.argument("minutes", IntegerArgumentType.integer(0, 1440))
                    .executes(c -> {
                        int m = IntegerArgumentType.getInteger(c, "minutes");
                        DarkenerData data = DarkenerData.get(c.getSource().getServer());
                        data.lightLimit = m;
                        data.markDirty();
                        return reply(c.getSource(), m == 0 ? "Plantners can stay in dark worlds indefinitely." : "Plantners wilt after " + m + " minutes in dark worlds.");
                    })))
            .then(CommandManager.literal("knight")
                .then(CommandManager.literal("give")
                    .requires(s -> s.hasPermissionLevel(2))
                    .then(CommandManager.argument("player", EntityArgumentType.player())
                        .executes(c -> giveKnight(c.getSource(), EntityArgumentType.getPlayer(c, "player")))))
                .then(CommandManager.literal("remove")
                    .requires(s -> s.hasPermissionLevel(2))
                    .then(CommandManager.argument("player", EntityArgumentType.player())
                        .executes(c -> removeKnight(c.getSource(), EntityArgumentType.getPlayer(c, "player")))))
                .then(CommandManager.literal("fly").requires(DarkenerMod::opOrKnight).executes(c -> {
                    ServerPlayerEntity p = c.getSource().getPlayerOrThrow();
                    Profile pr = DarkenerData.get(c.getSource().getServer()).profile(p.getUuid());
                    pr.fly = !pr.fly;
                    Knight.setFlight(p, pr.fly);
                    DarkenerData.get(c.getSource().getServer()).markDirty();
                    return reply(c.getSource(), pr.fly ? "You levitate." : "You descend.");
                }))
                .then(CommandManager.literal("slash").requires(DarkenerMod::opOrKnight)
                    .executes(c -> reply(c.getSource(), Knight.slash(c.getSource().getPlayerOrThrow()))))
                .then(CommandManager.literal("knives").requires(DarkenerMod::opOrKnight)
                    .executes(c -> reply(c.getSource(), Knight.knives(c.getSource().getPlayerOrThrow()))))
                .then(CommandManager.literal("pull").requires(DarkenerMod::opOrKnight)
                    .executes(c -> reply(c.getSource(), Knight.pull(c.getSource().getPlayerOrThrow()))))
                .then(CommandManager.literal("roar").requires(DarkenerMod::opOrKnight)
                    .executes(c -> reply(c.getSource(), Knight.roar(c.getSource().getPlayerOrThrow()))))
                .then(CommandManager.literal("dash").requires(DarkenerMod::opOrKnight)
                    .executes(c -> reply(c.getSource(), Knight.dash(c.getSource().getPlayerOrThrow())))))
            .then(CommandManager.literal("fountain")
                .requires(DarkenerMod::opOrKnight)
                .then(CommandManager.literal("create").executes(c -> {
                    ServerPlayerEntity p = c.getSource().getPlayerOrThrow();
                    DarkenerData data = DarkenerData.get(c.getSource().getServer());
                    data.fountains.add(new DarkenerData.Fountain(p.getWorld().getRegistryKey(),
                        new net.minecraft.util.math.Vec3d(Math.floor(p.getX()) + 0.5, Math.floor(p.getY()), Math.floor(p.getZ()) + 0.5), true));
                    data.markDirty();
                    return reply(c.getSource(), "A Dark Fountain opens here." + (data.fountainMode ? "" : " (Fountain mode is off: use /darkner fountain mode fountains.)"));
                }))
                .then(CommandManager.literal("close").executes(c -> setFountain(c.getSource(), 0)))
                .then(CommandManager.literal("open").executes(c -> setFountain(c.getSource(), 1)))
                .then(CommandManager.literal("remove").executes(c -> setFountain(c.getSource(), 2)))
                .then(CommandManager.literal("list").executes(c -> {
                    DarkenerData data = DarkenerData.get(c.getSource().getServer());
                    if (data.fountains.isEmpty()) return reply(c.getSource(), "No Dark Fountains.");
                    for (var f : data.fountains) {
                        String line = (f.open() ? "OPEN " : "closed ") + f.dim().getValue() + " " + (int) f.pos().x + " " + (int) f.pos().y + " " + (int) f.pos().z;
                        c.getSource().sendFeedback(() -> Text.literal(line), false);
                    }
                    return data.fountains.size();
                }))
                .then(CommandManager.literal("mode")
                    .requires(s -> s.hasPermissionLevel(2))
                    .then(CommandManager.literal("manual").executes(c -> {
                        DarkenerData data = DarkenerData.get(c.getSource().getServer());
                        data.fountainMode = false;
                        data.markDirty();
                        return reply(c.getSource(), "Gate is controlled manually (/darkner gate).");
                    }))
                    .then(CommandManager.literal("fountains").executes(c -> {
                        DarkenerData data = DarkenerData.get(c.getSource().getServer());
                        data.fountainMode = true;
                        data.markDirty();
                        return reply(c.getSource(), "Gate is open while at least one Dark Fountain is open.");
                    }))))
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
            .then(CommandManager.literal("itemform")
                .executes(c -> reply(c.getSource(), Manager.itemForm(DarkenerData.get(c.getSource().getServer()), c.getSource().getPlayerOrThrow())))
                .then(CommandManager.argument("player", EntityArgumentType.player())
                    .requires(s -> s.hasPermissionLevel(2))
                    .executes(c -> reply(c.getSource(), Manager.itemForm(DarkenerData.get(c.getSource().getServer()), EntityArgumentType.getPlayer(c, "player"))))))
            .then(CommandManager.literal("itemhold")
                .executes(c -> reply(c.getSource(), Manager.itemHold(DarkenerData.get(c.getSource().getServer()), c.getSource().getPlayerOrThrow())))
                .then(CommandManager.argument("player", EntityArgumentType.player())
                    .requires(s -> s.hasPermissionLevel(2))
                    .executes(c -> reply(c.getSource(), Manager.itemHold(DarkenerData.get(c.getSource().getServer()), EntityArgumentType.getPlayer(c, "player"))))))
            .then(CommandManager.literal("glow")
                .then(CommandManager.argument("on", com.mojang.brigadier.arguments.BoolArgumentType.bool())
                    .executes(c -> {
                        ServerPlayerEntity p = c.getSource().getPlayerOrThrow();
                        DarkenerData data = DarkenerData.get(c.getSource().getServer());
                        Profile pr = data.profile(p.getUuid());
                        pr.glow = com.mojang.brigadier.arguments.BoolArgumentType.getBool(c, "on");
                        Manager.refreshItem(data, p, pr);
                        data.markDirty();
                        return reply(c.getSource(), "Your item will " + (pr.glow ? "" : "not ") + "glow.");
                    })))
            .then(CommandManager.literal("fetch")
                .requires(s -> s.hasPermissionLevel(2))
                .then(CommandManager.argument("player", EntityArgumentType.player())
                    .executes(c -> reply(c.getSource(), Manager.fetch(DarkenerData.get(c.getSource().getServer()),
                        EntityArgumentType.getPlayer(c, "player"), c.getSource().getPlayerOrThrow())))))
            .then(CommandManager.literal("view")
                .then(CommandManager.argument("on", com.mojang.brigadier.arguments.BoolArgumentType.bool())
                    .executes(c -> {
                        ServerPlayerEntity p = c.getSource().getPlayerOrThrow();
                        DarkenerData data = DarkenerData.get(c.getSource().getServer());
                        Profile pr = data.profile(p.getUuid());
                        pr.view = com.mojang.brigadier.arguments.BoolArgumentType.getBool(c, "on");
                        data.markDirty();
                        return reply(c.getSource(), pr.view ? "You will watch through your carrier's eyes when picked up (sneak to leave)." : "Carrier view off.");
                    })))
            .then(CommandManager.literal("gate")
                .requires(s -> s.hasPermissionLevel(2))
                .then(CommandManager.literal("open").executes(c -> {
                    DarkenerData data = DarkenerData.get(c.getSource().getServer());
                    data.gateOpen = true;
                    data.markDirty();
                    return reply(c.getSource(), "Gate open: Darkeners are forced into item form in the Overworld.");
                }))
                .then(CommandManager.literal("close").executes(c -> {
                    DarkenerData data = DarkenerData.get(c.getSource().getServer());
                    data.gateOpen = false;
                    data.markDirty();
                    return reply(c.getSource(), "Gate closed: Darkeners are released and not forced into item form (locked item forms stay).");
                }))
                .then(CommandManager.literal("status").executes(c ->
                    reply(c.getSource(), "Gate is " + (DarkenerData.get(c.getSource().getServer()).gateOpen ? "open" : "closed") + "."))))
            .then(CommandManager.literal("ban")
                .requires(s -> s.hasPermissionLevel(2))
                .then(CommandManager.argument("item", IdentifierArgumentType.identifier())
                    .suggests((c, b) -> CommandSource.suggestIdentifiers(Registries.ITEM.getIds(), b))
                    .executes(c -> {
                        Identifier id = IdentifierArgumentType.getIdentifier(c, "item");
                        DarkenerData data = DarkenerData.get(c.getSource().getServer());
                        data.banned.add(id.toString());
                        data.markDirty();
                        return reply(c.getSource(), id + " can no longer be chosen. Players using it fall back to the player head.");
                    })))
            .then(CommandManager.literal("unban")
                .requires(s -> s.hasPermissionLevel(2))
                .then(CommandManager.argument("item", IdentifierArgumentType.identifier())
                    .suggests((c, b) -> CommandSource.suggestMatching(DarkenerData.get(c.getSource().getServer()).banned, b))
                    .executes(c -> {
                        Identifier id = IdentifierArgumentType.getIdentifier(c, "item");
                        DarkenerData data = DarkenerData.get(c.getSource().getServer());
                        data.banned.remove(id.toString());
                        data.markDirty();
                        return reply(c.getSource(), id + " can be chosen again.");
                    })))
            .then(CommandManager.literal("banned")
                .requires(s -> s.hasPermissionLevel(2))
                .executes(c -> {
                    DarkenerData data = DarkenerData.get(c.getSource().getServer());
                    return reply(c.getSource(), data.banned.isEmpty() ? "No banned items." : "Banned: " + String.join(", ", data.banned));
                }))
            .then(CommandManager.literal("goto")
                .requires(s -> s.hasPermissionLevel(2))
                .then(CommandManager.argument("player", EntityArgumentType.player())
                    .executes(c -> {
                        ServerPlayerEntity admin = c.getSource().getPlayerOrThrow();
                        ServerPlayerEntity t = EntityArgumentType.getPlayer(c, "player");
                        Profile pr = DarkenerData.get(c.getSource().getServer()).profile(t.getUuid());
                        if (!pr.transformed || pr.loc == null) return reply(c.getSource(), t.getName().getString() + " is not in item form.");
                        var w = c.getSource().getServer().getWorld(pr.loc.dim());
                        if (w == null) return reply(c.getSource(), "That dimension is not loaded.");
                        var pos = Manager.safeSpot(w, pr.loc.pos());
                        admin.teleport(w, pos.x, pos.y, pos.z, admin.getYaw(), admin.getPitch());
                        return reply(c.getSource(), "Teleported to " + t.getName().getString() + "'s item.");
                    })))
            .then(CommandManager.literal("where")
                .executes(c -> {
                    ServerPlayerEntity p = c.getSource().getPlayerOrThrow();
                    DarkenerData data = DarkenerData.get(c.getSource().getServer());
                    c.getSource().sendFeedback(() -> Text.literal("Your item: " + Manager.describe(c.getSource().getServer(), data.profile(p.getUuid()))
                        + " | Gate: " + (data.gate() ? "open" : "closed")), false);
                    return 1;
                }))
            .then(CommandManager.literal("list")
                .requires(s -> s.hasPermissionLevel(2))
                .executes(c -> {
                    var server = c.getSource().getServer();
                    DarkenerData data = DarkenerData.get(server);
                    int n = 0;
                    for (var e : data.profiles.entrySet()) {
                        if (!e.getValue().enabled && !e.getValue().knight) continue;
                        ServerPlayerEntity pl = server.getPlayerManager().getPlayer(e.getKey());
                        String nm = pl != null ? pl.getName().getString() : e.getKey().toString();
                        String line = nm + ": " + Manager.describe(server, e.getValue());
                        c.getSource().sendFeedback(() -> Text.literal(line), false);
                        n++;
                    }
                    if (n == 0) c.getSource().sendFeedback(() -> Text.literal("No Darkeners."), false);
                    return n;
                }))
            .then(CommandManager.literal("selfservice")
                .requires(s -> s.hasPermissionLevel(2))
                .then(CommandManager.argument("allowed", com.mojang.brigadier.arguments.BoolArgumentType.bool())
                    .executes(c -> {
                        boolean v = com.mojang.brigadier.arguments.BoolArgumentType.getBool(c, "allowed");
                        DarkenerData data = DarkenerData.get(c.getSource().getServer());
                        data.selfService = v;
                        data.markDirty();
                        c.getSource().sendFeedback(() -> Text.literal("Players " + (v ? "can" : "cannot") + " use /darkner become and revert on themselves."), false);
                        return 1;
                    })))
            .then(CommandManager.literal("reset")
                .requires(s -> s.hasPermissionLevel(2))
                .then(CommandManager.argument("player", EntityArgumentType.player())
                    .executes(c -> {
                        ServerPlayerEntity t = EntityArgumentType.getPlayer(c, "player");
                        Manager.reset(DarkenerData.get(c.getSource().getServer()), t);
                        return reply(c.getSource(), "Cleared all Darkener data for " + t.getName().getString() + ".");
                    })))
            .then(CommandManager.literal("recover")
                .requires(s -> s.hasPermissionLevel(2))
                .executes(c -> {
                    int n = Manager.recoverAll(c.getSource().getServer());
                    c.getSource().sendFeedback(() -> Text.literal("Recreated " + n + " Darkener item(s)."), false);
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
                        c.getSource().sendFeedback(() -> Text.literal("Darkener pickup range set to " + n + " blocks."), false);
                        return n;
                    }))));
        // /darkener still works as an alias
        d.register(CommandManager.literal("darkener").redirect(root));
    }

    private static boolean isKnight(ServerCommandSource s) {
        ServerPlayerEntity p = s.getPlayer();
        if (p == null) return false;
        Profile pr = DarkenerData.get(s.getServer()).profiles.get(p.getUuid());
        return pr != null && pr.knight;
    }

    private static boolean opOrKnight(ServerCommandSource s) {
        return s.hasPermissionLevel(2) || isKnight(s);
    }

    private static int giveKnight(ServerCommandSource src, ServerPlayerEntity target) {
        DarkenerData data = DarkenerData.get(src.getServer());
        Profile pr = data.profile(target.getUuid());
        pr.enabled = false; // the Knight is separate from Darkeners
        pr.plantner = false;
        if (pr.transformed || pr.holding) Manager.cancel(data, target, pr);
        pr.knight = true;
        data.markDirty();
        target.sendMessage(Text.literal("You are the Roaring Knight."), false);
        return reply(src, target.getName().getString() + " is now the Roaring Knight.");
    }

    private static int removeKnight(ServerCommandSource src, ServerPlayerEntity target) {
        DarkenerData data = DarkenerData.get(src.getServer());
        Profile pr = data.profile(target.getUuid());
        pr.knight = false;
        if (pr.fly) { pr.fly = false; Knight.setFlight(target, false); }
        data.markDirty();
        return reply(src, target.getName().getString() + " is no longer the Roaring Knight.");
    }

    /** mode 0 = close, 1 = open, 2 = remove the nearest Dark Fountain (within 24 blocks). */
    private static int setFountain(ServerCommandSource src, int mode) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayerEntity p = src.getPlayerOrThrow();
        DarkenerData data = DarkenerData.get(src.getServer());
        int best = -1;
        double bestDist = 24 * 24;
        for (int i = 0; i < data.fountains.size(); i++) {
            var f = data.fountains.get(i);
            if (f.dim() != p.getWorld().getRegistryKey()) continue;
            double dd = f.pos().squaredDistanceTo(p.getPos());
            if (dd <= bestDist) { bestDist = dd; best = i; }
        }
        if (best < 0) return reply(src, "No Dark Fountain within 24 blocks.");
        var f = data.fountains.get(best);
        if (mode == 2) data.fountains.remove(best);
        else data.fountains.set(best, new DarkenerData.Fountain(f.dim(), f.pos(), mode == 1));
        data.markDirty();
        return reply(src, mode == 2 ? "Fountain removed." : mode == 1 ? "Fountain opened." : "Fountain closed.");
    }

    private static int reply(ServerCommandSource src, String msg) {
        src.sendFeedback(() -> Text.literal(msg), false);
        return 1;
    }

    private static boolean denied(ServerCommandSource src, DarkenerData data, ServerPlayerEntity target) {
        if (src.hasPermissionLevel(2)) return false;
        if (!data.selfService || src.getPlayer() != target) {
            src.sendError(Text.literal("You are not allowed to do that."));
            return true;
        }
        return false;
    }

    private static int become(ServerCommandSource src, ServerPlayerEntity target) {
        DarkenerData data = DarkenerData.get(src.getServer());
        if (denied(src, data, target)) return 0;
        Profile pr = data.profile(target.getUuid());
        if (pr.knight) { src.sendError(Text.literal("The Roaring Knight cannot be a Darkener.")); return 0; }
        pr.enabled = true;
        pr.plantner = false;
        data.markDirty();
        src.sendFeedback(() -> Text.literal(target.getName().getString() + " is now a Darkener."), false);
        openMenu(target, "");
        return 1;
    }

    private static int becomePlantner(ServerCommandSource src, ServerPlayerEntity target) {
        DarkenerData data = DarkenerData.get(src.getServer());
        if (denied(src, data, target)) return 0;
        Profile pr = data.profile(target.getUuid());
        if (pr.knight) { src.sendError(Text.literal("The Roaring Knight cannot be a Plantner.")); return 0; }
        pr.enabled = true;
        pr.plantner = true;
        if (!ItemIndex.isPlant(pr.item)) { pr.item = "minecraft:poppy"; pr.snapshot = null; }
        if (pr.transformed) Manager.refreshItem(data, target, pr);
        data.markDirty();
        src.sendFeedback(() -> Text.literal(target.getName().getString() + " is now a Plantner."), false);
        openMenu(target, "");
        return 1;
    }

    private static int revert(ServerCommandSource src, ServerPlayerEntity target) {
        DarkenerData data = DarkenerData.get(src.getServer());
        if (denied(src, data, target)) return 0;
        Profile pr = data.profile(target.getUuid());
        pr.enabled = false;
        if (pr.transformed) Manager.cancel(data, target, pr);
        data.markDirty();
        src.sendFeedback(() -> Text.literal(target.getName().getString() + " is no longer a Darkener."), false);
        return 1;
    }

    private static int menu(ServerCommandSource src, ServerPlayerEntity target, String query) {
        DarkenerData data = DarkenerData.get(src.getServer());
        Profile pr = data.profiles.get(target.getUuid());
        if (pr == null || !pr.enabled) {
            src.sendError(Text.literal(target.getName().getString() + " is not a Darkener. Use /darkner become first."));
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
        if (data.banned.contains(itemId)) {
            Manager.message(p, "That item is not allowed.");
            return;
        }
        Profile pr = data.profile(p.getUuid());
        if (pr.plantner && !ItemIndex.isPlant(itemId)) {
            Manager.message(p, "A Plantner can only be a plant.");
            return;
        }
        if (!itemId.equals(pr.item)) pr.snapshot = null; // different item: old saved data no longer applies
        pr.item = itemId;
        Manager.refreshItem(data, p, pr);
        data.markDirty();
        Manager.message(p, "Your lightworld object is now " + itemId);
    }
}
