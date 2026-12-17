package dev.k2.client;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.ShulkerBoxMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import java.util.*;
import java.util.function.IntFunction;
import java.util.function.BiPredicate;

/** Place, open, fill and retrieve actual boxes using vanilla interactions. */
final class ShulkerPacking {
    private enum Phase { IDLE, SETTLE, SWAPPED, AIM, PLACING, RESTORE, OPENING, FILL, CHECK_MOVE, CLOSED, BREAK, ACK, PICKUP }
    private final Item item;
    private final int baseline,limit,capacity;
    private final boolean boxesRequired;
    private int stored,previousSlot,beforeFill,openedMenu,movedSlot,remainingCount;
    private boolean swapped;
    private ItemStack candidate=ItemStack.EMPTY;
    private final BoxReservations<Item> reservations;
    private String reservationStatus="";
    private int nextCheck;
    // Internal index only. The offhand has a separate inventory accessor and swap action.
    private static final int OFFHAND=StoragePlan.OFFHAND;
    private Phase phase=Phase.IDLE;
    private int source=-1,selected=-1,stepAt,deadline,sequence=-1,initialSequence,expectedCount,matchingBeforePickup;
    private ItemStack original=ItemStack.EMPTY, sourceStack=ItemStack.EMPTY;
    private BlockPos site;
    private Block boxBlock;
    private boolean attack,walk;
    private Object world;
    private String error="";
    ShulkerPacking(Item item,int baseline,int count,int limit){
        boxesRequired=count>0;this.item=item;this.baseline=baseline;this.limit=limit;capacity=27*item.getDefaultInstance().getMaxStackSize();
        reservations=new BoxReservations<>(count,capacity);
    }
    private static ItemStack at(Minecraft mc,int slot){
        return slot==OFFHAND?mc.player.getOffhandItem():mc.player.getInventory().getItem(slot);
    }
    static String inventoryReport(Minecraft mc){
        int total=0,empty=0;
        var slots=new StringJoiner(", ");
        for(int i=0;i<=OFFHAND;i++){
            var stack=at(mc,i);
            if(!InventoryJob.isBox(stack))continue;
            total+=stack.getCount();
            if(!InventoryJob.contents(stack).stream().allMatch(ItemStack::isEmpty))continue;
            empty+=stack.getCount();
            String name=i==OFFHAND?"offhand":i<9?"hotbar "+(i+1):"inventory "+(i-8);
            slots.add(name+(stack.getCount()>1?" x"+stack.getCount():""));
        }
        return "Shulkers "+total+" / empty "+empty+(empty==0?"":" / "+slots);
    }
    boolean active(){return phase!=Phase.IDLE;}
    String error(){return error;}
    String detail(){return "Shulker / "+phase.name().toLowerCase(Locale.ROOT);}
    private int contents(ItemStack s){
        if(!InventoryJob.isBox(s))return -1;
        int n=0;for(var stack:InventoryJob.contents(s)){
            if(!stack.isEmpty()&&!stack.is(item))return -1;
            if(stack.is(item))n+=stack.getCount();
        }return n;
    }
    int progress(Minecraft mc){return StoragePlan.progress(boxesRequired,baseline,loose(mc),stored);}
    int stored(){return stored;}
    boolean required(){return boxesRequired;}
    // Compare shulkers by actual contents. Renaming or reordering slots does not change the load.
    boolean sameStack(ItemStack live,ItemStack expected){
        if(!InventoryJob.isBox(expected))return ItemStack.matches(live,expected);
        if(!live.is(expected.getItem())||live.getCount()!=expected.getCount())return false;
        int n=contents(expected);
        return n>=0?contents(live)==n:ItemStack.matches(live,expected);
    }
    private BoxReservations.Match scan(Minecraft mc,boolean selecting){
        return scanSlots(i->at(mc,i),(i,space)->!selecting||recoverable(mc,i,at(mc,i),space));
    }
    BoxReservations.Match scanSlots(IntFunction<ItemStack> slot,BiPredicate<Integer,Integer> usable){
        var live=new ArrayList<BoxReservations.Box<Item>>();
        for(int i=0;i<=OFFHAND;i++){
            var s=slot.apply(i);
            if(!InventoryJob.isBox(s))continue;
            int n=contents(s);
            live.add(new BoxReservations.Box<>(i,s.getItem(),s.getCount(),n,usable.test(i,capacity-n)));
        }
        return reservations.scan(live);
    }
    void recordPickup(Item color,int before,int after){
        if(boxesRequired)reservations.recovered(color,before,after);
        stored+=after-before;
        nextCheck=0;
    }
    String report(Minecraft mc){return scan(mc,false).summary();}
    String reservationStatus(){return reservationStatus;}
    BoxReservations.State checkBoxes(Minecraft mc,int ticks,boolean force){
        if(!force&&ticks<nextCheck)return BoxReservations.State.READY;
        var match=scan(mc,false);
        var state=reservations.check(match,ticks);
        reservationStatus=match.summary();
        nextCheck=state==BoxReservations.State.READY?ticks+10:0;
        return state;
    }
    private int matchingBoxes(Minecraft mc){
        int n=0;
        for(int i=0;i<=OFFHAND;i++){
            var s=at(mc,i);
            if(s.is(candidate.getItem())&&contents(s)==expectedCount)n+=s.getCount();
        }
        return n;
    }
    private int loose(Minecraft mc){int n=0;for(int i=0;i<36;i++){var s=mc.player.getInventory().getItem(i);if(s.is(item))n+=s.getCount();}return n;}
    private int emptySlots(Minecraft mc){int n=0;for(int i=0;i<36;i++)if(mc.player.getInventory().getItem(i).isEmpty())n++;return n;}
    boolean needsPacking(Minecraft mc){
        if(active())return true;
        var inv=mc.player.getInventory();
        boolean room=false;
        for(int i=0;i<36;i++){
            var stack=inv.getItem(i);
            if(stack.is(item)&&stack.getCount()<stack.getMaxStackSize()){room=true;break;}
        }
        return StoragePlan.shouldPack(boxesRequired,baseline,loose(mc),stored,limit,emptySlots(mc),room,
            item.getDefaultInstance().getMaxStackSize());
    }
    // Ordinary jobs can reuse a partially filled box but never mix unrelated contents.
    private boolean recoverable(Minecraft mc,int slot,ItemStack box,int space){
        if(slot!=OFFHAND&&box.getCount()==1)return true;
        int smallest=Integer.MAX_VALUE;
        for(int i=0;i<36;i++){
            var stack=mc.player.getInventory().getItem(i);
            if(stack.is(item))smallest=Math.min(smallest,stack.getCount());
        }
        return StoragePlan.recoverable(slot==OFFHAND?2:box.getCount(),emptySlots(mc),smallest,space);
    }
    private int overflowBox(Minecraft mc){
        int best=-1,most=-1;
        for(int i=0;i<=OFFHAND;i++){
            var s=at(mc,i);
            int n=contents(s);
            if(n<0||n>=capacity||n<=most||!recoverable(mc,i,s,capacity-n))continue;
            if(n>0&&InventoryJob.contents(s).stream().anyMatch(v->!v.isEmpty()
                    &&!ItemStack.isSameItemSameComponents(v,item.getDefaultInstance())))continue;
            best=i;most=n;
        }
        return best;
    }
    boolean canPack(Minecraft mc){return boxesRequired ? stored<limit : overflowBox(mc)>=0;}
    String blocked(Minecraft mc){
        if(loose(mc)==0)return "Inventory full. Free one slot to pick up the first target item.";
        if(boxesRequired&&stored>=limit)return "Reserved boxes filled. Free one slot for the remaining items.";
        return "No usable shulker. Free a slot for pickup or add an empty box.";
    }
    private boolean inventoryReady(Minecraft mc){return mc.player.containerMenu==mc.player.inventoryMenu&&mc.player.inventoryMenu.getCarried().isEmpty()&&mc.gui.screen()==null;}
    private int sequence(Minecraft mc){return ((BreakAcknowledgements)(Object)mc.level).k2$currentSequence();}
    private boolean ack(Minecraft mc){return sequence>=0&&((BreakAcknowledgements)(Object)mc.level).k2$acknowledgedSequence()>=sequence;}
    private void next(Phase state,int ticks,int delay){phase=state;stepAt=ticks+delay;deadline=ticks+240;}
    private boolean air(Minecraft mc,BlockPos p){return mc.level.hasChunkAt(p)&&mc.level.getBlockState(p).isAir()&&mc.level.getFluidState(p).isEmpty();}
    private boolean floor(Minecraft mc,BlockPos p){return mc.level.hasChunkAt(p)&&mc.level.getFluidState(p).isEmpty()&&mc.level.getBlockState(p).isFaceSturdy(mc.level,p,Direction.UP);}
    private static void aim(Minecraft mc,Vec3 p){
        Vec3 d=p.subtract(mc.player.getEyePosition());
        mc.player.setYRot((float)Math.toDegrees(Math.atan2(-d.x,d.z)));
        mc.player.setXRot((float)-Math.toDegrees(Math.atan2(d.y,Math.hypot(d.x,d.z))));
    }
    private BlockHitResult hit(Minecraft mc,Vec3 p){
        var h=mc.level.clip(new ClipContext(mc.player.getEyePosition(),p,ClipContext.Block.OUTLINE,ClipContext.Fluid.NONE,mc.player));
        return h.getType()==HitResult.Type.BLOCK?h:null;
    }
    private boolean usable(Minecraft mc,BlockPos p){
        if(!mc.level.getWorldBorder().isWithinBounds(p)||!air(mc,p)||!air(mc,p.above())||!floor(mc,p.below()))return false;
        Vec3 center=Vec3.atBottomCenterOf(p);
        AABB area=new AABB(center.add(-.5,0,-.5),center.add(.5,1.5,.5));
        return !mc.player.getBoundingBox().intersects(area)
            &&mc.level.getEntities(mc.player,area,e->e.isPickable()).isEmpty();
    }
    private BlockPos findSite(Minecraft mc){
        if(!mc.player.onGround())return null;
        BlockPos feet=mc.player.blockPosition();
        for(Direction d:Direction.Plane.HORIZONTAL){
            BlockPos p=feet.relative(d);
            if(!usable(mc,p))continue;
            Vec3 top=Vec3.atCenterOf(p.below()).add(0,.5,0);
            var h=hit(mc,top.add(0,-.01,0));
            if(h!=null&&h.getBlockPos().equals(p.below())&&h.getDirection()==Direction.UP)return p;
        }
        return null;
    }
    private void swap(Minecraft mc,int slot,int hotbar){
        if(slot==OFFHAND)
            mc.gameMode.handleContainerInput(mc.player.inventoryMenu.containerId,36+hotbar,40,ContainerInput.SWAP,mc.player);
        else mc.gameMode.handleContainerInput(mc.player.inventoryMenu.containerId,slot,hotbar,ContainerInput.SWAP,mc.player);
    }
    private void release(Minecraft mc){
        if(attack){mc.options.keyAttack.setDown(false);attack=false;}
        if(walk){mc.options.keyUp.setDown(false);walk=false;}
    }
    private void restoreSelection(Minecraft mc){
        if(mc.player!=null&&mc.level==world&&selected>=0)mc.player.getInventory().setSelectedSlot(previousSlot);
    }
    void cancel(Minecraft mc){
        reservations.resetWait();nextCheck=0;
        release(mc);
        if(mc.player==null||mc.level!=world||!active())return;
        // Undo a rejected placement only if both original stacks are demonstrably intact.
        if(swapped&&mc.gameMode!=null&&inventoryReady(mc)&&site!=null&&air(mc,site)){
            var inv=mc.player.getInventory();
            if(sameStack(at(mc,source),original)&&sameStack(inv.getItem(selected),sourceStack)){
                swap(mc,source,selected);swapped=false;
            }
        }
        restoreSelection(mc);
        boolean unplaced=phase==Phase.PLACING&&site!=null&&air(mc,site)&&!swapped&&inventoryReady(mc)
            &&sameStack(at(mc,source),sourceStack);
        if(unplaced||phase==Phase.SETTLE||((phase==Phase.AIM||phase==Phase.SWAPPED)&&!swapped)){
            phase=Phase.IDLE;world=null;site=null;error="";
        }
    }
    private boolean fail(Minecraft mc,String message){
        release(mc);error=message+(site==null?"":" Box site: "+site.toShortString()+".");
        // Leave all real items where the server put them; never blindly retry a transaction.
        return false;
    }
    void input(Minecraft mc){
        if(phase!=Phase.BREAK||!error.isEmpty()||mc.player==null||mc.level!=world||mc.gui.screen()!=null||site==null
            ||!mc.level.hasChunkAt(site)||mc.level.getBlockState(site).getBlock()!=boxBlock
            ||!(mc.hitResult instanceof BlockHitResult h)||h.getType()!=HitResult.Type.BLOCK||!h.getBlockPos().equals(site)){
            if(attack){mc.options.keyAttack.setDown(false);attack=false;}return;
        }
        mc.options.keyAttack.setDown(true);attack=true;
    }
    private int menuCount(ShulkerBoxMenu menu){
        int n=0;
        for(int i=0;i<27;i++){var s=menu.getSlot(i).getItem();if(!s.isEmpty()&&!s.is(item))return -1;if(s.is(item))n+=s.getCount();}
        return n;
    }
    boolean tick(Minecraft mc,int ticks){
        if(!error.isEmpty())return false;
        if(mc.player==null||mc.level==null||mc.gameMode==null)return fail(mc,"Packing context unavailable.");
        var inv=mc.player.getInventory();
        if(phase==Phase.IDLE){
            if(!inventoryReady(mc))return fail(mc,"Close the current container before packing.");
            if(!needsPacking(mc))return true;
            world=mc.level;source=selected=-1;swapped=false;site=null;
            next(Phase.SETTLE,ticks,2);
            return true;
        }
        if(mc.level!=world)return fail(mc,"World changed during packing.");
        if(site!=null&&!mc.level.hasChunkAt(site))return fail(mc,"Shulker site unloaded.");
        if(ticks>deadline){
            String problem=switch(phase){
                case SETTLE -> "Stand on level ground to pack.";
                case SWAPPED -> "Hotbar swap unconfirmed. Check your inventory.";
                case PLACING -> "Placement unconfirmed. Check the site and inventory.";
                case OPENING -> "Shulker menu or contents did not arrive.";
                case CHECK_MOVE -> "Item transfer unconfirmed. Check the open box.";
                case ACK -> "Shulker break unconfirmed. Check the site.";
                case PICKUP -> "Filled box pickup unconfirmed.";
                default -> "Timed out during "+detail()+".";
            };
            return fail(mc,problem);
        }
        if(ticks<stepAt)return true;
        if(phase!=Phase.OPENING&&phase!=Phase.FILL&&phase!=Phase.CHECK_MOVE&&!inventoryReady(mc))
            return fail(mc,"Screen changed while packing. Check the shulker.");
        switch(phase){
            case SETTLE -> {
                if(!inventoryReady(mc))return fail(mc,"Close the current screen before packing.");
                if(!mc.player.onGround()||mc.player.getDeltaMovement().horizontalDistanceSqr()>.001)return true;
                if(boxesRequired){
                    var match=scan(mc,true);
                    if(!match.complete()){
                        if(reservations.check(match,ticks)==BoxReservations.State.PAUSE)
                            return fail(mc,match.summary()+". Check #shulkers, then #resume.");
                        return true;
                    }
                    reservations.resetWait();
                    source=match.source();
                    if(source<0)return fail(mc,"Free a slot for the filled shulker, then #resume.");
                }else source=overflowBox(mc);
                if(source<0)return fail(mc,"No suitable shulker found in inventory.");
                sourceStack=at(mc,source).copy();candidate=sourceStack.copyWithCount(1);
                boxBlock=((BlockItem)candidate.getItem()).getBlock();
                beforeFill=expectedCount=contents(candidate);
                if(!recoverable(mc,source,sourceStack,capacity-beforeFill))return fail(mc,"Free one slot to retrieve the filled shulker.");
                site=findSite(mc);
                if(site==null)return fail(mc,"No open adjacent shulker site. Move to level ground, then #resume.");
                previousSlot=inv.getSelectedSlot();
                int empty=-1;
                for(int i=0;i<9;i++)if(inv.getItem(i).isEmpty()){empty=i;break;}
                selected=StoragePlan.hotbar(source,previousSlot,empty);
                original=inv.getItem(selected).copy();
                swapped=source>=9;
                if(swapped)swap(mc,source,selected);
                next(Phase.SWAPPED,ticks,swapped?8:1);
            }
            case SWAPPED -> {
                if(!inventoryReady(mc))return fail(mc,"Inventory changed during shulker move.");
                if(!sameStack(inv.getItem(selected),sourceStack)
                        ||(swapped&&!sameStack(at(mc,source),original)))return true;
                inv.setSelectedSlot(selected);
                aim(mc,Vec3.atBottomCenterOf(site));
                next(Phase.AIM,ticks,2);
            }
            case AIM -> {
                if(!inventoryReady(mc)||inv.getSelectedSlot()!=selected||!sameStack(inv.getItem(selected),sourceStack))
                    return fail(mc,"Selected shulker changed.");
                if(!usable(mc,site))return fail(mc,"Placement site obstructed.");
                Vec3 top=Vec3.atBottomCenterOf(site);
                var h=hit(mc,top.add(0,-.01,0));
                if(h==null||!h.getBlockPos().equals(site.below())||h.getDirection()!=Direction.UP)
                    return fail(mc,"Placement face is obstructed.");
                int before=sequence(mc);
                var result=mc.gameMode.useItemOn(mc.player,InteractionHand.MAIN_HAND,h);
                sequence=sequence(mc);if(sequence==before)sequence=-1;
                if(!result.consumesAction()&&sequence<0)return fail(mc,"Could not use shulker on this face.");
                next(Phase.PLACING,ticks,5);
            }
            case PLACING -> {
                if(!inventoryReady(mc))return fail(mc,"Inventory changed during placement.");
                var remaining=sourceStack.getCount()==1?ItemStack.EMPTY:sourceStack.copyWithCount(sourceStack.getCount()-1);
                boolean changed=sameStack(inv.getItem(selected),remaining)
                    ||(remaining.isEmpty()&&inv.getItem(selected).is(item));
                boolean visible=mc.level.getBlockState(site).getBlock()==boxBlock;
                if(!StoragePlan.placed(sequence>=0,ack(mc),visible,changed))return true;
                if(swapped){
                    if(!sameStack(at(mc,source),original))return fail(mc,"Inventory changed during placement.");
                    swap(mc,source,selected);
                    swapped=false;
                }
                next(Phase.RESTORE,ticks,8);
            }
            case RESTORE -> {
                if(!inventoryReady(mc)||mc.level.getBlockState(site).getBlock()!=boxBlock)return fail(mc,"Placed box unavailable.");
                if(source>=9&&!sameStack(inv.getItem(selected),original)
                        &&!(original.isEmpty()&&inv.getItem(selected).is(item)))return true;
                restoreSelection(mc);
                Vec3 center=Vec3.atCenterOf(site);var h=hit(mc,center);
                if(h==null||!h.getBlockPos().equals(site))return fail(mc,"Cannot see the placed box.");
                aim(mc,center);mc.gameMode.useItemOn(mc.player,InteractionHand.MAIN_HAND,h);
                next(Phase.OPENING,ticks,3);
            }
            case OPENING -> {
                if(mc.player.containerMenu instanceof ShulkerBoxMenu menu){
                    if(menuCount(menu)!=expectedCount)return true;
                    openedMenu=menu.containerId;next(Phase.FILL,ticks,3);
                }else if(mc.gui.screen()!=null)return fail(mc,"Unexpected container opened.");
            }
            case FILL -> {
                if(!(mc.player.containerMenu instanceof ShulkerBoxMenu menu)||menu.containerId!=openedMenu||!menu.getCarried().isEmpty())return fail(mc,"Shulker menu changed.");
                int n=menuCount(menu);if(n!=expectedCount)return fail(mc,"Shulker contents changed unexpectedly.");
                int slot=-1;
                boolean needSlot=emptySlots(mc)==0;
                if(n<capacity)for(int i=27;i<menu.slots.size();i++){
                    var stack=menu.getSlot(i).getItem();
                    if(!stack.is(item))continue;
                    int previous=slot<0?0:menu.getSlot(slot).getItem().getCount();
                    if(slot<0||(needSlot?stack.getCount()<previous:stack.getCount()>previous))slot=i;
                }
                if(slot<0){
                    if(n==beforeFill)return fail(mc,"Nothing transferred. Check the open box.");
                    mc.player.closeContainer();next(Phase.CLOSED,ticks,8);return true;
                }
                int moved=StoragePlan.transfer(menu.getSlot(slot).getItem().getCount(),capacity-n);
                expectedCount=n+moved;movedSlot=slot;
                remainingCount=menu.getSlot(slot).getItem().getCount()-moved;
                mc.gameMode.handleContainerInput(menu.containerId,slot,0,ContainerInput.QUICK_MOVE,mc.player);
                next(Phase.CHECK_MOVE,ticks,10);
            }
            case CHECK_MOVE -> {
                if(!(mc.player.containerMenu instanceof ShulkerBoxMenu menu)||menu.containerId!=openedMenu||!menu.getCarried().isEmpty())return fail(mc,"Shulker changed while moving items.");
                if(menuCount(menu)!=expectedCount)return true;
                var remaining=menu.getSlot(movedSlot).getItem();
                if(remainingCount>0&&(!remaining.is(item)||remaining.getCount()<remainingCount))return true;
                next(Phase.FILL,ticks,1);
            }
            case CLOSED -> {
                if(!inventoryReady(mc)||mc.level.getBlockState(site).getBlock()!=boxBlock)return fail(mc,"Cannot retrieve placed shulker.");
                if(emptySlots(mc)==0)return fail(mc,"No slot to retrieve the filled box. Free a slot and collect it.");
                matchingBeforePickup=matchingBoxes(mc);initialSequence=sequence(mc);sequence=-1;
                aim(mc,Vec3.atCenterOf(site));next(Phase.BREAK,ticks,0);deadline=ticks+400;
            }
            case BREAK -> {
                int current=sequence(mc);if(current!=initialSequence){sequence=current;initialSequence=current;}
                if(mc.level.getBlockState(site).getBlock()!=boxBlock){
                    release(mc);next(Phase.ACK,ticks,1);return true;
                }
                aim(mc,Vec3.atCenterOf(site));input(mc);
            }
            case ACK -> {
                if(!ack(mc)||!air(mc,site))return true;
                next(Phase.PICKUP,ticks,3);
            }
            case PICKUP -> {
                if(!inventoryReady(mc))return fail(mc,"Inventory unavailable during box pickup.");
                // A returned box must contain exactly the items transferred.
                if(matchingBoxes(mc)>matchingBeforePickup){
                    recordPickup(candidate.getItem(),beforeFill,expectedCount);
                    release(mc);restoreSelection(mc);phase=Phase.IDLE;site=null;world=null;return true;
                }
                if(!air(mc,site)||!air(mc,site.above())||!floor(mc,site.below()))return fail(mc,"Pickup site no longer safe.");
                Vec3 goal=Vec3.atBottomCenterOf(site);
                if(Math.abs(mc.player.blockPosition().getX()-site.getX())+
                        Math.abs(mc.player.blockPosition().getZ()-site.getZ())>1||mc.player.position().distanceTo(goal)>2.5)return fail(mc,"Moved away from shulker pickup.");
                if(mc.player.position().distanceTo(goal)>.65){
                    aim(mc,goal.add(0,1.62,0));mc.options.keyUp.setDown(true);walk=true;
                }else release(mc);
            }
            default -> {}
        }
        return true;
    }
}

