package dev.k2.client;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientSendMessageEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.core.Direction;
import net.minecraft.world.level.ClipContext;
import java.util.*;

public final class K2Client implements ClientModInitializer {
    private static final int RADIUS = 32, BUDGET = 4096, COOLDOWN = 600;
    private final Map<String, Block> targets = new LinkedHashMap<>();
    private final Set<Block> wanted = new HashSet<>();
    private final BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
    private BlockPos origin, nearest, miningTarget;
    private Object world;
    private int x,y,z,minY,maxY,ticks,nextAction,attempts,approachTicks,miningTicks;
    private long best;
    private boolean running, autoRtp, recovering, mine, walking, breaking;
    private float previousHealth = -1;
    private String healCommand = "";

    @Override public void onInitializeClient() {
        ClientSendMessageEvents.ALLOW_CHAT.register(message -> {
            if (!message.startsWith("#")) return true;
            String command = message.substring(1).strip();
            if (!command.matches("(?is)(find|mine|stop|pause|resume|status|rtp|healcmd|help)(\\s.*)?")) return true;
            Minecraft mc = Minecraft.getInstance();
            mc.execute(() -> handle(mc, command));
            return false;
        });
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
    }
    private boolean allowed(Minecraft mc) {
        if (mc.hasSingleplayerServer()) return true;
        var server = mc.getCurrentServer();
        return server != null && server.ip.matches("(?i)(localhost|127\\.0\\.0\\.1|\\[::1\\])(:[0-9]{1,5})?");
    }
    private void tell(Minecraft mc,String message) {
        if (mc.player != null) mc.player.sendSystemMessage(Component.literal("[K2] "+message));
    }
    private void release(Minecraft mc) {
        if (walking) { mc.options.keyUp.setDown(false); walking = false; }
        if (breaking) { if(mc.gameMode != null) mc.gameMode.stopDestroyBlock(); breaking = false; }
    }
    private void stop(Minecraft mc) {
        release(mc); running = recovering = false; targets.clear(); wanted.clear();
        origin = nearest = miningTarget = null; previousHealth = -1; attempts = 0; nextAction = 0;
    }
    private void pause(Minecraft mc,String reason) {
        release(mc); running = false; miningTarget = null; tell(mc,reason);
    }
    private void handle(Minecraft mc,String raw) {
        String[] parts = raw.split("\\s+",2);
        String cmd=parts[0].toLowerCase(Locale.ROOT), arg=parts.length==2?parts[1].strip():"";
        if(cmd.equals("help")) { tell(mc,"#find <id[,id]> | #mine <id[,id]> | #pause | #resume | #stop | #status | #rtp on/off | #healcmd <command>"); return; }
        if(cmd.equals("stop")) { stop(mc); tell(mc,"Stopped."); return; }
        if(!allowed(mc)||mc.level==null||mc.player==null) { tell(mc,"Available only in local test worlds and localhost servers."); return; }
        switch(cmd) {
            case "find","mine" -> {
                if(arg.isBlank()) { tell(mc,"Enter block IDs."); return; }
                Map<String,Block> resolved=new LinkedHashMap<>();
                for(String value:arg.split(",")) {
                    String id=SearchRules.normalize(value);
                    var key=BuiltInRegistries.BLOCK.keySet().stream().filter(k->k.toString().equals(id)).findFirst();
                    if(key.isEmpty()) { tell(mc,"Unknown block: "+id); return; }
                    Block block=BuiltInRegistries.BLOCK.getValue(key.get());
                    if(block==null||block.defaultBlockState().isAir()) { tell(mc,"Choose a non-air block."); return; }
                    resolved.put(id,block);
                }
                stop(mc); targets.putAll(resolved); wanted.addAll(resolved.values());
                mine=cmd.equals("mine"); running=true; world=mc.level; begin(mc);
                tell(mc,(mine?"Mining search ":"Searching ")+targets.keySet());
            }
            case "pause" -> pause(mc,"Paused.");
            case "resume" -> { if(!targets.isEmpty()) { running=true; begin(mc); tell(mc,"Resumed."); } }
            case "status" -> tell(mc,"Running="+running+", mine="+mine+", targets="+targets.keySet()+", RTP="+autoRtp+", recovering="+recovering);
            case "rtp" -> { if(!arg.equals("on")&&!arg.equals("off")) { tell(mc,"Use #rtp on/off"); return; } autoRtp=arg.equals("on"); tell(mc,"RTP "+autoRtp+" (local server plugin required)"); }
            case "healcmd" -> { healCommand=arg.equals("off")?"":arg.replaceFirst("^/",""); tell(mc,"Recovery command configured."); }
        }
    }
    private void begin(Minecraft mc) {
        release(mc); origin=mc.player.blockPosition(); nearest=miningTarget=null; best=Long.MAX_VALUE;
        minY=mc.level.getMinY(); maxY=minY+mc.level.getHeight()-1;
        x=origin.getX()-RADIUS; z=origin.getZ()-RADIUS; y=minY;
    }
    private void tick(Minecraft mc) {
        ticks++;
        if(mc.level==null||mc.player==null||!allowed(mc)) { stop(mc); world=null; autoRtp=false; healCommand=""; return; }
        if(world!=mc.level) { world=mc.level; previousHealth=-1; if(running) begin(mc); }
        if(!running||targets.isEmpty()) return;
        if(mc.screen!=null) { release(mc); return; }
        float health=mc.player.getHealth();
        boolean danger=mc.player.isInLava()||(previousHealth>=0&&health<previousHealth)||health<8;
        previousHealth=health;
        if(health<=0) { stop(mc); tell(mc,"Stopped after death."); return; }
        if(danger&&!recovering) { release(mc); recovering=true; tell(mc,"Danger: recovery paused mining."); }
        if(recovering) {
            if(!danger&&health>=mc.player.getMaxHealth()-1) { recovering=false; begin(mc); }
            else if(autoRtp&&ticks>=nextAction) {
                teleport(mc);
                if(running&&!healCommand.isBlank()&&mc.player.connection!=null) mc.player.connection.sendCommand(healCommand);
            }
            return;
        }
        if(ticks<nextAction) return;
        if(miningTarget!=null) { mineTick(mc); return; }
        if(origin==null) begin(mc);
        for(int i=0;i<BUDGET;i++) {
            cursor.set(x,y,z);
            if(mc.level.hasChunkAt(cursor)&&wanted.contains(mc.level.getBlockState(cursor).getBlock())) {
                long dx=x-origin.getX(),dy=y-origin.getY(),dz=z-origin.getZ(),d=dx*dx+dy*dy+dz*dz;
                if(d<best) { best=d; nearest=cursor.immutable(); }
            }
            if(++y>maxY) { y=minY; if(++z>origin.getZ()+RADIUS) { z=origin.getZ()-RADIUS; x++; } }
            if(x>origin.getX()+RADIUS) {
                if(nearest!=null) {
                    tell(mc,"Found "+nearest.getX()+", "+nearest.getY()+", "+nearest.getZ());
                    if(mine) { miningTarget=nearest; approachTicks=miningTicks=0; }
                    else running=false;
                } else if(autoRtp) { tell(mc,"No matches; requesting local RTP."); teleport(mc); }
                else pause(mc,"No matches in loaded search area.");
                return;
            }
        }
    }
    private void aim(Minecraft mc,Vec3 point) {
        Vec3 delta=point.subtract(mc.player.getEyePosition());
        mc.player.setYRot((float)Math.toDegrees(Math.atan2(-delta.x,delta.z)));
        mc.player.setXRot((float)-Math.toDegrees(Math.atan2(delta.y,Math.hypot(delta.x,delta.z))));
    }
    private void mineTick(Minecraft mc) {
        BlockPos pos=miningTarget;
        if(mc.gameMode==null||!mc.level.hasChunkAt(pos)) { pause(mc,"Target unloaded."); return; }
        if(!wanted.contains(mc.level.getBlockState(pos).getBlock())) { release(mc); begin(mc); return; }
        if(mc.level.getBlockState(pos).getDestroySpeed(mc.level,pos)<0) { pause(mc,"Target cannot be mined."); return; }
        Vec3 center=Vec3.atCenterOf(pos), eyes=mc.player.getEyePosition();
        BlockHitResult hit=mc.level.clip(new ClipContext(eyes,center,ClipContext.Block.OUTLINE,ClipContext.Fluid.NONE,mc.player));
        if(eyes.distanceTo(center)<=4.0&&hit.getType()==HitResult.Type.BLOCK&&hit.getBlockPos().equals(pos)) {
            if(walking) { mc.options.keyUp.setDown(false); walking=false; }
            aim(mc,center);
            Direction side=hit.getDirection();
            if(!breaking) { mc.gameMode.startDestroyBlock(pos,side); breaking=true; }
            else mc.gameMode.continueDestroyBlock(pos,side);
            if(++miningTicks>1200) pause(mc,"Mining timed out; check your tool.");
            return;
        }
        if(breaking) { mc.gameMode.stopDestroyBlock(); breaking=false; }
        // Conservative straight-line approach over full, dry, level ground only.
        if(++approachTicks>200||!mc.player.onGround()||Math.abs(pos.getY()-mc.player.blockPosition().getY())>2) {
            pause(mc,"Target needs manual navigation; move closer and #resume."); return;
        }
        Vec3 feet=mc.player.position(), flat=new Vec3(center.x-feet.x,0,center.z-feet.z);
        if(flat.length()<0.8) { pause(mc,"No clear mining face."); return; }
        Vec3 unit=flat.normalize();
        for(double d=0.35;d<=1.4;d+=0.35) {
            for(double side:new double[]{-0.35,0,0.35}) {
                BlockPos step=BlockPos.containing(feet.x+unit.x*d-unit.z*side,feet.y,feet.z+unit.z*d+unit.x*side);
                if(!mc.level.hasChunkAt(step)||!mc.level.getBlockState(step).isAir()||!mc.level.getBlockState(step.above()).isAir()
                    ||!mc.level.getBlockState(step.below()).isCollisionShapeFullBlock(mc.level,step.below())
                    ||!mc.level.getFluidState(step.below()).isEmpty()) {
                    pause(mc,"Obstructed or unsafe approach; move closer and #resume."); return;
                }
            }
        }
        aim(mc,center); mc.options.keyUp.setDown(true); walking=true;
    }
    private void teleport(Minecraft mc) {
        release(mc);
        if(++attempts>10||mc.player.connection==null) { pause(mc,"Retry limit or no connection."); recovering=false; return; }
        mc.player.connection.sendCommand(SearchRules.rtp(targets.keySet().iterator().next()));
        nextAction=ticks+COOLDOWN; origin=miningTarget=null;
    }
}
