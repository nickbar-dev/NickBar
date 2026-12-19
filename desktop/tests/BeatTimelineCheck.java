import com.example.nickbar.desktop.BeatTimeline;
import java.util.Arrays;

public class BeatTimelineCheck {
    static void near(double a,double b) {
        if (!Double.isFinite(a) || Math.abs(a-b)>.01) throw new AssertionError(a+" != "+b);
    }
    static void check(boolean result) { if(!result) throw new AssertionError(); }
    public static void main(String[] args) {
        double[] a=BeatTimeline.beats(120,100,1100,2000,1,0);
        check(Arrays.equals(a,new double[]{0,500,1000,1500,2000}));
        double[] b=BeatTimeline.beats(100,200,1400,2000,1.2,0);
        check(a.length==b.length);
        for(int i=0;i<a.length;i++)near(a[i],b[i]);
        double[] shifted=BeatTimeline.beats(120,100,1050,2000,1,0);
        near(BeatTimeline.nearest(shifted,500),550);
        check(Math.abs(BeatTimeline.nearest(shifted,500)-500)>35);
        check(Double.isNaN(BeatTimeline.nearest(new double[0],10)));
        double[] loop=BeatTimeline.beats(120,0,0,2000,1,750);
        check(Arrays.equals(loop,new double[]{0,500,750,1250,1750}));
        check(BeatTimeline.beats(0,0,0,2000,1,0).length==0);
        var rates=BeatTimeline.syncRates(147,83,1);
        check(rates==null); // beyond 1.25/.8; no false synchronization
        rates=BeatTimeline.syncRates(147,166,1);
        check(rates!=null);
        near(147*rates.outgoing(),166*rates.incoming());
        rates=BeatTimeline.syncRates(150,100,1);
        check(rates!=null);
        check(rates.outgoing()>=.8f&&rates.incoming()<=1.25f);
        near(150*rates.outgoing(),100*rates.incoming());
        System.out.println("Beat timeline and tempo synchronization checks passed.");
    }
}
