package dev.k2.client;

public final class RestorationRecoveryTest {
    public static void main(String[] args) {
        RestorationRecovery r=new RestorationRecovery();
        for(int i=1;i<=4;i++){
            int x=32*i;
            assert r.restored(x,-1)==i : "restoration streak";
            assert r.excludes(x,-1) && r.excludes(x+7,-8) : "failed area";
            assert !r.excludes(x+16,-1) : "different area available";
        }
        assert r.streak()==RestorationRecovery.LIMIT : "stop on fourth restoration";
        r.confirmed();
        assert r.streak()==0 && r.excludes(32,-1) : "success resets streak but keeps exclusion";
        assert r.restored(-1,-1)==1 && r.excludes(-8,-8) : "negative coordinates";
        r.clearAreas();
        assert r.streak()==1 && !r.excludes(-1,-1) : "dimension change preserves streak";
        r.clear();
        assert r.streak()==0 && !r.excludes(32,-1) : "new task resets";
    }
}
