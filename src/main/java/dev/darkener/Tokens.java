package dev.darkener;

import java.util.List;
import java.util.UUID;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.BundleContentsComponent;
import net.minecraft.component.type.ContainerComponent;
import net.minecraft.component.type.LoreComponent;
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

    public static Item resolve(String id) {
        Identifier ident = Identifier.tryParse(id);
        if (ident == null) return Items.PLAYER_HEAD;
        Item item = Registries.ITEM.getOrEmpty(ident).orElse(Items.PLAYER_HEAD);
        return item == Items.AIR ? Items.PLAYER_HEAD : item;
    }

    public static ItemStack make(ServerPlayerEntity owner, String itemId, UUID token) {
        Item item = resolve(itemId);
        ItemStack st = new ItemStack(item);
        NbtCompound n = new NbtCompound();
        n.putString(KEY, token.toString());
        n.putString("darkener_owner", owner.getUuidAsString());
        st.set(DataComponentTypes.CUSTOM_DATA, NbtComponent.of(n));
        st.set(DataComponentTypes.CUSTOM_NAME,
            Text.literal(owner.getName().getString() + "'s Darkener")
                .styled(s -> s.withColor(Formatting.DARK_AQUA).withItalic(false)));
        st.set(DataComponentTypes.LORE, new LoreComponent(List.of(
            Text.literal("A Darkener's lightworld object").styled(s -> s.withColor(Formatting.GRAY).withItalic(false)))));
        if (item == Items.PLAYER_HEAD) {
            st.set(DataComponentTypes.PROFILE, new ProfileComponent(owner.getGameProfile()));
        }
        return st;
    }
}
