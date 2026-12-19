package com.example.nickbar.desktop;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Locale;
import java.util.List;

/** Native desktop adaptation of PHY Player's controls and presets. */
public record StudioEffects(double speed,double pitch,boolean vinyl,double wet,double decay,double tone,double bass,double gain) {
    public StudioEffects {
        speed=clamp(speed,.5,2,1); pitch=clamp(pitch,-12,12,0);
        wet=clamp(wet,0,100,0); decay=clamp(decay,1,8,3.5);
        tone=clamp(tone,1500,12000,5000); bass=clamp(bass,0,15,0);
        gain=clamp(gain,0,150,100);
    }
    private static double clamp(double v,double lo,double hi,double fallback) {
        return Double.isFinite(v)?Math.min(hi,Math.max(lo,v)):fallback;
    }
    private static String f(double n){return String.format(Locale.ROOT,"%.6f",n);}
    public String filter() { return filter(false); }
    public String filter(boolean trimTail) {
        double factor=Math.pow(2,pitch/12)*(vinyl?speed:1);
        int rate=(int)Math.round(44100*factor);
        double tempo=speed/(rate/44100.0);
        List<String> filters=new ArrayList<>();
        filters.add("aresample=44100");
        if(rate!=44100){filters.add("asetrate="+rate);filters.add("aresample=44100");}
        while(tempo<.5){filters.add("atempo=0.5");tempo/=.5;}
        while(tempo>2){filters.add("atempo=2");tempo/=2;}
        if(Math.abs(tempo-1)>.00001)filters.add("atempo="+f(tempo));
        filters.add("aformat=channel_layouts=stereo");
        if(bass>0)filters.add("bass=f=110:g="+f(bass));
        String base=String.join(",",filters);
        String end="volume="+f(gain/100)+",alimiter=limit=0.794328:attack=3:release=120:level=false:latency=true";
        if(wet==0)return base+","+end;
        // Native approximation of PHY's convolution: a cluster of decaying late
        // reflections, low-pass on the wet path only, constant-power dry/wet mix.
        double w=wet/100;
        return base+",asplit=2[d][r];[d]volume="+f(Math.cos(w*Math.PI/2))+"[dry];[r]"
            +"adelay=24:all=1,aecho=0.8:0.7:31|53|79|113|"+(int)(decay*123)+"|"+(int)(decay*493)+"|"+(int)(decay*944)
            +":0.4|0.36|0.28|0.23|0.16|0.10|0.055,lowpass=f="+f(tone)
            +",volume="+f(Math.sin(w*Math.PI/2)*.9)+"[wet];[dry][wet]amix=inputs=2:normalize=0:duration="+(trimTail?"first":"longest")+","+end;
    }

    /** Full-track waveform streamed at 8 kHz, bounded memory; no synthetic peaks. */
    public static float[] waveform(String ffmpeg,Path path) throws IOException,InterruptedException {
        Process p=new ProcessBuilder(ffmpeg,"-nostdin","-v","error","-protocol_whitelist","file,pipe","-i",
            path.toAbsolutePath().toString(),"-map","0:a:0","-vn","-sn","-dn","-ac","2","-ar","8000","-f","s16le","pipe:1")
            .redirectError(ProcessBuilder.Redirect.INHERIT).start();
        try {
            List<Float> buckets=new ArrayList<>();
            byte[] buf=new byte[3200];
            int n;
            try(var in=p.getInputStream()){
                while((n=in.readNBytes(buf,0,buf.length))>0){
                    if(Thread.interrupted())throw new InterruptedException();
                    if(buckets.size()>=288000)throw new IOException("Faixa excede o limite de análise de 8 horas.");
                    float peak=0;
                    for(int j=0;j+1<n;j+=2){int sample=(short)((buf[j]&255)|(buf[j+1]<<8));peak=Math.max(peak,Math.abs(sample)/32768f);}
                    buckets.add(peak);
                }
            }
            if(p.waitFor()!=0||buckets.isEmpty())throw new IOException("Não foi possível analisar a waveform.");
            float[] result=new float[700];
            float max=0;
            for(int i=0;i<result.length;i++){
                int lo=i*buckets.size()/result.length,hi=Math.max(lo+1,(i+1)*buckets.size()/result.length);
                for(int j=lo;j<Math.min(hi,buckets.size());j++)result[i]=Math.max(result[i],buckets.get(j));
                max=Math.max(max,result[i]);
            }
            if(max>0)for(int i=0;i<result.length;i++)result[i]=(float)Math.pow(result[i]/max,.8);
            return result;
        } finally {p.destroyForcibly();}
    }
}
