package dev.darkener;

import java.util.List;
import java.util.Set;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.Heightmap;
import net.minecraft.world.World;

/** Helpers for the datapack-defined Dark World dimension (biomes live in the jar's data/ folder). */
public final class Worlds {
    public static final RegistryKey<World> DARK = RegistryKey.of(RegistryKeys.WORLD, Identifier.of("darkener", "dark_world"));
    /** Spots (x, z) chosen near each biome's noise band; the dimension is multi-noise so exact biomes vary. */
    public static final List<String> NAMES = List.of("card_field", "scarlet_forest", "cyber_field", "great_board", "dark_fountain");
    private static final int[][] SPOTS = {{0, 0}, {3000, 0}, {-3000, 0}, {0, 3000}, {0, -3000}};

    private Worlds() {}

    public static int enter(ServerCommandSource src, ServerPlayerEntity p, String name) {
        ServerWorld w = src.getServer().getWorld(DARK);
        if (w == null) {
            src.sendError(Text.literal("The Dark World dimension isn't loaded (it needs a fresh world or datapack reload)."));
            return 0;
        }
        int i = name == null ? 0 : NAMES.indexOf(name);
        if (i < 0) { src.sendError(Text.literal("Unknown biome. Options: " + NAMES)); return 0; }
        int x = SPOTS[i][0], z = SPOTS[i][1];
        w.getChunk(x >> 4, z >> 4);
        int y = w.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, x, z);
        p.teleport(w, x + 0.5, y, z + 0.5, Set.of(), p.getYaw(), p.getPitch());
        src.sendFeedback(() -> Text.literal("Entered the Dark World" + (name == null ? "" : " (" + name + ")") + "."), false);
        return 1;
    }
}
