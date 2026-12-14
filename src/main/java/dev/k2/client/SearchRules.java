package dev.k2.client;
import java.util.Locale;
import java.util.Set;
final class SearchRules {
    private static final Set<String> NETHER = Set.of("nether_quartz_ore","ancient_debris","nether_gold_ore","netherrack","soul_sand","soul_soil","glowstone","basalt","blackstone","magma_block","nether_bricks","crimson_nylium","warped_nylium");
    private static final Set<String> END = Set.of("end_stone","end_stone_bricks","chorus_plant","chorus_flower","purpur_block","purpur_pillar");
    static String normalize(String name) {
        String id = name.strip().toLowerCase(Locale.ROOT).replace(' ', '_');
        if (Set.of("quatz","quartz","quartz_ore","minecraft:quartz_ore").contains(id)) id = "nether_quartz_ore";
        if (id.equals("diamond")) id = "diamond_ore";
        return id.contains(":") ? id : "minecraft:" + id;
    }
    static String rtp(String id) {
        if (!id.startsWith("minecraft:")) return "rtp";
        String name = id.substring(10);
        return NETHER.contains(name) ? "rtp nether" : END.contains(name) ? "rtp end" : "rtp";
    }
}
