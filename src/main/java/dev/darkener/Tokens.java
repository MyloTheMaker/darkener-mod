package dev.darkener;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.BundleContentsComponent;
import net.minecraft.component.type.ContainerComponent;
import net.minecraft.component.type.NbtComponent;
import net.minecraft.component.type.ProfileComponent;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.registry.Registries;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Identifier;

/** Creates and reads the unique "Darkener item" stacks. */
public final class Tokens {
    public static final String KEY = "darkener_token";
    public static final String HOLD = "darkener_hold";

    public static boolean isHeld(ItemStack s) {
        if (s == null || s.isEmpty()) return false;
        NbtComponent c = s.get(DataComponentTypes.CUSTOM_DATA);
        return c != null && c.contains(HOLD);
    }

    private Tokens() {}

    /** Token stored directly on this stack, or null. */
    public static UUID read(ItemStack s) {
        if (s == null || s.isEmpty()) return null;
        NbtComponent c = s.get(DataComponentTypes.CUSTOM_DATA);
        if (c == null || !c.contains(KEY)) return null;
        try {
            return UUID.fromString(c.copyNbt().getString(KEY));
        } catch (Exception e) {
            return null;
        }
    }

    /** Token stored on an item inside this stack (shulker box / bundle), or null. */
    public static UUID readNested(ItemStack s) {
        if (s == null || s.isEmpty()) return null;
        ContainerComponent cc = s.get(DataComponentTypes.CONTAINER);
        if (cc != null) {
            for (ItemStack in : cc.iterateNonEmpty()) {
                UUID t = read(in);
                if (t != null) return t;
            }
        }
        BundleContentsComponent bc = s.get(DataComponentTypes.BUNDLE_CONTENTS);
        if (bc != null) {
            for (ItemStack in : bc.iterate()) {
                UUID t = read(in);
                if (t != null) return t;
            }
        }
        return null;
    }

    /**
     * Removes retired Darkener items (token not in {@code active}) hidden inside shulker boxes / bundles, at any depth.
     * Returns true if the stack was changed. Active tokens are kept.
     */
    public static boolean purgeNested(ItemStack outer, Set<UUID> active) {
        if (outer == null || outer.isEmpty()) return false;
        boolean changed = false;
        ContainerComponent cc = outer.get(DataComponentTypes.CONTAINER);
        if (cc != null) {
            List<ItemStack> keep = new ArrayList<>();
            boolean dirty = false;
            for (ItemStack in : cc.iterateNonEmpty()) {
                ItemStack c = in.copy();
                UUID t = read(c);
                if (t != null && !active.contains(t)) { dirty = true; continue; }
                if (purgeNested(c, active)) dirty = true;
                keep.add(c);
            }
            if (dirty) { outer.set(DataComponentTypes.CONTAINER, ContainerComponent.fromStacks(keep)); changed = true; }
        }
        BundleContentsComponent bc = outer.get(DataComponentTypes.BUNDLE_CONTENTS);
        if (bc != null) {
            List<ItemStack> keep = new ArrayList<>();
            boolean dirty = false;
            for (ItemStack in : bc.iterate()) {
                ItemStack c = in.copy();
                UUID t = read(c);
                if (t != null && !active.contains(t)) { dirty = true; continue; }
                if (purgeNested(c, active)) dirty = true;
                keep.add(c);
            }
            if (dirty) { outer.set(DataComponentTypes.BUNDLE_CONTENTS, new BundleContentsComponent(keep)); changed = true; }
        }
        return changed;
    }

    public static Item resolve(String id) {
        Identifier ident = Identifier.tryParse(id);
        if (ident == null || Manager.isBanned(ident.toString())) return Items.PLAYER_HEAD;
        Item item = Registries.ITEM.getOrEmpty(ident).orElse(Items.PLAYER_HEAD);
        return item == Items.AIR ? Items.PLAYER_HEAD : item;
    }

    /** The stack that carries the given token: the stack itself, or the matching item nested inside it. */
    public static ItemStack stackFor(ItemStack outer, UUID token) {
        if (token.equals(read(outer))) return outer;
        ContainerComponent cc = outer.get(DataComponentTypes.CONTAINER);
        if (cc != null) {
            for (ItemStack in : cc.iterateNonEmpty()) if (token.equals(read(in))) return in;
        }
        BundleContentsComponent bc = outer.get(DataComponentTypes.BUNDLE_CONTENTS);
        if (bc != null) {
            for (ItemStack in : bc.iterate()) if (token.equals(read(in))) return in;
        }
        return null;
    }

    /** Builds the Darkener item. A snapshot of the same item type keeps its saved data (book text, enchantments...). */
    public static ItemStack make(ServerPlayerEntity owner, String itemId, UUID token, ItemStack snapshot) {
        Item item = resolve(itemId);
        ItemStack st = (snapshot != null && !snapshot.isEmpty() && snapshot.getItem() == item) ? snapshot.copy() : new ItemStack(item);
        st.setCount(1);
        NbtComponent existing = st.get(DataComponentTypes.CUSTOM_DATA);
        NbtCompound n = existing == null ? new NbtCompound() : existing.copyNbt();
        n.remove(KEY);
        n.remove(HOLD);
        if (token != null) n.putString(KEY, token.toString()); else n.putBoolean(HOLD, true);
        n.putString("darkener_owner", owner.getUuidAsString());
        st.set(DataComponentTypes.CUSTOM_DATA, NbtComponent.of(n));
        st.set(DataComponentTypes.CUSTOM_NAME, Text.empty()
            .append(item.getName())
            .append(Text.literal(" (" + owner.getName().getString() + ")").styled(s -> s.withColor(Formatting.DARK_AQUA)))
            .styled(s -> s.withItalic(false)));
        if (item == Items.PLAYER_HEAD && st.get(DataComponentTypes.PROFILE) == null) {
            st.set(DataComponentTypes.PROFILE, new ProfileComponent(owner.getGameProfile()));
        }
        return st;
    }
}
