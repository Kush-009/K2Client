package dev.k2.client;
import net.minecraft.client.Minecraft;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;

/** Repair with actual XP bottles and ordinary game interactions. */
final class ToolMaintenance {
    enum State { WAITING, DONE, FAILED }
    private static final int INTERVAL=12, SHOP_WAIT=1200, MAX_BOTTLES=256, NO_PROGRESS=400;
    private int toolSlot=-1, swapSlot=-1, nextAction, shopAt=-1, lastDamage, lastProgress, thrown, lastSelected;
    private Item toolItem;
    private ItemStack oldOffhand=ItemStack.EMPTY;
    private Object world;
    private boolean active, usedSwap;
    private String reason="";
    boolean active(){return active;}
    String reason(){return reason;}
    static boolean low(ItemStack tool,int reserve){
        return tool.isDamageableItem()&&tool.getMaxDamage()-tool.getDamageValue()<=Math.min(reserve,Math.max(1,tool.getMaxDamage()-1));
    }
    static boolean hasMending(ItemStack tool){
        var ench=tool.get(DataComponents.ENCHANTMENTS);
        return ench!=null&&ench.keySet().stream().anyMatch(e->e.is(Enchantments.MENDING));
    }
    void start(Minecraft mc,int slot,int ticks){
        cancel(mc);var inv=mc.player.getInventory();
        world=mc.level;toolSlot=slot;toolItem=inv.getItem(slot).getItem();lastSelected=inv.getSelectedSlot();
        lastDamage=inv.getItem(slot).getDamageValue();lastProgress=ticks;nextAction=ticks;shopAt=-1;thrown=0;
        active=true;reason="Repairing Mending tool with XP bottles.";
    }
    private int findBottle(Minecraft mc){
        var inv=mc.player.getInventory();
        for(int i=0;i<36;i++)if(i!=toolSlot&&inv.getItem(i).is(Items.EXPERIENCE_BOTTLE))return i;
        return -1;
    }
    private boolean canSwap(Minecraft mc){return mc.player!=null&&mc.gameMode!=null&&mc.player.containerMenu==mc.player.inventoryMenu&&mc.player.inventoryMenu.getCarried().isEmpty()&&mc.gui.screen()==null;}
    private boolean swap(Minecraft mc,int slot){
        if(!canSwap(mc))return false;
        mc.gameMode.handleContainerInput(mc.player.inventoryMenu.containerId,slot<9?36+slot:slot,40,ContainerInput.SWAP,mc.player);
        return true;
    }
    private boolean restore(Minecraft mc){
        if(swapSlot<0)return true;
        if(mc.level!=world||!canSwap(mc))return false;
        var source=mc.player.getInventory().getItem(swapSlot);var offhand=mc.player.getOffhandItem();
        if(!ItemStack.matches(source,oldOffhand)||(!offhand.isEmpty()&&!offhand.is(Items.EXPERIENCE_BOTTLE)))return false;
        if(!swap(mc,swapSlot))return false;
        swapSlot=-1;usedSwap=false;oldOffhand=ItemStack.EMPTY;return true;
    }
    void cancel(Minecraft mc){
        if(active&&mc.player!=null&&mc.level==world){
            restore(mc);
            if(mc.player.getInventory().getSelectedSlot()==toolSlot&&lastSelected>=0)mc.player.getInventory().setSelectedSlot(lastSelected);
        }
        active=false;swapSlot=-1;toolSlot=-1;world=null;oldOffhand=ItemStack.EMPTY;usedSwap=false;
    }
    private State fail(Minecraft mc,String text){reason=text;cancel(mc);return State.FAILED;}
    State tick(Minecraft mc,ClientSettings settings,int ticks){
        if(!active||mc.player==null||mc.gameMode==null||mc.level!=world)return fail(mc,"Repair context changed.");
        if(mc.gui.screen()!=null)return State.WAITING;
        var inv=mc.player.getInventory();var tool=inv.getItem(toolSlot);
        if(tool.getItem()!=toolItem||!tool.isDamageableItem()||!hasMending(tool))return fail(mc,"Repair tool changed or lost Mending.");
        if(ticks<nextAction)return State.WAITING;
        if(swapSlot>=0&&usedSwap){
            if(!restore(mc))return fail(mc,"Inventory changed during repair; check offhand and bottle slot.");
            nextAction=ticks+2;return State.WAITING;
        }
        int target=Math.max(Math.min(tool.getMaxDamage(),settings.durability+1),(int)Math.ceil(tool.getMaxDamage()*settings.repairPercent/100.0));
        if(tool.getMaxDamage()-tool.getDamageValue()>=target){cancel(mc);reason="Tool repaired.";return State.DONE;}
        if(tool.getDamageValue()<lastDamage){lastDamage=tool.getDamageValue();lastProgress=ticks;}
        if(!mc.player.onGround()||mc.player.isInLava())return fail(mc,"No stable repair position.");
        if(thrown>=MAX_BOTTLES)return fail(mc,"XP bottle safety limit reached.");
        inv.setSelectedSlot(toolSlot);
        if(!mc.player.getOffhandItem().is(Items.EXPERIENCE_BOTTLE)){
            if(swapSlot>=0)return fail(mc,"XP bottle transfer not confirmed.");
            int bottle=findBottle(mc);
            if(bottle<0){
                if(!settings.shopBottles||settings.shopCommand.isBlank()||mc.player.connection==null)return fail(mc,"No XP bottles available.");
                if(shopAt<0){
                    shopAt=ticks;mc.player.connection.sendCommand(settings.shopCommand.replaceFirst("^/",""));
                    reason="XP bottles needed: local shop requested. Waiting for bottles.";
                }else if(ticks-shopAt>=SHOP_WAIT)return fail(mc,"Local shop did not supply XP bottles.");
                nextAction=ticks+10;lastProgress=ticks;return State.WAITING;
            }
            if(!canSwap(mc))return fail(mc,"Cannot safely access inventory.");
            oldOffhand=mc.player.getOffhandItem().copy();
            if(!swap(mc,bottle))return fail(mc,"Cannot move XP bottles to offhand.");
            swapSlot=bottle;usedSwap=false;nextAction=ticks+4;return State.WAITING;
        }
        if(ticks-lastProgress>NO_PROGRESS)return fail(mc,"Mending is not making progress; check other equipped gear.");
        mc.player.setXRot(88.0f);
        mc.gameMode.useItem(mc.player,InteractionHand.OFF_HAND);
        if(swapSlot>=0)usedSwap=true;
        thrown++;nextAction=ticks+INTERVAL;
        reason="Repairing tool: "+(tool.getMaxDamage()-tool.getDamageValue())+"/"+tool.getMaxDamage()+" durability.";
        return State.WAITING;
    }
}
