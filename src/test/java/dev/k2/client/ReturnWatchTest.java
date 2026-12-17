package dev.k2.client;

public final class ReturnWatchTest {
    public static void main(String[] args){
        var watch=new ReturnWatch<Integer,String>();
        var recovery=new RestorationRecovery();
        for(int i=1;i<=4;i++){
            int now=100*i;
            watch.add(i,"sand",now);
            assert watch.poll(now+1,(p,b)->false)==null;
            Integer p=watch.poll(now+30,(pos,b)->b.equals("sand"));
            assert p!=null&&p==i;
            recovery.restored(p*32,0);
            assert watch.poll(now+31,(pos,b)->true)==null;
            recovery.confirmed();
            assert recovery.total()==i;
            if(i<4)assert !recovery.beginRejoin();
        }
        assert recovery.beginRejoin();
        assert recovery.total()==0;
        for(int i=1;i<=4;i++)recovery.restored(-i*32,0);
        assert !recovery.beginRejoin();
        watch.add(7,"sand",1);
        assert watch.poll(62,(p,b)->true)==null;
        watch.add(8,"sand",70);
        watch.clear();
        assert watch.poll(71,(p,b)->true)==null;
        for(int i=0;i<70;i++)watch.add(i,"sand",80);
        assert watch.poll(81,(p,b)->true)==6;
        System.out.println("Passed delayed return, expiry, reset and bounded reconnect checks.");
    }
}
