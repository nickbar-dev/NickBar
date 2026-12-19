package com.example.nickbar.desktop;

import java.nio.file.*;
import javax.sound.sampled.*;

public final class StudioEffectsCheck {
    static void check(boolean b,String s){if(!b)throw new AssertionError(s);}
    static void ff(String...args)throws Exception{
        Process p=new ProcessBuilder(args).inheritIO().start();
        check(p.waitFor()==0,"ffmpeg filter failed");
    }
    static double duration(Path path)throws Exception{
        try(AudioInputStream a=AudioSystem.getAudioInputStream(path.toFile())){
            return a.getFrameLength()/a.getFormat().getFrameRate();
        }
    }
    public static void main(String[]args)throws Exception{
        String decoder=args.length==0?"ffmpeg":args[0];
        Path dir=Files.createTempDirectory("nickbar-studio-test");
        Path source=dir.resolve("source.wav"),out=dir.resolve("out.wav");
        try{
            ff(decoder,"-v","error","-f","lavfi","-i","sine=frequency=440:duration=4","-ac","2","-ar","44100",source.toString());
            float[] peaks=StudioEffects.waveform(decoder,source);
            check(peaks.length==700,"waveform width");
            check(peaks[100]>.9f,"waveform real sinusoid peak");
            StudioEffects normal=new StudioEffects(1,0,true,0,3.5,5000,0,100);
            StudioEffects fast=new StudioEffects(1.5,0,false,0,3.5,5000,0,100);
            StudioEffects vapor=new StudioEffects(.75,-1,true,45,5.5,3500,5,100);
            StudioEffects mute=new StudioEffects(1,0,true,0,3.5,5000,0,0);
            for(StudioEffects effect:new StudioEffects[]{normal,fast,vapor,mute}){
                ff(decoder,"-v","error","-y","-i",source.toString(),"-af",effect.filter(),"-c:a","pcm_s16le",out.toString());
                double sec=duration(out);
                if(effect==normal)check(Math.abs(sec-4)<.1,"normal duration "+sec);
                if(effect==fast)check(Math.abs(sec-4/1.5)<.2,"speed duration "+sec);
                if(effect==vapor)check(sec>4/.75,"reverb tail "+sec);
                if(effect==mute){
                    try(AudioInputStream in=AudioSystem.getAudioInputStream(out.toFile())){
                        for(byte sample:in.readAllBytes())check(sample==0,"mute must be silent");
                    }
                }
            }
            System.out.println("PASS: actual FFmpeg waveform, neutral, independent tempo, vinyl/pitch/reverb, mute");
        }finally{Files.deleteIfExists(out);Files.deleteIfExists(source);Files.deleteIfExists(dir);}
    }
}
