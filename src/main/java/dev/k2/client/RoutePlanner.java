package dev.k2.client;
import java.util.*;
import java.util.function.*;
final class RoutePlanner {
    private record Entry<T>(T node,int g,int f){}
    static <T> List<T> search(T start,Predicate<T> goal,ToIntFunction<T> heuristic,Function<T,List<T>> neighbors,int budget){
        var open=new PriorityQueue<Entry<T>>(Comparator.comparingInt(Entry<T>::f));
        Map<T,Integer> scores=new HashMap<>();Map<T,T> parents=new HashMap<>();
        scores.put(start,0);open.add(new Entry<>(start,0,heuristic.applyAsInt(start)));
        int visits=0;
        while(!open.isEmpty()&&visits++<budget){
            var current=open.remove();T p=current.node();
            if(current.g()!=scores.getOrDefault(p,Integer.MAX_VALUE))continue;
            if(goal.test(p)){LinkedList<T> path=new LinkedList<>();while(!p.equals(start)){path.addFirst(p);p=parents.get(p);}return path;}
            for(T n:neighbors.apply(p)){int g=current.g()+1;if(g>=scores.getOrDefault(n,Integer.MAX_VALUE))continue;scores.put(n,g);parents.put(n,p);open.add(new Entry<>(n,g,g+heuristic.applyAsInt(n)));}
        }return List.of();
    }
}
