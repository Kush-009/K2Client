package dev.k2.client;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;
import java.util.function.*;
final class ClientMenu extends Screen {
    private final K2Client client;
    private int tab=0,left,top,w,h,main;
    private EditBox input,quantity,homeCommand,apiKey;
    private String keyNotice="";
    private boolean keyConfigured;
    private int unit=0;
    private final String[] units={"item","stack","shulker"};
    private String draft,amount="",coordinates="",heal,home,homeCmd,shop;
    private int shownTab=-1;
    private final String[] tabs={"Miner","Navigation","Recovery","Settings","Storage","Tools","AI"};
    ClientMenu(K2Client client){super(Component.literal("K2Client"));this.client=client;draft=client.targetText();heal=client.config.heal;home=client.config.safeHome;homeCmd=client.config.homeCommand;shop=client.config.shopCommand;}
    @Override protected void init(){
        w=Math.min(420,width-12);h=Math.min(244,height-12);left=(width-w)/2;top=(height-h)/2;main=left+100;
        capture();shownTab=tab;
        input=null;quantity=null;homeCommand=null;apiKey=null;
        int panelW=w-112;
        for(int i=0;i<tabs.length;i++){final int n=i;button(left+8,top+35+i*24,82,(tab==i?"> ":"")+tabs[i],()->{capture();tab=n;rebuildWidgets();});}
        button(left+8,top+h-26,82,"Close",this::onClose);
        if(tab==0){
            input=box(main,top+47,panelW,draft,"Block IDs");
            quantity=box(main,top+82,panelW*2/3-3,amount,"Quantity");
            button(main+panelW*2/3,top+82,panelW/3,units[unit],()->{capture();unit=(unit+1)%units.length;rebuildWidgets();});
            button(main,top+108,panelW/2-3,"Find",()->run("find "+input.getValue()));
            button(main+panelW/2+3,top+108,panelW/2-3,"Mine",()->run("mine "+input.getValue()+(quantity.getValue().isBlank()?"":" "+quantity.getValue()+" "+units[unit])));
            button(main,top+134,panelW/3-3,"Pause",()->run("pause"));
            button(main+panelW/3,top+134,panelW/3-3,"Resume",()->run("resume"));
            button(main+2*panelW/3,top+134,panelW/3,"Stop",()->run("stop"));
            button(main,top+158,panelW,"Mining delay: "+client.config.mineDelay+" ticks",()->{capture();client.config.mineDelay=client.config.mineDelay>=60?10:Math.min(60,client.config.mineDelay+10);client.refreshSettings();rebuildWidgets();});
            toggle(main,top+178,panelW,"Sand sweep (vanilla)",()->client.config.surfaceSweep,v->client.config.surfaceSweep=v);
        }else if(tab==1){
            input=box(main,top+47,panelW,coordinates,"Coordinates: x y z");
            button(main,top+72,panelW,"Navigate",()->run("goto "+input.getValue()));
            toggle(main,top+98,panelW,"Jump",()->client.config.jump,v->client.config.jump=v);
            toggle(main,top+120,panelW/2-3,"Sprint",()->client.config.sprint,v->client.config.sprint=v);
            toggle(main+panelW/2+3,top+120,panelW/2-3,"Tunnel",()->client.config.tunnel,v->client.config.tunnel=v);
            toggle(main,top+142,panelW/2-3,"Bridge",()->client.config.bridge,v->client.config.bridge=v);
            toggle(main+panelW/2+3,top+142,panelW/2-3,"Explore",()->client.config.explore,v->client.config.explore=v);
            toggle(main,top+164,panelW,"Ender pearls (10+ blocks)",()->client.config.pearls,v->client.config.pearls=v);
        }else if(tab==2){
            toggle(main,top+42,panelW,"Auto RTP",()->client.config.rtp,v->client.config.rtp=v);
            toggle(main,top+66,panelW,"Auto eat",()->client.config.eat,v->client.config.eat=v);
            input=box(main,top+104,panelW,heal,"Recovery command");
            button(main,top+129,panelW,"Save recovery command",()->{client.config.heal=input.getValue().replaceFirst("^/","");client.refreshSettings();});
            toggle(main,top+155,panelW,"Rejoin on prolonged lag",()->client.config.rejoin,v->client.config.rejoin=v);
        }else if(tab==3){
            toggle(main,top+35,panelW,"Auto tool",()->client.config.tools,v->client.config.tools=v);
            toggle(main,top+58,panelW,"Inventory protection",()->client.config.inventory,v->client.config.inventory=v);
            toggle(main,top+81,panelW,"Route HUD",()->client.config.hud,v->client.config.hud=v);
            button(main,top+104,panelW,"Search radius: "+client.config.radius,()->{client.config.radius=client.config.radius>=64?16:client.config.radius+16;client.refreshSettings();rebuildWidgets();});
            button(main,top+127,panelW,"Scan budget: "+client.config.budget,()->{client.config.budget=client.config.budget>=8192?1024:client.config.budget*2;client.refreshSettings();rebuildWidgets();});
            button(main,top+150,panelW,"Durability reserve: "+client.config.durability,()->{client.config.durability=client.config.durability>=32?4:client.config.durability+4;client.refreshSettings();rebuildWidgets();});
        }else if(tab==4){
            input=box(main,top+45,panelW,home,"Safe home name or number");
            homeCommand=box(main,top+77,panelW,homeCmd,"Home command");
            button(main,top+99,panelW,"Save safe home",()->{String name=input.getValue().strip();if(name.isEmpty()||name.matches("[A-Za-z0-9_.-]{1,40}")){client.config.safeHome=name;client.config.homeCommand=homeCommand.getValue().replaceFirst("^/","");client.refreshSettings();}});
            toggle(main,top+121,panelW,"Collect dropped items",()->client.config.collect,v->client.config.collect=v);
            toggle(main,top+143,panelW/2-3,"Target only",()->client.config.targetOnly,v->client.config.targetOnly=v);
            toggle(main+panelW/2+3,top+143,panelW/2-3,"Bulk slots",()->client.config.reserveBulk,v->client.config.reserveBulk=v);
            toggle(main,top+165,panelW,"Auto-pack shulkers",()->client.config.autoStore,v->client.config.autoStore=v);
        }else if(tab==5){
            toggle(main,top+35,panelW,"Auto Mending",()->client.config.repair,v->client.config.repair=v);
            toggle(main,top+58,panelW,"Request XP shop",()->client.config.shopBottles,v->client.config.shopBottles=v);
            button(main,top+81,panelW,"Repair target: "+client.config.repairPercent+"%",()->{client.config.repairPercent=client.config.repairPercent>=100?50:client.config.repairPercent+10;client.refreshSettings();rebuildWidgets();});
            input=box(main,top+119,panelW,shop,"Server shop command");
            button(main,top+142,panelW,"Save shop command",()->{client.config.shopCommand=input.getValue().strip().replaceFirst("^/","");client.refreshSettings();});
        }else{
            button(main,top+35,panelW,"AI planner: "+(client.config.aiEnabled?"ON":"OFF"),()->{
                client.handle(Minecraft.getInstance(),client.config.aiEnabled?"ai off":"ai on");rebuildWidgets();
            });
            button(main,top+68,panelW,client.config.aiModel,()->{
                int i=java.util.Arrays.asList(AiPlanner.MODELS).indexOf(client.config.aiModel);
                client.config.aiModel=AiPlanner.MODELS[(i+1)%AiPlanner.MODELS.length];
                client.refreshSettings();rebuildWidgets();
            });
            keyConfigured=client.ai.hasKey();
            apiKey=box(main,top+102,panelW,"","Paste API key");
            apiKey.setMaxLength(8192);
            apiKey.addFormatter((value,offset)->FormattedCharSequence.forward("*".repeat(value.length()),Style.EMPTY));
            button(main,top+124,panelW/2-3,"Save key",()->{
                keyNotice=client.ai.saveKey(apiKey.getValue());
                if(keyNotice.equals("API key saved locally."))apiKey.setValue("");
                keyConfigured=client.ai.hasKey();
            });
            button(main+panelW/2+3,top+124,panelW/2-3,"Remove key",()->{
                keyNotice=client.ai.clearKey();apiKey.setValue("");keyConfigured=client.ai.hasKey();
            });
        }
    }
    private void capture(){
        if(input==null)return;
        switch(shownTab){
            case 0 -> {draft=input.getValue();amount=quantity.getValue();}
            case 1 -> coordinates=input.getValue();
            case 2 -> heal=input.getValue();
            case 4 -> {home=input.getValue();homeCmd=homeCommand.getValue();}
            case 5 -> shop=input.getValue();
        }
    }
    private EditBox box(int x,int y,int width,String value,String hint){EditBox b=new EditBox(font,x,y,width,19,Component.literal(hint));b.setMaxLength(180);b.setValue(value);addRenderableWidget(b);return b;}
    private void button(int x,int y,int width,String name,Runnable action){addRenderableWidget(Button.builder(Component.literal(name),b->action.run()).bounds(x,y,width,19).build());}
    private void toggle(int x,int y,int width,String name,BooleanSupplier get,Consumer<Boolean> set){button(x,y,width,name+"  /  "+(get.getAsBoolean()?"ON":"OFF"),()->{set.accept(!get.getAsBoolean());client.refreshSettings();rebuildWidgets();});}
    private void run(String cmd){capture();client.handle(Minecraft.getInstance(),cmd);if(cmd.startsWith("mine ")||cmd.startsWith("find ")||cmd.startsWith("goto ")||cmd.equals("resume"))onClose();}
    @Override public boolean isPauseScreen(){return false;}
    @Override public void extractRenderState(GuiGraphicsExtractor g){
        g.fill(0,0,width,height,0x85000000);
        g.fill(left,top,left+w,top+h,0xFF202228);
        g.fill(left,top,left+94,top+h,0xFF17191D);
        g.fill(left+94,top,left+95,top+h,0xFF353842);
        g.fill(left,top,left+w,top+2,0xFF819DBF);
        g.text(font,"K2 CLIENT",left+10,top+13,0xFFF2F2F3,false);
        g.text(font,tabs[tab],main,top+13,0xFFF2F2F3,false);
        g.text(font,client.isAllowed()?"Automation available":"Join a world first",main,top+25,0xFF9CA5B1,false);
        if(tab==0){g.text(font,"Block registry IDs",main,top+36,0xFFB9BDC6,false);g.text(font,"Mining limit (blank = unlimited)",main,top+71,0xFFB9BDC6,false);}
        if(tab==1)g.text(font,"Destination  /  X Y Z",main,top+36,0xFFB9BDC6,false);
        if(tab==2)g.text(font,"Server heal command",main,top+93,0xFFB9BDC6,false);
        if(tab==5)g.text(font,"XP shop command (blank = off)",main,top+108,0xFFB9BDC6,false);
        if(tab==6){
            g.text(font,"Primary model (click to cycle)",main,top+57,0xFFB9BDC6,false);
            String state=client.aiStatus();
            while(!state.isEmpty()&&font.width(state)>w-112)state=state.substring(0,state.length()-1);
            g.text(font,keyConfigured?"API key (configured)":"API key (not configured)",main,top+91,0xFFB9BDC6,false);
            String notice=keyNotice.isEmpty()?state:keyNotice;
            while(!notice.isEmpty()&&font.width(notice)>w-112)notice=notice.substring(0,notice.length()-1);
            g.text(font,notice,main,top+147,0xFFB9BDC6,false);
            g.text(font,"Reserved: "+client.ai.reserved()/1000+"k / 100M tokens",main,top+160,0xFFB9BDC6,false);
            g.text(font,"1 request/min | Local fallback",main,top+173,0xFFB9BDC6,false);
        }
        if(tab==4){g.text(font,"Safe home (blank = off)",main,top+35,0xFFB9BDC6,false);g.text(font,"Command / use {home} placeholder",main,top+67,0xFFB9BDC6,false);}
        g.fill(main,top+h-42,left+w-8,top+h-41,0xFF363942);
        g.text(font,client.status(),main,top+h-35,0xFFE3E5E9,false);
        String detail=client.detail();
        while(detail.length()>0&&font.width(detail)>w-110)detail=detail.substring(0,detail.length()-1);
        g.text(font,detail,main,top+h-23,0xFF9CA5B1,false);
        super.extractRenderState(g);
    }
}
