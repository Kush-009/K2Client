package dev.k2.client;

public final class StoragePlanTest {
    public static void main(String[] args){
        // Ordinary #mine sand, stacked item counts and explicitly reserved shulkers.
        assert StoragePlan.shouldPack(false,0,64,0,0,0,false,64);
        assert StoragePlan.shouldPack(false,128,128,0,0,0,false,64);
        assert StoragePlan.shouldPack(false,0,64,0,1024,1,false,64);
        assert !StoragePlan.shouldPack(false,0,0,0,0,0,false,64);
        assert !StoragePlan.shouldPack(false,0,12,0,0,0,true,64);
        assert !StoragePlan.shouldPack(false,0,512,0,0,2,false,64);
        assert !StoragePlan.shouldPack(false,0,64,0,64,0,false,64);
        assert StoragePlan.shouldPack(true,63,64,0,1728,0,false,64);
        assert StoragePlan.shouldPack(true,0,512,0,1728,8,false,64);
        assert StoragePlan.shouldPack(true,0,8,1720,1728,12,true,64);
        assert !StoragePlan.shouldPack(true,0,0,1728,1728,12,false,64);
        assert StoragePlan.progress(false,128,0,128)==0;
        assert StoragePlan.progress(false,128,13,128)==13;
        assert StoragePlan.progress(true,128,0,1728)==1600;
        assert StoragePlan.progress(true,128,128,1728)==1728;
        assert StoragePlan.progress(true,0,114,512)==512;
        assert StoragePlan.recoverable(1,0,64,8);
        assert StoragePlan.recoverable(3,1,64,8);
        assert !StoragePlan.recoverable(3,0,64,8);
        assert StoragePlan.recoverable(3,0,8,8);
        assert StoragePlan.transfer(64,8)==8;
        assert StoragePlan.transfer(32,1728)==32;
        assert StoragePlan.transfer(64,0)==0;
        for(int source=0;source<36;source++)for(int previous=0;previous<9;previous++){
            assert StoragePlan.hotbar(source,previous,-1)==(source<9?source:previous);
            assert StoragePlan.hotbar(source,previous,4)==(source<9?source:4);
        }
        for(int flags=0;flags<16;flags++){
            boolean seq=(flags&1)!=0,ack=(flags&2)!=0,visible=(flags&4)!=0,slot=(flags&8)!=0;
            assert StoragePlan.placed(seq,ack,visible,slot)==(flags==12||flags==14||flags==15);
        }
        // Two full boxes, each obtained in several batches, with pre-existing inventory.
        int baseline=83,loose=83,stored=0;
        for(int mined=1;mined<=3456;mined++){
            loose++;
            if(StoragePlan.shouldPack(true,baseline,loose,stored,3456,2,loose%64!=0,64)){
                int moved=StoragePlan.transfer(loose,1728-stored%1728);
                stored+=moved;loose-=moved;
            }
            assert StoragePlan.progress(false,baseline,loose,stored)==mined;
            assert StoragePlan.progress(true,baseline,loose,stored)<=mined;
        }
        assert stored==3456&&loose==baseline;
        System.out.println("Storage plan passed slot selection, delayed placement, overflow and two-box accounting.");
    }
}
