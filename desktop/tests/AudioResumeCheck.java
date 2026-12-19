package com.example.nickbar.desktop;

import java.io.*;
import java.lang.reflect.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;
import javax.sound.sampled.*;

/** Deterministic fake output verifies that stale gain never reaches resumed playback. */
public final class AudioResumeCheck {
    static final class FakeLine implements InvocationHandler {
        volatile boolean open,running,allowWrite=true;
        volatile int starts,writes;
        volatile boolean nonzero;
        volatile long frames;
        SourceDataLine proxy() {
            return (SourceDataLine)Proxy.newProxyInstance(getClass().getClassLoader(),new Class<?>[]{SourceDataLine.class},this);
        }
        public Object invoke(Object self,Method m,Object[] args){
            return switch(m.getName()){
                case "open" -> {open=true;yield null;}
                case "start" -> {starts++;running=true;yield null;}
                case "stop" -> {running=false;yield null;}
                case "flush" -> null;
                case "close" -> {open=false;running=false;yield null;}
                case "isOpen" -> open;
                case "isRunning","isActive" -> running;
                case "available" -> running&&allowWrite?4096:0;
                case "getLongFramePosition" -> frames;
                case "write" -> {
                    byte[] bytes=(byte[])args[0];int off=(int)args[1],len=(int)args[2];
                    for(int i=off;i<off+len;i++)if(bytes[i]!=0)nonzero=true;
                    frames+=len/4;allowWrite=false;writes++;yield len;
                }
                case "drain" -> null;
                default -> throw new UnsupportedOperationException(m.getName());
            };
        }
    }
    static void await(java.util.function.BooleanSupplier check)throws Exception{
        long end=System.nanoTime()+5_000_000_000L;
        while(!check.getAsBoolean()&&System.nanoTime()<end)Thread.sleep(5);
        if(!check.getAsBoolean())throw new AssertionError("timeout");
    }
    static void require(boolean condition,String reason){if(!condition)throw new AssertionError(reason);}
    public static void main(String[] args)throws Exception{
        Path path=Files.createTempFile("nickbar-resume-test-", ".wav");
        var lines=new CopyOnWriteArrayList<FakeLine>();
        try(AudioEngine engine=new AudioEngine(format->{var l=new FakeLine();lines.add(l);return l.proxy();})){
            byte[] pcm=new byte[44100*4*3];
            for(int i=0;i<pcm.length;i+=2){pcm[i]=0x11;pcm[i+1]=0x22;}
            var format=new AudioFormat(44100,16,2,true,false);
            try(var source=new AudioInputStream(new ByteArrayInputStream(pcm),format,pcm.length/4)){
                AudioSystem.write(source,AudioFileFormat.Type.WAVE,path.toFile());
            }
            var decoder=AudioEngine.class.getDeclaredField("decoder");decoder.setAccessible(true);decoder.set(engine,"nickbar-test-nonexistent-decoder");
            engine.setVolume(1);engine.play(path);
            await(()->lines.size()==1&&lines.get(0).writes>0);
            var first=lines.get(0);
            require(first.nonzero,"initial sample should be audible");
            long playback=engine.playbackId();
            engine.togglePause();require(!first.running,"pause must stop line immediately");
            int startCalls=first.starts;
            engine.setVolume(0);
            engine.togglePause();
            await(()->lines.size()==2&&lines.get(1).writes>0);
            var second=lines.get(1);
            require(!second.nonzero,"muted resumed samples must be zero from the first sample");
            require(first.starts==startCalls&&!first.open,"old gain line must never restart");
            require(engine.playbackId()==playback,"resuming must not count as a new play");
            engine.togglePause();engine.togglePause();
            require(lines.size()==2&&second.running,"resume without volume change should reuse the line");
            System.out.println("PASS: queued old gain discarded, muted resume, playback ID preserved, ordinary resume.");
        }finally{Files.deleteIfExists(path);}
    }
}
