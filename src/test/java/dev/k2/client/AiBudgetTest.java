package dev.k2.client;
public final class AiBudgetTest {
    public static void main(String[] args){
        long start=20000L*AiPlanner.DAY;
        var u=new AiPlanner.Usage();
        assert u.reserve(start);
        assert !u.reserve(start+1000);
        for(int i=1;i<10080;i++)assert u.reserve(start+i*AiPlanner.INTERVAL);
        assert u.total(start+10079*AiPlanner.INTERVAL)==10080L*AiPlanner.RESERVATION;
        assert u.total(start+10079*AiPlanner.INTERVAL)<AiPlanner.CAP;
        var limited=new AiPlanner.Usage();
        limited.days.put(Math.floorDiv(start,AiPlanner.DAY),AiPlanner.CAP);
        assert !limited.reserve(start);
        assert limited.reserve(start+8*AiPlanner.DAY);
        var backoff=new AiPlanner.Usage();
        backoff.blockedUntil=start+AiPlanner.DAY;
        assert !backoff.reserve(start);
        assert backoff.reserve(start+AiPlanner.DAY);
        backoff.chargeExtra(start+AiPlanner.DAY, AiPlanner.RESERVATION+500);
        assert backoff.total(start+AiPlanner.DAY)==AiPlanner.RESERVATION+500;
        System.out.println("AI quota tests passed");
    }
}
