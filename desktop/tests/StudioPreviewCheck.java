package com.example.nickbar.desktop;

import java.nio.file.*;
import java.util.concurrent.CopyOnWriteArrayList;

public final class StudioPreviewCheck {
    public static void main(String[] args)throws Exception {
        Path path=Files.createTempFile("nickbar-preview-",".wav");
        String ffmpeg=args.length>0?args[0]:"ffmpeg";
        var lines=new CopyOnWriteArrayList<AudioResumeCheck.FakeLine>();
        try(AudioEngine preview=new AudioEngine(format->{var line=new AudioResumeCheck.FakeLine();lines.add(line);return line.proxy();});
            AudioEngine normal=new AudioEngine(format->{throw new AssertionError("main audio must stay untouched");})){
            StudioEffectsCheck.ff(ffmpeg,"-v","error","-y","-f","lavfi","-i","sine=frequency=440:duration=8","-ac","2","-ar","44100",path.toString());
            var decoder=AudioEngine.class.getDeclaredField("decoder");decoder.setAccessible(true);decoder.set(preview,ffmpeg);
            preview.setVolume(1);
            preview.setStudioEffects(new StudioEffects(1.5,0,false,0,3.5,5000,0,100));
            preview.playFrom(path,1200);
            AudioResumeCheck.await(()->lines.size()==1&&lines.get(0).writes>0&&preview.snapshot().positionMs()>1200);
            long old=preview.snapshot().positionMs();
            AudioResumeCheck.require(old>=1230&&old<=1240,"source time at 1.5x: "+old);
            long id=preview.playbackId();
            preview.setStudioEffects(new StudioEffects(.75,0,true,0,3.5,5000,0,0));
            AudioResumeCheck.await(()->lines.size()==2&&lines.get(1).writes>0);
            AudioResumeCheck.require(!lines.get(1).nonzero,"muted preview after effect change");
            AudioResumeCheck.require(!lines.get(0).open&&preview.playbackId()==id,"replace preview stream only");
            AudioResumeCheck.require(preview.snapshot().positionMs()>=old,"position preserved after effect change");
            AudioResumeCheck.require(normal.snapshot().path()==null&&!normal.snapshot().playing(),"main engine untouched");
            System.out.println("PASS: audition uses source time, preserves playback identity and position, applies mute, isolates main engine.");
        }finally{Files.deleteIfExists(path);}
    }
}
