package dev.darkener;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.nbt.NbtString;
import net.minecraft.nbt.NbtOps;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.RegistryWrapper;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.PersistentState;
import net.minecraft.world.World;

/** Saved per-world Darkener data. */
public class DarkenerData extends PersistentState {
    public record Fountain(RegistryKey<World> dim, Vec3d pos, boolean open) {}

    public enum Kind { PLAYER, PLAYER_ENDER, ITEM, ENTITY, BLOCK }

    public record Loc(Kind kind, RegistryKey<World> dim, Vec3d pos, UUID ref) {}

    public static class Profile {
        public boolean enabled;
        public boolean transformed;
        public String item = "minecraft:player_head";
        public UUID token;
        public Loc loc;
        public boolean manual;   // locked item form: stays an item even in dark worlds
        public boolean holding;  // currently holding their own item in Survival to edit it
        public boolean glow = true;
        public boolean plantner; // living plant instead of a Darkener object
        public boolean knight;   // Roaring Knight role (operator-granted)
        public boolean fly;      // knight levitation
        public boolean planted;  // a Plantner whose item was planted / potted as a block
        public Vec3d holdPos;    // where a holding Darkener is frozen (not saved)
        public RegistryKey<World> holdDim;
        public long cooldown;    // anti-spam for itemform/itemhold (not saved)
        public boolean wilted;   // the plant was destroyed while an item: weakened on return
        public int darkTicks;    // time spent away from the light (not saved)
        public boolean view;     // spectate through the carrier's eyes while carried
        public ItemStack snapshot; // last seen state of the item (book text, enchants, contents...)
        public int missing; // ticks the item has not been found (not saved)
    }

    public final Map<UUID, Profile> profiles = new HashMap<>();
    public int range = 16;
    public boolean selfService = true;
    public int lightLimit = 10;                   // minutes a Plantner can stay in dark worlds (0 = unlimited)
    public boolean fountainMode;                  // true: the gate is open while any Dark Fountain is open
    public final List<Fountain> fountains = new ArrayList<>();
    public boolean gateOpen = true;               // when closed, Darkeners are not forced into item form
    public final Set<String> banned = new TreeSet<>(); // items that cannot be chosen

    public static final PersistentState.Type<DarkenerData> TYPE =
        new PersistentState.Type<>(DarkenerData::new, DarkenerData::fromNbt, null);

    public static DarkenerData get(MinecraftServer server) {
        return server.getOverworld().getPersistentStateManager().getOrCreate(TYPE, "darkener");
    }

    /** Whether Darkeners are currently forced into item form. */
    public boolean gate() {
        if (!fountainMode) return gateOpen;
        for (Fountain f : fountains) if (f.open()) return true;
        return false;
    }

    public Profile profile(UUID id) {
        return profiles.computeIfAbsent(id, k -> new Profile());
    }

    @Override
    public NbtCompound writeNbt(NbtCompound nbt, RegistryWrapper.WrapperLookup lookup) {
        nbt.putInt("range", range);
        nbt.putBoolean("selfService", selfService);
        nbt.putBoolean("gateOpen", gateOpen);
        nbt.putBoolean("fountainMode", fountainMode);
        NbtList fl = new NbtList();
        for (Fountain f : fountains) {
            NbtCompound fc = new NbtCompound();
            fc.putString("dim", f.dim().getValue().toString());
            fc.putDouble("x", f.pos().x);
            fc.putDouble("y", f.pos().y);
            fc.putDouble("z", f.pos().z);
            fc.putBoolean("open", f.open());
            fl.add(fc);
        }
        nbt.put("fountains", fl);
        nbt.putInt("lightLimit", lightLimit);
        NbtList bl = new NbtList();
        for (String b : banned) bl.add(NbtString.of(b));
        nbt.put("banned", bl);
        NbtCompound all = new NbtCompound();
        for (Map.Entry<UUID, Profile> e : profiles.entrySet()) {
            Profile p = e.getValue();
            NbtCompound c = new NbtCompound();
            c.putBoolean("enabled", p.enabled);
            c.putBoolean("transformed", p.transformed);
            c.putBoolean("manual", p.manual);
            c.putBoolean("holding", p.holding);
            c.putBoolean("glow", p.glow);
            c.putBoolean("view", p.view);
            c.putBoolean("plantner", p.plantner);
            c.putBoolean("wilted", p.wilted);
            c.putBoolean("planted", p.planted);
            c.putBoolean("knight", p.knight);
            c.putBoolean("fly", p.fly);
            c.putString("item", p.item);
            if (p.token != null) c.putString("token", p.token.toString());
            if (p.snapshot != null && !p.snapshot.isEmpty()) {
                ItemStack.CODEC.encodeStart(lookup.getOps(NbtOps.INSTANCE), p.snapshot).result().ifPresent(el -> c.put("snapshot", el));
            }
            if (p.loc != null) {
                NbtCompound l = new NbtCompound();
                l.putString("kind", p.loc.kind().name());
                l.putString("dim", p.loc.dim().getValue().toString());
                l.putDouble("x", p.loc.pos().x);
                l.putDouble("y", p.loc.pos().y);
                l.putDouble("z", p.loc.pos().z);
                if (p.loc.ref() != null) l.putString("ref", p.loc.ref().toString());
                c.put("loc", l);
            }
            all.put(e.getKey().toString(), c);
        }
        nbt.put("profiles", all);
        return nbt;
    }

    public static DarkenerData fromNbt(NbtCompound nbt, RegistryWrapper.WrapperLookup lookup) {
        DarkenerData d = new DarkenerData();
        if (nbt.contains("range")) d.range = Math.max(1, nbt.getInt("range"));
        if (nbt.contains("selfService")) d.selfService = nbt.getBoolean("selfService");
        if (nbt.contains("lightLimit")) d.lightLimit = Math.max(0, nbt.getInt("lightLimit"));
        d.fountainMode = nbt.getBoolean("fountainMode");
        NbtList fl = nbt.getList("fountains", NbtElement.COMPOUND_TYPE);
        for (int i = 0; i < fl.size(); i++) {
            NbtCompound fc = fl.getCompound(i);
            Identifier dim = Identifier.tryParse(fc.getString("dim"));
            if (dim == null) continue;
            d.fountains.add(new Fountain(RegistryKey.of(RegistryKeys.WORLD, dim),
                new Vec3d(fc.getDouble("x"), fc.getDouble("y"), fc.getDouble("z")), fc.getBoolean("open")));
        }
        if (nbt.contains("gateOpen")) d.gateOpen = nbt.getBoolean("gateOpen");
        NbtList bl = nbt.getList("banned", NbtElement.STRING_TYPE);
        for (int i = 0; i < bl.size(); i++) d.banned.add(bl.getString(i));
        NbtCompound all = nbt.getCompound("profiles");
        for (String key : all.getKeys()) {
            try {
                NbtCompound c = all.getCompound(key);
                Profile p = new Profile();
                p.enabled = c.getBoolean("enabled");
                p.transformed = c.getBoolean("transformed");
                p.manual = c.getBoolean("manual");
                p.holding = c.getBoolean("holding");
                p.glow = !c.contains("glow") || c.getBoolean("glow");
                p.view = c.getBoolean("view");
                p.plantner = c.getBoolean("plantner");
                p.wilted = c.getBoolean("wilted");
                p.planted = c.getBoolean("planted");
                p.knight = c.getBoolean("knight");
                p.fly = c.getBoolean("fly");
                p.item = c.contains("item") ? c.getString("item") : "minecraft:player_head";
                if (c.contains("token", NbtElement.STRING_TYPE)) p.token = UUID.fromString(c.getString("token"));
                if (c.contains("snapshot")) {
                    ItemStack.CODEC.parse(lookup.getOps(NbtOps.INSTANCE), c.get("snapshot")).result().ifPresent(st -> p.snapshot = st);
                }
                if (c.contains("loc", NbtElement.COMPOUND_TYPE)) {
                    NbtCompound l = c.getCompound("loc");
                    Identifier dim = Identifier.tryParse(l.getString("dim"));
                    if (dim != null) {
                        UUID ref = l.contains("ref", NbtElement.STRING_TYPE) ? UUID.fromString(l.getString("ref")) : null;
                        p.loc = new Loc(Kind.valueOf(l.getString("kind")), RegistryKey.of(RegistryKeys.WORLD, dim),
                            new Vec3d(l.getDouble("x"), l.getDouble("y"), l.getDouble("z")), ref);
                    }
                }
                d.profiles.put(UUID.fromString(key), p);
            } catch (Exception ignored) {
                // skip a corrupt profile rather than failing the world load
            }
        }
        return d;
    }
}
