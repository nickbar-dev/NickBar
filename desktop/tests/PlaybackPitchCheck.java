package com.example.nickbar.desktop;

import java.nio.file.*;
import java.util.concurrent.CopyOnWriteArrayList;
import javax.sound.sampled.*;

/** Verify decoder filters using actual PCM; use fake output for session continuity. */
public final class PlaybackPitchCheck {
    static void require(boolean c,String msg){if(!c)throw new AssertionError(msg);}
    static double frequency(Path wav)throws Exception{
        try(AudioInputStream in=AudioSystem.getAudioInputStream(wav.toFile())){
            require(in.getFormat().getSampleRate()==44100,"output sample rate");
            byte[] pcm=in.readAllBytes();
            int frameSize=in.getFormat().getFrameSize();
            int start=4410, end=Math.min(pcm.length/frameSize,start+22050);
            int prior=0,crossings=0;
            for(int i=start;i<end;i++){
                int sample=(short)((pcm[i*frameSize]&255)|(pcm[i*frameSize+1]<<8));
                if(i>start&&prior<=0&&sample>0)crossings++;
                prior=sample;
            }
            return crossings*44100.0/(end-start);
        }
    }
    public static void main(String[] args)throws Exception{
        String ffmpeg=args.length==0?"ffmpeg":args[0];
        Path dir=Files.createTempDirectory("nickbar-pitch-check");
        Path source=dir.resolve("source.wav"),out=dir.resolve("out.wav");
        try{
            for(int sampleRate:new int[]{44100,48000,96000}){
                StudioEffectsCheck.ff(ffmpeg,"-v","error","-y","-f","lavfi","-i","sine=frequency=440:duration=4",
                    "-ac","2","-ar",String.valueOf(sampleRate),source.toString());
                for(float speed:new float[]{.5f,1.25f,2f}){
                    for(boolean follow:new boolean[]{false,true}){
                        StudioEffectsCheck.ff(ffmpeg,"-v","error","-y","-i",source.toString(),"-af",
                            AudioEngine.playbackFilter(speed,follow),"-ar","44100","-ac","2",out.toString());
                        double hz=frequency(out),seconds=StudioEffectsCheck.duration(out);
                        require(Math.abs(hz-(follow?440*speed:440))<5,"frequency "+hz+" rate "+speed+" follow "+follow);
                        require(Math.abs(seconds-4/speed)<.15,"duration "+seconds);
                    }
                }
            }
            require(AudioEngine.playbackFilter(1,true)==null,"neutral pitch filter");
            var lines=new CopyOnWriteArrayList<AudioResumeCheck.FakeLine>();
            try(var engine=new AudioEngine(format->{var l=new AudioResumeCheck.FakeLine();lines.add(l);return l.proxy();})){
                var decoder=AudioEngine.class.getDeclaredField("decoder");decoder.setAccessible(true);decoder.set(engine,ffmpeg);
                engine.playFrom(source,500);
                AudioResumeCheck.await(()->lines.size()==1&&lines.get(0).writes>0&&engine.snapshot().positionMs()>500);
                long id=engine.playbackId(), generation=engine.streamGeneration();
                engine.setPlaybackRate(1,true);
                require(engine.pitchFollowsRate()&&engine.streamGeneration()==generation,"pitch at 1x should not restart");
                engine.togglePause();
                long position=engine.snapshot().positionMs();
                engine.setPlaybackRate(2,true);
                AudioResumeCheck.await(()->lines.size()==2&&lines.get(1).open);
                require(engine.snapshot().paused()&&engine.snapshot().positionMs()==position&&lines.get(1).writes==0,"paused speed change");
                engine.setPlaybackRate(2,false);
                AudioResumeCheck.await(()->lines.size()==3&&lines.get(2).open);
                require(engine.snapshot().paused()&&engine.snapshot().positionMs()==position,"pitch-only change keeps position");
                engine.togglePause();
                AudioResumeCheck.await(()->lines.get(2).writes>0&&engine.snapshot().positionMs()>position);
                require(engine.playbackId()==id,"same play identity");
            }
            System.out.println("PASS: 18 actual FFmpeg combinations: pitch, duration, input sample rates; paused change and playback identity.");
        }finally{Files.deleteIfExists(out);Files.deleteIfExists(source);Files.deleteIfExists(dir);}
    }
}
