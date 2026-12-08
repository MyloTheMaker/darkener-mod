package dev.darkener;

import dev.darkener.DarkenerData.Kind;
import dev.darkener.DarkenerData.Loc;
import dev.darkener.DarkenerData.Profile;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.block.BlockState;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.decoration.ItemFrameEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.inventory.Inventory;
import net.minecraft.entity.InventoryOwner;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.GameMode;
import net.minecraft.world.World;

/** All Darkener gameplay logic. */
public final class Manager {
    private static final int SCAN_INTERVAL = 5;
    private static final int RECREATE_AFTER = 100; // ticks without finding the item (5 s)

    /** Loaded block entities (chests, barrels, hoppers, shulkers...) that may hold the item. */
    private static final Set<BlockEntity> BLOCK_ENTITIES = Collections.newSetFromMap(new IdentityHashMap<>());
    /** Token each player was holding the last time we saw them in the Overworld (inventory-swap handoff). */
    private static final Map<UUID, UUID> LAST_HELD = new HashMap<>();
    private static final Map<UUID, Boolean> WAS_OVERWORLD = new HashMap<>();
    private static final Map<UUID, ItemStack> SNAP = new HashMap<>();
    private static int heavyScans = 0;

    private Manager() {}

    public static void trackBlockEntity(BlockEntity be) { BLOCK_ENTITIES.add(be); }
    public static void untrackBlockEntity(BlockEntity be) { BLOCK_ENTITIES.remove(be); }
    public static void forget(UUID player) { LAST_HELD.remove(player); WAS_OVERWORLD.remove(player); }

    private static boolean inOverworld(Entity e) {
        return e.getWorld().getRegistryKey() == World.OVERWORLD;
    }

    // ------------------------------------------------------------------ tick

    public static void tick(MinecraftServer server) {
        DarkenerData data = DarkenerData.get(server);
        for (ServerPlayerEntity p : new ArrayList<>(server.getPlayerManager().getPlayerList())) {
            boolean overworld = inOverworld(p);
            Profile pr = data.profiles.get(p.getUuid());
            Boolean was = WAS_OVERWORLD.put(p.getUuid(), overworld);
            boolean menuOpen = p.currentScreenHandler instanceof MenuHandler;

            if (pr != null) {
                if (pr.transformed && !pr.enabled) {
                    cancel(data, p, pr);
                } else if (pr.enabled && !pr.transformed && overworld && !menuOpen) {
                    transform(data, p, pr);
                }
            }
            boolean transformed = pr != null && pr.transformed;

            // A player arriving back in the Overworld collects Darkener items lying nearby.
            if (was != null && !was && overworld && !transformed) giveNearby(data, p);

            if (transformed) {
                p.fallDistance = 0;
                if (!menuOpen && !p.isSpectator()) p.changeGameMode(GameMode.SPECTATOR);
                follow(server, p, pr);
            }
        }
        if (server.getTicks() % SCAN_INTERVAL == 0) scan(server, data);
    }

    // ------------------------------------------------------------ transform

    private static void transform(DarkenerData data, ServerPlayerEntity p, Profile pr) {
        pr.token = UUID.randomUUID();
        pr.transformed = true;
        pr.missing = 0;
        ServerWorld w = p.getServerWorld();
        spawnItem(w, p.getPos(), p, pr);
        pr.loc = new Loc(Kind.ITEM, w.getRegistryKey(), p.getPos(), null);
        p.changeGameMode(GameMode.SPECTATOR);
        p.sendMessage(Text.literal("You are now an object in the light world."), true);
        data.markDirty();
    }

    private static void spawnItem(ServerWorld w, Vec3d pos, ServerPlayerEntity owner, Profile pr) {
        ItemStack stack = Tokens.make(owner, pr.item, pr.token, pr.snapshot);
        ItemEntity e = new ItemEntity(w, pos.x, pos.y, pos.z, stack);
        e.setVelocity(Vec3d.ZERO);
        e.setPickupDelay(0);
        e.setNeverDespawn();
        e.setInvulnerable(true);
        e.setGlowing(true);
        e.setCustomName(stack.getName());
        e.setCustomNameVisible(true);
        w.spawnEntity(e);
        pr.loc = new Loc(Kind.ITEM, w.getRegistryKey(), pos, e.getUuid());
    }

    /** The Darkener player stops being a Darkener while transformed. */
    public static void cancel(DarkenerData data, ServerPlayerEntity p, Profile pr) {
        pr.transformed = false;
        pr.token = null;
        pr.loc = null;
        pr.missing = 0;
        heavyScans = 3;
        p.changeGameMode(GameMode.SURVIVAL);
        data.markDirty();
    }

    /** Called when the player's chosen object changes: replace the live item. */
    public static void refreshItem(DarkenerData data, ServerPlayerEntity p, Profile pr) {
        if (!pr.transformed) return;
        pr.token = UUID.randomUUID(); // old item becomes an orphan and is purged
        pr.missing = 0;
        heavyScans = 3;
        spawnItem(p.getServerWorld(), p.getPos(), p, pr);
        data.markDirty();
    }

    /** Admin recovery: recreate every transformed Darkener's item at their location. */
    public static int recoverAll(MinecraftServer server) {
        DarkenerData data = DarkenerData.get(server);
        int n = 0;
        for (ServerPlayerEntity p : server.getPlayerManager().getPlayerList()) {
            Profile pr = data.profiles.get(p.getUuid());
            if (pr != null && pr.transformed) {
                refreshItem(data, p, pr);
                n++;
            }
        }
        return n;
    }

    private static void restore(DarkenerData data, ServerPlayerEntity d, Profile pr, ServerWorld w, Vec3d pos) {
        Vec3d safe = safeSpot(w, pos);
        d.teleport(w, safe.x, safe.y, safe.z, d.getYaw(), d.getPitch());
        d.changeGameMode(GameMode.SURVIVAL);
        d.sendMessage(Text.literal("You have returned in the dark world."), true);
        if (pr.token != null) LAST_HELD.values().removeIf(t -> t.equals(pr.token));
        pr.transformed = false;
        pr.token = null; // the item left behind is an orphan and is purged by the next scan
        pr.loc = null;
        pr.missing = 0;
        heavyScans = 3;
        data.markDirty();
    }

    // --------------------------------------------------------------- follow

    private static void follow(MinecraftServer s, ServerPlayerEntity p, Profile pr) {
        Loc l = pr.loc;
        if (l == null) return;
        ServerWorld w = s.getWorld(l.dim());
        if (w == null) return;
        Vec3d pos = l.pos();
        switch (l.kind()) {
            case PLAYER, PLAYER_ENDER -> {
                ServerPlayerEntity h = l.ref() == null ? null : s.getPlayerManager().getPlayer(l.ref());
                if (h != null && h != p) { w = h.getServerWorld(); pos = h.getPos(); }
            }
            case ITEM, ENTITY -> {
                Entity e = l.ref() == null ? null : w.getEntity(l.ref());
                if (e != null) pos = e.getPos();
            }
            default -> { }
        }
        if (p.getServerWorld() != w || p.getPos().squaredDistanceTo(pos) > 0.0025) {
            p.teleport(w, pos.x, pos.y, pos.z, p.getYaw(), p.getPitch());
        }
    }

    // ----------------------------------------------------------------- scan

    private static void scan(MinecraftServer server, DarkenerData data) {
        Set<UUID> active = new HashSet<>();
        for (Profile pr : data.profiles.values()) {
            if (pr.transformed && pr.token != null) active.add(pr.token);
        }
        Map<UUID, Loc> found = new HashMap<>();
        SNAP.clear();

        // Players: inventory, offhand, armor and ender chest. Cheap, so always done (also purges stale items).
        for (ServerPlayerEntity p : server.getPlayerManager().getPlayerList()) {
            Loc loc = new Loc(Kind.PLAYER, p.getWorld().getRegistryKey(), p.getPos(), p.getUuid());
            UUID held = scanInventory(p.getInventory(), loc, found, active);
            Loc enderLoc = new Loc(Kind.PLAYER_ENDER, p.getWorld().getRegistryKey(), p.getPos(), p.getUuid());
            scanInventory(p.getEnderChestInventory(), enderLoc, found, active);
            if (inOverworld(p)) {
                if (held != null) LAST_HELD.put(p.getUuid(), held); else LAST_HELD.remove(p.getUuid());
            }
        }

        // World entities and block entities. Only needed while something is transformed (or just cleaned up).
        if (!active.isEmpty() || heavyScans > 0) {
            if (active.isEmpty()) heavyScans--;
            for (ServerWorld w : server.getWorlds()) scanWorld(w, found, active);
            for (BlockEntity be : new ArrayList<>(BLOCK_ENTITIES)) {
                if (be.isRemoved() || !(be instanceof Inventory inv) || be.getWorld() == null) continue;
                Loc loc = new Loc(Kind.BLOCK, be.getWorld().getRegistryKey(), Vec3d.ofCenter(be.getPos()), null);
                if (scanInventoryPurge(inv, loc, found, active)) be.markDirty();
            }
        }

        // Resolve every transformed Darkener.
        for (Map.Entry<UUID, Profile> e : new ArrayList<>(data.profiles.entrySet())) {
            Profile pr = e.getValue();
            if (!pr.transformed || pr.token == null) continue;
            ServerPlayerEntity d = server.getPlayerManager().getPlayer(e.getKey());
            if (d == null) continue; // offline: item stays wherever it is
            Loc loc = found.get(pr.token);
            if (loc != null) {
                pr.loc = loc;
                pr.missing = 0;
                ItemStack seen = SNAP.get(pr.token);
                if (seen != null && !ItemStack.areEqual(seen, pr.snapshot == null ? ItemStack.EMPTY : pr.snapshot)) {
                    pr.snapshot = seen.copy();
                    pr.item = Registries.ITEM.getId(seen.getItem()).toString();
                    data.markDirty();
                }
                if (loc.dim() != World.OVERWORLD) {
                    ServerWorld w = server.getWorld(loc.dim());
                    if (w != null) restore(data, d, pr, w, loc.pos());
                }
                continue;
            }
            // Dark worlds swap inventories: the carrier's head vanishes when they leave the Overworld.
            ServerPlayerEntity carrier = null;
            for (ServerPlayerEntity c : server.getPlayerManager().getPlayerList()) {
                if (pr.token.equals(LAST_HELD.get(c.getUuid())) && !inOverworld(c)) { carrier = c; break; }
            }
            if (carrier != null) {
                restore(data, d, pr, carrier.getServerWorld(), carrier.getPos());
                continue;
            }
            if (pr.loc != null && unreachable(server, pr.loc)) { pr.missing = 0; continue; }
            pr.missing += SCAN_INTERVAL;
            if (pr.missing >= RECREATE_AFTER) {
                pr.token = UUID.randomUUID();
                pr.missing = 0;
                spawnItem(d.getServerWorld(), d.getPos(), d, pr);
                data.markDirty();
            }
        }
    }

    /** True if the item may just be somewhere we cannot currently look (offline player, unloaded chunk). */
    private static boolean unreachable(MinecraftServer server, Loc loc) {
        if (loc.kind() == Kind.PLAYER || loc.kind() == Kind.PLAYER_ENDER) {
            return loc.ref() == null || server.getPlayerManager().getPlayer(loc.ref()) == null;
        }
        ServerWorld w = server.getWorld(loc.dim());
        if (w == null) return true;
        return !w.isChunkLoaded(BlockPos.ofFloored(loc.pos()));
    }

    private static void scanWorld(ServerWorld w, Map<UUID, Loc> found, Set<UUID> active) {
        List<ItemEntity> purge = new ArrayList<>();
        for (Entity e : w.iterateEntities()) {
            if (e instanceof ServerPlayerEntity) continue;
            RegistryKey<World> dim = w.getRegistryKey();
            if (e instanceof ItemEntity ie) {
                UUID t = Tokens.read(ie.getStack());
                boolean nested = false;
                if (t == null) { t = Tokens.readNested(ie.getStack()); nested = true; }
                if (t == null) continue;
                if (active.contains(t)) hit(found, t, new Loc(Kind.ITEM, dim, ie.getPos(), ie.getUuid()), ie.getStack());
                else if (!nested) purge.add(ie);
                continue;
            }
            Loc loc = new Loc(Kind.ENTITY, dim, e.getPos(), e.getUuid());
            if (e instanceof ItemFrameEntity f) {
                UUID t = firstToken(f.getHeldItemStack());
                if (t != null) {
                    if (active.contains(t)) hit(found, t, loc, f.getHeldItemStack());
                    else if (Tokens.read(f.getHeldItemStack()) != null) f.setHeldItemStack(ItemStack.EMPTY);
                }
            }
            if (e instanceof Inventory inv) scanInventoryPurge(inv, loc, found, active);
            if (e instanceof InventoryOwner io) scanInventoryPurge(io.getInventory(), loc, found, active);
            if (e instanceof LivingEntity le) {
                for (EquipmentSlot slot : EquipmentSlot.values()) {
                    ItemStack st = le.getEquippedStack(slot);
                    UUID t = firstToken(st);
                    if (t == null) continue;
                    if (active.contains(t)) hit(found, t, loc, st);
                    else if (Tokens.read(st) != null) le.equipStack(slot, ItemStack.EMPTY);
                }
            }
        }
        for (ItemEntity ie : purge) ie.discard();
    }

    private static void hit(Map<UUID, Loc> found, UUID t, Loc loc, ItemStack outer) {
        if (found.putIfAbsent(t, loc) == null) {
            ItemStack inner = Tokens.stackFor(outer, t);
            if (inner != null) SNAP.put(t, inner.copy());
        }
    }

    private static UUID firstToken(ItemStack s) {
        UUID t = Tokens.read(s);
        return t != null ? t : Tokens.readNested(s);
    }

    /** Scans an inventory, records active tokens, deletes stale direct copies. Returns an active token held (or null). */
    private static UUID scanInventory(Inventory inv, Loc loc, Map<UUID, Loc> found, Set<UUID> active) {
        UUID heldActive = null;
        for (int i = 0; i < inv.size(); i++) {
            ItemStack st = inv.getStack(i);
            if (st.isEmpty()) continue;
            UUID t = Tokens.read(st);
            boolean direct = t != null;
            if (t == null) t = Tokens.readNested(st);
            if (t == null) continue;
            if (active.contains(t)) {
                hit(found, t, loc, st);
                if (heldActive == null) heldActive = t;
            } else if (direct) {
                inv.setStack(i, ItemStack.EMPTY);
            }
        }
        return heldActive;
    }

    private static boolean scanInventoryPurge(Inventory inv, Loc loc, Map<UUID, Loc> found, Set<UUID> active) {
        boolean changed = false;
        for (int i = 0; i < inv.size(); i++) {
            ItemStack st = inv.getStack(i);
            if (st.isEmpty()) continue;
            UUID t = Tokens.read(st);
            boolean direct = t != null;
            if (t == null) t = Tokens.readNested(st);
            if (t == null) continue;
            if (active.contains(t)) hit(found, t, loc, st);
            else if (direct) { inv.setStack(i, ItemStack.EMPTY); changed = true; }
        }
        return changed;
    }

    // ---------------------------------------------------------- misc helpers

    private static void giveNearby(DarkenerData data, ServerPlayerEntity p) {
        Set<UUID> active = new HashSet<>();
        for (Profile pr : data.profiles.values()) if (pr.transformed && pr.token != null) active.add(pr.token);
        if (active.isEmpty()) return;
        Box box = p.getBoundingBox().expand(data.range);
        for (ItemEntity ie : p.getServerWorld().getEntitiesByClass(ItemEntity.class, box, e -> true)) {
            UUID t = Tokens.read(ie.getStack());
            if (t == null || !active.contains(t)) continue;
            ItemStack copy = ie.getStack().copy();
            ie.discard();
            p.getInventory().offerOrDrop(copy);
        }
    }

    public static Vec3d safeSpot(ServerWorld w, Vec3d p) {
        int top = w.getTopY();
        for (int dy = 0; dy <= 16; dy++) {
            BlockPos feet = BlockPos.ofFloored(p.x, p.y + dy, p.z);
            if (feet.getY() + 1 >= top) break;
            if (passable(w, feet) && passable(w, feet.up())) return new Vec3d(p.x, p.y + dy, p.z);
        }
        return p;
    }

    private static boolean passable(ServerWorld w, BlockPos pos) {
        BlockState s = w.getBlockState(pos);
        return s.getCollisionShape(w, pos).isEmpty()
            && !s.isIn(BlockTags.FIRE)
            && !s.getFluidState().isIn(FluidTags.LAVA);
    }

    public static String describe(MinecraftServer server, Profile pr) {
        if (!pr.transformed) return pr.enabled ? "Darkener (not transformed)" : "not a Darkener";
        Loc l = pr.loc;
        if (l == null) return "transformed, location unknown";
        String where = switch (l.kind()) {
            case PLAYER -> "held by " + name(server, l.ref());
            case PLAYER_ENDER -> "in the ender chest of " + name(server, l.ref());
            case ITEM -> "on the ground";
            case ENTITY -> "held by an entity or in an entity's storage";
            case BLOCK -> "in a container";
        };
        return where + " at " + (int) l.pos().x + " " + (int) l.pos().y + " " + (int) l.pos().z + " in " + l.dim().getValue();
    }

    private static String name(MinecraftServer server, UUID id) {
        if (id == null) return "?";
        ServerPlayerEntity p = server.getPlayerManager().getPlayer(id);
        return p != null ? p.getName().getString() : id.toString();
    }

    public static void message(ServerPlayerEntity p, String text) {
        p.sendMessage(Text.literal(text), true);
    }
}
