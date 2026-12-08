package dev.darkener;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.HashSet;
import net.minecraft.block.BambooBlock;
import net.minecraft.block.CactusBlock;
import net.minecraft.block.PlantBlock;
import net.minecraft.block.SugarCaneBlock;
import net.minecraft.block.VineBlock;
import net.minecraft.item.BlockItem;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.Registries;
import net.minecraft.registry.tag.ItemTags;
import net.minecraft.util.Identifier;

/** Every registered item from every installed mod, built once on first use. */
public final class ItemIndex {
    public record Entry(Identifier id, String name, String search, boolean plant) {}

    private static List<Entry> entries;
    private static List<String> mods;
    private static final Set<String> PLANTS = new HashSet<>();

    private static boolean plant(Item item, ItemStack st) {
        if (st.isIn(ItemTags.FLOWERS) || st.isIn(ItemTags.SAPLINGS) || st.isIn(ItemTags.LEAVES)) return true;
        if (item instanceof BlockItem bi) {
            var b = bi.getBlock();
            return b instanceof PlantBlock || b instanceof CactusBlock || b instanceof SugarCaneBlock
                || b instanceof VineBlock || b instanceof BambooBlock;
        }
        return false;
    }

    public static boolean isPlant(String id) {
        build();
        return PLANTS.contains(id);
    }

    private ItemIndex() {}

    private static synchronized void build() {
        if (entries != null) return;
        List<Entry> list = new ArrayList<>();
        TreeSet<String> ns = new TreeSet<>();
        for (Item item : Registries.ITEM) {
            if (item == Items.AIR) continue;
            Identifier id = Registries.ITEM.getId(item);
            String name;
            ItemStack probe = new ItemStack(item);
            boolean isPlant = false;
            try {
                isPlant = plant(item, probe);
            } catch (Exception ignored) {
            }
            if (isPlant) PLANTS.add(id.toString());
            try {
                name = probe.getName().getString();
            } catch (Exception e) {
                name = id.getPath();
            }
            list.add(new Entry(id, name, (name + " " + id).toLowerCase(Locale.ROOT), isPlant));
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

    public static List<Entry> filter(String query, String mod, Set<String> banned, boolean plantsOnly) {
        build();
        String q = query == null ? "" : query.toLowerCase(Locale.ROOT).trim();
        List<Entry> out = new ArrayList<>();
        for (Entry e : entries) {
            if (banned.contains(e.id().toString())) continue;
            if (plantsOnly && !e.plant()) continue;
            if (!"all".equals(mod) && !e.id().getNamespace().equals(mod)) continue;
            if (!q.isEmpty() && !e.search().contains(q)) continue;
            out.add(e);
        }
        return out;
    }
}
