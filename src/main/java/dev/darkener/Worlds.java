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
    public static final List<String> NAMES = List.of("card_field", "scarlet_forest", "castle_town", "card_castle", "great_board", "closet_void", "jevil_prison", "cyber_field", "cyber_city", "queens_mansion", "trash_zone", "mansion_gardens", "couch_cliffs", "green_room", "cold_place", "mancountry", "desert_board", "island_board", "city_board", "sanctuary_study", "sanctuary_lobby", "sanctuary_hall", "sanctuary_grounds", "hallowed_cliffs", "flower_garden", "flower_cliffs", "flower_castle", "flower_cafe", "castle_top", "dark_fountain", "void_abyss", "starlit_meadow", "candy_hills", "chess_plains", "ruby_canyon", "glitch_wastes", "lantern_marsh", "paper_hollow", "crystal_cave", "rainbow_scribble", "neon_arcade", "ink_sea");

    private Worlds() {}

    public static int enter(ServerCommandSource src, ServerPlayerEntity p, String name) {
        ServerWorld w = src.getServer().getWorld(DARK);
        if (w == null) {
            src.sendError(Text.literal("The Dark World dimension isn't loaded (it needs a fresh world or datapack reload)."));
            return 0;
        }
        if (name != null && !NAMES.contains(name)) { src.sendError(Text.literal("Unknown biome. Use tab-complete.")); return 0; }
        int x = 0, z = 0;
        if (name != null) {
            Identifier id = Identifier.of("darkener", name);
            var found = w.locateBiome(e -> e.matchesId(id), new BlockPos(0, 64, 0), 8000, 32, 64);
            if (found == null) { src.sendError(Text.literal("Couldn't find that biome within 8000 blocks of the origin.")); return 0; }
            x = found.getFirst().getX();
            z = found.getFirst().getZ();
        }
        w.getChunk(x >> 4, z >> 4);
        int y = w.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, x, z);
        p.teleport(w, x + 0.5, y, z + 0.5, Set.of(), p.getYaw(), p.getPitch());
        src.sendFeedback(() -> Text.literal("Entered the Dark World" + (name == null ? "" : " (" + name + ")") + "."), false);
        return 1;
    }
}
