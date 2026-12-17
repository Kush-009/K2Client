package dev.k2.client;

import java.util.LinkedHashMap;
import java.util.function.BiPredicate;

/** Briefly recheck acknowledged breaks without delaying the next input. */
final class ReturnWatch<P,B> {
    private record Entry<B>(B block, int until) {}
    private final LinkedHashMap<P,Entry<B>> recent=new LinkedHashMap<>();
    void add(P pos, B block, int now) {
        recent.remove(pos);
        recent.put(pos,new Entry<>(block,now+60));
        if(recent.size()>64)recent.pollFirstEntry();
    }
    void clear(){recent.clear();}
    P poll(int now,BiPredicate<P,B> restored) {
        var it=recent.entrySet().iterator();
        while(it.hasNext()){
            var e=it.next();
            if(now>e.getValue().until()){it.remove();continue;}
            if(restored.test(e.getKey(),e.getValue().block())){
                P position=e.getKey();
                it.remove();
                return position;
            }
        }
        return null;
    }
}
