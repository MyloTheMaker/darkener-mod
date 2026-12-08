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
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.FlowerPotBlock;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.entity.Entity;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.decoration.ItemFrameEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.inventory.Inventory;
import net.minecraft.inventory.RecipeInputInventory;
import net.minecraft.inventory.SimpleInventory;
import net.minecraft.item.BlockItem;
import net.minecraft.entity.InventoryOwner;
import net.minecraft.item.ItemStack;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.registry.Registries;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.screen.slot.Slot;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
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
    private static final Map<UUID, Set<UUID>> LAST_HELD = new HashMap<>();
    private static final Map<UUID, Boolean> WAS_OVERWORLD = new HashMap<>();
    private static final Map<UUID, ItemStack> SNAP = new HashMap<>();
    private static final List<BlockEntity> NEW_BES = new ArrayList<>();
    private static final List<Entity> NEW_ENTS = new ArrayList<>();
    private static int heavyScans = 0;
    private static Set<String> bannedRef = Set.of();

    public static boolean isBanned(String id) { return bannedRef.contains(id); }

    private Manager() {}

    public static void trackBlockEntity(BlockEntity be) { BLOCK_ENTITIES.add(be); NEW_BES.add(be); }
    public static void entityLoaded(Entity e) {
        if (e instanceof ItemEntity || e instanceof Inventory || e instanceof InventoryOwner) NEW_ENTS.add(e);
    }
    public static void untrackBlockEntity(BlockEntity be) { BLOCK_ENTITIES.remove(be); }
    public static void forget(UUID player) {
        Knight.forget(player); LAST_HELD.remove(player); WAS_OVERWORLD.remove(player); }

    private static boolean inOverworld(Entity e) {
        return e.getWorld().getRegistryKey() == World.OVERWORLD;
    }

    // ------------------------------------------------------------------ tick

    public static void tick(MinecraftServer server) {
        DarkenerData data = DarkenerData.get(server);
        bannedRef = data.banned;
        for (ServerPlayerEntity p : new ArrayList<>(server.getPlayerManager().getPlayerList())) {
            boolean overworld = inOverworld(p);
            Profile pr = data.profiles.get(p.getUuid());
            Boolean was = WAS_OVERWORLD.put(p.getUuid(), overworld);
            boolean menuOpen = p.currentScreenHandler instanceof MenuHandler;

            if (pr != null) {
                if ((pr.transformed || pr.holding) && !pr.enabled) {
                    cancel(data, p, pr);
                } else if (pr.enabled && !pr.transformed && !pr.holding && data.gate() && overworld && !menuOpen) {
                    transform(data, p, pr);
                }
            }
            boolean transformed = pr != null && pr.transformed;
            if (pr != null && pr.enabled && pr.plantner) plantTick(p, pr, data, overworld);
            if (pr != null && pr.holding && pr.enabled) freeze(server, p, pr);
            if (pr != null && pr.knight) Knight.tick(p, pr);

            // A player arriving back in the Overworld collects Darkener items lying nearby.
            if (was != null && !was && overworld && !transformed) giveNearby(data, p);

            if (transformed) {
                p.fallDistance = 0;
                if (!menuOpen && !p.isSpectator()) p.changeGameMode(GameMode.SPECTATOR);
                follow(server, p, pr);
            }
        }
        if (server.getTicks() % 10 == 0) {
            for (DarkenerData.Fountain f : data.fountains) {
                ServerWorld fw = server.getWorld(f.dim());
                if (!f.open() || fw == null || !fw.isChunkLoaded(BlockPos.ofFloored(f.pos()))) continue;
                fw.spawnParticles(ParticleTypes.PORTAL, f.pos().x, f.pos().y + 1.0, f.pos().z, 12, 0.4, 1.2, 0.4, 0.4);
            }
        }
        if (server.getTicks() % SCAN_INTERVAL == 0) scan(server, data);
    }

    /** A Darkener editing their held item cannot move (and is protected while helpless). */
    private static void freeze(MinecraftServer server, ServerPlayerEntity p, Profile pr) {
        if (pr.holdPos == null) { pr.holdPos = p.getPos(); pr.holdDim = p.getWorld().getRegistryKey(); }
        p.addStatusEffect(new StatusEffectInstance(StatusEffects.SLOWNESS, 40, 255, false, false, true));
        p.addStatusEffect(new StatusEffectInstance(StatusEffects.JUMP_BOOST, 40, 200, false, false, false));
        p.addStatusEffect(new StatusEffectInstance(StatusEffects.RESISTANCE, 40, 4, false, false, false));
        if (p.hasVehicle()) p.stopRiding();
        ServerWorld w = server.getWorld(pr.holdDim);
        if (w == null) return;
        p.fallDistance = 0;
        Vec3d at = p.getPos();
        if (p.getServerWorld() != w || at.squaredDistanceTo(pr.holdPos) > 0.0025) {
            p.teleport(w, pr.holdPos.x, pr.holdPos.y, pr.holdPos.z, p.getYaw(), p.getPitch());
            p.setVelocity(Vec3d.ZERO);
        }
    }

    /** Plantners are living plants: they can only survive a limited time away from the light. */
    private static void plantTick(ServerPlayerEntity p, Profile pr, DarkenerData data, boolean overworld) {
        int limit = data.lightLimit * 1200; // minutes -> ticks (always a multiple of 80)
        if (limit <= 0) { pr.darkTicks = 0; return; }
        if (!overworld) pr.darkTicks++;
        else if (pr.darkTicks > 0) pr.darkTicks = Math.max(0, pr.darkTicks - 4); // the light heals faster than the dark drains
        if (overworld) return;
        if (pr.darkTicks == limit / 2) p.sendMessage(Text.literal("The darkness is draining you. You need light."), true);
        if (pr.darkTicks >= limit && !p.isSpectator() && !p.isCreative() && pr.darkTicks % 80 == 0) {
            if (pr.darkTicks == limit) p.sendMessage(Text.literal("You are wilting without light!"), true);
            p.damage(p.getServerWorld().getDamageSources().wither(), 2.0f);
        }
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
        fx(w, p.getPos());
        data.markDirty();
    }

    private static void spawnItem(ServerWorld w, Vec3d pos, ServerPlayerEntity owner, Profile pr) {
        pr.planted = false;
        ItemStack stack = Tokens.make(owner, pr.item, pr.token, pr.snapshot);
        ItemEntity e = new ItemEntity(w, pos.x, pos.y, pos.z, stack);
        e.setVelocity(Vec3d.ZERO);
        e.setPickupDelay(0);
        e.setNeverDespawn();
        e.setInvulnerable(!pr.plantner); // a plant can burn or be crushed
        e.setGlowing(pr.glow);
        e.setCustomName(stack.getName());
        e.setCustomNameVisible(true);
        w.spawnEntity(e);
        pr.loc = new Loc(Kind.ITEM, w.getRegistryKey(), pos, e.getUuid());
    }

    /** The Darkener player stops being a Darkener while transformed. */
    public static void cancel(DarkenerData data, ServerPlayerEntity p, Profile pr) {
        clearHeld(p);
        if (pr.holding) {
            p.removeStatusEffect(StatusEffects.SLOWNESS);
            p.removeStatusEffect(StatusEffects.JUMP_BOOST);
            p.removeStatusEffect(StatusEffects.RESISTANCE);
        }
        pr.holding = false;
        pr.holdPos = null;
        pr.manual = false;
        pr.planted = false;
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
        if (pr.wilted) {
            pr.wilted = false;
            d.addStatusEffect(new StatusEffectInstance(StatusEffects.WEAKNESS, 1200, 0));
            d.addStatusEffect(new StatusEffectInstance(StatusEffects.SLOWNESS, 1200, 0));
            d.sendMessage(Text.literal("Your plant was damaged. You feel wilted."), false);
        }
        fx(w, safe);
        if (pr.token != null) LAST_HELD.values().forEach(set -> set.remove(pr.token));
        pr.transformed = false;
        pr.planted = false;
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
            Set<UUID> held = new HashSet<>();
            scanInventory(p.getInventory(), loc, found, active, held);
            Loc enderLoc = new Loc(Kind.PLAYER_ENDER, p.getWorld().getRegistryKey(), p.getPos(), p.getUuid());
            scanInventory(p.getEnderChestInventory(), enderLoc, found, active, null);
            // Items on the cursor or in crafting / anvil / enchanting slots are not in the inventory proper.
            noteOnly(p.currentScreenHandler.getCursorStack(), loc, found, active, held);
            for (Slot sl : p.currentScreenHandler.slots) {
                if (sl.inventory instanceof SimpleInventory || sl.inventory instanceof RecipeInputInventory) {
                    noteOnly(sl.getStack(), loc, found, active, held);
                }
            }
            if (inOverworld(p)) {
                if (!held.isEmpty()) LAST_HELD.put(p.getUuid(), held); else LAST_HELD.remove(p.getUuid());
            }
        }

        // Things that just loaded (chunk load, entity spawn) may hold retired copies from while they were unloaded.
        if (!NEW_BES.isEmpty() || !NEW_ENTS.isEmpty()) {
            List<BlockEntity> bes = new ArrayList<>(NEW_BES);
            List<Entity> ents = new ArrayList<>(NEW_ENTS);
            NEW_BES.clear();
            NEW_ENTS.clear();
            Map<UUID, Loc> ignore = new HashMap<>();
            for (BlockEntity be : bes) {
                if (be.isRemoved() || !(be instanceof Inventory inv) || be.getWorld() == null) continue;
                Loc l = new Loc(Kind.BLOCK, be.getWorld().getRegistryKey(), Vec3d.ofCenter(be.getPos()), null);
                if (scanInventoryPurge(inv, l, ignore, active)) be.markDirty();
            }
            for (Entity e : ents) {
                if (e.isRemoved()) continue;
                if (e instanceof ItemEntity ie) {
                    Tokens.purgeNested(ie.getStack(), active);
                    UUID t = Tokens.read(ie.getStack());
                    if (t != null && !active.contains(t)) ie.discard();
                } else {
                    Loc l = new Loc(Kind.ENTITY, e.getWorld().getRegistryKey(), e.getPos(), e.getUuid());
                    if (e instanceof Inventory inv) scanInventoryPurge(inv, l, ignore, active);
                    if (e instanceof InventoryOwner io) scanInventoryPurge(io.getInventory(), l, ignore, active);
                }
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
            if (!data.gate() && !pr.manual) { // the gate is closed: nobody is forced into item form
                restore(data, d, pr, d.getServerWorld(), d.getPos());
                continue;
            }
            if (pr.planted) { handlePlanted(server, data, d, pr); continue; }
            Loc loc = found.get(pr.token);
            if (loc != null) {
                Loc prev = pr.loc;
                pr.loc = loc;
                pr.missing = 0;
                notice(server, d, pr, prev, loc);
                ItemStack seen = SNAP.get(pr.token);
                if (seen != null && !ItemStack.areEqual(seen, pr.snapshot == null ? ItemStack.EMPTY : pr.snapshot)) {
                    pr.snapshot = seen.copy();
                    pr.item = Registries.ITEM.getId(seen.getItem()).toString();
                    data.markDirty();
                }
                if (loc.dim() != World.OVERWORLD && !pr.manual) {
                    ServerWorld w = server.getWorld(loc.dim());
                    if (w != null) restore(data, d, pr, w, loc.pos());
                }
                continue;
            }
            // Dark worlds swap inventories: the carrier's head vanishes when they leave the Overworld.
            ServerPlayerEntity carrier = null;
            for (ServerPlayerEntity c : server.getPlayerManager().getPlayerList()) {
                if (!pr.manual && LAST_HELD.getOrDefault(c.getUuid(), Set.of()).contains(pr.token) && !inOverworld(c)) { carrier = c; break; }
            }
            if (carrier != null) {
                restore(data, d, pr, carrier.getServerWorld(), carrier.getPos());
                continue;
            }
            if (pr.plantner && pr.loc != null && tryPlant(server, pr)) { pr.missing = 0; data.markDirty(); continue; }
            if (pr.loc != null && unreachable(server, pr.loc)) { pr.missing = 0; continue; }
            pr.missing += SCAN_INTERVAL;
            if (pr.missing >= RECREATE_AFTER) {
                if (pr.plantner) pr.wilted = true; // the plant was destroyed
                pr.token = UUID.randomUUID();
                pr.missing = 0;
                spawnItem(d.getServerWorld(), d.getPos(), d, pr);
                data.markDirty();
            }
        }
    }

    /** Tells the Darkener (and carrier) when the item is picked up or put down; optionally rides along in the carrier's view. */
    private static void notice(MinecraftServer server, ServerPlayerEntity d, Profile pr, Loc prev, Loc now) {
        boolean wasCarried = prev != null && prev.kind() == Kind.PLAYER;
        boolean isCarried = now.kind() == Kind.PLAYER && now.ref() != null && !now.ref().equals(d.getUuid());
        UUID prevRef = wasCarried ? prev.ref() : null;
        if (isCarried && !now.ref().equals(prevRef)) {
            ServerPlayerEntity h = server.getPlayerManager().getPlayer(now.ref());
            if (h != null) {
                d.sendMessage(Text.literal("You were picked up by " + h.getName().getString() + "."), true);
                h.sendMessage(Text.literal("You picked up " + d.getName().getString() + "."), true);
                if (pr.view && d.isSpectator()) d.setCameraEntity(h);
            }
        } else if (!isCarried && wasCarried) {
            d.sendMessage(Text.literal("You were put down."), true);
            if (d.getCameraEntity() != d) d.setCameraEntity(d);
        }
    }

    private static Block plantBlock(Profile pr) {
        return Tokens.resolve(pr.item) instanceof BlockItem bi ? bi.getBlock() : null;
    }

    private static boolean isPlantAt(ServerWorld w, BlockPos pos, Block target) {
        BlockState s = w.getBlockState(pos);
        return s.isOf(target) || (s.getBlock() instanceof FlowerPotBlock fp && fp.getContent() == target);
    }

    /** The item vanished: if it was planted or potted next to where it was last seen, the Plantner is now that plant. */
    private static boolean tryPlant(MinecraftServer server, Profile pr) {
        Block target = plantBlock(pr);
        if (target == null) return false;
        ServerWorld w = server.getWorld(pr.loc.dim());
        BlockPos center = BlockPos.ofFloored(pr.loc.pos());
        if (w == null || !w.isChunkLoaded(center)) return false;
        BlockPos best = null;
        double bestDist = Double.MAX_VALUE;
        for (BlockPos p : BlockPos.iterate(center.add(-6, -6, -6), center.add(6, 6, 6))) {
            if (!isPlantAt(w, p, target)) continue;
            double dist = p.getSquaredDistance(center);
            if (dist < bestDist) { bestDist = dist; best = p.toImmutable(); }
        }
        if (best == null) return false;
        pr.planted = true;
        pr.loc = new Loc(Kind.BLOCK, pr.loc.dim(), Vec3d.ofCenter(best), null);
        return true;
    }

    /** A planted/potted Plantner stays rooted; if the plant is removed they are uprooted as an item again. */
    private static void handlePlanted(MinecraftServer server, DarkenerData data, ServerPlayerEntity d, Profile pr) {
        Loc l = pr.loc;
        Block target = plantBlock(pr);
        ServerWorld w = l == null ? null : server.getWorld(l.dim());
        if (l == null || target == null || w == null) { pr.planted = false; return; }
        BlockPos pos = BlockPos.ofFloored(l.pos());
        if (!w.isChunkLoaded(pos)) return; // wait until it loads
        pr.missing = 0;
        if (isPlantAt(w, pos, target)) {
            if (l.dim() != World.OVERWORLD && !pr.manual) restore(data, d, pr, w, l.pos());
            return;
        }
        // The plant is gone: broken or burned plants hurt; a sapling that grew up is not a wound.
        if (w.getBlockState(pos).isAir() || w.getBlockState(pos).getFluidState().isEmpty() == false) pr.wilted = true;
        // Breaking the plant drops a plain copy of it; remove that so uprooting cannot duplicate the plant.
        net.minecraft.item.Item plantItem = Tokens.resolve(pr.item);
        for (ItemEntity drop : w.getEntitiesByClass(ItemEntity.class, new Box(pos).expand(2.5),
                x -> x.getStack().isOf(plantItem) && x.getStack().getCount() == 1
                    && Tokens.read(x.getStack()) == null && x.getItemAge() <= 40)) {
            drop.discard();
        }
        pr.token = UUID.randomUUID();
        spawnItem(w, l.pos(), d, pr);
        d.sendMessage(Text.literal("You were uprooted."), true);
        data.markDirty();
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
                Tokens.purgeNested(ie.getStack(), active);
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

    private static void noteOnly(ItemStack st, Loc loc, Map<UUID, Loc> found, Set<UUID> active, Set<UUID> heldOut) {
        UUID t = firstToken(st);
        if (t != null && active.contains(t)) {
            hit(found, t, loc, st);
            if (heldOut != null) heldOut.add(t);
        }
    }

    private static UUID firstToken(ItemStack s) {
        UUID t = Tokens.read(s);
        return t != null ? t : Tokens.readNested(s);
    }

    /** Scans an inventory, records active tokens, deletes stale direct copies. Returns an active token held (or null). */
    private static UUID scanInventory(Inventory inv, Loc loc, Map<UUID, Loc> found, Set<UUID> active, Set<UUID> heldOut) {
        UUID heldActive = null;
        for (int i = 0; i < inv.size(); i++) {
            ItemStack st = inv.getStack(i);
            if (st.isEmpty()) continue;
            Tokens.purgeNested(st, active);
            UUID t = Tokens.read(st);
            boolean direct = t != null;
            if (t == null) t = Tokens.readNested(st);
            if (t == null) continue;
            if (active.contains(t)) {
                hit(found, t, loc, st);
                if (heldActive == null) heldActive = t;
                if (heldOut != null) heldOut.add(t);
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
            if (Tokens.purgeNested(st, active)) changed = true;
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

    // --------------------------------------------------- item form / hold

    private static void fx(ServerWorld w, Vec3d pos) {
        w.spawnParticles(ParticleTypes.SOUL, pos.x, pos.y + 0.5, pos.z, 15, 0.3, 0.4, 0.3, 0.02);
        w.playSound(null, pos.x, pos.y, pos.z, SoundEvents.ENTITY_ENDERMAN_TELEPORT, SoundCategory.PLAYERS, 0.5f, 1.2f);
    }

    private static boolean onCooldown(ServerPlayerEntity p, Profile pr) {
        long now = p.getServer().getTicks();
        if (now < pr.cooldown) return true;
        pr.cooldown = now + 40;
        return false;
    }

    /** Admin: wipe a player's Darkener state completely (fixes any stuck state). */
    public static void reset(DarkenerData data, ServerPlayerEntity p) {
        Profile pr = data.profiles.get(p.getUuid());
        if (pr == null) return;
        clearHeld(p);
        if (pr.transformed || pr.holding) p.changeGameMode(GameMode.SURVIVAL);
        data.profiles.remove(p.getUuid());
        forget(p.getUuid());
        heavyScans = 3;
        data.markDirty();
    }

    /** /darkner itemform: enter (or leave) a locked item form that works in any dimension. */
    public static String itemForm(DarkenerData data, ServerPlayerEntity p) {
        Profile pr = data.profile(p.getUuid());
        if (!pr.enabled) return "You are not a Darkener.";
        if (onCooldown(p, pr)) return "Wait a moment before doing that again.";
        if (pr.holding) return "Put your item down first with /darkner itemhold.";
        if (!pr.transformed) {
            pr.manual = true;
            transform(data, p, pr);
            return "You are now in item form. It stays locked until you use /darkner itemform again.";
        }
        if (!pr.manual) {
            pr.manual = true;
            data.markDirty();
            return "Item form locked: you stay an object even in dark worlds. Use /darkner itemform again to release.";
        }
        pr.manual = false;
        data.markDirty();
        if (inOverworld(p)) return "Item form unlocked. (In the Overworld you are always an object.)";
        ServerWorld w = p.getServerWorld();
        restore(data, p, pr, w, p.getPos());
        return "You left item form.";
    }

    /** /darkner itemhold: hold your own item in Survival so you can edit it, then use it again to turn back. */
    public static String itemHold(DarkenerData data, ServerPlayerEntity p) {
        Profile pr = data.profile(p.getUuid());
        if (!pr.enabled) return "You are not a Darkener.";
        if (onCooldown(p, pr)) return "Wait a moment before doing that again.";
        if (pr.holding) {
            ItemStack found = null;
            PlayerInventory inv = p.getInventory();
            for (int i = 0; i < inv.size(); i++) {
                ItemStack st = inv.getStack(i);
                if (Tokens.isHeld(st)) { found = st.copy(); inv.setStack(i, ItemStack.EMPTY); break; }
            }
            if (found != null) {
                pr.snapshot = found;
                pr.item = Registries.ITEM.getId(found.getItem()).toString();
            }
            clearHeld(p);
            pr.holding = false;
            pr.holdPos = null;
            p.removeStatusEffect(StatusEffects.SLOWNESS);
            p.removeStatusEffect(StatusEffects.JUMP_BOOST);
            p.removeStatusEffect(StatusEffects.RESISTANCE);
            if (!inOverworld(p)) pr.manual = true; // otherwise the dark world would restore you at once
            transform(data, p, pr);
            return found != null ? "Your item was updated and you are an object again." : "You are an object again (your held item was not found; the previous version was kept).";
        }
        if (!pr.transformed) return "You must be in item form to use this.";
        ServerWorld w = p.getServerWorld();
        Vec3d safe = safeSpot(w, p.getPos());
        pr.holding = true;
        pr.transformed = false;
        pr.token = null; // the live item becomes an orphan and is purged
        pr.loc = null;
        pr.missing = 0;
        heavyScans = 3;
        p.teleport(w, safe.x, safe.y, safe.z, p.getYaw(), p.getPitch());
        p.changeGameMode(GameMode.SURVIVAL);
        p.getInventory().offerOrDrop(Tokens.make(p, pr.item, null, pr.snapshot));
        pr.snapshot = null; // the held copy is now the only one: a lost copy must never be restored from old data
        pr.holdPos = safe;
        pr.holdDim = w.getRegistryKey();
        fx(w, safe);
        data.markDirty();
        return "You are holding your item and cannot move. Edit it, then use /darkner itemhold again to turn back into it.";
    }

    /** Removes held (editable) Darkener items from a player's inventory. */
    public static void clearHeld(ServerPlayerEntity p) {
        PlayerInventory inv = p.getInventory();
        for (int i = 0; i < inv.size(); i++) {
            if (Tokens.isHeld(inv.getStack(i))) inv.setStack(i, ItemStack.EMPTY);
        }
    }

    /** Admin: drop a Darkener's item at the admin's feet (rescue / recall). */
    public static String fetch(DarkenerData data, ServerPlayerEntity target, ServerPlayerEntity admin) {
        Profile pr = data.profile(target.getUuid());
        if (!pr.transformed) return target.getName().getString() + " is not in item form.";
        pr.token = UUID.randomUUID();
        pr.missing = 0;
        heavyScans = 3;
        spawnItem(admin.getServerWorld(), admin.getPos(), target, pr);
        data.markDirty();
        return "Dropped " + target.getName().getString() + "'s item at your feet.";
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
        if (pr.knight) return "Roaring Knight" + (pr.fly ? " (levitating)" : "");
        String kind = pr.plantner ? "Plantner: " : "";
        if (!pr.transformed && !pr.holding) return kind + (pr.enabled ? "not transformed" : "not a Darkener");
        if (pr.holding) return "holding their own item";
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
        return kind + (pr.manual ? "[locked] " : "") + where + " at " + (int) l.pos().x + " " + (int) l.pos().y + " " + (int) l.pos().z + " in " + l.dim().getValue();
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
