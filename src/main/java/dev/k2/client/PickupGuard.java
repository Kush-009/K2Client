package dev.k2.client;
import net.minecraft.world.item.Item;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import java.util.*;
/** Only activated for the integrated world's mining player. */
public final class PickupGuard {
    private record Filter(UUID player,Set<Item> items){}
    private static volatile Filter filter;
    static void set(UUID player,Set<Item> items){filter=new Filter(player,Set.copyOf(items));}
    static void clear(){filter=null;}
    public static boolean denies(Player player,ItemStack stack){var f=filter;return f!=null&&player instanceof net.minecraft.server.level.ServerPlayer&&f.player().equals(player.getUUID())&&!f.items().contains(stack.getItem());}
}
