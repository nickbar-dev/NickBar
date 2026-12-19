package com.example.nickbar.desktop;

import java.nio.file.*;
import java.util.concurrent.CopyOnWriteArrayList;

/** Real FFmpeg + fake audio line: source time, pause, rate changes and FFT lifetime. */
public final class PlaybackRateCheck {
    public static void main(String[] args)throws Exception {
        String ffmpeg=args.length==0?"ffmpeg":args[0];
        Path file=Files.createTempFile("nickbar-playback-rate-",".wav");
        var lines=new CopyOnWriteArrayList<AudioResumeCheck.FakeLine>();
        try(AudioEngine engine=new AudioEngine(format->{var line=new AudioResumeCheck.FakeLine();lines.add(line);return line.proxy();})){
            StudioEffectsCheck.ff(ffmpeg,"-v","error","-y","-f","lavfi","-i","sine=frequency=440:duration=8","-ac","2","-ar","44100",file.toString());
            var decoder=AudioEngine.class.getDeclaredField("decoder");decoder.setAccessible(true);decoder.set(engine,ffmpeg);
            engine.setVolume(1);
            engine.setPlaybackRate(1.5f);
            engine.playFrom(file,1200);
            AudioResumeCheck.await(()->lines.size()==1&&lines.get(0).writes>0&&engine.snapshot().positionMs()>1200);
            var first=lines.get(0);
            long position=engine.snapshot().positionMs();
            AudioResumeCheck.require(position>=1230&&position<=1240,"source position at 1.5x: "+position);
            long playback=engine.playbackId();
            engine.togglePause();
            engine.setPlaybackRate(.5f);
            AudioResumeCheck.await(()->lines.size()==2&&lines.get(1).open);
            var second=lines.get(1);
            AudioResumeCheck.require(!second.running&&second.writes==0&&engine.snapshot().paused(),"rate change must preserve pause");
            AudioResumeCheck.require(engine.snapshot().positionMs()==position&&engine.playbackId()==playback,"no seek or new play on rate change");
            engine.togglePause();
            AudioResumeCheck.await(()->second.writes>0&&engine.snapshot().positionMs()>position);
            AudioResumeCheck.require(engine.snapshot().positionMs()-position<=13,"0.5x must advance source time at half rate");
            AudioResumeCheck.require(!first.open,"previous audio line must be closed");
            for(float v:engine.spectrum())AudioResumeCheck.require(v==0f,"FFT inactive without visualizer");
            engine.acquireSpectrum();
            for(int i=0;i<7;i++){int old=second.writes;second.allowWrite=true;AudioResumeCheck.await(()->second.writes>old);}
            AudioResumeCheck.await(()->{for(float v:engine.spectrum())if(v>.1f)return true;return false;});
            engine.releaseSpectrum();
            for(float v:engine.spectrum())AudioResumeCheck.require(v==0f,"FFT cleared after closing visualizer");
            engine.setPlaybackRate(1f);
            AudioResumeCheck.await(()->lines.size()==3&&lines.get(2).writes>0);
            AudioResumeCheck.require(engine.playbackId()==playback,"rate reset preserves identity");
            System.out.println("PASS: 1.5x and 0.5x audio, source time, pause, playback identity, on-demand FFT.");
        }finally{Files.deleteIfExists(file);}
    }
}
