package com.example.nickbar.desktop;

import javax.sound.sampled.*;
import java.io.*;
import java.nio.file.Path;
import java.nio.file.Files;
import java.nio.file.FileSystemException;
import java.nio.file.StandardCopyOption;
import java.util.concurrent.atomic.AtomicLong;
import org.bytedeco.javacpp.Loader;

public final class AudioEngine implements AutoCloseable {
    @FunctionalInterface interface OutputFactory { SourceDataLine openFor(AudioFormat format) throws LineUnavailableException; }
    private final OutputFactory outputFactory;
    public AudioEngine() { this(AudioSystem::getSourceDataLine); }
    AudioEngine(OutputFactory outputFactory) { this.outputFactory = java.util.Objects.requireNonNull(outputFactory); }
    public record Snapshot(Path path, boolean playing, boolean paused, long positionMs, String error, boolean ended) {}
    private final AtomicLong generation = new AtomicLong();
    private final AtomicLong playbackId = new AtomicLong();
    public long playbackId() { return playbackId.get(); }
    public long streamGeneration() { return generation.get(); }
    private volatile Snapshot state = new Snapshot(null, false, false, 0, null, false);
    private volatile float volume = .75f;
    private volatile float playbackRate = 1f;
    private volatile boolean pitchFollowsRate = false;
    public float playbackRate() { return playbackRate; }
    public boolean pitchFollowsRate() { return pitchFollowsRate; }
    public synchronized void setPlaybackRate(float value) {
        setPlaybackRate(value, pitchFollowsRate);
    }
    public synchronized void setPlaybackRate(float value, boolean followPitch) {
        setPlaybackProfile(value, followPitch, null);
    }
    public synchronized void setPlaybackProfile(float value, boolean followPitch, StudioEffects effects) {
        if (!Float.isFinite(value)) return;
        float next = Math.max(.5f, Math.min(2f, value));
        boolean rateChanged = Float.compare(playbackRate, next) != 0;
        boolean pitchChanged = pitchFollowsRate != followPitch;
        boolean effectsChanged = !java.util.Objects.equals(liveEffects,effects);
        if (!rateChanged && !pitchChanged && !effectsChanged) return;
        playbackRate = next;
        pitchFollowsRate = followPitch;
        liveEffects = effects;
        Session previous = active;
        Snapshot current = state;
        if (previous != null && current.playing() && studioEffects == null
                && (rateChanged || effectsChanged || next != 1f))
            start(current.path(), audiblePosition(previous,current.positionMs()), current.paused());
    }
    private volatile StudioEffects liveEffects;
    public boolean hasLiveEffects() { return liveEffects != null; }
    static String playbackFilter(double rate, boolean followPitch) {
        if (rate == 1.0) return null;
        if (!followPitch) return String.format(java.util.Locale.ROOT, "atempo=%.4f", rate);
        // Normalize input first so the same rate applies to 44.1, 48, 96 kHz etc.
        // Reinterpret the samples at the scaled rate, then resample to the fixed output.
        return "aresample=" + OUTPUT_SAMPLE_RATE + ",asetrate="
            + Math.round(OUTPUT_SAMPLE_RATE * rate) + ",aresample=" + OUTPUT_SAMPLE_RATE;
    }
    private volatile float bassGain = 1f, midGain = 1f, trebleGain = 1f;
    
    public void setEq(float bassDb,float midDb,float trebleDb){
        bassGain=(float)Math.pow(10,Math.max(-12,Math.min(12,bassDb))/20);
        midGain=(float)Math.pow(10,Math.max(-12,Math.min(12,midDb))/20);
        trebleGain=(float)Math.pow(10,Math.max(-12,Math.min(12,trebleDb))/20);
    }
    // Only the isolated Studio preview engine sets this profile.
    private volatile StudioEffects studioEffects;
    public synchronized void setStudioEffects(StudioEffects effects) {
        if (java.util.Objects.equals(studioEffects,effects)) return;
        studioEffects=effects;
        Session s=active;
        Snapshot current=state;
        if(s!=null && current.playing()) {
            long position=audiblePosition(s,current.positionMs());
            start(current.path(),position,current.paused());
        }
    }
    private volatile Session active;
    private volatile String decoder;
    private volatile float[] spectrum = new float[SpectrumAnalyzer.BANDS];
    private final java.util.concurrent.atomic.AtomicInteger spectrumUsers = new java.util.concurrent.atomic.AtomicInteger();
    public void acquireSpectrum() { spectrumUsers.incrementAndGet(); }
    public void releaseSpectrum() {
        if (spectrumUsers.updateAndGet(n -> Math.max(0,n-1)) == 0)
            spectrum = new float[SpectrumAnalyzer.BANDS];
    }
    public record Transition(Path from, Path next, long startMs, long nextMs, byte[] pcm) {}
    public float[] spectrum() { return spectrum; }
    public synchronized void schedule(Transition t) {
        if (playbackRate == 1f && liveEffects == null && active != null && t != null && t.from().equals(state.path()) && state.positionMs() < t.startMs())
            active.transition = t;
    }
    public synchronized void clearScheduledTransition() { if (active != null) active.transition = null; }
    public synchronized void playFrom(Path path, long offset) { playbackId.incrementAndGet(); start(path, Math.max(0, offset), false); }
    public synchronized void restorePaused(Path path, long offset) { playbackId.incrementAndGet(); start(path, Math.max(0, offset), true); }
    public static final int OUTPUT_SAMPLE_RATE = SpectrumAnalyzer.SAMPLE_RATE;
    private void spectrumOf(Session session,byte[] pcm,int size) {
        if (spectrumUsers.get() == 0) { session.analyzer=null; return; }
        if (session.analyzer == null) session.analyzer=new SpectrumAnalyzer();
        float[] frame=session.analyzer.accept(pcm,size);
        if(frame!=null && spectrumUsers.get()>0 && active==session && !session.cancelled)spectrum=frame;
    }

    private static final class Session {
        volatile SourceDataLine line;
        volatile Process process;
        volatile InputStream input;
        volatile boolean paused;
        volatile boolean gainChangedWhilePaused;
        volatile long offsetMs;
        StudioEffects studioEffects;
        boolean liveProfile;
        double sourceRate=1.0;
        boolean pitchFollowsRate;
        final Object outputLock = new Object();
        volatile boolean cancelled;
        volatile Transition transition;
        SpectrumAnalyzer analyzer;
        final float[] lowFilter=new float[2], midFilter=new float[2];
        void close() {
            cancelled = true;
            Process p = process;
            if (p != null) p.destroyForcibly();
            SourceDataLine l = line;
            if (l != null) {
                synchronized (outputLock) { try { l.stop(); l.flush(); l.close(); } catch (RuntimeException ignored) {} }
            }
            InputStream i = input;
            if (i != null) try { i.close(); } catch (IOException ignored) {}
        }
    }

    public Snapshot snapshot() { return state; }
    public synchronized void setVolume(float value) {
        float next = Math.max(0, Math.min(1, value));
        Session s = active;
        if (s != null && s.paused && Float.compare(volume, next) != 0) s.gainChangedWhilePaused = true;
        volume = next;
    }

    public synchronized void play(Path path) { playbackId.incrementAndGet(); start(path, 0, false); }

    public void seek(long positionMs) {
        Snapshot now = state;
        if (now.path() != null) start(now.path(), Math.max(0, positionMs), now.paused() || !now.playing());
    }

    private synchronized void start(Path path, long offset, boolean paused) {
        start(path, offset, paused, null);
    }
    private synchronized void start(Path path, long offset, boolean paused, Transition transition) {
        stop();
        long id = generation.incrementAndGet();
        Session s = new Session();
        s.paused = paused;
        s.offsetMs = offset;
        s.studioEffects=studioEffects!=null?studioEffects:liveEffects;
        s.liveProfile=studioEffects==null&&liveEffects!=null;
        s.sourceRate=s.studioEffects==null?playbackRate:s.studioEffects.speed();
        s.pitchFollowsRate=pitchFollowsRate;
        s.transition = transition;
        active = s;
        state = new Snapshot(path, true, paused, offset, null, false);
        Thread worker = new Thread(() -> stream(path, offset, s, id), "nickbar-audio");
        worker.setDaemon(true);
        worker.start();
    }

    public synchronized void togglePause() {
        Session s = active;
        if (s == null || !state.playing()) return;
        if (!s.paused) {
            // Stop the physical line immediately, not after the next decoder read.
            synchronized (s.outputLock) {
                s.paused = true;
                if (s.line != null && s.line.isOpen()) s.line.stop();
            }
            long audible = audiblePosition(s, state.positionMs());
            state = new Snapshot(state.path(), true, true, audible, null, false);
        } else if (s.gainChangedWhilePaused) {
            // The queued PCM was scaled with the old gain. Never start that line again.
            // Re-decode from the audible frame and preserve any prepared transition.
            Path path = state.path();
            long audible = audiblePosition(s, state.positionMs());
            Transition transition = s.transition;
            start(path, audible, false, transition);
        } else {
            synchronized (s.outputLock) { s.paused = false; if(s.line != null && s.line.isOpen()) s.line.start(); }
            state = new Snapshot(state.path(), true, false, state.positionMs(), null, false);
        }
    }

    // The editor stages and validates a copy first. Only release a locked playing file
    // if the atomic replacement actually fails; restore the exact playback position.
    public synchronized void replaceTaggedFile(Path temp, Path target) throws IOException {
        try {
            Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            return;
        } catch (FileSystemException locked) {
            Snapshot before = state;
            Session previous = active;
            if (previous == null || !before.playing() || !target.equals(before.path())) throw locked;
            Transition transition = previous.transition;
            generation.incrementAndGet();
            active = null;
            previous.close();
            try {
                Process process = previous.process;
                if (process != null) try { process.waitFor(900, java.util.concurrent.TimeUnit.MILLISECONDS); }
                catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); throw new IOException(interrupted); }
                Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } finally {
                start(target, before.positionMs(), before.paused(), transition);
            }
        }
    }

    public synchronized void stop() {
        generation.incrementAndGet();
        Session previous = active;
        active = null;
        if (previous != null) previous.close();
        state = new Snapshot(state.path(), false, false, 0, null, false);
        spectrum = new float[48];
    }

    private synchronized void progress(long id, Path path, Session s, long time) {
        if (generation.get() == id && !s.cancelled)
            state = new Snapshot(path, true, s.paused, s.paused ? audiblePosition(s, state.positionMs()) : time, null, false);
    }

    private synchronized void update(long id, Snapshot next) {
        if (generation.get() == id) state = next;
    }

    private static long audiblePosition(Session s, long fallback) {
        SourceDataLine line = s.line;
        return line == null || !line.isOpen() ? fallback : s.offsetMs + (long)(line.getLongFramePosition() * 1000.0 / 44100 * s.sourceRate);
    }

    // Writes never wait on a stopped line; the same lock serializes pause and line.start().
    private boolean output(Session s, byte[] data, int length) throws InterruptedException {
        int at = 0;
        while (at < length && !s.cancelled) {
            int wrote = 0;
            synchronized (s.outputLock) {
                if (!s.cancelled && !s.paused) {
                    if (!s.line.isRunning()) s.line.start();
                    int count = Math.min(length-at, s.line.available()) & ~3;
                    if (count > 0) wrote = s.line.write(data, at, count);
                }
            }
            if (wrote > 0) at += wrote;
            else Thread.sleep(3);
        }
        return !s.cancelled;
    }

    private boolean awaitOutput(Session s) throws InterruptedException {
        while (!s.cancelled) {
            synchronized (s.outputLock) {
                if (!s.cancelled && !s.paused) {
                    if (!s.line.isRunning()) s.line.start();
                    return true;
                }
            }
            Thread.sleep(10);
        }
        return false;
    }

    public String decoder() {
        String found = decoder;
        if (found != null) return found;
        try {
            found = Loader.load(org.bytedeco.ffmpeg.ffmpeg.class);
            if (found == null || found.isBlank()) throw new IllegalStateException("FFmpeg indisponível");
        } catch (Exception | LinkageError ex) {
            System.err.println("NickBar: decoder embarcado indisponível: " + ex.getClass().getSimpleName());
            found = "ffmpeg"; // external installation only as fallback
        }
        decoder = found;
        return found;
    }

    private void stream(Path path, long offset, Session s, long id) {
        AudioFormat target = new AudioFormat(44100, 16, 2, true, false);
        long frames = 0;
        long submitted = 0;
        String stage = "decodificador";
        try {
            try {
                String executable = decoder();
                if (s.cancelled) return;
                var cmd=new java.util.ArrayList<>(java.util.List.of(executable, "-nostdin", "-hide_banner", "-v", "error",
                    "-protocol_whitelist", "file,pipe", "-ss", String.format(java.util.Locale.ROOT, "%.3f", offset / 1000.0),
                    "-i", path.toAbsolutePath().toString(), "-map", "0:a:0", "-vn", "-sn", "-dn"));
                if(s.studioEffects!=null)cmd.addAll(java.util.List.of("-af",s.studioEffects.filter(s.liveProfile)));
                else {
                    String filter=playbackFilter(s.sourceRate,s.pitchFollowsRate);
                    if(filter!=null)cmd.addAll(java.util.List.of("-af",filter));
                }
                cmd.addAll(java.util.List.of("-f","s16le","-ac","2","-ar","44100","pipe:1"));
                s.process = new ProcessBuilder(cmd).redirectError(ProcessBuilder.Redirect.INHERIT).start();
                s.input = s.process.getInputStream();
            } catch (IOException ex) {
                if(s.studioEffects!=null || s.sourceRate!=1.0)throw ex;
                // PCM WAV/AIFF fallback even if no FFmpeg executable can be started.
                AudioInputStream original = AudioSystem.getAudioInputStream(path.toFile());
                try { s.input = AudioSystem.getAudioInputStream(target, original); }
                catch (Exception failure) { original.close(); throw failure; }
                if (offset > 0) {
                    long skip = offset * 44100 / 1000 * 4;
                    s.input.skipNBytes(skip);
                }
            }
            if (s.cancelled) return;
            byte[] buffer = new byte[4096];
            int n = s.input.readNBytes(buffer, 0, buffer.length);
            if (n < 4) throw new IOException("Nenhuma amostra de áudio decodificada.");
            if (s.cancelled) return;
            stage = "saída de áudio";
            synchronized (s.outputLock) {
                if (s.cancelled) return;
                s.line = outputFactory.openFor(target);
                s.line.open(target, 8192);
            }
            if (!awaitOutput(s)) return;
            do {
                if (!awaitOutput(s)) return;
                n -= n % 4;
                Transition mix = s.transition;
                long mixFrame = mix == null ? Long.MAX_VALUE : Math.max(0, (mix.startMs() - offset) * 44100 / 1000);
                if (mix != null && submitted + n / 4 >= mixFrame) {
                    int prefix = (int)Math.max(0, Math.min(n, (mixFrame - submitted) * 4));
                    spectrumOf(s, buffer, prefix);
                    applyVolume(s, buffer, prefix);
                    if (prefix > 0 && !output(s, buffer, prefix)) return;
                    int resumeAt = (int)Math.min(mix.pcm().length, Math.max(0L, offset-mix.startMs()) * 44100 / 1000 * 4);
                    resumeAt &= ~3;
                    for (int at = resumeAt; at < mix.pcm().length && !s.cancelled; ) {
                        if (!awaitOutput(s)) return;
                        int count = Math.min(buffer.length, mix.pcm().length - at);
                        System.arraycopy(mix.pcm(), at, buffer, 0, count);
                        spectrumOf(s, buffer, count);
                        applyVolume(s, buffer, count);
                        if (!output(s, buffer, count)) return;
                        at += count;
                        progress(id, path, s, audiblePosition(s, mix.startMs() + at / 4L * 1000 / 44100));
                    }
                    if (s.cancelled) return;
                    s.line.drain();
                    if (!awaitOutput(s)) return;
                    synchronized (this) {
                        if (generation.get() == id && !s.cancelled) { playbackId.incrementAndGet(); start(mix.next(), mix.nextMs(), s.paused); }
                    }
                    return;
                }
                spectrumOf(s, buffer, n);
                submitted += n / 4;
                applyVolume(s, buffer, n);
                if (n > 0 && !output(s, buffer, n)) return;
                frames = s.line.getLongFramePosition();
                progress(id, path, s, offset + (long)(frames * 1000.0 / 44100 * s.sourceRate));
                stage = "decodificador";
            } while (!s.cancelled && (n = s.input.readNBytes(buffer, 0, buffer.length)) > 0);
            if (!s.cancelled) {
                // Keep pause responsive even during the final buffered samples.
                if (!awaitOutput(s)) return;
                s.line.drain();
                if (!awaitOutput(s)) return;
                if (s.process != null && s.process.waitFor() != 0) throw new IOException("Falha de decodificação.");
                update(id, new Snapshot(path, false, false, offset + (long)(s.line.getLongFramePosition() * 1000.0 / 44100 * s.sourceRate), null, true));
            }
        } catch (Exception ex) {
            if (!s.cancelled) {
                System.err.println("NickBar / " + stage + ": " + ex);
                String message = "saída de áudio".equals(stage)
                    ? "Não foi possível abrir a saída de áudio do Windows."
                    : "Não foi possível decodificar a faixa. Confira o arquivo e o log do Gradle.";
                update(id, new Snapshot(path, false, false, offset + (long)(frames * 1000.0 / 44100 * s.sourceRate), message, false));
            }
        } finally {
            s.close();
        }
    }

    private void applyVolume(Session session, byte[] bytes, int n) {
        float gain=volume, bg=bassGain, mg=midGain,tg=trebleGain;
        boolean eq=bg!=1f||mg!=1f||tg!=1f;
        if (!eq && gain==1f) return;
        if (gain==0f && !eq) { java.util.Arrays.fill(bytes,0,n,(byte)0); return; }
        float eqDiv=Math.max(1f,Math.max(bg,Math.max(mg,tg)));
        for(int i=0;i+1<n;i+=2){
            int sample=(short)((bytes[i]&255)|(bytes[i+1]<<8));
            int ch=(i/2)%2;
            float filtered=sample;
            if(eq){
                session.lowFilter[ch]+=.026f*(sample-session.lowFilter[ch]);
                session.midFilter[ch]+=.348f*(sample-session.midFilter[ch]);
                filtered=session.lowFilter[ch]*bg+(session.midFilter[ch]-session.lowFilter[ch])*mg+(sample-session.midFilter[ch])*tg;
                filtered/=eqDiv;
            }
            int scaled=Math.max(-32768,Math.min(32767,Math.round(filtered*gain)));
            bytes[i]=(byte)scaled;bytes[i+1]=(byte)(scaled>>8);
        }
    }

    @Override public void close() { stop(); }
}
