package dev.k2.client;

import java.util.List;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Random;
import static dev.k2.client.BoxReservations.*;

public final class BoxReservationsTest {
    private static Box<String> box(int slot,String color,int count,int fill){
        return new Box<>(slot,color,count,fill,true);
    }
    public static void main(String[] args){
        var job=new BoxReservations<String>(3,1728);
        var original=List.of(box(29,"red",2,0),box(1,"blue",1,0));
        assert job.scan(original).complete();
        var split=List.of(box(5,"red",1,0),box(21,"blue",1,0),box(36,"green",1,0));
        assert job.scan(split).complete();
        assert job.scan(List.of(box(4,"green",3,0))).source()==4;
        assert !job.scan(List.of(box(4,"green",2,0))).complete();

        // A temporary slot disappearance, then a new inventory update.
        var gap=job.scan(List.of());
        for(int i=0;i<100;i++)assert job.check(gap,40+i)==State.WAIT;
        assert job.check(job.scan(split),140)==State.READY;
        assert job.check(gap,141)==State.WAIT;
        assert job.check(gap,241)==State.PAUSE;
        job.resetWait();
        assert job.check(gap,242)==State.WAIT;
        assert job.check(job.scan(original),243)==State.READY;

        job.recovered("red",0,512);
        var inProgress=List.of(box(2,"lime",2,0),box(13,"red",1,512));
        assert job.scan(inProgress).source()==13;
        assert job.scan(inProgress).needed()==2;
        assert !job.scan(List.of(box(3,"lime",3,0))).complete();
        assert !job.scan(List.of(box(2,"lime",2,0),box(8,"red",1,511))).complete();
        assert !job.scan(List.of(box(2,"lime",2,0),box(8,"blue",1,512))).complete();
        assert !job.scan(List.of(box(2,"lime",2,0),box(8,"red",1,-1))).complete();
        job.recovered("red",512,1728);
        assert job.scan(List.of(box(2,"lime",2,0),box(8,"red",1,1728))).source()==2;
        job.recovered("lime",0,1728);
        job.recovered("lime",0,1728);
        assert !job.scan(List.of(box(1,"red",1,1728),box(2,"lime",1,1728))).complete();
        var finished=job.scan(List.of(box(1,"red",1,1728),box(2,"lime",2,1728)));
        assert finished.complete()&&finished.source()==-1;
        var one=new BoxReservations<String>(1,1728);
        assert one.scan(List.of(new Box<>(2,"blue",2,0,false),box(18,"red",1,0))).source()==18;
        assert one.scan(List.of(box(36,"red",1,0))).source()==36;
        assert StoragePlan.hotbar(36,5,-1)==5&&StoragePlan.hotbar(36,5,0)==0;

        var random=new Random(51);
        var sample=new BoxReservations<String>(4,1728);
        sample.recovered("yellow",0,128);
        var slots=new ArrayList<Integer>();
        for(int i=0;i<=36;i++)slots.add(i);
        for(int i=0;i<1000;i++){
            Collections.shuffle(slots,random);
            var live=List.of(box(slots.get(0),"black",2,0),box(slots.get(1),"blue",1,0),
                box(slots.get(2),"yellow",1,128),box(slots.get(3),"red",1,-1));
            assert sample.scan(live).source()==slots.get(2);
        }
        System.out.println("Passed 1000 inventory permutations and shulker resync, replacement, stack and load checks.");
    }
}
