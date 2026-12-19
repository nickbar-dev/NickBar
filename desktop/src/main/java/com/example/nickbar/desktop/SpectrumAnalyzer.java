package com.example.nickbar.desktop;

/** Streaming stereo Hann-window FFT. The sample rate is the actual decoded PCM rate. */
public final class SpectrumAnalyzer {
    public static final int BANDS = 48, SAMPLE_RATE = 44100;
    static final int SIZE = 4096, HOP = 1024;
    public static final double MIN_HZ = 40.0, MAX_HZ = 20000.0;
    private final double[] left = new double[SIZE], right = new double[SIZE];
    private final double[] re = new double[SIZE], im = new double[SIZE];
    private final double[] power = new double[SIZE / 2 + 1];
    private final double[] window = new double[SIZE];
    private int cursor, filled, since;
    public SpectrumAnalyzer() {
        for (int i=0;i<SIZE;i++) window[i]=.5-.5*Math.cos(2*Math.PI*i/(SIZE-1));
    }
    public static double bandHz(int k) {
        return MIN_HZ * Math.pow(MAX_HZ/MIN_HZ, k/(double)(BANDS-1));
    }
    /** Input is signed 16-bit stereo little endian. Returns null until a fresh frame is ready. */
    public float[] accept(byte[] pcm,int length) {
        float[] result=null;
        for(int i=0;i+3<Math.min(length,pcm.length);i+=4){
            left[cursor]=(short)((pcm[i]&255)|(pcm[i+1]<<8))/32768.0;
            right[cursor]=(short)((pcm[i+2]&255)|(pcm[i+3]<<8))/32768.0;
            cursor=(cursor+1)%SIZE;
            if(filled<SIZE)filled++;
            since++;
            if(filled==SIZE && since>=HOP){since=0;result=analyze();}
        }
        return result;
    }
    private float[] analyze(){
        java.util.Arrays.fill(power,0);
        transform(left); transform(right);
        float[] result=new float[BANDS];
        double bin=SAMPLE_RATE/(double)SIZE;
        for(int k=0;k<BANDS;k++){
            double center=bandHz(k);
            double lo=k==0?MIN_HZ:Math.sqrt(center*bandHz(k-1));
            double hi=k==BANDS-1?MAX_HZ:Math.sqrt(center*bandHz(k+1));
            int first=(int)Math.ceil(lo/bin),last=(int)Math.floor(hi/bin);
            double max=0;
            for(int j=first;j<=last&&j<power.length;j++)max=Math.max(max,power[j]);
            // Low-frequency bands narrower than one FFT bin interpolate at their center.
            double x=center/bin;int a=(int)x;double blend=x-a;
            if(a+1<power.length)max=Math.max(max,power[a]*(1-blend)+power[a+1]*blend);
            // Full-scale sine -> near 0 dBFS; represent -72 through 0 dBFS.
            double amp=Math.sqrt(max*.5)*4/SIZE;
            double db=20*Math.log10(Math.max(1e-9,amp));
            result[k]=(float)Math.max(0,Math.min(1,(db+72)/72));
        }
        return result;
    }
    private void transform(double[] input){
        for(int i=0;i<SIZE;i++){re[i]=input[(cursor+i)%SIZE]*window[i];im[i]=0;}
        for(int i=1,j=0;i<SIZE;i++){
            int bit=SIZE>>1;
            for(; (j&bit)!=0;bit>>=1)j^=bit;
            j^=bit;
            if(i<j){double t=re[i];re[i]=re[j];re[j]=t;}
        }
        for(int len=2;len<=SIZE;len<<=1){
            double angle=-2*Math.PI/len, wr0=Math.cos(angle), wi0=Math.sin(angle);
            for(int i=0;i<SIZE;i+=len){
                double wr=1,wi=0;
                for(int j=0;j<len/2;j++){
                    int a=i+j,b=a+len/2;
                    double vr=re[b]*wr-im[b]*wi,vi=re[b]*wi+im[b]*wr;
                    re[b]=re[a]-vr;im[b]=im[a]-vi;re[a]+=vr;im[a]+=vi;
                    double next=wr*wr0-wi*wi0;wi=wr*wi0+wi*wr0;wr=next;
                }
            }
        }
        for(int i=0;i<power.length;i++)power[i]+=re[i]*re[i]+im[i]*im[i];
    }
}
