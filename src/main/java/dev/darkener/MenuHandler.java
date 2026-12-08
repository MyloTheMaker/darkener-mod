package dev.darkener;

import dev.darkener.DarkenerData.Profile;
import java.util.List;
import java.util.Random;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.LoreComponent;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.inventory.SimpleInventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.Registries;
import net.minecraft.screen.GenericContainerScreenHandler;
import net.minecraft.screen.ScreenHandlerType;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.world.GameMode;

/** Server-side chest GUI for picking a lightworld object. Works with vanilla clients. */
public class MenuHandler extends GenericContainerScreenHandler {
    private static final int PER_PAGE = 45;
    private static final Random RNG = new Random();

    private final SimpleInventory inv;
    private final ServerPlayerEntity player;
    private String query;
    private int page = 0;
    private int modIdx = 0;
    private List<ItemIndex.Entry> shown;

    public MenuHandler(int syncId, PlayerInventory pinv, SimpleInventory inv, ServerPlayerEntity player, String query) {
        super(ScreenHandlerType.GENERIC_9X6, syncId, pinv, inv, 6);
        this.inv = inv;
        this.player = player;
        this.query = query == null ? "" : query;
        refresh();
    }

    private static ItemStack named(Item item, String name, Formatting color, String... lore) {
        ItemStack st = new ItemStack(item);
        st.set(DataComponentTypes.CUSTOM_NAME, Text.literal(name).styled(s -> s.withColor(color).withItalic(false)));
        if (lore.length > 0) {
            st.set(DataComponentTypes.LORE, new LoreComponent(java.util.Arrays.stream(lore)
                .map(l -> (Text) Text.literal(l).styled(s -> s.withColor(Formatting.GRAY).withItalic(false))).toList()));
        }
        return st;
    }

    private void refresh() {
        List<String> mods = ItemIndex.mods();
        if (modIdx >= mods.size()) modIdx = 0;
        String mod = mods.get(modIdx);
        shown = ItemIndex.filter(query, mod, DarkenerData.get(player.getServer()).banned,
            DarkenerData.get(player.getServer()).profile(player.getUuid()).plantner);
        int pages = Math.max(1, (shown.size() + PER_PAGE - 1) / PER_PAGE);
        if (page >= pages) page = pages - 1;
        if (page < 0) page = 0;

        for (int i = 0; i < PER_PAGE; i++) {
            int idx = page * PER_PAGE + i;
            if (idx < shown.size()) {
                ItemIndex.Entry e = shown.get(idx);
                ItemStack st = new ItemStack(Registries.ITEM.get(e.id()));
                st.set(DataComponentTypes.LORE, new LoreComponent(List.of(
                    (Text) Text.literal(e.id().toString()).styled(s -> s.withColor(Formatting.DARK_GRAY).withItalic(false)),
                    (Text) Text.literal("Click to choose").styled(s -> s.withColor(Formatting.YELLOW).withItalic(false)))));
                inv.setStack(i, st);
            } else {
                inv.setStack(i, ItemStack.EMPTY);
            }
        }
        inv.setStack(45, named(Items.ARROW, "Previous page", Formatting.AQUA, "Shift-click: back 5 pages"));
        inv.setStack(46, named(Items.ARROW, "Next page", Formatting.AQUA, "Shift-click: forward 5 pages"));
        inv.setStack(47, named(Items.COMPASS, "Mod: " + mod, Formatting.GOLD, "Click: next mod", "Right-click: previous mod"));
        DarkenerData d = DarkenerData.get(player.getServer());
        Profile pr = d.profile(player.getUuid());
        ItemStack cur = new ItemStack(Tokens.resolve(pr.item));
        cur.set(DataComponentTypes.CUSTOM_NAME, Text.literal("Current: " + cur.getItem().getName().getString())
            .styled(s -> s.withColor(Formatting.GREEN).withItalic(false)));
        inv.setStack(48, cur);
        String qline = query.isEmpty() ? "No search (use /darkner search <text>)" : "Search: " + query;
        inv.setStack(49, named(Items.PAPER, "Page " + (page + 1) + "/" + pages, Formatting.WHITE,
            shown.size() + " items", qline));
        inv.setStack(50, named(Items.ENDER_EYE, "Random item", Formatting.LIGHT_PURPLE));
        inv.setStack(51, named(pr.plantner ? Items.POPPY : Items.PLAYER_HEAD, pr.plantner ? "Reset to poppy" : "Reset to player head", Formatting.RED));
        inv.setStack(52, named(Items.BARRIER, "Clear search and filter", Formatting.RED));
        inv.setStack(53, named(Items.OAK_DOOR, "Close", Formatting.WHITE));
    }

    @Override
    public void onSlotClick(int slotIndex, int button, SlotActionType actionType, PlayerEntity p) {
        if (slotIndex >= 0 && slotIndex < 54 && actionType != SlotActionType.QUICK_CRAFT) {
            boolean shift = actionType == SlotActionType.QUICK_MOVE;
            boolean right = button == 1;
            if (slotIndex < PER_PAGE) {
                int idx = page * PER_PAGE + slotIndex;
                if (idx < shown.size()) choose(shown.get(idx).id().toString());
            } else {
                switch (slotIndex) {
                    case 45 -> { page -= shift ? 5 : 1; refresh(); }
                    case 46 -> { page += shift ? 5 : 1; refresh(); }
                    case 47 -> {
                        int n = ItemIndex.mods().size();
                        modIdx = (modIdx + (right ? n - 1 : 1)) % n;
                        page = 0;
                        refresh();
                    }
                    case 50 -> {
                        if (!shown.isEmpty()) choose(shown.get(RNG.nextInt(shown.size())).id().toString());
                    }
                    case 51 -> choose(DarkenerData.get(player.getServer()).profile(player.getUuid()).plantner ? "minecraft:poppy" : "minecraft:player_head");
                    case 52 -> { query = ""; modIdx = 0; page = 0; refresh(); }
                    case 53 -> player.closeHandledScreen();
                    default -> { }
                }
            }
        }
        syncState();
    }

    private void choose(String itemId) {
        DarkenerMod.setItem(player, itemId);
        refresh();
    }

    @Override
    public net.minecraft.item.ItemStack quickMove(PlayerEntity p, int slot) {
        return ItemStack.EMPTY;
    }

    @Override
    public void onClosed(PlayerEntity p) {
        super.onClosed(p);
        if (p instanceof ServerPlayerEntity sp) {
            Profile pr = DarkenerData.get(sp.getServer()).profiles.get(sp.getUuid());
            if (pr != null && pr.transformed && !sp.isSpectator()) sp.changeGameMode(GameMode.SPECTATOR);
        }
    }
}
