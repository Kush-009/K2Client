package dev.k2.client;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientSendMessageEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.DisconnectedScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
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
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.block.state.BlockState;

public final class K2Client implements ClientModInitializer {
    private static final int COOLDOWN = 600;
    final ClientSettings config = ClientSettings.load();
    private KeyMapping menuKey;
    private final PearlTravel pearls=new PearlTravel();
    private int recoveryStarted;
    private final ToolMaintenance maintenance=new ToolMaintenance();
    final AiPlanner ai=new AiPlanner();
    private int aiEpoch,instantBreaks,aiNextCheck;
    private AiPlanner.Strategy aiStrategy(){
        var d=ai.decision();
        return config.aiEnabled&&d!=null&&d.epoch()==aiEpoch?d.strategy():AiPlanner.Strategy.NEAREST;
    }
    private void resetAiTask(){aiEpoch++;instantBreaks=0;aiNextCheck=0;}
    private void planMining(Minecraft mc){
        if(!config.aiEnabled||!mine||navigating||!bulkMining||patch.isEmpty()||ticks<aiNextCheck)return;
        aiNextCheck=ticks+200;
        // Send only aggregate gameplay counts; no names, server addresses, coordinates or chat.
        String summary="mapped blocks="+patch.size()+", skipped="+skipped.size()+", collected="+collected
            +", remaining="+(limit==0?"unlimited":Math.max(0,limit-collected))+", instant breaks="+instantBreaks
            +", blocks since collection="+blocksSincePickup+", health="+(int)mc.player.getHealth()
            +", waiting for acknowledgement="+(observedBreak!=null)+", recovery="+recovering
            +", mining delay ticks="+config.mineDelay;
        ai.request(aiEpoch,config.aiModel,summary);
    }
    String aiStatus(){return config.aiEnabled?ai.status():"Offline / disabled";}
    private int lastToolSlot=-1;
    private Item lastToolItem;
    private final Deque<BlockPos> route = new ArrayDeque<>();
    private BlockPos previousStep, obstruction, explorationGoal, pickupGoal;
    private final Set<Item> drops=new HashSet<>();
    private MiningQuantity quantity=MiningQuantity.unlimited("");
    private InventoryJob inventoryJob;
    private ShulkerPacking packing;
    private int baseline, collected, pickupUntil, jobEpoch;
    private boolean inventoryPending, targetAttempted;
    private static final Set<String> BULK=Set.of("sand","red_sand","gravel","dirt","stone","cobblestone","netherrack","deepslate","cobbled_deepslate","end_stone","blackstone");
    private final Set<BlockPos> visitedFrontiers=new HashSet<>();
    private int obstructionTicks, placementAttempts, nextPlacement, explorationCount;
    private static final Set<String> DIGGABLE=Set.of(
        "stone","deepslate","cobblestone","cobbled_deepslate","dirt","coarse_dirt","rooted_dirt","grass_block","granite","diorite","andesite","tuff","calcite","netherrack","blackstone","basalt","smooth_basalt","end_stone","sandstone","red_sandstone","clay","terracotta","mud","packed_mud","dripstone_block","moss_block");
    private static final Set<String> BRIDGE_BLOCKS=Set.of("cobblestone","cobbled_deepslate","stone","dirt","netherrack","blackstone","andesite","granite","diorite","tuff","end_stone");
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
    private int minY,maxY,ticks,nextAction,attempts,approachTicks,miningTicks;
    private final PriorityQueue<ScanCell> scanCells=new PriorityQueue<>(Comparator.comparingLong(ScanCell::distance));
    private ScanCell scanCell;
    private static final int PATCH_MAX=4096,PATCH_MIN=256,PICKUP_BATCH=8,SAND_PICKUP_BATCH=24;
    private final Set<BlockPos> patch=new HashSet<>();
    private final Set<BlockPos> skipped=new HashSet<>();
    private int patchStartSections,blocksSincePickup;
    private boolean bulkMining,patchReady;
    private BlockPos observedBreak, activeBreak;
    private Block breakingBlock, observedBlock;
    private boolean observedTarget, activeTarget;
    private int nextBreakTick,breakSequence=-1,ackDeadline,inputSequence=-1,attackStarted;
    private boolean attackOwned;
    private static final int REJOIN_LIMIT=3,REJOIN_WAIT=200,REJOIN_COOLDOWN=1200,REJOIN_TIMEOUT=1200;
    private ServerData lagServer;
    private UUID lagPlayer;
    private Screen lagParent;
    private Object lagOldWorld;
    private int rejoinAttempts,rejoinAt,rejoinDeadline,rejoinReadyAt=-1,lastRejoin=-REJOIN_COOLDOWN;
    private boolean rejoinConnecting;
    private void clearLagRejoin(){
        lagServer=null;lagPlayer=null;lagParent=null;lagOldWorld=null;
        rejoinConnecting=false;rejoinReadyAt=-1;rejoinAt=rejoinDeadline=0;
    }
    private void startLagRejoin(Minecraft mc,String cause){
        ServerData server=mc.getCurrentServer();
        if(!config.rejoin||!running||!mine||navigating||mc.hasSingleplayerServer()||server==null
                ||mc.player==null||mc.gui.screen()!=null||recovering||maintenance.active()
                ||(packing!=null&&packing.active())||rejoinAttempts>=REJOIN_LIMIT||ticks-lastRejoin<REJOIN_COOLDOWN){
            pause(mc,cause+". Check connection and server permissions; automatic rejoin unavailable or on cooldown.");return;
        }
        // Only initiate from a live mining session during bounded recovery.
        // A server-originated kick, disconnect or login refusal never schedules a rejoin.
        lagServer=server;lagPlayer=mc.player.getUUID();lagOldWorld=mc.level;
        lagParent=new JoinMultiplayerScreen(new TitleScreen());rejoinAttempts++;lastRejoin=ticks;
        rejoinAt=ticks+REJOIN_WAIT;rejoinDeadline=rejoinAt+REJOIN_TIMEOUT;
        pause(mc,cause+". Rejoining the same server in 10 seconds ("+rejoinAttempts+"/"+REJOIN_LIMIT+").");
        try{mc.disconnect(lagParent,false);}
        catch(Exception e){clearLagRejoin();pause(mc,"Automatic disconnect failed; reconnect manually.");}
    }
    private boolean pollLagRejoin(Minecraft mc){
        if(lagServer==null)return false;
        if(!config.rejoin||ticks>=rejoinDeadline){
            clearLagRejoin();pause(mc,"Automatic rejoin cancelled or timed out.");return true;
        }
        if(!rejoinConnecting){
            if(mc.gui.screen() instanceof DisconnectedScreen){clearLagRejoin();pause(mc,"Server disconnected; manual review required.");return true;}
            if(mc.level==null){lagOldWorld=null;world=null;}
            if(ticks<rejoinAt)return true;
            if(mc.level!=null||mc.gui.screen()!=lagParent){
                clearLagRejoin();pause(mc,"Automatic rejoin cancelled; screen or connection changed.");return true;
            }
            rejoinConnecting=true;message="Rejoining server...";
            try{ConnectScreen.startConnecting(lagParent,mc,ServerAddress.parseString(lagServer.ip),lagServer,false,null);}
            catch(Exception e){clearLagRejoin();pause(mc,"Automatic rejoin failed; connect manually.");}
            return true;
        }
        if(mc.gui.screen() instanceof DisconnectedScreen||mc.gui.screen()==lagParent){
            clearLagRejoin();pause(mc,"Reconnect cancelled or refused; connect manually.");return true;
        }
        if(mc.level==null||mc.player==null){rejoinReadyAt=-1;return true;}
        ServerData current=mc.getCurrentServer();
        if(mc.level==lagOldWorld)return true;
        if(current==null||!current.ip.equals(lagServer.ip)||!mc.player.getUUID().equals(lagPlayer)){
            clearLagRejoin();pause(mc,"Connected to a different session; mining not resumed.");return true;
        }
        if(mc.gui.screen()!=null){rejoinReadyAt=-1;return true;}
        if(rejoinReadyAt<0){rejoinReadyAt=ticks+40;return true;}
        if(ticks<rejoinReadyAt)return true;
        clearLagRejoin();world=mc.level;previousHealth=-1;lastToolSlot=-1;lastToolItem=null;
        resetAiTask();running=true;begin(mc);tell(mc,"Rejoined the same server. Mining resumed.");
        return true;
    }
    private final ReturnWatch<BlockPos,Block> recentBreaks=new ReturnWatch<>();
    private final RestorationRecovery restoration=new RestorationRecovery();
    private boolean avoidsRestoredArea(BlockPos p){return restoration.excludes(p.getX(),p.getZ());}
    private void recoverRestoredTarget(Minecraft mc,BlockPos failed){
        recentBreaks.clear();
        restoration.restored(failed.getX(),failed.getZ());
        resetBreakDelay();release(mc);resetRoute();
        int count=restoration.total();
        if(count>=RestorationRecovery.LIMIT){
            // One reconnect per job for repeated restorations, never retry excluded patches.
            if(config.rejoin&&restoration.beginRejoin()){
                startLagRejoin(mc,"Four restored targets across mining areas");return;
            }
            pause(mc,"Stopped after four restored targets. Check server latency, falling sand and permissions before resuming.");return;
        }
        // Preserve the mining job, inventory baseline, and reserved boxes. Start a new
        // scan with the failed patch excluded; never re-attack the restored block.
        begin(mc);nextAction=Math.max(nextAction,ticks+20);
        tell(mc,"Block restored ("+count+"/"+RestorationRecovery.LIMIT+" total). Moving to another mining area.");
    }
    private BreakAcknowledgements acknowledgements(Minecraft mc){return (BreakAcknowledgements)(Object)mc.level;}
    private void resetBreakDelay(){
        observedBreak=null;observedBlock=null;activeBreak=null;breakingBlock=null;
        observedTarget=activeTarget=false;nextBreakTick=0;breakSequence=-1;ackDeadline=0;inputSequence=-1;
    }
    private void recordObservedBreak(BlockPos pos){
        observedBreak=pos.immutable();observedBlock=breakingBlock;observedTarget=activeTarget;
        activeBreak=null;breakingBlock=null;activeTarget=false;
        releaseAttack(Minecraft.getInstance());breaking=false;nextBreakTick=ticks+(observedTarget&&surfaceMining()&&config.surfaceSweep?0:config.mineDelay);ackDeadline=ticks+(config.rejoin&&observedTarget?240:120);
        // Never walk onto predicted terrain until the server confirms the break.
        stopMovement(Minecraft.getInstance());
    }
    private boolean waitingForBreak(Minecraft mc){
        if(observedBreak==null)return false;
        if(!mc.level.hasChunkAt(observedBreak)){
            pause(mc,"Mining confirmation area unloaded. Check the area before resuming.");return true;
        }
        if(breakSequence<0){pause(mc,"No vanilla prediction sequence recorded. Mining paused.");return true;}
        if(acknowledgements(mc).k2$acknowledgedSequence()<breakSequence){
            // Do not cross onto the predicted block before the server confirms it.
            stopMovement(mc);
            if(ticks>=ackDeadline){if(observedTarget)startLagRejoin(mc,"Block acknowledgement timed out");else pause(mc,"Obstruction acknowledgement timed out. Check connection and server permissions.");}
            return true;
        }
        if(observedBlock!=null&&mc.level.getBlockState(observedBreak).getBlock()==observedBlock){
            if(observedTarget&&mine&&!navigating)recoverRestoredTarget(mc,observedBreak);
            else pause(mc,"Obstruction restored after mining. Check server permissions before resuming.");
            return true;
        }
        if(ticks<nextBreakTick){stopMovement(mc);return true;}
        BlockPos done=observedBreak;boolean target=observedTarget;
        if(target&&observedBlock!=null)recentBreaks.add(done,observedBlock,ticks);
        observedBreak=null;observedBlock=null;observedTarget=false;breakSequence=-1;
        if(target&&done.equals(miningTarget)){restoration.confirmed();completeMiningTarget(mc,done,true);}
        else if(!target){obstruction=null;obstructionTicks=0;stuckTicks=0;}
        return !running;
    }
    private boolean observeActiveBreak(Minecraft mc){
        if(!breaking||activeBreak==null)return false;
        int sequence=acknowledgements(mc).k2$currentSequence();
        if(sequence!=inputSequence){breakSequence=sequence;inputSequence=sequence;}
        if(!mc.level.hasChunkAt(activeBreak)){
            pause(mc,"Mining target unloaded. Check the area before resuming.");return true;
        }
        if(mc.level.getBlockState(activeBreak).getBlock()!=breakingBlock){
            if(activeTarget&&ticks-attackStarted<=2)instantBreaks++;
            recordObservedBreak(activeBreak);return true;
        }
        return false;
    }
    // Aim and hold the vanilla attack key. Minecraft handles mining, tools and timing.
    private void releaseAttack(Minecraft mc){
        if(attackOwned){mc.options.keyAttack.setDown(false);attackOwned=false;}
    }
    private void attackInput(Minecraft mc){
        if(!running||mc.player==null||mc.level==null||mc.gui.screen()!=null||!breaking||activeBreak==null
                ||observedBreak!=null||recovering||maintenance.active()){
            releaseAttack(mc);return;
        }
        if(!mc.level.hasChunkAt(activeBreak)||mc.level.getBlockState(activeBreak).getBlock()!=breakingBlock){
            releaseAttack(mc);return;
        }
        var hit=mc.hitResult;
        if(!(hit instanceof BlockHitResult blockHit)||hit.getType()!=HitResult.Type.BLOCK||!blockHit.getBlockPos().equals(activeBreak)){
            releaseAttack(mc);return;
        }
        mc.options.keyAttack.setDown(true);attackOwned=true;
    }
    private boolean startBreak(Minecraft mc,BlockPos pos,Direction side,boolean target){
        activeBreak=pos.immutable();breakingBlock=mc.level.getBlockState(pos).getBlock();activeTarget=target;
        breakSequence=-1;inputSequence=acknowledgements(mc).k2$currentSequence();attackStarted=ticks;
        breaking=true;attackInput(mc);return true;
    }
    private void continueBreak(Minecraft mc,BlockPos pos,Direction side){
        if(observeActiveBreak(mc))return;
        if(!breaking||!pos.equals(activeBreak)){pause(mc,"Mining target changed; check before resuming.");return;}
        attackInput(mc);
    }
    private BlockPos pickupEntityPos;
    private int pickupQuietSince=-1,pickupEntityId=-1,pickupProgressAt,pickupInitialTick;
    private double pickupBestDistance;
    private final Set<Integer> unreachableDrops=new HashSet<>();
    private Integer surfaceY;
    private BlockPos surfaceCenter,walkNode,sweepStep,lastSandBreak;
    private double walkBest=Double.POSITIVE_INFINITY;
    private int walkProgressTick;
    private final Map<BlockPos,Integer> blockedWalkNodes=new HashMap<>();
    private record SurfaceTile(int x,int y,int z){}
    private BlockPos bestSandArea(Minecraft mc,List<BlockPos> candidates){
        Set<SurfaceTile> tiles=new HashSet<>();
        for(BlockPos p:candidates)tiles.add(new SurfaceTile(Math.floorDiv(p.getX(),8),p.getY(),Math.floorDiv(p.getZ(),8)));
        BlockPos bestCenter=null;double bestScore=-Double.MAX_VALUE;
        for(var tile:tiles){
            BlockPos center=new BlockPos(tile.x()*8+4,tile.y(),tile.z()*8+4);
            int sand=0,stone=0,deep=0;
            for(int x=-4;x<4;x++)for(int z=-4;z<4;z++){
                BlockPos p=center.offset(x,0,z);if(!mc.level.hasChunkAt(p))continue;
                if(avoidsRestoredArea(p))continue;
                String name=blockName(mc.level.getBlockState(p));
                if(wanted.contains(mc.level.getBlockState(p).getBlock())&&exposedSand(mc,p)){
                    sand++;if(wanted.contains(mc.level.getBlockState(p.below()).getBlock()))deep++;
                }else if(name.contains("sandstone")&&clear(mc,p.above()))stone++;
            }
            double score=sand*3+deep*.8-stone*4-Math.sqrt(mc.player.getEyePosition().distanceToSqr(Vec3.atCenterOf(center)))*.7;
            if(score>bestScore){bestScore=score;bestCenter=center;}
        }
        return bestCenter;
    }
    private boolean inSandArea(BlockPos p){
        return surfaceCenter==null||(Math.abs(p.getY()-surfaceCenter.getY())<=3&&Math.abs(p.getX()-surfaceCenter.getX())<=6&&Math.abs(p.getZ()-surfaceCenter.getZ())<=6);
    }
    private boolean surfaceSweepActive(){return surfaceMining()&&config.surfaceSweep;}
    private boolean exposedSand(Minecraft mc,BlockPos p){
        if(!floor(mc,p.below())||!mc.level.hasChunkAt(p.above()))return false;
        // Top-exposed sand and exposed side faces without an unsupported falling column.
        if(wanted.contains(mc.level.getBlockState(p.above()).getBlock()))return false;
        if(clear(mc,p.above()))return true;
        for(Direction d:Direction.Plane.HORIZONTAL)if(clear(mc,p.relative(d)))return true;
        return false;
    }
    private boolean surfaceMining(){
        return bulkMining&&!targets.isEmpty()&&targets.keySet().stream().allMatch(k->k.equals("minecraft:sand")||k.equals("minecraft:red_sand"));
    }
    private boolean surfaceFace(Minecraft mc,BlockPos p){
        return safePatchFace(mc,p)&&exposedSand(mc,p);
    }
    private void resetPickupSweep(){
        pickupQuietSince=-1;pickupEntityId=-1;pickupProgressAt=ticks;pickupBestDistance=Double.POSITIVE_INFINITY;unreachableDrops.clear();
    }

    private int cellX,cellY,cellZ,scanTotal,scanDone;
    private record ScanCell(int x0,int x1,int y0,int y1,int z0,int z1,long distance){}
    private static long axisDistance(int p,int lo,int hi){long n=p<lo?lo-p:p>hi?p-hi:0;return n*n;}
    private static long cellDistance(BlockPos p,int x0,int x1,int y0,int y1,int z0,int z1){
        return axisDistance(p.getX(),x0,x1)+axisDistance(p.getY(),y0,y1)+axisDistance(p.getZ(),z0,z1);
    }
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
            graphics.text(mc.font,"K2Client  /  "+(maintenance.active()?"Repairing":recovering?"Recovery":navigating?"Navigation":mine?"Mining":"Search"),14,14,0xFFE9E9EC,false);
            graphics.text(mc.font,"Items: "+collected+(limit>0?"/"+limit:"")+(bulkMining?"  |  Patch: "+patch.size():"  |  Route: "+route.size()),14,26,0xFFACB1BD,false);
            graphics.text(mc.font,packing!=null&&packing.active()?packing.detail():pearls.flying()?"Pearl in flight":observedBreak!=null?"Waiting for server acknowledgement":miningTarget==null?message:("Target: "+miningTarget.toShortString()),14,38,0xFFAAC5E8,false);
            BlockPos p=mc.player.blockPosition();
            for(BlockPos node:route) { int dx=node.getX()-p.getX(), dz=node.getZ()-p.getZ(); if(Math.abs(dx)<=16&&Math.abs(dz)<=16) graphics.fill(202+dx,40+dz,204+dx,42+dz,0xFF739ACA); }
        });
        ClientSendMessageEvents.ALLOW_CHAT.register(message -> {
            if (!message.startsWith("#")) return true;
            String command = message.substring(1).strip();
            if (!command.matches("(?is)(find|mine|goto|stop|pause|resume|status|rtp|healcmd|safehome|homecmd|shopcmd|repair|ai|pearls|shulkers?|rejoin|help)(\\s.*)?")) return true;
            Minecraft mc = Minecraft.getInstance();
            mc.execute(() -> handle(mc, command));
            return false;
        });
        ClientTickEvents.START_CLIENT_TICK.register(mc->{attackInput(mc);if(running&&packing!=null&&packing.active())packing.input(mc);});
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
    }
    private boolean allowed(Minecraft mc) {
        return mc.level != null && mc.player != null;
    }
    private void tell(Minecraft mc,String message) {
        message=message==null?"":message;
        this.message=message;
        if (mc.player != null) mc.player.sendSystemMessage(Component.literal("[K2] "+message));
    }
    private void release(Minecraft mc) {
        stopMovement(mc);sweepStep=null;
        releaseAttack(mc);breaking=false;
        activeBreak=null;breakingBlock=null;activeTarget=false;
        if(jumping){mc.options.keyJump.setDown(false);jumping=false;}
        if(sprinting){mc.options.keySprint.setDown(false);sprinting=false;}
        if(eating){mc.options.keyUse.setDown(false);eating=false;}
    }
    private void stop(Minecraft mc) {
        clearLagRejoin();rejoinAttempts=0;lastRejoin=ticks-REJOIN_COOLDOWN;
        recentBreaks.clear();restoration.clear();pearls.cancel();mine=false;
        if(packing!=null){packing.cancel(mc);packing=null;}resetAiTask();maintenance.cancel(mc);lastToolSlot=-1;lastToolItem=null;resetBreakDelay();release(mc); running = recovering = false; targets.clear(); wanted.clear();
        PickupGuard.clear();jobEpoch++;if(inventoryJob!=null)inventoryJob.cancel();inventoryJob=null;inventoryPending=false;
        drops.clear();collected=baseline=0;pickupUntil=0;pickupGoal=null;targetAttempted=false;
        route.clear();blockedWalkNodes.clear();surfaceCenter=null;walkNode=null; navigating=false; destination=null; mined=limit=0;
        explorationGoal=null;visitedFrontiers.clear();explorationCount=0;obstruction=null;
        origin = nearest = miningTarget = null; scanCells.clear();scanCell=null;scanDone=scanTotal=0;patch.clear();skipped.clear();blocksSincePickup=0;bulkMining=false;patchReady=false;pickupEntityPos=null;previousHealth = -1; attempts = 0; nextAction = 0;
    }
    private void pause(Minecraft mc,String reason) {
        recentBreaks.clear();
        if(packing!=null)packing.cancel(mc);maintenance.cancel(mc);resetBreakDelay();release(mc); PickupGuard.clear();running = false; miningTarget = null; explorationGoal=null;pickupUntil=0;pickupGoal=null; resetRoute(); tell(mc,reason);
    }
    void handle(Minecraft mc,String raw) {
        String[] parts = raw.split("\\s+",2);
        String cmd=parts[0].toLowerCase(Locale.ROOT), arg=parts.length==2?parts[1].strip():"";
        if(cmd.equals("help")) {
            tell(mc,"#find <block[,block]> | #mine <block> [quantity] [item|stack|shulker]");
            tell(mc,"#safehome <name|number|off> | #homecmd <command with {home}> | #rtp on/off | #healcmd <command>");
            tell(mc,"#goto x y z | #pause | #resume | #stop | #status | F7 settings");
            tell(mc,"#repair on/off | #shopcmd <local command> | F7 > Tools");
            tell(mc,"#ai on/off/status | F7 > AI | optional local API key");
            tell(mc,"#rejoin on/off | F7 > Recovery");
            tell(mc,"#shulkers | Show visible shulkers and empty box slots");
            tell(mc,"#pearls on/off/status | F7 > Navigation | 10+ blocks, minimum 7 hearts");
            return;
        }
        if(cmd.equals("stop")) { stop(mc); tell(mc,"Stopped."); return; }
        if(cmd.equals("pearls")){
            if(arg.equalsIgnoreCase("on")||arg.equalsIgnoreCase("off")){
                config.pearls=arg.equalsIgnoreCase("on");config.save();
            }
            tell(mc,"Ender pearls "+(config.pearls?"on":"off")+" / "+pearls.status(mc,config.pearls));
            return;
        }
        if(cmd.equals("rejoin")){if(arg.equalsIgnoreCase("on")||arg.equalsIgnoreCase("off")){config.rejoin=arg.equalsIgnoreCase("on");config.save();}tell(mc,"Lag reconnect: "+(config.rejoin?"on":"off"));return;}
        if(cmd.equals("safehome")){if(arg.isBlank()){tell(mc,"Safe home: "+(config.safeHome.isBlank()?"off":config.safeHome));return;}
            if(!arg.equalsIgnoreCase("off")&&!arg.matches("[A-Za-z0-9_.-]{1,40}")){tell(mc,"Use a simple home name or number.");return;}
            config.safeHome=arg.equalsIgnoreCase("off")?"":arg;config.save();tell(mc,"Safe home: "+(config.safeHome.isBlank()?"off":config.safeHome));return;}
        if(cmd.equals("ai")){
            if(arg.equalsIgnoreCase("on")||arg.equalsIgnoreCase("off")){config.aiEnabled=arg.equalsIgnoreCase("on");resetAiTask();config.save();}
            tell(mc,"AI: "+aiStatus()+" | reserved "+ai.reserved()+" / "+AiPlanner.CAP+" tokens");return;
        }
        if(cmd.equals("repair")){if(!arg.equalsIgnoreCase("on")&&!arg.equalsIgnoreCase("off")){tell(mc,"Auto repair: "+config.repair+" | #repair on/off");return;}
            config.repair=arg.equalsIgnoreCase("on");config.save();if(!config.repair&&maintenance.active())pause(mc,"Auto repair disabled.");tell(mc,"Auto repair: "+config.repair);return;}
        if(cmd.equals("shopcmd")){if(arg.isBlank()){tell(mc,"Shop command: /"+config.shopCommand);return;}
            config.shopCommand=arg.equalsIgnoreCase("off")?"":arg.replaceFirst("^/","");config.save();tell(mc,"Local shop command saved.");return;}
        if(cmd.equals("homecmd")){if(arg.isBlank()){tell(mc,"Home command: /"+config.homeCommand);return;}
            config.homeCommand=arg.replaceFirst("^/","");config.save();tell(mc,"Home command saved.");return;}
        if(!allowed(mc)||mc.level==null||mc.player==null) { tell(mc,"Join a world before starting automation."); return; }
        if(lagServer!=null && (cmd.equals("pause")||cmd.equals("resume")))clearLagRejoin();
        switch(cmd) {
            case "find","mine" -> {
                if(arg.isBlank()) { tell(mc,"Enter block IDs."); return; }
                MiningQuantity request;
                try{request=cmd.equals("mine")?MiningQuantity.parse(arg):MiningQuantity.unlimited(arg);}
                catch(IllegalArgumentException e){tell(mc,e.getMessage());return;}
                arg=request.target();
                Map<String,Block> resolved=new LinkedHashMap<>();
                for(String value:arg.split(",")) {
                    String id=SearchRules.normalize(value);
                    var key=BuiltInRegistries.BLOCK.keySet().stream().filter(k->k.toString().equals(id)).findFirst();
                    if(key.isEmpty()) { tell(mc,"Unknown block: "+id); return; }
                    Block block=BuiltInRegistries.BLOCK.getValue(key.get());
                    if(block==null||block.defaultBlockState().isAir()) { tell(mc,"Choose a non-air block."); return; }
                    resolved.put(id,block);
                }
                Set<Item> outputs=new HashSet<>();
                for(var entry:resolved.entrySet()){Item item=dropFor(entry.getKey(),entry.getValue());if(item!=Items.AIR)outputs.add(item);}
                boolean mining=cmd.equals("mine");
                if(mining&&outputs.isEmpty()){tell(mc,"No supported collectible output for this block.");return;}
                if(mining&&request.unit()!=MiningQuantity.Unit.ITEM&&outputs.size()!=1){tell(mc,"Stack and shulker jobs require one output item.");return;}
                Item output=outputs.size()==1?outputs.iterator().next():Items.AIR;
                int requested;
                try{requested=request.items(output.getDefaultInstance().getMaxStackSize());}catch(IllegalArgumentException e){tell(mc,e.getMessage());return;}
                boolean pack=mining&&request.unit()==MiningQuantity.Unit.SHULKER;
                if(pack&&InventoryJob.isBox(output.getDefaultInstance())){tell(mc,"Shulkers cannot be placed inside other shulkers.");return;}
                stop(mc); targets.putAll(resolved); wanted.addAll(resolved.values());drops.addAll(outputs);
                quantity=request;targetText=arg;limit=requested;mine=mining;baseline=looseCount(mc);running=true;world=mc.level;
                bulkMining=mine&&resolved.keySet().stream().allMatch(k->k.startsWith("minecraft:")&&BULK.contains(k.substring(10)));
                boolean reserve=mine&&config.reserveBulk&&outputs.size()==1&&resolved.keySet().stream().allMatch(k->k.startsWith("minecraft:")&&BULK.contains(k.substring(10)))&&(limit==0||limit>=64);
                if(mining&&outputs.size()==1&&!InventoryJob.isBox(output.getDefaultInstance()))
                    packing=new ShulkerPacking(output,baseline,pack?request.amount():0,limit);
                if(!pack&&mine&&mc.hasSingleplayerServer()&&reserve)inventoryJob=new InventoryJob(output,baseline,0,true,limit);
                begin(mc);
                tell(mc,(mine?"Mining search ":"Searching ")+targets.keySet());
            }
            case "goto" -> {
                String[] xyz=arg.split("\\s+");
                if(xyz.length!=3){tell(mc,"Use #goto x y z");return;}
                try { BlockPos dest=new BlockPos(Integer.parseInt(xyz[0]),Integer.parseInt(xyz[1]),Integer.parseInt(xyz[2]));
                    if(Math.abs((long)dest.getX())>29999984||Math.abs((long)dest.getZ())>29999984
                            ||dest.getY()<=mc.level.getMinY()||dest.getY()+2L>=mc.level.getMinY()+mc.level.getHeight()
                            ||!mc.level.getWorldBorder().isWithinBounds(dest)){
                        tell(mc,"Destination is outside the world bounds.");return;
                    }
                    stop(mc); destination=dest; navigating=true;running=true;world=mc.level;resetRoute();
                    tell(mc,"Navigating to "+dest.toShortString());
                } catch(NumberFormatException e){tell(mc,"Invalid coordinates.");}
            }
            case "pause" -> pause(mc,"Paused.");
            case "resume" -> {
                if(running){tell(mc,"Already running.");return;}
                if(packing!=null&&packing.active()){tell(mc,"Check and retrieve the placed shulker, then start a new mining job.");return;}
                if(targets.isEmpty()&&!navigating){tell(mc,"No paused job.");return;}
                if(restoration.total()>=RestorationRecovery.LIMIT)restoration.reviewed();
                resetAiTask();running=true;recovering=false;previousHealth=-1;
                if(navigating)resetRoute();else begin(mc);
                tell(mc,"Resumed.");
            }
            case "shulker","shulkers" -> {
                tell(mc,ShulkerPacking.inventoryReport(mc));
                if(packing!=null&&packing.required())tell(mc,packing.active()?packing.detail():packing.report(mc));
            }
            case "status" -> tell(mc,status()+" | Pearls "+pearls.status(mc,config.pearls)
                +(packing==null?"":" | Stored "+packing.stored())+" | Restored "+restoration.total()+"/4 | Rejoins "+rejoinAttempts+"/"+REJOIN_LIMIT);
            case "rtp" -> { if(!arg.equals("on")&&!arg.equals("off")) { tell(mc,"Use #rtp on/off"); return; } autoRtp=arg.equals("on"); config.rtp=autoRtp;config.save(); tell(mc,"RTP "+autoRtp+" (local server plugin required)"); }
            case "healcmd" -> { healCommand=arg.equals("off")?"":arg.replaceFirst("^/",""); config.heal=healCommand;config.save(); tell(mc,"Recovery command configured."); }
        }
    }
    private void begin(Minecraft mc) {
        release(mc);resetBreakDelay();resetRoute();pickupUntil=0;pickupGoal=null;explorationGoal=null;patch.clear();skipped.clear();blocksSincePickup=0;pickupEntityPos=null;
        radius=bulkMining?Math.max(64,config.radius):config.radius;scanBudget=bulkMining?Math.max(8192,config.budget):config.budget; origin=mc.player.blockPosition(); nearest=miningTarget=null; best=Long.MAX_VALUE;
        minY=mc.level.getMinY(); maxY=minY+mc.level.getHeight()-1;
        scanCells.clear();scanCell=null;scanDone=0;
        int loX=origin.getX()-radius,hiX=origin.getX()+radius,loZ=origin.getZ()-radius,hiZ=origin.getZ()+radius;
        for(int cx=Math.floorDiv(loX,16);cx<=Math.floorDiv(hiX,16);cx++){
            int x0=Math.max(loX,cx*16),x1=Math.min(hiX,cx*16+15);
            for(int cz=Math.floorDiv(loZ,16);cz<=Math.floorDiv(hiZ,16);cz++){
                int z0=Math.max(loZ,cz*16),z1=Math.min(hiZ,cz*16+15);
                for(int cy=Math.floorDiv(minY,16);cy<=Math.floorDiv(maxY,16);cy++){
                    int y0=Math.max(minY,cy*16),y1=Math.min(maxY,cy*16+15);
                    scanCells.add(new ScanCell(x0,x1,y0,y1,z0,z1,cellDistance(origin,x0,x1,y0,y1,z0,z1)));
                }
            }
        }
        surfaceY=null;surfaceCenter=null;lastSandBreak=null;sweepStep=null;blockedWalkNodes.clear();scanTotal=scanCells.size();patchStartSections=0;patchReady=false;message=bulkMining?"Mapping mining area...":"Searching nearby blocks...";
    }
    private void tick(Minecraft mc) {
        ticks++;
        if(pollLagRejoin(mc))return;
        while(menuKey.consumeClick()) { if(mc.gui.screen()==null){if(breaking)observeActiveBreak(mc);if(packing!=null&&packing.active()){pause(mc,"Packing interrupted; check the box before restarting.");}release(mc);mc.gui.setScreen(new ClientMenu(this));} }
        if(mc.level==null||mc.player==null||!allowed(mc)) { stop(mc); world=null; autoRtp=config.rtp; healCommand=config.heal; return; }
        if(world!=mc.level) { recentBreaks.clear();pearls.cancel();restoration.clearAreas();if(packing!=null&&packing.active()){packing.cancel(mc);world=mc.level;pause(mc,"World changed during shulker packing; check the placed box.");return;} resetAiTask();maintenance.cancel(mc);lastToolSlot=-1;lastToolItem=null;resetBreakDelay();world=mc.level; previousHealth=-1; if(running){if(navigating)resetRoute();else begin(mc);} }
        if(!running||(!navigating&&targets.isEmpty())) {PickupGuard.clear();return;}
        if(packing!=null&&packing.active()){
            PickupGuard.clear();
            float hp=mc.player.getHealth();
            if(hp<=0||mc.player.isInLava()||(previousHealth>=0&&hp<previousHealth)){
                pause(mc,"Interrupted shulker packing; check the placed box and inventory.");return;
            }
            previousHealth=hp;
            if(!packing.tick(mc,ticks)){pause(mc,packing.error());return;}
            if(packing.active())message=packing.detail();
            else{
                collected=packing.progress(mc);
                begin(mc);
                if(config.collect&&(limit==0||collected<limit)&&hasDropCapacity(mc))startPickup(mc);
                tell(mc,"Shulker retrieved. Stored "+packing.stored()+" items this job.");
            }
            return;
        }
        if(mc.gui.screen()!=null) {
            PickupGuard.clear();
            if(breaking)observeActiveBreak(mc);
            release(mc);return;
        }
        if(mine&&!maintenance.active()&&mc.hasSingleplayerServer()&&config.targetOnly)PickupGuard.set(mc.player.getUUID(),drops);else PickupGuard.clear();
        float health=mc.player.getHealth();
        float lost=previousHealth<0?0:Math.max(0,previousHealth-health);
        previousHealth=health;
        if(health<=0) { stop(mc); tell(mc,"Stopped after death."); return; }
        boolean danger=mc.player.isInLava()||health<8;
        if(pearls.flying()&&!danger){
            release(mc);
            switch(pearls.observe(mc,ticks,lost)){
                case WAIT -> {return;}
                case TIMEOUT -> {pause(mc,"Pearl landing unconfirmed. Check position before #resume.");return;}
                case UNEXPECTED -> {pause(mc,"Unexpected pearl landing. Check position before #resume.");return;}
                case DANGER -> danger=true;
                case LANDED -> {
                    if(!stand(mc,mc.player.blockPosition())){pause(mc,"Unstable pearl landing. Check position before #resume.");return;}
                    resetRoute();blockedWalkNodes.clear();pickupGoal=null;pickupEntityPos=null;
                    pickupProgressAt=ticks;
                    message="Landed. Updating route.";
                    return;
                }
            }
        }else if(lost>0)danger=true;
        if(danger&&!recovering) {
            pearls.cancel();maintenance.cancel(mc);release(mc);resetBreakDelay();resetRoute();
            pickupUntil=0;pickupGoal=null;recovering=true;recoveryStarted=ticks;
            tell(mc,"Danger detected. Recovering.");
        }
        if(recovering) {
            if(ticks-recoveryStarted>1200){pause(mc,"Recovery timed out. Heal before #resume.");return;}
            if(config.eat&&!mc.player.isInLava()&&eat(mc))return;
            if(eating){mc.options.keyUse.setDown(false);eating=false;}
            if(!danger&&health>=mc.player.getMaxHealth()-1) { recovering=false; if(navigating)resetRoute();else begin(mc); }
            else if(autoRtp&&!targets.isEmpty()&&ticks>=nextAction) {
                teleport(mc);
                if(running&&!healCommand.isBlank()&&mc.player.connection!=null) mc.player.connection.sendCommand(healCommand);
            }
            return;
        }
        if(maintenance.active()){
            PickupGuard.clear();
            if(!config.repair){returnForTool(mc,"Automatic repair disabled.");return;}
            var result=maintenance.tick(mc,config,ticks);
            if(result==ToolMaintenance.State.DONE){tell(mc,"Tool repaired. Resuming task.");if(navigating)resetRoute();else begin(mc);}
            else if(result==ToolMaintenance.State.FAILED){returnForTool(mc,maintenance.reason());}
            else if(!maintenance.reason().equals(message))tell(mc,maintenance.reason());
            return;
        }
        planMining(mc);
        if(observedBreak!=null&&waitingForBreak(mc))return;
        if(observeActiveBreak(mc)){if(!running||observedBreak==null||waitingForBreak(mc))return;}
        if(mine&&!navigating){
            if(!breaking&&observedBreak==null){
                var returned=recentBreaks.poll(ticks,(p,b)->mc.level.hasChunkAt(p)&&!avoidsRestoredArea(p)
                    &&mc.level.getBlockState(p).getBlock()==b);
                if(returned!=null){recoverRestoredTarget(mc,returned);return;}
            }
            if(updateInventory(mc))return;
            if(limit>0&&collected>=limit){finish(mc);return;}
        }
        if((mine||navigating)&&lastToolSlot>=0){
            var tool=mc.player.getInventory().getItem(lastToolSlot);
            if(tool.getItem()==lastToolItem&&ToolMaintenance.low(tool,config.durability)){
                startToolMaintenance(mc,lastToolSlot);return;
            }
        }
        if(ticks<nextAction) return;
        if(config.eat&&mc.player.getFoodData().getFoodLevel()<16&&eat(mc))return;
        if(eating){mc.options.keyUse.setDown(false);eating=false;}
        if(navigating){if(mc.player.blockPosition().equals(destination)){stop(mc);tell(mc,"Arrived.");}else followRoute(mc,destination,false);return;}
        if(config.inventory&&mine&&!hasDropCapacity(mc)){
            pause(mc,packing!=null&&(packing.required()||config.autoStore)?packing.blocked(mc):
                "Inventory full. Free a slot or enable Auto-pack for a single target.");return;
        }
        if(pickupUntil>0){collectDrops(mc);return;}
        if(explorationGoal!=null){
            if(mc.player.blockPosition().equals(explorationGoal)){visitedFrontiers.add(explorationGoal);begin(mc);}
            else followRoute(mc,explorationGoal,false);
            return;
        }
        if(miningTarget!=null) { mineTick(mc); return; }
        if(origin==null) begin(mc);
        if(bulkMining&&patchReady&&!patch.isEmpty()&&choosePatchTarget(mc))return;
        if(bulkMining&&patch.isEmpty())patchReady=false;
        scanTick(mc);
    }
    private void scanTick(Minecraft mc){
        int budget=scanBudget;
        while(budget>0){
            if(scanCell==null){
                if(scanCells.isEmpty()||(!bulkMining&&nearest!=null&&scanCells.peek().distance()>best)){
                    finishScan(mc);return;
                }
                scanCell=scanCells.poll();
                cellX=scanCell.x0();cellY=scanCell.y0();cellZ=scanCell.z0();
                cursor.set(cellX,cellY,cellZ);
                if(!mc.level.hasChunkAt(cursor)){scanCell=null;scanDone++;budget--;continue;}
            }
            cursor.set(cellX,cellY,cellZ);budget--;
            var state=mc.level.getBlockState(cursor);
            if(wanted.contains(state.getBlock())&&(!mine||!avoidsRestoredArea(cursor)&&state.getDestroySpeed(mc.level,cursor)>=0)){
                long dx=cellX-origin.getX(),dy=cellY-origin.getY(),dz=cellZ-origin.getZ(),dist=dx*dx+dy*dy+dz*dz;
                if(dist<best){best=dist;nearest=cursor.immutable();}
                if(bulkMining){BlockPos pos=cursor.immutable();if(!skipped.contains(pos)&&patch.size()<PATCH_MAX&&(!surfaceMining()||exposedSand(mc,pos)))patch.add(pos);}
                else if(dist<=9&&reachable(mc,mc.player.blockPosition(),cursor)){nearest=cursor.immutable();finishScan(mc);return;}
            }
            if(++cellY>scanCell.y1()){
                cellY=scanCell.y0();
                if(++cellZ>scanCell.z1()){cellZ=scanCell.z0();cellX++;}
            }
            if(cellX>scanCell.x1()){scanCell=null;scanDone++;}
            if(bulkMining&&((patch.size()>=PATCH_MIN&&scanDone-patchStartSections>=(surfaceMining()?16:4))||(!patch.isEmpty()&&scanDone-patchStartSections>=(surfaceMining()?32:12))||patch.size()>=PATCH_MAX)){
                patchStartSections=scanDone;patchReady=true;
                if(choosePatchTarget(mc))return;
                patchReady=false;
            }
        }
        message=(bulkMining?"Mapping ":"Searching ")+scanDone+"/"+scanTotal+" sections"+(bulkMining?" | "+patch.size()+" cached":nearest!=null?" | match found":"");
    }
    private void finishScan(Minecraft mc){
        if(bulkMining){
            if(choosePatchTarget(mc))return;
            nearest=null;
            if(blocksSincePickup>0&&config.collect){startPickup(mc);return;}
        }
        scanCells.clear();scanCell=null;
        if(nearest!=null){
            tell(mc,"Found "+nearest.getX()+", "+nearest.getY()+", "+nearest.getZ());
            if(mine){miningTarget=nearest;targetAttempted=false;approachTicks=miningTicks=0;}
            else running=false;
        }else if(restoration.streak()>0){pause(mc,"No other suitable loaded mining area. Move to another area or check server conditions before resuming.");}
        else if(autoRtp&&attempts<10){tell(mc,"No matches; requesting RTP.");teleport(mc);}
        else if(config.explore&&mine)startExploration(mc);
        else pause(mc,"No matches in loaded search area.");
    }
    private boolean validPatch(Minecraft mc,BlockPos pos){
        if(!mc.level.hasChunkAt(pos)||skipped.contains(pos)||avoidsRestoredArea(pos))return false;
        var state=mc.level.getBlockState(pos);
        return wanted.contains(state.getBlock())&&state.getDestroySpeed(mc.level,pos)>=0;
    }
    private boolean safePatchFace(Minecraft mc,BlockPos pos){
        // Do not remove the player's support or excavate below a falling sand/gravel column.
        BlockPos feet=mc.player.blockPosition();
        if(pos.getX()==feet.getX()&&pos.getZ()==feet.getZ()&&pos.getY()>=feet.getY()-1&&pos.getY()<=feet.getY()+1)return false;
        var above=mc.level.getBlockState(pos.above());
        String name=blockName(above);
        return !name.equals("sand")&&!name.equals("red_sand")&&!name.equals("gravel");
    }
    private boolean choosePatchTarget(Minecraft mc){
        patch.removeIf(p->!validPatch(mc,p));
        BlockPos feet=mc.player.blockPosition();
        var eyes=mc.player.getEyePosition();
        boolean surface=surfaceMining();
        List<BlockPos> candidates=patch.stream().filter(p->surface?surfaceFace(mc,p):safePatchFace(mc,p)).toList();
        if(surface&&(surfaceCenter==null||candidates.stream().noneMatch(this::inSandArea))){
            surfaceCenter=bestSandArea(mc,candidates);surfaceY=surfaceCenter==null?null:surfaceCenter.getY();
        }
        List<BlockPos> ordered=candidates.stream().filter(p->!surface||inSandArea(p))
            .sorted(Comparator.comparingDouble((BlockPos p)->eyes.distanceToSqr(Vec3.atCenterOf(p))))
            .limit(96).toList();
        BlockPos chosen=null;
        boolean preferTop=!surface&&aiStrategy()==AiPlanner.Strategy.TOP_FIRST;
        double bestFace=Double.MAX_VALUE;
        for(BlockPos p:ordered){
            Vec3 center=Vec3.atCenterOf(p);
            if(eyes.distanceTo(center)>4)break;
            var hit=mc.level.clip(new ClipContext(eyes,center,ClipContext.Block.OUTLINE,ClipContext.Fluid.NONE,mc.player));
            if(hit.getType()!=HitResult.Type.BLOCK||!hit.getBlockPos().equals(p))continue;
            if(surfaceSweepActive()){
                Vec3 delta=center.subtract(eyes);
                float yaw=(float)Math.toDegrees(Math.atan2(-delta.x,delta.z));
                float pitch=(float)-Math.toDegrees(Math.atan2(delta.y,Math.hypot(delta.x,delta.z)));
                double turn=Math.abs(angleDelta(yaw,mc.player.getYRot()))+.65*Math.abs(pitch-mc.player.getXRot());
                double score=turn*.055+eyes.distanceToSqr(center)*.35;
                if(lastSandBreak!=null)score+=.8*p.distManhattan(lastSandBreak);
                if(mc.hitResult instanceof BlockHitResult h&&h.getType()==HitResult.Type.BLOCK&&h.getBlockPos().equals(p))score-=3;
                if(score<bestFace){bestFace=score;chosen=p;}
            }else{
                if(chosen==null||p.getY()>chosen.getY())chosen=p;
                if(!preferTop)break;
            }
        }
        if(chosen==null&&!ordered.isEmpty())chosen=ordered.getFirst();
        if(chosen!=null&&surface)surfaceY=chosen.getY();
        if(chosen==null)return false;
        patchReady=true;miningTarget=chosen;targetAttempted=false;miningTicks=approachTicks=0;
        resetRoute();message=(surface?"Mining sand layer | ":"Mining patch | ")+patch.size()+" blocks mapped";
        return true;
    }
    private void refreshPatch(Minecraft mc,BlockPos center){
        // Small incremental update catches falling sand without restarting the large-area scan.
        for(int dx=-3;dx<=3;dx++)for(int dz=-3;dz<=3;dz++)for(int dy=-3;dy<=5;dy++){
            BlockPos p=center.offset(dx,dy,dz);
            if(patch.size()<PATCH_MAX&&validPatch(mc,p)&&(!surfaceMining()||exposedSand(mc,p)))patch.add(p);
        }
    }
    private void startPickup(Minecraft mc){
        release(mc);resetRoute();pickupUntil=ticks+600;pickupInitialTick=ticks;resetPickupSweep();pickupGoal=null;pickupEntityPos=null;blocksSincePickup=0;
        message="Collecting scattered drops...";
    }
    private void afterPickup(Minecraft mc){
        release(mc);resetRoute();pickupUntil=0;pickupGoal=null;pickupEntityPos=null;
        if(!bulkMining)begin(mc);
        else if(!choosePatchTarget(mc)&&scanCells.isEmpty()&&scanCell==null)finishScan(mc);
    }
    private void skipPatchTarget(Minecraft mc,String why){
        if(miningTarget!=null){skipped.add(miningTarget);patch.remove(miningTarget);}
        release(mc);miningTarget=null;resetRoute();message=why;
    }
    private static float angleDelta(float target,float current){
        return (float)(Math.floorMod((long)Math.round((target-current)*1000)+180000,360000)/1000.0-180);
    }
    private boolean turnToward(Minecraft mc,Vec3 point){
        Vec3 delta=point.subtract(mc.player.getEyePosition());
        float yaw=(float)Math.toDegrees(Math.atan2(-delta.x,delta.z));
        float pitch=(float)-Math.toDegrees(Math.atan2(delta.y,Math.hypot(delta.x,delta.z)));
        float dy=angleDelta(yaw,mc.player.getYRot()),dp=pitch-mc.player.getXRot();
        mc.player.setYRot(mc.player.getYRot()+Math.clamp(dy,-35f,35f));
        mc.player.setXRot(mc.player.getXRot()+Math.clamp(dp,-25f,25f));
        return Math.abs(dy)<=35&&Math.abs(dp)<=25;
    }
    private boolean reachedNode(Minecraft mc,BlockPos p){
        double x=mc.player.getX()-(p.getX()+.5),z=mc.player.getZ()-(p.getZ()+.5);
        return mc.player.blockPosition().equals(p)&&x*x+z*z<=.20&&mc.player.onGround();
    }
    private boolean canWalkNode(BlockPos p){return blockedWalkNodes.getOrDefault(p,0)<=ticks;}
    private List<BlockPos> walkNeighbors(Minecraft mc,BlockPos p){
        List<BlockPos> next=new ArrayList<>();
        for(Direction d:Direction.Plane.HORIZONTAL){
            BlockPos n=p.relative(d);
            if(stand(mc,n)&&canWalkNode(n))next.add(n);
            if(config.jump&&clear(mc,p.above(2))&&stand(mc,n.above())&&canWalkNode(n.above()))next.add(n.above());
            if(clear(mc,n.above())&&stand(mc,n.below())&&canWalkNode(n.below()))next.add(n.below());
        }
        return next;
    }
    private boolean walkToNode(Minecraft mc,BlockPos step){
        double dx=mc.player.getX()-(step.getX()+.5),dz=mc.player.getZ()-(step.getZ()+.5);
        double distance=dx*dx+dz*dz+Math.abs(mc.player.getY()-step.getY())*.5;
        if(!step.equals(walkNode)){walkNode=step;walkBest=distance;walkProgressTick=ticks;}
        if(distance<walkBest-.025){walkBest=distance;walkProgressTick=ticks;}
        if(ticks-walkProgressTick>45){
            blockedWalkNodes.put(step,ticks+200);stopMovement(mc);walkNode=null;route.clear();return false;
        }
        if(!mc.player.onGround()&&dx*dx+dz*dz<.09){stopMovement(mc);return true;}
        boolean facing=turnToward(mc,new Vec3(step.getX()+.5,mc.player.getEyePosition().y,step.getZ()+.5));
        if(!facing){stopMovement(mc);return true;}
        setWalkKeys(mc,true,false,false,false);
        jumping=config.jump&&step.getY()>mc.player.blockPosition().getY()&&mc.player.onGround();
        mc.options.keyJump.setDown(jumping);
        sprinting=config.sprint&&!surfaceMining()&&pickupUntil==0&&step.getY()==mc.player.blockPosition().getY()&&!config.tunnel&&!config.bridge;
        mc.options.keySprint.setDown(sprinting);
        return true;
    }
    private void aim(Minecraft mc,Vec3 point) {
        Vec3 delta=point.subtract(mc.player.getEyePosition());
        mc.player.setYRot((float)Math.toDegrees(Math.atan2(-delta.x,delta.z)));
        mc.player.setXRot((float)-Math.toDegrees(Math.atan2(delta.y,Math.hypot(delta.x,delta.z))));
    }
    private void completeMiningTarget(Minecraft mc,BlockPos pos,boolean broke){
        if(broke){mined++;blocksSincePickup++;if(surfaceSweepActive())lastSandBreak=pos;}
        targetAttempted=false;
        if(surfaceSweepActive()){
            releaseAttack(mc);breaking=false;activeBreak=null;breakingBlock=null;activeTarget=false;
        }else release(mc);
        miningTarget=null;resetRoute();
        if(bulkMining){
            patch.remove(pos);refreshPatch(mc,pos);
            if(config.collect&&(blocksSincePickup>=(aiStrategy()==AiPlanner.Strategy.COLLECT_SOON?4:surfaceSweepActive()?SAND_PICKUP_BATCH:PICKUP_BATCH)||(limit>0&&limit-collected<=blocksSincePickup)||patch.isEmpty())){startPickup(mc);return;}
            if(!choosePatchTarget(mc)){
                stopMovement(mc);sweepStep=null;
                if(scanCells.isEmpty()&&scanCell==null){if(config.collect&&blocksSincePickup>0)startPickup(mc);else finishScan(mc);}
            }
            return;
        }
        if(config.collect&&broke){startPickup(mc);return;}begin(mc);
    }
    private void mineTick(Minecraft mc) {
        BlockPos pos=miningTarget;
        if(avoidsRestoredArea(pos)){begin(mc);return;}
        if(mc.gameMode==null||!mc.level.hasChunkAt(pos)) { if(bulkMining)skipPatchTarget(mc,"Target unloaded; trying next.");else pause(mc,"Target unloaded."); return; }
        if(!wanted.contains(mc.level.getBlockState(pos).getBlock())) {
            if(!observeActiveBreak(mc))completeMiningTarget(mc,pos,false);
            return;
        }
        if(mc.level.getBlockState(pos).getDestroySpeed(mc.level,pos)<0) { if(bulkMining)skipPatchTarget(mc,"Unmineable block; trying next.");else pause(mc,"Target cannot be mined."); return; }
        if(bulkMining&&!(surfaceMining()?surfaceFace(mc,pos):safePatchFace(mc,pos))){skipPatchTarget(mc,"Unsafe mining face; trying next.");return;}
        Vec3 center=Vec3.atCenterOf(pos), eyes=mc.player.getEyePosition();
        BlockHitResult hit=mc.level.clip(new ClipContext(eyes,center,ClipContext.Block.OUTLINE,ClipContext.Fluid.NONE,mc.player));
        if(eyes.distanceTo(center)<=4.0&&hit.getType()==HitResult.Type.BLOCK&&hit.getBlockPos().equals(pos)) {
            if(!surfaceSweepActive())stopMovement(mc);
            if(obstruction!=null){releaseAttack(mc);breaking=false;obstruction=null;obstructionTicks=0;}
            if(!breaking&&!selectTool(mc,pos)){if(running&&!maintenance.active())pause(mc,"No suitable tool.");return;}
            if(!turnToward(mc,center)){releaseAttack(mc);stopMovement(mc);return;}
            Direction side=hit.getDirection();
            if(!breaking) {
                targetAttempted=true;
                if(!startBreak(mc,pos,side,true))return;
            }
            else continueBreak(mc,pos,side);
            if(observedBreak!=null||!running)return;
            if(surfaceSweepActive()){if(attackOwned)sweepWalk(mc,pos);else stopMovement(mc);}
            if(++miningTicks>1200)pause(mc,"Mining timed out; check permissions and tool before resuming.");
            return;
        }
        if(breaking&&obstruction==null) { releaseAttack(mc); breaking=false; }
        sweepStep=null;stopMovement(mc);followRoute(mc,pos,true);
    }
    private void resetRoute(){route.clear();previousStep=null;walkNode=null;walkBest=Double.POSITIVE_INFINITY;stuckTicks=replans=0;obstruction=null;obstructionTicks=placementAttempts=nextPlacement=0;}
    private boolean clear(Minecraft mc,BlockPos p){
        return mc.level.hasChunkAt(p)&&mc.level.getBlockState(p).isAir()&&mc.level.getFluidState(p).isEmpty();
    }
    private String blockName(BlockState state){String id=BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();return id.startsWith("minecraft:")?id.substring(10):id;}
    private boolean inside(Minecraft mc,BlockPos p){return p.getY()>mc.level.getMinY()&&p.getY()+2<mc.level.getMinY()+mc.level.getHeight()&&mc.level.hasChunkAt(p);}
    private boolean dryNeighbors(Minecraft mc,BlockPos p){
        for(Direction d:Direction.values()){BlockPos n=p.relative(d);if(!mc.level.hasChunkAt(n)||!mc.level.getFluidState(n).isEmpty())return false;}
        return true;
    }
    private boolean floor(Minecraft mc,BlockPos p){
        if(!inside(mc,p))return false;
        var state=mc.level.getBlockState(p);
        return state.isCollisionShapeFullBlock(mc.level,p)&&mc.level.getFluidState(p).isEmpty()&&!Set.of("magma_block","cactus","campfire","soul_campfire","powder_snow").contains(blockName(state));
    }
    private boolean diggable(Minecraft mc,BlockPos p){
        if(!config.tunnel||!inside(mc,p)||!dryNeighbors(mc,p)||avoidsRestoredArea(p))return false;
        var state=mc.level.getBlockState(p);
        if(wanted.contains(state.getBlock())||!DIGGABLE.contains(blockName(state))||state.getDestroySpeed(mc.level,p)<0||!mc.level.getFluidState(p).isEmpty())return false;
        for(int i=1;i<=3;i++)if(Set.of("sand","red_sand","gravel","anvil","chipped_anvil","damaged_anvil","suspicious_sand","suspicious_gravel").contains(blockName(mc.level.getBlockState(p.above(i)))))return false;
        return toolSlot(mc,p)>=0;
    }
    private boolean passable(Minecraft mc,BlockPos p){return clear(mc,p)||diggable(mc,p);}
    private int bridgeSlot(Minecraft mc){
        var inv=mc.player.getInventory();
        for(int i=0;i<9;i++){var item=inv.getItem(i);if(!item.isEmpty()&&item.getItem() instanceof BlockItem block&&BRIDGE_BLOCKS.contains(blockName(block.getBlock().defaultBlockState())))return i;}
        return -1;
    }
    private boolean bridgeable(Minecraft mc,BlockPos p){return config.bridge&&inside(mc,p)&&clear(mc,p)&&dryNeighbors(mc,p)&&bridgeSlot(mc)>=0;}
    private boolean stand(Minecraft mc,BlockPos p){return inside(mc,p)&&clear(mc,p)&&clear(mc,p.above())&&floor(mc,p.below());}
    private boolean plannedStand(Minecraft mc,BlockPos p){return inside(mc,p)&&passable(mc,p)&&passable(mc,p.above())&&(floor(mc,p.below())||bridgeable(mc,p.below()));}
    private boolean reachable(Minecraft mc,BlockPos feet,BlockPos goal){
        Vec3 eye=Vec3.atBottomCenterOf(feet).add(0,1.62,0), center=Vec3.atCenterOf(goal);
        if(eye.distanceTo(center)>3.8)return false;
        var hit=mc.level.clip(new ClipContext(eye,center,ClipContext.Block.OUTLINE,ClipContext.Fluid.NONE,mc.player));
        return hit.getType()==HitResult.Type.BLOCK&&hit.getBlockPos().equals(goal);
    }
    private boolean miningGoal(Minecraft mc,BlockPos p,BlockPos goal){
        if(stand(mc,p)&&reachable(mc,p,goal))return true;
        int horizontal=Math.abs(p.getX()-goal.getX())+Math.abs(p.getZ()-goal.getZ());
        int vertical=goal.getY()-p.getY();
        return !surfaceMining()&&config.tunnel&&horizontal==1&&(vertical==0||vertical==1)&&plannedStand(mc,p);
    }
    private List<BlockPos> neighbors(Minecraft mc,BlockPos p){
        List<BlockPos> next=new ArrayList<>();
        for(Direction d:Direction.Plane.HORIZONTAL){
            BlockPos n=p.relative(d);
            if(plannedStand(mc,n))next.add(n);
            if(config.jump&&clear(mc,p.above(2))&&plannedStand(mc,n.above())&&floor(mc,n))next.add(n.above());
            // A stair-down edge requires overhead clearance in the new column; never break the floor under the player.
            if(plannedStand(mc,n.below())&&passable(mc,n.above())&&floor(mc,n.below(2)))next.add(n.below());
        }
        return next;
    }
    private int moveCost(Minecraft mc,BlockPos from,BlockPos to){
        int cost=10+4*Math.abs(from.getY()-to.getY());
        if(!clear(mc,to))cost+=45;
        if(!clear(mc,to.above()))cost+=45;
        if(to.getY()<from.getY()&&!clear(mc,to.above(2)))cost+=45;
        if(!floor(mc,to.below()))cost+=30;
        return cost;
    }
    private List<BlockPos> plan(Minecraft mc,BlockPos start,BlockPos goal,boolean mining){
        return RoutePlanner.searchWeighted(start,p->mining?miningGoal(mc,p,goal):p.equals(goal),
            p->10*Math.max(0,p.distManhattan(goal)-(mining?7:0)),
            p->surfaceMining()?walkNeighbors(mc,p):neighbors(mc,p).stream().filter(this::canWalkNode).toList(),(p,n)->moveCost(mc,p,n),config.nodes);
    }
    private void startExploration(Minecraft mc){
        if(explorationCount>=24){pause(mc,"Exploration limit reached (24 areas).");return;}
        BlockPos feet=mc.player.blockPosition();
        // Survey unvisited loaded frontiers; walking there loads new terrain, then a fresh scan starts.
        int distance=Math.max(12,Math.min(radius,32));
        for(int i=0;i<8;i++){
            int index=(explorationCount+i)%8;
            int dx=new int[]{1,1,0,-1,-1,-1,0,1}[index],dz=new int[]{0,1,1,1,0,-1,-1,-1}[index];
            for(int range=distance;range>=8;range-=8){
                BlockPos column=feet.offset(dx*range,0,dz*range);
                for(int height:new int[]{0,1,-1,2,-2,3,-3,4,-4}){
                    BlockPos candidate=column.offset(0,height,0);
                    if(!(surfaceMining()?stand(mc,candidate):plannedStand(mc,candidate))||visitedFrontiers.stream().anyMatch(p->p.distManhattan(candidate)<12))continue;
                    List<BlockPos> candidatePath=plan(mc,feet,candidate,false);
                    if(candidatePath.isEmpty())continue;
                    resetRoute();route.addAll(candidatePath);explorationGoal=candidate;explorationCount++;
                    visitedFrontiers.add(feet);tell(mc,"Exploring "+candidate.toShortString());return;
                }
            }
        }
        pause(mc,"No reachable unexplored frontier.");
    }
    private void setWalkKeys(Minecraft mc,boolean forward,boolean back,boolean left,boolean right){
        mc.options.keyUp.setDown(forward);mc.options.keyDown.setDown(back);
        mc.options.keyLeft.setDown(left);mc.options.keyRight.setDown(right);walking=forward||back||left||right;
    }
    private void sweepWalk(Minecraft mc,BlockPos target){
        if(!mc.player.onGround()){stopMovement(mc);return;}
        BlockPos feet=mc.player.blockPosition();
        if(sweepStep!=null&&reachedNode(mc,sweepStep))sweepStep=null;
        if(sweepStep==null||!stand(mc,sweepStep)||!canWalkNode(sweepStep)||sweepStep.below().equals(target)
                ||Math.abs(sweepStep.getX()-feet.getX())+Math.abs(sweepStep.getZ()-feet.getZ())>1||!reachable(mc,sweepStep,target)){
            sweepStep=null;
            double best=Vec3.atCenterOf(feet).distanceToSqr(Vec3.atCenterOf(target));
            for(BlockPos next:walkNeighbors(mc,feet)){
                if(next.getY()>feet.getY()||next.below().equals(target)||!reachable(mc,next,target))continue;
                double score=Vec3.atCenterOf(next).distanceToSqr(Vec3.atCenterOf(target));
                // Prefer the cleared step and nearby drops, without moving out of mining reach.
                if(lastSandBreak!=null&&next.equals(lastSandBreak))score-=2;
                if(score<best){sweepStep=next;best=score;}
            }
        }
        if(sweepStep==null){stopMovement(mc);return;}
        double dx=sweepStep.getX()+.5-mc.player.getX(),dz=sweepStep.getZ()+.5-mc.player.getZ();
        if(dx*dx+dz*dz<.16){stopMovement(mc);sweepStep=null;return;}
        double yaw=Math.toRadians(mc.player.getYRot());
        double forward=-Math.sin(yaw)*dx+Math.cos(yaw)*dz;
        double right=-Math.cos(yaw)*dx-Math.sin(yaw)*dz;
        double threshold=Math.hypot(dx,dz)*.38;
        // Use standard movement keys independently of the mining look direction.
        setWalkKeys(mc,forward>threshold,forward< -threshold,right< -threshold,right>threshold);
        if(jumping){mc.options.keyJump.setDown(false);jumping=false;}
        if(sprinting){mc.options.keySprint.setDown(false);sprinting=false;}
    }
    private void stopMovement(Minecraft mc){
        if(walking)setWalkKeys(mc,false,false,false,false);
        if(jumping){mc.options.keyJump.setDown(false);jumping=false;}
        if(sprinting){mc.options.keySprint.setDown(false);sprinting=false;}
    }
    private boolean clearObstruction(Minecraft mc,BlockPos p){
        if(clear(mc,p)){
            if(p.equals(activeBreak)&&observeActiveBreak(mc))return false;
            return true;
        }
        stopMovement(mc);
        if(!diggable(mc,p)){pause(mc,"Tunnel blocked by protected terrain, fluid or missing tool.");return false;}
        Vec3 center=Vec3.atCenterOf(p),eyes=mc.player.getEyePosition();
        var hit=mc.level.clip(new ClipContext(eyes,center,ClipContext.Block.OUTLINE,ClipContext.Fluid.NONE,mc.player));
        if(eyes.distanceTo(center)>4||hit.getType()!=HitResult.Type.BLOCK||!hit.getBlockPos().equals(p)){
            pause(mc,"Tunnel face is not reachable.");return false;
        }
        if(!p.equals(obstruction)||!breaking){
            releaseAttack(mc);
            if(!selectTool(mc,p)){if(running&&!maintenance.active())pause(mc,"No suitable tunnel tool.");return false;}
            obstruction=p;obstructionTicks=0;aim(mc,center);
            if(!startBreak(mc,p,hit.getDirection(),false))return false;
        }else{aim(mc,center);continueBreak(mc,p,hit.getDirection());}
        if(observedBreak!=null||!running)return false;
        if(++obstructionTicks>1200)pause(mc,"Tunnel mining timed out.");
        return false;
    }
    private boolean placeBridge(Minecraft mc,BlockPos feet,BlockPos step){
        stopMovement(mc);BlockPos target=step.below(),anchor=feet.below();
        if(!mc.player.onGround()||step.getY()!=feet.getY()||!floor(mc,anchor)||!bridgeable(mc,target)){pause(mc,"No safe bridge support.");return false;}
        Direction face=null;
        for(Direction d:Direction.Plane.HORIZONTAL)if(anchor.relative(d).equals(target)){face=d;break;}
        if(face==null){pause(mc,"Bridge requires an adjacent support block.");return false;}
        if(ticks<nextPlacement)return false;
        int slot=bridgeSlot(mc);
        if(slot<0||++placementAttempts>8){pause(mc,"Bridge placement failed or no building blocks.");return false;}
        Vec3 point=Vec3.atCenterOf(anchor).add(face.getStepX()*0.5,0,face.getStepZ()*0.5);
        if(mc.player.getEyePosition().distanceTo(point)>4){pause(mc,"Bridge anchor out of reach.");return false;}
        // Use ordinary block interaction; never move until the world confirms the new floor.
        mc.player.getInventory().setSelectedSlot(slot);aim(mc,point);
        mc.gameMode.useItemOn(mc.player,InteractionHand.MAIN_HAND,new BlockHitResult(point,face,anchor,false));
        nextPlacement=ticks+8;return false;
    }
    private boolean tryPearl(Minecraft mc,BlockPos goal){
        if(!config.pearls||breaking||observedBreak!=null||obstruction!=null||placementAttempts>0
                ||inventoryPending||eating||maintenance.active()||recovering)return false;
        var action=pearls.attempt(mc,goal,ticks,p->stand(mc,p)&&!avoidsRestoredArea(p)
            &&(miningTarget==null||!p.below().equals(miningTarget)));
        if(action==PearlTravel.Action.WALK)return false;
        release(mc);
        if(action==PearlTravel.Action.CHECK_INVENTORY){
            pause(mc,"Pearl slot changed. Check inventory before resuming.");return true;
        }
        if(action==PearlTravel.Action.THROWN){
            resetRoute();message="Pearl in flight";
        }else message="Stopping to throw a pearl";
        return true;
    }
    private void followRoute(Minecraft mc,BlockPos goal,boolean mining){
        if(mc.gameMode==null){pause(mc,"No game mode.");return;}
        BlockPos feet=mc.player.blockPosition();
        if(tryPearl(mc,goal))return;
        if(previousStep!=null&&previousStep.equals(feet))stuckTicks++;else{stuckTicks=0;previousStep=feet;}
        if(stuckTicks>100&&obstruction==null&&placementAttempts==0){release(mc);route.clear();stuckTicks=0;if(++replans>4){if(bulkMining&&mining)skipPatchTarget(mc,"Route blocked; trying next.");else if(bulkMining&&pickupUntil>0)afterPickup(mc);else pause(mc,"Route blocked after retries.");return;}}
        while(!route.isEmpty()&&reachedNode(mc,route.peekFirst()))route.removeFirst();
        if(!route.isEmpty()&&(!canWalkNode(route.peekFirst())||!(surfaceMining()?stand(mc,route.peekFirst()):plannedStand(mc,route.peekFirst())))){release(mc);route.clear();obstruction=null;}
        if(route.isEmpty()){
            route.addAll(plan(mc,feet,goal,mining));
            if(route.isEmpty()){if(bulkMining&&mining)skipPatchTarget(mc,"No route; trying next.");else if(bulkMining&&pickupUntil>0)afterPickup(mc);else pause(mc,"No safe loaded route; move closer or choose another target.");return;}
        }
        BlockPos step=route.peekFirst();
        if(Math.abs(step.getX()-feet.getX())+Math.abs(step.getZ()-feet.getZ())>1||Math.abs(step.getY()-feet.getY())>1){
            stopMovement(mc);route.clear();return;
        }
        if(surfaceMining()){walkToNode(mc,step);return;}
        if(step.getY()<feet.getY()&&!clearObstruction(mc,step.above(2)))return;
        if(!clearObstruction(mc,step.above())||!clearObstruction(mc,step))return;
        if(obstruction!=null){releaseAttack(mc);breaking=false;obstruction=null;obstructionTicks=0;stuckTicks=0;}
        if(!floor(mc,step.below())){placeBridge(mc,feet,step);return;}
        placementAttempts=0;
        if(!mc.player.onGround()&&step.getY()<feet.getY()-1){release(mc);return;}
        walkToNode(mc,step);
    }
    private int toolSlot(Minecraft mc,BlockPos pos){
        var inventory=mc.player.getInventory();var state=mc.level.getBlockState(pos);
        int chosen=-1;float best=-1;
        for(int i=0;i<9;i++){
            if(!config.tools&&i!=inventory.getSelectedSlot())continue;
            var stack=inventory.getItem(i);
            // Low tools are considered here but never used for a mining action until maintenance succeeds.
            if(state.requiresCorrectToolForDrops()&&!stack.isCorrectToolForDrops(state))continue;
            float speed=stack.getDestroySpeed(state);
            if(speed>best){best=speed;chosen=i;}
        }
        return chosen;
    }
    private boolean selectTool(Minecraft mc,BlockPos pos){
        int slot=toolSlot(mc,pos);if(slot<0)return false;
        var stack=mc.player.getInventory().getItem(slot);
        lastToolSlot=slot;lastToolItem=stack.getItem();
        if(ToolMaintenance.low(stack,config.durability)){startToolMaintenance(mc,slot);return false;}
        mc.player.getInventory().setSelectedSlot(slot);return true;
    }
    private void startToolMaintenance(Minecraft mc,int slot){
        release(mc);PickupGuard.clear();
        var tool=mc.player.getInventory().getItem(slot);
        if(!config.repair){returnForTool(mc,"Tool durability reserve reached.");return;}
        if(!ToolMaintenance.hasMending(tool)){returnForTool(mc,"Low durability; tool has no Mending.");return;}
        maintenance.start(mc,slot,ticks);tell(mc,"Repairing Mending tool with XP bottles.");
    }
    private void returnForTool(Minecraft mc,String reason){
        pause(mc,reason);String home=config.safeHome,cmd=config.homeCommand;
        lastToolSlot=-1;lastToolItem=null;
        if(!home.isBlank()&&!cmd.isBlank()&&mc.player!=null&&mc.player.connection!=null&&allowed(mc)){
            mc.player.connection.sendCommand(cmd.replace("{home}",home).replaceFirst("^/",""));
            tell(mc,reason+" Requested safe home: "+home+". Mining paused.");
        }else tell(mc,reason+" Mining paused; no safe home configured.");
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
    private Item dropFor(String id,Block block){
        return switch(id){
            case "minecraft:diamond_ore","minecraft:deepslate_diamond_ore"->Items.DIAMOND;
            case "minecraft:emerald_ore","minecraft:deepslate_emerald_ore"->Items.EMERALD;
            case "minecraft:iron_ore","minecraft:deepslate_iron_ore"->Items.RAW_IRON;
            case "minecraft:copper_ore","minecraft:deepslate_copper_ore"->Items.RAW_COPPER;
            case "minecraft:gold_ore","minecraft:deepslate_gold_ore"->Items.RAW_GOLD;
            case "minecraft:coal_ore","minecraft:deepslate_coal_ore"->Items.COAL;
            case "minecraft:lapis_ore","minecraft:deepslate_lapis_ore"->Items.LAPIS_LAZULI;
            case "minecraft:redstone_ore","minecraft:deepslate_redstone_ore"->Items.REDSTONE;
            case "minecraft:nether_quartz_ore"->Items.QUARTZ;
            case "minecraft:nether_gold_ore"->Items.GOLD_NUGGET;
            case "minecraft:stone"->Items.COBBLESTONE;
            case "minecraft:deepslate"->Items.COBBLED_DEEPSLATE;
            case "minecraft:grass_block"->Items.DIRT;
            default->block.asItem();
        };
    }
    private int looseCount(Minecraft mc){
        int count=0;var inv=mc.player.getInventory();
        for(int i=0;i<36;i++){var stack=inv.getItem(i);if(drops.contains(stack.getItem()))count+=stack.getCount();}
        return count;
    }
    private boolean hasDropCapacity(Minecraft mc){
        var inv=mc.player.getInventory();
        for(int i=0;i<36;i++){var stack=inv.getItem(i);if(stack.isEmpty()||(drops.contains(stack.getItem())&&stack.getCount()<stack.getMaxStackSize()))return true;}
        return false;
    }
    private boolean updateInventory(Minecraft mc){
        if(inventoryPending){stopMovement(mc);releaseAttack(mc);return true;}
        collected=packing==null?Math.max(0,looseCount(mc)-baseline):packing.progress(mc);
        boolean done=limit>0&&collected>=limit;
        if(packing!=null&&(packing.required()||config.autoStore)){
            boolean needsBox=packing.needsPacking(mc);
            if(packing.required()){
                var result=packing.checkBoxes(mc,ticks,needsBox||done);
                if(result!=BoxReservations.State.READY){
                    release(mc);PickupGuard.clear();
                    String detail=packing.reservationStatus();
                    if(result==BoxReservations.State.PAUSE)
                        pause(mc,detail+". Check #shulkers, then #resume.");
                    else if(!message.equals("Waiting for inventory. "+detail))tell(mc,"Waiting for inventory. "+detail);
                    return true;
                }
            }
            if(done)return false;
            if(needsBox&&packing.canPack(mc)){
                release(mc);resetBreakDelay();PickupGuard.clear();resetRoute();
                if(!packing.tick(mc,ticks)){pause(mc,packing.error());return true;}
                message=packing.detail();return true;
            }
            // Slot reservation must not scatter stacks while a box can accept them.
            if(inventoryJob!=null&&packing.canPack(mc))return false;
        }
        if(done||inventoryJob==null)return false;
        if(ticks%5!=0)return false;
        var server=mc.getSingleplayerServer();if(server==null){pause(mc,"Integrated inventory service unavailable.");return true;}
        var id=mc.player.getUUID();var job=inventoryJob;int epoch=jobEpoch;inventoryPending=true;
        server.execute(()->{
            var player=server.getPlayerList().getPlayer(id);
            InventoryJob.Result result;
            try{result=player==null?new InventoryJob.Result(0,false,"Player unavailable"):job.update(player);}
            catch(Exception e){result=new InventoryJob.Result(0,false,"Inventory service: "+e.getClass().getSimpleName());}
            var answer=result;
            mc.execute(()->{if(epoch!=jobEpoch)return;inventoryPending=false;if(!answer.error().isEmpty())pause(mc,answer.error());});
        });
        return false;
    }
    private void finish(Minecraft mc){
        int done=collected;String home=config.safeHome,command=config.homeCommand;
        stop(mc);tell(mc,"Completed: "+done+" collected items.");
        if(!home.isBlank()&&!command.isBlank()&&mc.player.connection!=null&&allowed(mc)){
            String resolved=command.contains("{home}")?command.replace("{home}",home):command;
            mc.player.connection.sendCommand(resolved.replaceFirst("^/",""));
            tell(mc,"Requested safe home: "+home+" (server command must exist).");
        }
    }
    private List<BlockPos> pickupRoute(Minecraft mc,BlockPos start,BlockPos goal){
        return RoutePlanner.searchWeighted(start,p->p.equals(goal),p->10*p.distManhattan(goal),
            p->walkNeighbors(mc,p),(p,n)->10+4*Math.abs(p.getY()-n.getY()),Math.min(config.nodes,3000));
    }
    private void collectDrops(Minecraft mc){
        if(ticks>=pickupUntil){stopMovement(mc);tell(mc,"Drop sweep timed out; continuing with reachable items.");afterPickup(mc);return;}
        var player=mc.player;
        var items=mc.level.getEntitiesOfClass(ItemEntity.class,player.getBoundingBox().inflate(16),
            e->e.isAlive()&&drops.contains(e.getItem().getItem())&&!unreachableDrops.contains(e.getId()));
        items.sort(Comparator.comparingDouble(e->e.distanceToSqr(player)));
        if(items.isEmpty()){
            stopMovement(mc);
            if(pickupQuietSince<0)pickupQuietSince=ticks;
            if(ticks-pickupQuietSince>=30){if(!unreachableDrops.isEmpty())tell(mc,"Some drops could not be safely reached.");afterPickup(mc);}
            return;
        }
        pickupQuietSince=-1;
        // Follow one drop until pickup, despawn or a bounded stall. Nearest can change every tick.
        var entity=items.stream().filter(e->e.getId()==pickupEntityId).findFirst().orElse(items.getFirst());
        BlockPos goal=entity.blockPosition(),feet=player.blockPosition();
        double distance=entity.distanceToSqr(player);
        if(pickupEntityId!=entity.getId()){
            pickupEntityId=entity.getId();pickupGoal=null;pickupEntityPos=null;resetRoute();
            pickupBestDistance=distance;pickupProgressAt=ticks;
        }
        if(distance<pickupBestDistance-.05){pickupBestDistance=distance;pickupProgressAt=ticks;}
        if(ticks-pickupProgressAt>100){unreachableDrops.add(entity.getId());pickupEntityId=-1;stopMovement(mc);return;}
        if(tryPearl(mc,goal))return;
        // Walk to the actual item position, not merely the neighboring block.
        if(feet.equals(goal)||feet.equals(goal.below())&&distance<2.0){
            if(distance<.16){stopMovement(mc);return;}
            if(!stand(mc,feet)){stopMovement(mc);return;}
            Vec3 point=new Vec3(entity.getX(),player.getEyePosition().y,entity.getZ());
            if(turnToward(mc,point)){setWalkKeys(mc,true,false,false,false);}else stopMovement(mc);return;
        }
        if(!goal.equals(pickupEntityPos)||pickupGoal==null){
            List<BlockPos> path=List.of();BlockPos chosen=null;
            List<BlockPos> positions=new ArrayList<>(List.of(goal,goal.below(),goal.above()));
            for(Direction d:Direction.Plane.HORIZONTAL){BlockPos n=goal.relative(d);positions.add(n);positions.add(n.below());}
            for(BlockPos p:positions){
                if(!stand(mc,p))continue;
                if(p.equals(feet)){chosen=p;break;}
                var candidate=pickupRoute(mc,feet,p);
                if(!candidate.isEmpty()){path=candidate;chosen=p;break;}
            }
            if(chosen==null){unreachableDrops.add(entity.getId());pickupEntityId=-1;stopMovement(mc);return;}
            resetRoute();route.addAll(path);pickupGoal=chosen;pickupEntityPos=goal;
        }
        while(!route.isEmpty()&&reachedNode(mc,route.peekFirst()))route.removeFirst();
        if(route.isEmpty()){
            if(!feet.equals(pickupGoal)){pickupGoal=null;stopMovement(mc);return;}
            if(!feet.equals(goal)&&!stand(mc,goal)){
                // Already adjacent. Allow normal pickup without stepping over the edge.
                stopMovement(mc);
                if(distance>2.0||ticks-pickupProgressAt>=20){unreachableDrops.add(entity.getId());pickupEntityId=-1;}
                return;
            }
            if(distance<.16){stopMovement(mc);return;}
            if(turnToward(mc,new Vec3(entity.getX(),player.getEyePosition().y,entity.getZ()))){setWalkKeys(mc,true,false,false,false);}else stopMovement(mc);return;
        }
        BlockPos step=route.peekFirst();
        if(!stand(mc,step)||!canWalkNode(step)||Math.abs(step.getX()-feet.getX())+Math.abs(step.getZ()-feet.getZ())>1||Math.abs(step.getY()-feet.getY())>1){
            resetRoute();pickupGoal=null;stopMovement(mc);return;
        }
        if(!walkToNode(mc,step))pickupGoal=null;
    }
    String targetText(){return targetText;}
    String status(){return (running?(pearls.flying()?"Pearl in flight":packing!=null&&packing.active()?"Packing shulker":observedBreak!=null?"Waiting for server acknowledgement":maintenance.active()?"Repairing":recovering?"Recovering":navigating?"Navigating":miningTarget!=null?"Mining":pickupUntil>0?"Collecting":explorationGoal!=null?"Exploring":"Searching"):"Idle")+"  /  "+collected+(limit>0?"/"+limit:"")+" items";}
    String detail(){return message;}
    boolean isAllowed(){return allowed(Minecraft.getInstance());}
    void refreshSettings(){autoRtp=config.rtp;healCommand=config.heal;config.save();}
    private void teleport(Minecraft mc) {
        release(mc);
        if(++attempts>10||mc.player.connection==null) { pause(mc,"Retry limit or no connection."); recovering=false; return; }
        recentBreaks.clear();
        mc.player.connection.sendCommand(SearchRules.rtp(targets.keySet().iterator().next()));
        nextAction=ticks+COOLDOWN; origin=miningTarget=null;explorationGoal=null;patch.clear();skipped.clear();resetRoute();
    }
}

