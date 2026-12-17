package dev.k2.client;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import java.util.function.Predicate;

/** Only uses normal inventory and item actions. Navigation owns movement and job state. */
final class PearlTravel {
    private static final int OFFHAND = 40;
    private static final int[] HEIGHTS = {0,1,-1,2,-2,3,-3,4,-4,5,-5,6,-6};
    private static final int[] SIDES = {0,-2,2,-4,4};
    private record Shot(Vec3 target, float yaw, float pitch) {}
    private PearlFlight flight;
    private Vec3 launch, target;
    private int retryAt, brakingAt = -1;
    private String reason = "ready";

    boolean flying() { return flight != null; }
    void cancel() {
        flight = null;
        launch = target = null;
        brakingAt = -1;
        reason = "ready";
    }
    private int find(Minecraft mc) {
        var inv = mc.player.getInventory();
        for (int i=0;i<9;i++) if (inv.getItem(i).is(Items.ENDER_PEARL)) return i;
        if (mc.player.getOffhandItem().is(Items.ENDER_PEARL)) return OFFHAND;
        for (int i=9;i<36;i++) if (inv.getItem(i).is(Items.ENDER_PEARL)) return i;
        return -1;
    }
    private ItemStack stack(Minecraft mc, int slot) {
        return slot == OFFHAND ? mc.player.getOffhandItem() : mc.player.getInventory().getItem(slot);
    }
    String status(Minecraft mc, boolean enabled) {
        if (flying()) return "in flight";
        if (!enabled) return "off";
        if (mc.player == null) return "on";
        int slot = find(mc);
        if (slot < 0) return "no pearls";
        if (mc.player.getHealth() < PearlPlan.MIN_HEALTH) return "need 7 hearts";
        if (mc.player.getCooldowns().isOnCooldown(stack(mc, slot))) return "cooldown";
        return reason;
    }

    private boolean pad(Minecraft mc, BlockPos p, Predicate<BlockPos> safe) {
        if (!safe.test(p)) return false;
        for (int dx=-1;dx<=1;dx++) for (int dz=-1;dz<=1;dz++) {
            var q = p.offset(dx,0,dz);
            if (!mc.level.getWorldBorder().isWithinBounds(q) || !safe.test(q)) return false;
        }
        return true;
    }
    private boolean clear(Minecraft mc, Vec3 a, Vec3 b) {
        if (!mc.level.hasChunkAt(BlockPos.containing(b))
                || !mc.level.hasChunkAt(BlockPos.containing(a.x,b.y,b.z))
                || !mc.level.hasChunkAt(BlockPos.containing(b.x,b.y,a.z))) return false;
        var hit = mc.level.clip(new ClipContext(a,b,ClipContext.Block.COLLIDER,ClipContext.Fluid.ANY,mc.player));
        return hit.getType()==HitResult.Type.MISS
            && mc.level.getEntities(mc.player,new AABB(a,b).inflate(.45),e->e.isPickable()).isEmpty();
    }
    private Shot plan(Minecraft mc, BlockPos goal, Predicate<BlockPos> safe) {
        Vec3 from = mc.player.getEyePosition().add(0,-.1,0);
        Vec3 end = Vec3.atBottomCenterOf(goal);
        double dx=end.x-from.x, dz=end.z-from.z, total=Math.hypot(dx,dz);
        double ux=dx/total, uz=dz/total;
        int checks=0;
        for (double range=Math.min(total,PearlPlan.MAX-1); range>=PearlPlan.MIN-0.01; range-=3) {
            for (int side : SIDES) {
                BlockPos base=BlockPos.containing(from.x+ux*range-uz*side, mc.player.getY(), from.z+uz*range+ux*side);
                for (int height : HEIGHTS) {
                    BlockPos p=base.offset(0,height,0);
                    if (!pad(mc,p,safe)) continue;
                    Vec3 to=Vec3.atBottomCenterOf(p);
                    double x=to.x-from.x, z=to.z-from.z, distance=Math.hypot(x,z);
                    if (!PearlPlan.progress(total,Math.hypot(end.x-to.x,end.z-to.z))) continue;
                    float pitch=PearlPlan.pitch(distance,to.y+.015-from.y);
                    if (!Float.isFinite(pitch)) continue;
                    if (++checks>14) return null;
                    double result=PearlPlan.trace(pitch,distance,(r0,h0,r1,h1)->
                        clear(mc,from.add(x*r0/distance,h0,z*r0/distance),from.add(x*r1/distance,h1,z*r1/distance)));
                    if (Double.isFinite(result)) return new Shot(to,(float)Math.toDegrees(Math.atan2(-x,z)),pitch);
                }
            }
        }
        return null;
    }
    private void swap(Minecraft mc, int source, int hotbar) {
        mc.gameMode.handleContainerInput(mc.player.inventoryMenu.containerId,source,hotbar,ContainerInput.SWAP,mc.player);
    }
    enum Action { WALK, BRAKE, THROWN, CHECK_INVENTORY }
    private Action walk(String why) { brakingAt=-1; reason=why; return Action.WALK; }
    Action attempt(Minecraft mc, BlockPos goal, int tick, Predicate<BlockPos> safe) {
        if (flying()) return Action.BRAKE;
        if (tick<retryAt) return Action.WALK;
        var player=mc.player;
        if (Math.hypot(goal.getX()+.5-player.getX(),goal.getZ()+.5-player.getZ())<PearlPlan.MIN)
            return walk("short route");
        if (player.getHealth()<PearlPlan.MIN_HEALTH || !player.onGround() || player.isPassenger()
                || player.isUsingItem() || player.isInWater() || player.isInLava() || player.isSpectator()
                || player.containerMenu!=player.inventoryMenu || !player.inventoryMenu.getCarried().isEmpty()
                || mc.gui.screen()!=null || mc.gameMode==null) return walk("waiting for clear footing");
        int slot=find(mc);
        if (slot<0 || player.getCooldowns().isOnCooldown(stack(mc,slot))) return walk("waiting for a pearl");
        if (player.getDeltaMovement().horizontalDistanceSqr()>.0001) {
            if (brakingAt<0) brakingAt=tick;
            if (tick-brakingAt<8) return Action.BRAKE;
            retryAt=tick+20;
            return walk("moving");
        }
        brakingAt=-1;
        Shot shot=plan(mc,goal,safe);
        retryAt=tick+20;
        if (shot==null) return walk("no clear landing");
        var inv=player.getInventory();
        int selected=inv.getSelectedSlot();
        boolean swapped=slot>=9 && slot<36;
        ItemStack before=inv.getItem(selected).copy();
        if (swapped) {
            swap(mc,slot,selected);
            if (!ItemStack.matches(inv.getItem(slot),before) || !inv.getItem(selected).is(Items.ENDER_PEARL))
                return Action.CHECK_INVENTORY;
        } else if (slot<9) inv.setSelectedSlot(slot);
        InteractionHand hand=slot==OFFHAND ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
        boolean used;
        try {
            player.setYRot(shot.yaw());
            player.setXRot(shot.pitch());
            used=mc.gameMode.useItem(player,hand).consumesAction();
        } finally {
            inv.setSelectedSlot(selected);
            if (swapped && ItemStack.matches(inv.getItem(slot),before)
                    && (inv.getItem(selected).isEmpty() || inv.getItem(selected).is(Items.ENDER_PEARL)))
                swap(mc,slot,selected);
        }
        if (swapped && !ItemStack.matches(inv.getItem(selected),before)) return Action.CHECK_INVENTORY;
        if (!used) {
            retryAt=tick+100;
            return walk("use declined");
        }
        launch=player.position();
        target=shot.target();
        flight=new PearlFlight(tick);
        return Action.THROWN;
    }
    PearlFlight.Result observe(Minecraft mc, int tick, float lost) {
        Vec3 now=mc.player.position();
        var result=flight.observe(tick,Math.hypot(now.x-launch.x,now.z-launch.z),now.distanceTo(target),lost,mc.player.onGround());
        if (result!=PearlFlight.Result.WAIT) {
            cancel();
            retryAt=tick+(result==PearlFlight.Result.LANDED?5:200);
        }
        return result;
    }
}
