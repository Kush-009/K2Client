package dev.k2.client;

import com.google.gson.*;
import net.fabricmc.loader.api.FabricLoader;
import java.net.URI;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;

/** Optional, bounded, asynchronous advisory planner. Never issues game actions. */
final class AiPlanner {
    static final String[] MODELS={"deepseek-v4.1-flash-1017","claude-fable-5.2","claude-opus-5.5","gpt-6.2-astra","gpt-6.2-sol","gemini-4-carbon","qwen4-max","glm-5.4","kimi-k3.1-pro","minimax-m4"};
    static final String DEFAULT=MODELS[0], FALLBACK="gpt-6.2-sol";
    static final long CAP=100_000_000L, RESERVATION=8192, INTERVAL=60_000L, DAY=86_400_000L;
    private static final URI ENDPOINT=URI.create("https://bansos.gratis/v1/chat/completions");
    private static final Path CONFIG=FabricLoader.getInstance().getConfigDir(), LEDGER=CONFIG.resolve("k2client-ai-usage.json");
    private static final Gson GSON=new Gson();
    private final ExecutorService worker=Executors.newSingleThreadExecutor(r->{Thread t=new Thread(r,"K2-AI");t.setDaemon(true);return t;});
    private final HttpClient http=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).followRedirects(HttpClient.Redirect.NEVER).build();
    enum Strategy { NEAREST, TOP_FIRST, COLLECT_SOON }
    record Decision(int epoch,Strategy strategy,String model){}
    static final class Usage {
        Map<Long,Long> days=new HashMap<>();
        long lastRequest,blockedUntil;
        long total(long now){
            long today=Math.floorDiv(now,DAY);
            days.keySet().removeIf(d->d<today-7);
            long sum=0;for(long n:days.values()){if(n<0||n>Long.MAX_VALUE-sum)throw new IllegalStateException("Invalid usage");sum+=n;}return sum;
        }
        boolean reserve(long now){
            if(now<blockedUntil||now-lastRequest<INTERVAL||total(now)>CAP-RESERVATION)return false;
            days.merge(Math.floorDiv(now,DAY),RESERVATION,Math::addExact);lastRequest=now;return true;
        }
        void chargeExtra(long when,long actual){
            if(actual>RESERVATION)days.merge(Math.floorDiv(when,DAY),actual-RESERVATION,Math::addExact);
        }
    }
    private volatile String status="Offline / disabled";
    private volatile long reserved;
    private volatile Decision decision;
    private volatile boolean busy, useFallback;
    private Usage usage;
    private boolean ledgerFailed;
    String status(){return status;}
    long reserved(){return reserved;}
    Decision decision(){return decision;}
    static boolean validModel(String m){return Arrays.asList(MODELS).contains(m);}
    private static final Path KEY_FILE=CONFIG.resolve("k2client-ai.key");
    private String key() throws Exception{
        if(Files.isRegularFile(KEY_FILE)&&Files.size(KEY_FILE)<=8192){
            String saved=Files.readString(KEY_FILE).strip();
            if(!saved.isBlank())return saved;
        }
        String k=System.getenv("K2_AI_API_KEY");
        return k==null?"":k.strip();
    }
    boolean hasKey(){
        try{return !key().isBlank();}catch(Exception e){return false;}
    }
    String saveKey(String input){
        String value=input.strip();
        if(value.isEmpty()||value.length()>8192||!value.chars().allMatch(c->c>=33&&c<=126))
            return "Enter a valid API key.";
        try{
            Files.createDirectories(CONFIG);
            Path tmp=Files.createTempFile(CONFIG,"k2-key-",".tmp");
            try{
                Files.writeString(tmp,value,StandardCharsets.UTF_8);
                Files.move(tmp,KEY_FILE,StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);
            }finally{Files.deleteIfExists(tmp);}
            return "API key saved locally.";
        }catch(Exception e){return "Could not save API key.";}
    }
    String clearKey(){
        try{
            Files.deleteIfExists(KEY_FILE);
            return hasKey()?"Local key removed; environment key active.":"Local API key removed.";
        }catch(Exception e){return "Could not remove API key.";}
    }
    private void load() throws Exception{
        if(ledgerFailed)throw new IllegalStateException("Ledger unavailable");
        if(usage!=null)return;
        try{
            Usage candidate=Files.exists(LEDGER)?GSON.fromJson(Files.readString(LEDGER),Usage.class):new Usage();
            if(candidate==null||candidate.days==null||candidate.lastRequest<0||candidate.blockedUntil<0)throw new IllegalStateException("Invalid ledger");
            reserved=candidate.total(System.currentTimeMillis());usage=candidate;
        }catch(Exception e){ledgerFailed=true;throw e;}
    }
    private void persist() throws Exception{
        try{
            Files.createDirectories(CONFIG);
            Path tmp=Files.createTempFile(CONFIG,"k2-usage-",".tmp");
            try{Files.writeString(tmp,GSON.toJson(usage),StandardCharsets.UTF_8);
                Files.move(tmp,LEDGER,StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);
            }finally{Files.deleteIfExists(tmp);}
        }catch(Exception e){ledgerFailed=true;throw e;}
    }
    private void block(long now,long duration) throws Exception{usage.blockedUntil=Math.max(usage.blockedUntil,now+duration);persist();}
    void request(int epoch,String selected,String summary){
        if(busy)return;
        busy=true;
        final String primary=validModel(selected)?selected:DEFAULT;
        final String data=summary.length()>1000?summary.substring(0,1000):summary;
        worker.execute(()->{
            try{
                load();
                long now=System.currentTimeMillis();reserved=usage.total(now);
                if(now<usage.blockedUntil){status="Offline / provider backoff";return;}
                if(reserved>CAP-RESERVATION){status="Offline / weekly cap";return;}
                if(now-usage.lastRequest<INTERVAL)return;
                String secret=key();if(secret.isBlank()){status="Offline / API key missing";return;}
                String model=useFallback&&!primary.equals(FALLBACK)?FALLBACK:primary;
                JsonObject request=new JsonObject();request.addProperty("model",model);request.addProperty("max_tokens",256);
                JsonArray messages=new JsonArray();
                JsonObject system=new JsonObject();system.addProperty("role","system");system.addProperty("content","You are a Minecraft mining-area adviser. Choose one safe strategy for already loaded, legal targets: NEAREST (closest reachable face), TOP_FIRST (prefer higher reachable faces), or COLLECT_SOON (collect drops more often). Reply with only that exact word. Never suggest commands, packet changes, bypasses, faster break rates, or overriding server rejection. If unsure choose NEAREST.");messages.add(system);
                JsonObject user=new JsonObject();user.addProperty("role","user");user.addProperty("content",data);messages.add(user);request.add("messages",messages);
                String body=GSON.toJson(request);
                if(body.getBytes(StandardCharsets.UTF_8).length>4096){status="Offline / context too large";return;}
                if(!usage.reserve(now))return;
                // Reserve before transmission; never refund failures, missing usage or restarts.
                persist();reserved=usage.total(now);status="Planning / "+model;
                HttpRequest req=HttpRequest.newBuilder(ENDPOINT).timeout(Duration.ofSeconds(15))
                    .header("Authorization","Bearer "+secret).header("Content-Type","application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body)).build();
                HttpResponse<String> response=http.send(req,HttpResponse.BodyHandlers.ofString());
                int code=response.statusCode();
                if(code==429||code==402){block(now,code==402?DAY:3_600_000L);status="Offline / quota or rate limit";decision=null;return;}
                if(code==401||code==403){block(now,3_600_000L);status="Offline / API authorization";decision=null;return;}
                if(code!=200){useFallback=true;status="Offline / provider HTTP "+code;decision=null;return;}
                if(response.body().length()>65_536){status="Offline / oversized response";decision=null;return;}
                JsonObject result=JsonParser.parseString(response.body()).getAsJsonObject();
                if(result.has("usage")&&result.get("usage").isJsonObject()){
                    JsonObject u=result.getAsJsonObject("usage");if(u.has("total_tokens")){
                        long actual=u.get("total_tokens").getAsLong();if(actual<0)throw new IllegalStateException("Invalid usage");
                        usage.chargeExtra(now,actual);persist();reserved=usage.total(now);
                    }
                }
                String answer=result.getAsJsonArray("choices").get(0).getAsJsonObject().getAsJsonObject("message").get("content").getAsString().strip();
                Strategy strategy=Strategy.valueOf(answer);
                decision=new Decision(epoch,strategy,model);status="AI / "+strategy.name();useFallback=false;
            }catch(Exception e){
                // A failed ledger write must never allow another untracked call.
                if(ledgerFailed){status="Offline / usage ledger unavailable";}
                else{status="Offline / request unavailable";useFallback=true;}
                decision=null;
            }finally{busy=false;}
        });
    }
}
