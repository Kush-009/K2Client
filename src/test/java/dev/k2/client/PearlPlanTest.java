package dev.k2.client;

public final class PearlPlanTest {
    public static void main(String[] args) {
        int shots=0;
        for(double d=10;d<=36;d+=.25) {
            for (double y : new double[]{-7.5,-3.5,-1.5,-.5}) {
                float angle=PearlPlan.pitch(d,y);
                assert Float.isFinite(angle) : d+" "+y;
                assert Math.abs(PearlPlan.trace(angle,d,null)-y)<.001;
                assert PearlPlan.trace(angle,d-.5,null)>y;
                assert Double.isNaN(PearlPlan.trace(angle,d,(x0,y0,x1,y1)->x1<5));
                shots++;
            }
        }
        assert Math.abs(PearlPlan.trace(0,1.485,null)+.0297)<.00001;
        assert Float.isNaN(PearlPlan.pitch(9.9,-1.5));
        assert Float.isNaN(PearlPlan.pitch(36.1,-1.5));
        assert Float.isNaN(PearlPlan.pitch(12,6));
        assert Float.isNaN(PearlPlan.pitch(20,Double.NaN));
        assert Float.isFinite(PearlPlan.pitch(35,3.5));
        assert PearlPlan.progress(200,169);
        assert !PearlPlan.progress(12,9);
        assert !PearlPlan.progress(9,0);

        var f=new PearlFlight(100);
        assert f.observe(108,0,22,0,true)==PearlFlight.Result.WAIT;
        assert f.observe(116,22,.7,5,false)==PearlFlight.Result.WAIT;
        assert f.observe(120,22,.7,0,true)==PearlFlight.Result.LANDED;
        f=new PearlFlight(0);
        assert f.observe(20,0,25,4,true)==PearlFlight.Result.WAIT;
        assert f.observe(22,25,1,0,false)==PearlFlight.Result.WAIT;
        assert f.observe(26,25,.4,0,true)==PearlFlight.Result.LANDED;
        f=new PearlFlight(0);
        assert f.observe(21,28,2,0,false)==PearlFlight.Result.WAIT;
        assert f.observe(22,28,2,5,true)==PearlFlight.Result.WAIT;
        assert f.observe(23,28,2,1,true)==PearlFlight.Result.DANGER;
        f=new PearlFlight(0);
        assert f.observe(5,0,25,2,true)==PearlFlight.Result.WAIT;
        assert f.observe(8,0,25,0,true)==PearlFlight.Result.DANGER;
        assert new PearlFlight(0).observe(12,16,2,6,true)==PearlFlight.Result.DANGER;
        assert new PearlFlight(0).observe(12,6,17,0,true)==PearlFlight.Result.UNEXPECTED;
        assert new PearlFlight(0).observe(12,16,2,0,false)==PearlFlight.Result.WAIT;
        assert new PearlFlight(0).observe(200,0,25,0,true)==PearlFlight.Result.TIMEOUT;
        System.out.println("Passed "+shots+" arc and obstruction cases plus landing, lag, health and timeout checks.");
    }
}
