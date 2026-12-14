package dev.k2.client;
import java.util.*;
class RoutePlannerTest {
 public static void main(String[] args){
  record P(int x,int y){}
  P start=new P(0,0),end=new P(2,0);
  var path=RoutePlanner.search(start,end::equals,p->Math.abs(p.x()-2)+Math.abs(p.y()),p->{var n=new ArrayList<P>();for(int[] d:new int[][]{{1,0},{-1,0},{0,1},{0,-1}}){P q=new P(p.x()+d[0],p.y()+d[1]);if(q.x()>=0&&q.x()<=2&&q.y()>=0&&q.y()<=1&&!q.equals(new P(1,0)))n.add(q);}return n;},100);
  assert path.size()==4:path;
  assert path.getLast().equals(end);
  assert RoutePlanner.search(start,end::equals,p->0,p->List.of(),10).isEmpty();
  System.out.println("Route planner tests passed");
 }
}
