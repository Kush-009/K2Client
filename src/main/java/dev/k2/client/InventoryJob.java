package dev.k2.client;

import net.minecraft.core.NonNullList;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.level.block.ShulkerBoxBlock;
import java.util.*;

/** Integrated-server inventory transaction, never called for a remote server. */
final class InventoryJob {
    record Result(int collected,boolean packed,String error){}
    private final Item item;
    private final int baseline,boxes,limit;
    private final boolean reserve;
    private final List<Integer> slots=new ArrayList<>();
    private volatile boolean cancelled;
    private boolean initialized;
    InventoryJob(Item item,int baseline,int boxes,boolean reserve,int limit){this.item=item;this.baseline=baseline;this.boxes=boxes;this.reserve=reserve;this.limit=limit;}
    void cancel(){cancelled=true;}
    static boolean isBox(ItemStack s){return !s.isEmpty()&&s.getCount()==1&&s.getItem() instanceof BlockItem b&&b.getBlock() instanceof ShulkerBoxBlock;}
    static NonNullList<ItemStack> contents(ItemStack s){var list=NonNullList.withSize(27,ItemStack.EMPTY);s.getOrDefault(DataComponents.CONTAINER,ItemContainerContents.EMPTY).copyInto(list);return list;}
    static int emptyBoxes(Inventory inv){int n=0;for(int i=0;i<36;i++){var s=inv.getItem(i);if(isBox(s)&&contents(s).stream().allMatch(ItemStack::isEmpty))n++;}return n;}
    private int loose(Inventory inv){int n=0;for(int i=0;i<36;i++){var s=inv.getItem(i);if(s.is(item))n+=s.getCount();}return n;}
    Result update(ServerPlayer player){
        if(cancelled)return new Result(0,false,"");
        var inv=player.getInventory();
        if(!initialized){for(int i=0;i<36&&slots.size()<boxes;i++){var s=inv.getItem(i);if(isBox(s)&&contents(s).stream().allMatch(ItemStack::isEmpty))slots.add(i);}initialized=true;}
        if(slots.size()!=boxes)return new Result(0,false,"Required empty shulker boxes unavailable.");
        int stored=0;
        for(int slot:slots){var box=inv.getItem(slot);if(!isBox(box))return new Result(0,false,"Reserved shulker moved; stop and restart.");
            for(var stack:contents(box)){if(!stack.isEmpty()&&!stack.is(item))return new Result(0,false,"Reserved shulker contains another item.");if(stack.is(item))stored+=stack.getCount();}}
        boolean changed=false;
        int loose=loose(inv), available=Math.max(0,loose-baseline);
        int remaining=Math.min(available,Math.max(0,limit-stored));
        for(int slot:slots){
            if(remaining<=0)break;
            var box=inv.getItem(slot);var items=contents(box);boolean modified=false;
            for(int index=0;index<27&&remaining>0;index++){
                var existing=items.get(index);
                int room=existing.isEmpty()?item.getDefaultInstance().getMaxStackSize():existing.getMaxStackSize()-existing.getCount();
                if(room<=0)continue;
                for(int src=0;src<36&&room>0&&remaining>0;src++){
                    var stack=inv.getItem(src);if(!stack.is(item))continue;
                    if(!existing.isEmpty()&&!ItemStack.isSameItemSameComponents(existing,stack))continue;
                    int n=Math.min(Math.min(room,remaining),stack.getCount());
                    if(existing.isEmpty()){existing=stack.copyWithCount(n);items.set(index,existing);}else existing.grow(n);
                    stack.shrink(n);if(stack.isEmpty())inv.setItem(src,ItemStack.EMPTY);
                    room-=n;remaining-=n;stored+=n;modified=true;
                }
            }
            if(modified){box.set(DataComponents.CONTAINER,ItemContainerContents.fromItems(items));changed=true;}
        }
        if(reserve){
            for(int dst=0;dst<36;dst++){
                if(!inv.getItem(dst).isEmpty())continue;
                int donor=-1;for(int i=0;i<36;i++){var stack=inv.getItem(i);if(stack.is(item)&&stack.getCount()>1){donor=i;break;}}
                if(donor<0)break;
                var stack=inv.getItem(donor);inv.setItem(dst,stack.copyWithCount(1));stack.shrink(1);changed=true;
            }
        }
        if(changed){inv.setChanged();player.inventoryMenu.broadcastChanges();}
        int progress=boxes>0?stored:Math.max(0,loose(inv)-baseline);
        return new Result(progress,boxes>0,"");
    }
}
