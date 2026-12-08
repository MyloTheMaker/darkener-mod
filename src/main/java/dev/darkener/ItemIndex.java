package dev.darkener;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.Registries;
import net.minecraft.util.Identifier;

/** Every registered item from every installed mod, built once on first use. */
public final class ItemIndex {
    public record Entry(Identifier id, String name, String search) {}

    private static List<Entry> entries;
    private static List<String> mods;

    private ItemIndex() {}

    private static synchronized void build() {
        if (entries != null) return;
        List<Entry> list = new ArrayList<>();
        TreeSet<String> ns = new TreeSet<>();
        for (Item item : Registries.ITEM) {
            if (item == Items.AIR) continue;
            Identifier id = Registries.ITEM.getId(item);
            String name;
            try {
                name = new ItemStack(item).getName().getString();
            } catch (Exception e) {
                name = id.getPath();
            }
            list.add(new Entry(id, name, (name + " " + id).toLowerCase(Locale.ROOT)));
            ns.add(id.getNamespace());
        }
        list.sort(Comparator.comparing((Entry e) -> e.name().toLowerCase(Locale.ROOT)).thenComparing(e -> e.id().toString()));
        entries = list;
        List<String> m = new ArrayList<>();
        m.add("all");
        m.addAll(ns);
        mods = m;
    }

    public static List<String> mods() {
        build();
        return mods;
    }

    public static List<Entry> filter(String query, String mod, Set<String> banned) {
        build();
        String q = query == null ? "" : query.toLowerCase(Locale.ROOT).trim();
        List<Entry> out = new ArrayList<>();
        for (Entry e : entries) {
            if (banned.contains(e.id().toString())) continue;
            if (!"all".equals(mod) && !e.id().getNamespace().equals(mod)) continue;
            if (!q.isEmpty() && !e.search().contains(q)) continue;
            out.add(e);
        }
        return out;
    }
}
