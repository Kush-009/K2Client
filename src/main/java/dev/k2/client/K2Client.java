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
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.resources.Identifier;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.core.component.DataComponents;

public final class K2Client implements ClientModInitializer {
    private static final int COOLDOWN = 600;
    final ClientSettings config = ClientSettings.load();
    private KeyMapping menuKey;
    private final Deque<BlockPos> route = new ArrayDeque<>();
    private BlockPos previousStep;
    private int stuckTicks, replans, mined, limit, radius, scanY, scanBudget;
    private boolean jumping, sprinting, eating;
    private String targetText = "hopper";
    private String message = "Ready";
    private BlockPos destination;
    private boolean navigating;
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
        menuKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.k2client.menu", InputConstants.Type.KEYBOARD, InputConstants.KEY_F7, KeyMapping.Category.register(Identifier.fromNamespaceAndPath("k2client","controls"))));
        autoRtp=config.rtp; healCommand=config.heal;
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("k2client","route"), graphics -> {
            Minecraft mc=Minecraft.getInstance();
            if(!config.hud||!allowed(mc)||mc.player==null||mc.gui.screen()!=null||!running) return;
            graphics.fill(8,8,222,59,0xD917191E);
            graphics.text(mc.font,"K2Client  /  "+(recovering?"Recovery":navigating?"Navigation":mine?"Mining":"Search"),14,14,0xFFE9E9EC,false);
            graphics.text(mc.font,"Blocks: "+mined+"  |  Route: "+route.size(),14,26,0xFFACB1BD,false);
            graphics.text(mc.font,miningTarget==null?message:("Target: "+miningTarget.toShortString()),14,38,0xFFAAC5E8,false);
            BlockPos p=mc.player.blockPosition();
            for(BlockPos node:route) { int dx=node.getX()-p.getX(), dz=node.getZ()-p.getZ(); if(Math.abs(dx)<=16&&Math.abs(dz)<=16) graphics.fill(202+dx,40+dz,204+dx,42+dz,0xFF739ACA); }
        });
        ClientSendMessageEvents.ALLOW_CHAT.register(message -> {
            if (!message.startsWith("#")) return true;
            String command = message.substring(1).strip();
            if (!command.matches("(?is)(find|mine|goto|stop|pause|resume|status|rtp|healcmd|help)(\\s.*)?")) return true;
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
        message=message==null?"":message;
        this.message=message;
        if (mc.player != null) mc.player.sendSystemMessage(Component.literal("[K2] "+message));
    }
    private void release(Minecraft mc) {
        if (walking) { mc.options.keyUp.setDown(false); walking = false; }
        if (breaking) { if(mc.gameMode != null) mc.gameMode.stopDestroyBlock(); breaking = false; }
        if(jumping){mc.options.keyJump.setDown(false);jumping=false;}
        if(sprinting){mc.options.keySprint.setDown(false);sprinting=false;}
        if(eating){mc.options.keyUse.setDown(false);eating=false;}
    }
    private void stop(Minecraft mc) {
        release(mc); running = recovering = false; targets.clear(); wanted.clear();
        route.clear(); navigating=false; destination=null; mined=limit=0;
        origin = nearest = miningTarget = null; previousHealth = -1; attempts = 0; nextAction = 0;
    }
    private void pause(Minecraft mc,String reason) {
        release(mc); running = false; miningTarget = null; tell(mc,reason);
    }
    void handle(Minecraft mc,String raw) {
        String[] parts = raw.split("\\s+",2);
        String cmd=parts[0].toLowerCase(Locale.ROOT), arg=parts.length==2?parts[1].strip():"";
        if(cmd.equals("help")) { tell(mc,"#find <id[,id]> | #mine <id[,id]> | #pause | #resume | #stop | #status | #rtp on/off | #healcmd <command>"); return; }
        if(cmd.equals("stop")) { stop(mc); tell(mc,"Stopped."); return; }
        if(!allowed(mc)||mc.level==null||mc.player==null) { tell(mc,"Available only in local test worlds and localhost servers."); return; }
        switch(cmd) {
            case "find","mine" -> {
                if(arg.isBlank()) { tell(mc,"Enter block IDs."); return; }
                int requested=0;
                if(cmd.equals("mine")) { var m=java.util.regex.Pattern.compile("^(.+?)\\s+(\\d+)$").matcher(arg); if(m.matches()) { try { requested=Integer.parseInt(m.group(2)); }catch(NumberFormatException e){tell(mc,"Invalid mining limit");return;} arg=m.group(1); } }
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
                targetText=arg; limit=requested; mine=cmd.equals("mine"); running=true; world=mc.level; begin(mc);
                tell(mc,(mine?"Mining search ":"Searching ")+targets.keySet());
            }
            case "goto" -> {
                String[] xyz=arg.split("\\s+");
                if(xyz.length!=3){tell(mc,"Use #goto x y z");return;}
                try { BlockPos dest=new BlockPos(Integer.parseInt(xyz[0]),Integer.parseInt(xyz[1]),Integer.parseInt(xyz[2]));
                    stop(mc); destination=dest; navigating=true;running=true;world=mc.level;resetRoute();
                    tell(mc,"Navigating to "+dest.toShortString());
                } catch(NumberFormatException e){tell(mc,"Invalid coordinates.");}
            }
            case "pause" -> pause(mc,"Paused.");
            case "resume" -> { if(!targets.isEmpty()||navigating) { running=true; if(navigating)resetRoute();else begin(mc); tell(mc,"Resumed."); } }
            case "status" -> tell(mc,"Running="+running+", mine="+mine+", targets="+targets.keySet()+", RTP="+autoRtp+", recovering="+recovering);
            case "rtp" -> { if(!arg.equals("on")&&!arg.equals("off")) { tell(mc,"Use #rtp on/off"); return; } autoRtp=arg.equals("on"); config.rtp=autoRtp;config.save(); tell(mc,"RTP "+autoRtp+" (local server plugin required)"); }
            case "healcmd" -> { healCommand=arg.equals("off")?"":arg.replaceFirst("^/",""); config.heal=healCommand;config.save(); tell(mc,"Recovery command configured."); }
        }
    }
    private void begin(Minecraft mc) {
        release(mc); resetRoute(); radius=config.radius;scanBudget=config.budget; origin=mc.player.blockPosition(); nearest=miningTarget=null; best=Long.MAX_VALUE;
        minY=mc.level.getMinY(); maxY=minY+mc.level.getHeight()-1;
        x=origin.getX()-radius; z=origin.getZ()-radius; y=minY;
    }
    private void tick(Minecraft mc) {
        ticks++;
        while(menuKey.consumeClick()) { if(mc.gui.screen()==null){release(mc);mc.gui.setScreen(new ClientMenu(this));} }
        if(mc.level==null||mc.player==null||!allowed(mc)) { stop(mc); world=null; autoRtp=config.rtp; healCommand=config.heal; return; }
        if(world!=mc.level) { world=mc.level; previousHealth=-1; if(running){if(navigating)resetRoute();else begin(mc);} }
        if(!running||(!navigating&&targets.isEmpty())) return;
        if(mc.gui.screen()!=null) { release(mc); return; }
        float health=mc.player.getHealth();
        boolean danger=mc.player.isInLava()||(previousHealth>=0&&health<previousHealth)||health<8;
        previousHealth=health;
        if(health<=0) { stop(mc); tell(mc,"Stopped after death."); return; }
        if(danger&&!recovering) { release(mc); recovering=true; tell(mc,"Danger: recovery paused mining."); }
        if(recovering) {
            if(config.eat&&!mc.player.isInLava()&&eat(mc))return;
            if(eating){mc.options.keyUse.setDown(false);eating=false;}
            if(!danger&&health>=mc.player.getMaxHealth()-1) { recovering=false; begin(mc); }
            else if(autoRtp&&!targets.isEmpty()&&ticks>=nextAction) {
                teleport(mc);
                if(running&&!healCommand.isBlank()&&mc.player.connection!=null) mc.player.connection.sendCommand(healCommand);
            }
            return;
        }
        if(ticks<nextAction) return;
        if(config.eat&&mc.player.getFoodData().getFoodLevel()<16&&eat(mc))return;
        if(eating){mc.options.keyUse.setDown(false);eating=false;}
        if(navigating){if(mc.player.blockPosition().equals(destination)){stop(mc);tell(mc,"Arrived.");}else followRoute(mc,destination,false);return;}
        if(config.inventory&&mine&&mc.player.getInventory().getFreeSlot()<0){pause(mc,"Inventory full.");return;}
        if(miningTarget!=null) { mineTick(mc); return; }
        if(origin==null) begin(mc);
        for(int i=0;i<scanBudget;i++) {
            cursor.set(x,y,z);
            if(mc.level.hasChunkAt(cursor)&&wanted.contains(mc.level.getBlockState(cursor).getBlock())) {
                long dx=x-origin.getX(),dy=y-origin.getY(),dz=z-origin.getZ(),d=dx*dx+dy*dy+dz*dz;
                if(d<best) { best=d; nearest=cursor.immutable(); }
            }
            if(++y>maxY) { y=minY; if(++z>origin.getZ()+radius) { z=origin.getZ()-radius; x++; } }
            if(x>origin.getX()+radius) {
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
        if(!wanted.contains(mc.level.getBlockState(pos).getBlock())) { if(breaking)mined++; release(mc); if(limit>0&&mined>=limit){pause(mc,"Mining limit reached: "+mined);return;} begin(mc); return; }
        if(mc.level.getBlockState(pos).getDestroySpeed(mc.level,pos)<0) { pause(mc,"Target cannot be mined."); return; }
        Vec3 center=Vec3.atCenterOf(pos), eyes=mc.player.getEyePosition();
        BlockHitResult hit=mc.level.clip(new ClipContext(eyes,center,ClipContext.Block.OUTLINE,ClipContext.Fluid.NONE,mc.player));
        if(eyes.distanceTo(center)<=4.0&&hit.getType()==HitResult.Type.BLOCK&&hit.getBlockPos().equals(pos)) {
            if(walking){mc.options.keyUp.setDown(false);walking=false;}
            if(jumping){mc.options.keyJump.setDown(false);jumping=false;}
            if(sprinting){mc.options.keySprint.setDown(false);sprinting=false;}
            if(!breaking&&!selectTool(mc,pos)){pause(mc,"No suitable tool above durability threshold.");return;}
            aim(mc,center);
            Direction side=hit.getDirection();
            if(!breaking) { mc.gameMode.startDestroyBlock(pos,side); breaking=true; }
            else mc.gameMode.continueDestroyBlock(pos,side);
            if(++miningTicks>1200) pause(mc,"Mining timed out; check your tool.");
            return;
        }
        if(breaking) { mc.gameMode.stopDestroyBlock(); breaking=false; }
        followRoute(mc,pos,true);
    }
    private void resetRoute(){route.clear();previousStep=null;stuckTicks=replans=0;}
    private boolean clear(Minecraft mc,BlockPos p){
        return mc.level.hasChunkAt(p)&&mc.level.getBlockState(p).isAir()&&mc.level.getFluidState(p).isEmpty();
    }
    private boolean stand(Minecraft mc,BlockPos p){
        if(p.getY()<=mc.level.getMinY()||p.getY()+1>=mc.level.getMinY()+mc.level.getHeight())return false;
        return clear(mc,p)&&clear(mc,p.above())&&mc.level.getBlockState(p.below()).isCollisionShapeFullBlock(mc.level,p.below())&&mc.level.getFluidState(p.below()).isEmpty()
        &&!Set.of("minecraft:magma_block","minecraft:cactus","minecraft:campfire","minecraft:soul_campfire").contains(BuiltInRegistries.BLOCK.getKey(mc.level.getBlockState(p.below()).getBlock()).toString());
    }
    private boolean reachable(Minecraft mc,BlockPos feet,BlockPos goal){
        Vec3 eye=Vec3.atBottomCenterOf(feet).add(0,1.62,0), center=Vec3.atCenterOf(goal);
        if(eye.distanceTo(center)>3.8)return false;
        var hit=mc.level.clip(new ClipContext(eye,center,ClipContext.Block.OUTLINE,ClipContext.Fluid.NONE,mc.player));
        return hit.getType()==HitResult.Type.BLOCK&&hit.getBlockPos().equals(goal);
    }
    private void followRoute(Minecraft mc,BlockPos goal,boolean mining){
        BlockPos feet=mc.player.blockPosition();
        if(previousStep!=null&&previousStep.equals(feet))stuckTicks++;else{stuckTicks=0;previousStep=feet;}
        if(stuckTicks>55){release(mc);route.clear();stuckTicks=0;if(++replans>4){pause(mc,"Route blocked after retries.");return;}}
        while(!route.isEmpty()&&route.peekFirst().equals(feet))route.removeFirst();
        if(!route.isEmpty()&&!stand(mc,route.peekFirst())){release(mc);route.clear();}
        if(route.isEmpty()){
            var result=RoutePlanner.search(feet, p->mining?reachable(mc,p,goal):p.equals(goal),
                p->Math.max(0,p.distManhattan(goal)-(mining?3:0)),
                p->{List<BlockPos> next=new ArrayList<>();for(Direction d:Direction.Plane.HORIZONTAL){
                    BlockPos n=p.relative(d);if(stand(mc,n))next.add(n);
                    if(config.jump&&stand(mc,n.above())&&clear(mc,p.above(2)))next.add(n.above());
                    if(stand(mc,n.below())&&clear(mc,n.above()))next.add(n.below());
                }return next;},config.nodes);
            route.addAll(result);
            if(route.isEmpty()){pause(mc,"No safe loaded route; move closer or choose another target.");return;}
        }
        BlockPos step=route.peekFirst();
        if(!mc.player.onGround()&&step.getY()<feet.getY()-1){release(mc);return;}
        aim(mc,Vec3.atBottomCenterOf(step).add(0,1.62,0));
        mc.options.keyUp.setDown(true);walking=true;
        jumping=config.jump&&step.getY()>feet.getY()&&mc.player.onGround();mc.options.keyJump.setDown(jumping);
        sprinting=config.sprint&&step.getY()==feet.getY();mc.options.keySprint.setDown(sprinting);
    }
    private boolean selectTool(Minecraft mc,BlockPos pos){
        var inventory=mc.player.getInventory();var state=mc.level.getBlockState(pos);
        int chosen=-1;float best=-1;
        for(int i=0;i<9;i++){
            if(!config.tools&&i!=inventory.getSelectedSlot())continue;
            var stack=inventory.getItem(i);
            if(stack.isDamageableItem()&&stack.getMaxDamage()-stack.getDamageValue()<=config.durability)continue;
            if(state.requiresCorrectToolForDrops()&&!stack.isCorrectToolForDrops(state))continue;
            float speed=stack.getDestroySpeed(state);
            if(speed>best){best=speed;chosen=i;}
        }
        if(chosen<0)return false;inventory.setSelectedSlot(chosen);return true;
    }
    private boolean eat(Minecraft mc){
        if(mc.player.getFoodData().getFoodLevel()>=20)return false;
        var inv=mc.player.getInventory();
        if(eating&&inv.getSelectedItem().has(DataComponents.FOOD))return true;
        for(int i=0;i<9;i++)if(inv.getItem(i).has(DataComponents.FOOD)){
            release(mc);inv.setSelectedSlot(i);mc.options.keyUse.setDown(true);eating=true;return true;
        }
        return false;
    }
    String targetText(){return targetText;}
    String status(){return (running?(recovering?"Recovering":navigating?"Navigating":"Running"):"Idle")+"  /  "+mined+" mined";}
    String detail(){return message;}
    boolean isAllowed(){return allowed(Minecraft.getInstance());}
    void refreshSettings(){autoRtp=config.rtp;healCommand=config.heal;config.save();}
    private void teleport(Minecraft mc) {
        release(mc);
        if(++attempts>10||mc.player.connection==null) { pause(mc,"Retry limit or no connection."); recovering=false; return; }
        mc.player.connection.sendCommand(SearchRules.rtp(targets.keySet().iterator().next()));
        nextAction=ticks+COOLDOWN; origin=miningTarget=null;
    }
}
