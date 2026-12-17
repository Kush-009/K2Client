package dev.k2.client;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;
import java.nio.file.*;
final class ClientSettings {
    private static final Gson GSON=new GsonBuilder().setPrettyPrinting().create();
    private static final Path PATH=FabricLoader.getInstance().getConfigDir().resolve("k2client.json");
    boolean rtp=false,jump=true,sprint=false,tools=true,eat=true,inventory=true,hud=true,tunnel=true,bridge=true,explore=true,collect=true,targetOnly=true,reserveBulk=true,repair=true,shopBottles=true,aiEnabled=false,surfaceSweep=true,rejoin=true,pearls=true,autoStore=true;
    int radius=32,budget=4096,nodes=4000,durability=12,repairPercent=80,mineDelay=20;
    String heal="",safeHome="",homeCommand="home {home}",shopCommand="shop",aiModel=AiPlanner.DEFAULT;
    static ClientSettings load(){try{if(Files.exists(PATH)){ClientSettings c=GSON.fromJson(Files.readString(PATH),ClientSettings.class);if(c!=null){c.normalize();return c;}}}catch(Exception e){System.err.println("[K2] Settings: "+e);}return new ClientSettings();}
    void normalize(){radius=Math.clamp(radius,8,64);budget=Math.clamp(budget,512,8192);nodes=Math.clamp(nodes,500,8000);durability=Math.clamp(durability,1,100);repairPercent=Math.clamp(repairPercent,25,100);mineDelay=Math.clamp(mineDelay,10,60);if(!AiPlanner.validModel(aiModel))aiModel=AiPlanner.DEFAULT;if(shopCommand==null)shopCommand="shop";if(heal==null)heal="";if(safeHome==null)safeHome="";if(homeCommand==null)homeCommand="home {home}";}
    void save(){normalize();try{Files.createDirectories(PATH.getParent());Files.writeString(PATH,GSON.toJson(this));}catch(Exception e){System.err.println("[K2] Save: "+e);}}
}
