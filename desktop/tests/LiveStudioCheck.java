package com.example.nickbar.desktop;

import java.nio.file.*;
import java.util.concurrent.CopyOnWriteArrayList;

public final class LiveStudioCheck {
    static void require(boolean condition,String message){if(!condition)throw new AssertionError(message);}
    public static void main(String[] args)throws Exception{
        String ffmpeg=args.length==0?"ffmpeg":args[0];
        Path dir=Files.createTempDirectory("nickbar-live-studio");
        Path input=dir.resolve("input.wav"),out=dir.resolve("out.wav");
        var lines=new CopyOnWriteArrayList<AudioResumeCheck.FakeLine>();
        try{
            StudioEffectsCheck.ff(ffmpeg,"-v","error","-y","-f","lavfi","-i","sine=frequency=440:duration=8","-ac","2","-ar","48000",input.toString());
            var fx=new StudioEffects(2,0,true,35,4,4500,4,100);
            require(fx.speed()==2,"main player speed range");
            StudioEffectsCheck.ff(ffmpeg,"-v","error","-y","-i",input.toString(),"-af",fx.filter(true),"-ar","44100",out.toString());
            require(Math.abs(StudioEffectsCheck.duration(out)-4)<.2,"live reverb must not extend source time");
            require(Math.abs(PlaybackPitchCheck.frequency(out)-880)<8,"actual live speed/pitch");
            StudioEffectsCheck.ff(ffmpeg,"-v","error","-y","-i",input.toString(),"-af",fx.filter(),"-ar","44100",out.toString());
            require(StudioEffectsCheck.duration(out)>4,"editor export retains reverb tail");
            try(AudioEngine engine=new AudioEngine(format->{var l=new AudioResumeCheck.FakeLine();lines.add(l);return l.proxy();})){
                var decoder=AudioEngine.class.getDeclaredField("decoder");decoder.setAccessible(true);decoder.set(engine,ffmpeg);
                engine.setVolume(1);
                engine.playFrom(input,1200);
                AudioResumeCheck.await(()->lines.size()==1&&lines.get(0).writes>0&&engine.snapshot().positionMs()>1200);
                long id=engine.playbackId();
                engine.togglePause();
                long position=engine.snapshot().positionMs();
                engine.setPlaybackProfile(2,true,fx);
                AudioResumeCheck.await(()->lines.size()==2&&lines.get(1).open);
                require(engine.hasLiveEffects()&&engine.playbackRate()==2,"live profile active");
                require(engine.snapshot().paused()&&engine.snapshot().positionMs()==position&&lines.get(1).writes==0,"paused changes retain source position");
                engine.togglePause();
                AudioResumeCheck.await(()->lines.get(1).writes>0&&engine.snapshot().positionMs()>position);
                require(engine.snapshot().positionMs()-position>=45,"source timeline uses live rate");
                engine.acquireSpectrum();
                engine.togglePause();
                long resetPosition=engine.snapshot().positionMs();
                engine.setPlaybackProfile(1,false,null);
                AudioResumeCheck.await(()->lines.size()==3&&lines.get(2).open);
                require(!engine.hasLiveEffects()&&engine.snapshot().positionMs()==resetPosition&&engine.playbackId()==id,"reset keeps track and position");
                require(engine.snapshot().paused(),"restoration keeps paused");
                engine.releaseSpectrum();
            }
            System.out.println("PASS: 2x live DSP, source duration, editor reverb tail, pause/seek/identity and reset.");
        }finally{Files.deleteIfExists(out);Files.deleteIfExists(input);Files.deleteIfExists(dir);}
    }
}
