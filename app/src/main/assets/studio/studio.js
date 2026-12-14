import { pitchLatency } from './pitch-core.js';

const byId = id => document.getElementById(id);
const audio = byId('audio');
const canvas = byId('wave');
const drawing = canvas.getContext('2d');
const seek = byId('seek');
const maxInputBytes = 96 * 1024 * 1024;
const maxSeconds = 8 * 60;
const sampleRate = 48000;
const renderStallMs = 45_000;

const controls = [
  { id: 'speed', group: 'tempo', min: .5, max: 1.5, step: .01, initial: 1, unit: '×', digits: 2 },
  { id: 'pitch', min: -12, max: 12, step: .5, initial: 0, unit: ' st' },
  { id: 'wet', group: 'space', min: 0, max: 100, step: 1, initial: 0, unit: '%' },
  { id: 'decay', min: 1, max: 8, step: .5, initial: 3.5, unit: ' s' },
  { id: 'tone', min: 1500, max: 12000, step: 100, initial: 5000, unit: ' kHz', scale: 1000 },
  { id: 'bass', group: 'sound', min: 0, max: 15, step: .5, initial: 0, unit: ' dB' },
  { id: 'volume', min: 0, max: 150, step: 1, initial: 100, unit: '%' },
];
const defaults = Object.fromEntries(controls.map(control => [control.id, control.initial]));
defaults.vinyl = false;
const effects = { ...defaults };
const presets = {
  normal: {},
  slowed: { speed: .85, wet: 35, decay: 4, tone: 4500, bass: 4 },
  sped: { speed: 1.2, wet: 12, decay: 2.5, tone: 7000, bass: 2 },
  vapor: { speed: .75, pitch: -1, wet: 45, decay: 5.5, tone: 3500, bass: 5 },
};

let words;
let number;
let fileUrl;
let sourceBuffer;
let peaks;
let selection;
let ready = false;
let loading = false;
let exportTask;
let playback;
let playRequest = 0;
let impulseTimer;
let animation;
let loopStart;
let loopEnd;
const presetButtons = new Map();

const t = key => words?.[key] ?? '';
const status = key => { byId('status').textContent = t(key); };

function showError(key) {
  status('');
  byId('noticeText').textContent = t(key);
  const dialog = byId('notice');
  if (!dialog.open) dialog.showModal();
}

function warnPitchUnavailable() {
  if (effects.pitch && playback?.pitchFailed && !playback.pitchWarningShown) {
    playback.pitchWarningShown = true;
    showError('pitchError');
  }
}

function updatePresetButtons() {
  for (const [id, button] of presetButtons) {
    const chosen = Object.keys(defaults).every(key => effects[key] === (presets[id][key] ?? defaults[key]));
    button.setAttribute('aria-pressed', chosen);
  }
}

function stepButton(id, label, glyph, move) {
  const button = document.createElement('button');
  button.id = id;
  button.className = 'step';
  button.type = 'button';
  button.setAttribute('aria-label', label);
  const icon = document.createElement('span');
  icon.setAttribute('aria-hidden', 'true');
  icon.textContent = glyph;
  button.append(icon);
  button.onclick = move;
  return button;
}

function paintRange(input, position) {
  input.style.setProperty('--progress', Math.max(0, Math.min(100, position * 100)) + '%');
}
const formatTime = value => {
  const seconds = Number.isFinite(value) ? Math.floor(value) : 0;
  return Math.floor(seconds / 60) + ':' + String(seconds % 60).padStart(2, '0');
};

function renderControls() {
  const panel = byId('effects');
  for (const id of Object.keys(presets)) {
    const button = document.createElement('button');
    button.textContent = t(id);
    button.onclick = () => {
      Object.assign(effects, defaults, presets[id]);
      refreshEffects();
      updatePreview(true);
    };
    presetButtons.set(id, button);
    byId('presets').append(button);
  }
  for (const control of controls) {
    const { id, group, min, max, step } = control;
    if (group) {
      const heading = document.createElement('h2');
      heading.textContent = t(group);
      panel.append(heading);
    }
    const row = document.createElement('div');
    row.className = 'effect';
    const label = document.createElement('label');
    label.htmlFor = id;
    label.append(t(id));
    const output = document.createElement('output');
    output.id = id + 'Value';
    output.htmlFor = id;
    label.append(output);
    const slider = document.createElement('input');
    Object.assign(slider, { id, type: 'range', min, max, step });
    const applySlider = () => {
      effects[id] = Number(slider.value);
      refreshValue(control);
      updatePresetButtons();
      updatePreview(id === 'decay');
    };
    slider.oninput = applySlider;
    const adjuster = document.createElement('div');
    adjuster.className = 'adjuster';
    const decrement = stepButton(id + 'Down', t('decrease').replace('{effect}', t(id)), '‹', () => {
      slider.stepDown();
      applySlider();
    });
    const increment = stepButton(id + 'Up', t('increase').replace('{effect}', t(id)), '›', () => {
      slider.stepUp();
      applySlider();
    });
    adjuster.append(decrement, slider, increment);
    row.append(label, adjuster);
    panel.append(row);
    if (id === 'pitch') {
      const follow = document.createElement('label');
      follow.className = 'follow';
      const input = document.createElement('input');
      Object.assign(input, { id: 'vinyl', type: 'checkbox' });
      input.onchange = () => {
        effects.vinyl = input.checked;
        updatePresetButtons();
        updatePreview(false);
      };
      follow.append(input, t('vinyl'));
      panel.append(follow);
    }
  }
  refreshEffects();
}

function refreshValue({ id, unit, digits, scale, min, max }) {
  const value = effects[id];
  byId(id + 'Value').textContent = number[digits === 2 ? 'fixed' : 'decimal']
    .format(value / (scale || 1)) + unit;
  byId(id + 'Down').disabled = value <= min;
  byId(id + 'Up').disabled = value >= max;
  paintRange(byId(id), (value - min) / (max - min));
}

function refreshEffects() {
  for (const control of controls) {
    byId(control.id).value = effects[control.id];
    refreshValue(control);
  }
  byId('vinyl').checked = effects.vinyl;
  updatePresetButtons();
}

function updateButtons() {
  byId('pick').disabled = loading || Boolean(exportTask);
  byId('cancelExport').hidden = !exportTask;
  for (const id of ['play', 'markA', 'markB', 'clearLoop']) byId(id).disabled = !ready;
  byId('save').disabled = !sourceBuffer || Boolean(exportTask);
  if (exportTask) byId('play').disabled = true;
  seek.disabled = !ready;
}

function pulse(context, seconds) {
  const length = Math.floor(context.sampleRate * seconds);
  const buffer = context.createBuffer(2, length, context.sampleRate);
  let seed = 2039;
  for (let channel = 0; channel < 2; channel++) {
    const samples = buffer.getChannelData(channel);
    for (let frame = 0; frame < length; frame++) {
      seed = (Math.imul(seed, 1664525) + 1013904223) >>> 0;
      samples[frame] = (seed / 2147483648 - 1) * (1 - frame / length) ** 3;
    }
  }
  return buffer;
}

function effectGraph(context, input) {
  const bass = context.createBiquadFilter();
  bass.type = 'lowshelf';
  bass.frequency.value = 110;
  const reverb = context.createConvolver();
  const tone = context.createBiquadFilter();
  tone.type = 'lowpass';
  const dry = context.createGain();
  const wet = context.createGain();
  const volume = context.createGain();
  const limiter = context.createDynamicsCompressor();
  limiter.threshold.value = -2;
  limiter.knee.value = 0;
  limiter.ratio.value = 20;
  limiter.attack.value = .003;
  limiter.release.value = .12;
  input.connect(bass);
  bass.connect(dry).connect(volume);
  bass.connect(reverb).connect(tone).connect(wet).connect(volume);
  volume.connect(limiter).connect(context.destination);
  return { bass, reverb, tone, dry, wet, volume };
}

function setEffects(context, graph, settings, smooth = false) {
  const set = (parameter, value) => {
    if (smooth) parameter.setTargetAtTime(value, context.currentTime, .03);
    else parameter.value = value;
  };
  const wetAngle = (settings.wet / 100) * Math.PI / 2;
  set(graph.dry.gain, Math.cos(wetAngle));
  set(graph.wet.gain, Math.sin(wetAngle) * .9);
  set(graph.bass.gain, settings.bass);
  set(graph.tone.frequency, settings.tone);
  set(graph.volume.gain, settings.volume / 100);
}

function pitchNode(context, shift = 1) {
  return new AudioWorkletNode(context, 'ps', {
    outputChannelCounts: [2],
    channelCount: 2,
    channelCountMode: 'explicit',
    parameterData: { shift },
  });
}

function preparePreview() {
  if (playback) return playback;
  const context = new AudioContext({ latencyHint: 'playback' });
  const input = context.createMediaElementSource(audio);
  const mix = context.createGain();
  const dryPitch = context.createGain();
  input.connect(dryPitch).connect(mix);
  const graph = effectGraph(context, mix);
  graph.reverb.buffer = pulse(context, effects.decay);
  playback = { context, input, mix, dryPitch, graph };
  playback.pitchReady = (async () => {
    try {
      await context.audioWorklet.addModule('pitch-worklet.js');
      const pitch = pitchNode(context);
      const wetPitch = context.createGain();
      wetPitch.gain.value = 0;
      input.connect(pitch).connect(wetPitch).connect(mix);
      Object.assign(playback, { pitch, wetPitch });
      updatePreview(false);
    } catch {
      playback.pitchFailed = true;
      warnPitchUnavailable();
    }
  })();
  updatePreview(false);
  return playback;
}

function updatePreview(changeDecay) {
  audio.defaultPlaybackRate = effects.speed;
  audio.playbackRate = effects.speed;
  audio.preservesPitch = !effects.vinyl;
  if (!playback) return;
  const { context, graph, pitch, dryPitch, wetPitch } = playback;
  setEffects(context, graph, effects, true);
  warnPitchUnavailable();
  if (pitch) {
    const shifted = effects.pitch !== 0;
    pitch.parameters.get('shift').setTargetAtTime(2 ** (effects.pitch / 12), context.currentTime, .03);
    dryPitch.gain.setTargetAtTime(shifted ? 0 : 1, context.currentTime, .03);
    wetPitch.gain.setTargetAtTime(shifted ? 1 : 0, context.currentTime, .03);
  }
  if (changeDecay) {
    clearTimeout(impulseTimer);
    impulseTimer = setTimeout(() => { graph.reverb.buffer = pulse(context, effects.decay); }, 120);
  }
}

async function togglePlay() {
  if (!ready) return;
  if (!audio.paused) {
    pausePreview();
    return;
  }
  const request = ++playRequest;
  try {
    const { context, pitchReady } = preparePreview();
    await context.resume();
    if (effects.pitch) await pitchReady;
    if (request === playRequest) await audio.play();
  } catch {
    showError('playError');
  }
}

function pausePreview() {
  playRequest++;
  audio.pause();
  if (playback?.context.state === 'running') playback.context.suspend().catch(() => {});
}

async function readSource(url, signal) {
  const response = await fetch(url, { signal });
  if (!response.ok) throw new Error('readError');
  const reader = response.body.getReader();
  const chunks = [];
  let size = 0;
  try {
    while (true) {
      const { value, done } = await reader.read();
      if (done) break;
      size += value.byteLength;
      if (size > maxInputBytes) throw new Error('tooLarge');
      chunks.push(value);
    }
    return new Blob(chunks, { type: response.headers.get('Content-Type') });
  } finally {
    reader.cancel().catch(() => {});
  }
}

async function selectSource(name, url) {
  selection?.abort();
  const request = new AbortController();
  selection = request;
  pausePreview();
  ready = false;
  sourceBuffer = null;
  peaks = null;
  loopStart = loopEnd = undefined;
  loopLabels();
  audio.removeAttribute('src');
  audio.load();
  if (fileUrl) URL.revokeObjectURL(fileUrl);
  byId('title').textContent = name;
  byId('exportProgress').hidden = true;
  loading = true;
  status('loading');
  updateButtons();
  updatePosition();
  try {
    const file = await readSource(url, request.signal);
    if (request.signal.aborted) return;
    fileUrl = URL.createObjectURL(file);
    await new Promise((resolve, reject) => {
      const cleanup = () => {
        audio.removeEventListener('loadedmetadata', loaded);
        audio.removeEventListener('error', failed);
        request.signal.removeEventListener('abort', failed);
      };
      const loaded = () => { cleanup(); resolve(); };
      const failed = () => { cleanup(); reject(new Error('readError')); };
      audio.addEventListener('loadedmetadata', loaded);
      audio.addEventListener('error', failed);
      request.signal.addEventListener('abort', failed);
      audio.src = fileUrl;
    });
    if (request.signal.aborted) return;
    ready = true;
    updatePreview(false);
    updatePosition();
    updateButtons();
    if (!Number.isFinite(audio.duration) || audio.duration > maxSeconds) throw new Error('tooLong');
    const decoder = new OfflineAudioContext(2, 1, sampleRate);
    const decoded = await decoder.decodeAudioData(await file.arrayBuffer());
    if (request.signal.aborted) return;
    sourceBuffer = decoded;
    peaks = waveform(decoded);
    status('');
    updatePosition();
  } catch (error) {
    if (!request.signal.aborted) showError(['tooLarge', 'tooLong'].includes(error.message) ? error.message : 'readError');
  } finally {
    if (!request.signal.aborted) {
      loading = false;
      updateButtons();
    }
  }
}

function waveform(buffer) {
  const samples = Array.from({ length: Math.min(2, buffer.numberOfChannels) }, (_, channel) =>
    buffer.getChannelData(channel));
  const bins = new Float32Array(600);
  for (let bin = 0; bin < bins.length; bin++) {
    const start = Math.floor(bin * buffer.length / bins.length);
    const end = Math.floor((bin + 1) * buffer.length / bins.length);
    const stride = Math.max(1, Math.floor((end - start) / 64));
    let peak = 0;
    for (const channel of samples) {
      for (let frame = start; frame < end; frame += stride) peak = Math.max(peak, Math.abs(channel[frame]));
    }
    bins[bin] = peak;
  }
  return bins;
}

function drawWave() {
  const { clientWidth: width, clientHeight: height } = canvas;
  const density = window.devicePixelRatio || 1;
  if (canvas.width !== Math.round(width * density) || canvas.height !== Math.round(height * density)) {
    canvas.width = Math.round(width * density);
    canvas.height = Math.round(height * density);
  }
  drawing.setTransform(density, 0, 0, density, 0, 0);
  drawing.clearRect(0, 0, width, height);
  const style = getComputedStyle(document.documentElement);
  const accent = style.getPropertyValue('--accent').trim();
  const dim = style.getPropertyValue('--line').trim();
  const duration = audio.duration || 0;
  if (!peaks) {
    drawing.fillStyle = dim;
    drawing.fillRect(0, height / 2, width, 2);
    return;
  }
  if (duration && loopStart !== undefined && loopEnd !== undefined) {
    drawing.fillStyle = accent;
    drawing.globalAlpha = .15;
    drawing.fillRect(loopStart / duration * width, 0, (loopEnd - loopStart) / duration * width, height);
    drawing.globalAlpha = 1;
  }
  const count = Math.floor(width / 4);
  for (let i = 0; i < count; i++) {
    const peak = peaks[Math.floor(i / count * peaks.length)];
    const bar = Math.max(2, peak * (height - 4));
    drawing.fillStyle = i / count <= audio.currentTime / duration ? accent : dim;
    drawing.fillRect(i * 4, (height - bar) / 2, 2, bar);
  }
}

function updatePosition() {
  const duration = ready ? audio.duration : 0;
  const time = ready ? audio.currentTime : 0;
  byId('position').textContent = formatTime(time);
  byId('duration').textContent = formatTime(duration);
  seek.max = Number.isFinite(duration) ? duration : 0;
  seek.value = time;
  paintRange(seek, duration > 0 && Number.isFinite(duration) ? time / duration : 0);
  drawWave();
}

function frame() {
  if (audio.paused) return;
  if (loopStart !== undefined && loopEnd !== undefined && loopEnd - loopStart > .1 &&
    audio.currentTime >= loopEnd) audio.currentTime = loopStart;
  updatePosition();
  animation = requestAnimationFrame(frame);
}

function loopLabels() {
  byId('markA').textContent = 'A' + (loopStart === undefined ? '' : ' ' + formatTime(loopStart));
  byId('markB').textContent = 'B' + (loopEnd === undefined ? '' : ' ' + formatTime(loopEnd));
  byId('markA').setAttribute('aria-pressed', loopStart !== undefined);
  byId('markB').setAttribute('aria-pressed', loopEnd !== undefined);
  drawWave();
}

function markLoop(isStart) {
  if (isStart) loopStart = audio.currentTime;
  else loopEnd = audio.currentTime;
  if (loopStart !== undefined && loopEnd !== undefined && loopStart > loopEnd) {
    [loopStart, loopEnd] = [loopEnd, loopStart];
  }
  loopLabels();
}

function announceProgress(stage, value) {
  const progress = byId('exportProgress');
  const percent = Math.floor(Math.max(0, Math.min(100, value)));
  if (!progress.hidden && progress.value === percent && progress.dataset.stage === stage) return;
  progress.hidden = false;
  progress.dataset.stage = stage;
  progress.value = percent;
  byId('status').textContent = stage === 'saved' ? t(stage) : t(stage).replace('{percent}', percent);
}

function ensureExportActive(signal) {
  if (signal.aborted) throw new DOMException('Export cancelled', 'AbortError');
}

function renderPitchChannel(source, frames, speed, shift, { signal, report, write }) {
  return new Promise((resolve, reject) => {
    ensureExportActive(signal);
    const worker = new Worker('pitch-renderer.js', { type: 'module' });
    const total = frames + pitchLatency;
    let timer;
    const cleanup = () => {
      clearTimeout(timer);
      signal.removeEventListener('abort', cancel);
      worker.terminate();
    };
    const fail = error => { cleanup(); reject(error); };
    const cancel = () => fail(new DOMException('Export cancelled', 'AbortError'));

    function submit(start) {
      try {
        const count = Math.min(16_384, total - start);
        const sourceOffset = Math.floor(start * speed);
        const end = Math.floor((start + count - 1) * speed) + 2;
        const samples = source.slice(sourceOffset, end);
        worker.postMessage({ source: samples, sourceOffset, start, count, speed, shift, sampleRate },
          [samples.buffer]);
        timer = setTimeout(() => fail(new Error('renderTimeout')), renderStallMs);
      } catch (error) {
        fail(error);
      }
    }

    signal.addEventListener('abort', cancel, { once: true });
    worker.onerror = () => fail(new Error('exportPitchError'));
    worker.onmessageerror = () => fail(new Error('exportPitchError'));
    worker.onmessage = ({ data: { result, offset, completed } }) => {
      clearTimeout(timer);
      try {
        write(result, offset);
        report(completed / total);
      } catch (error) {
        fail(error);
        return;
      }
      if (completed === total) {
        cleanup();
        resolve();
      } else {
        submit(completed);
      }
    };
    submit(0);
  });
}

function renderGraph(context, source, duration, startPercent, signal) {
  return new Promise((resolve, reject) => {
    ensureExportActive(signal);
    let previous = 0;
    let lastAdvance = performance.now();
    const cleanup = () => {
      clearInterval(timer);
      signal.removeEventListener('abort', cancel);
    };
    const fail = error => { cleanup(); reject(error); };
    const cancel = () => {
      // Let Web Audio release its output when this render settles, without publishing a WAV.
      try { source.stop(); } catch {}
      fail(new DOMException('Export cancelled', 'AbortError'));
    };
    const timer = setInterval(() => {
      const time = context.currentTime;
      if (time > previous) {
        previous = time;
        lastAdvance = performance.now();
        const progress = Math.min(1, time / duration);
        announceProgress('rendering', startPercent + progress * (85 - startPercent));
      } else if (performance.now() - lastAdvance > renderStallMs) {
        try { source.stop(); } catch {}
        fail(new Error('renderTimeout'));
      }
    }, 200);
    signal.addEventListener('abort', cancel, { once: true });
    try {
      context.startRendering().then(buffer => { cleanup(); resolve(buffer); }, fail);
    } catch (error) {
      fail(error);
    }
  });
}

async function renderAudio(source, settings, signal) {
  const shift = 2 ** (settings.pitch / 12) / (settings.vinyl ? 1 : settings.speed);
  const needsPitchCorrection = Math.abs(shift - 1) > .0005;
  const frames = Math.ceil(source.length / settings.speed);
  const length = frames + (settings.wet ? Math.ceil(settings.decay * sampleRate) : 0);
  if (length > maxSeconds * sampleRate) throw new Error('tooLong');

  const context = new OfflineAudioContext(2, length, sampleRate);
  const input = context.createBufferSource();
  const pitchPercent = needsPitchCorrection ? 65 : 0;
  if (needsPitchCorrection) {
    announceProgress('renderingPitch', 0);
    const channels = Math.min(source.numberOfChannels, 2);
    const buffer = context.createBuffer(channels, frames, sampleRate);
    for (let channel = 0; channel < channels; channel++) {
      await renderPitchChannel(source.getChannelData(channel), frames, settings.speed, shift, {
        signal,
        report: progress => announceProgress('renderingPitch', pitchPercent * (channel + progress) / channels),
        write: (samples, offset) => buffer.copyToChannel(samples, channel, offset),
      });
    }
    input.buffer = buffer;
  } else {
    input.buffer = source;
    input.playbackRate.value = settings.speed;
  }
  ensureExportActive(signal);
  announceProgress('rendering', pitchPercent);
  const graph = effectGraph(context, input);
  if (settings.wet) graph.reverb.buffer = pulse(context, settings.decay);
  setEffects(context, graph, settings);
  input.start();
  return renderGraph(context, input, length / sampleRate, pitchPercent, signal);
}

function pushBytes(bytes) {
  // Encode in bounded chunks to keep the JS/native transfer and the WAV memory footprint small.
  let raw = '';
  for (let i = 0; i < bytes.length; i += 4096) {
    raw += String.fromCharCode(...bytes.subarray(i, i + 4096));
  }
  if (!StudioAndroid.writeWav(btoa(raw))) throw new Error('saveError');
}

async function writeWav(buffer, signal) {
  ensureExportActive(signal);
  const frames = buffer.length;
  const size = frames * 4;
  if (!StudioAndroid.beginWav(size + 44)) throw new Error('saveError');
  const header = new DataView(new ArrayBuffer(44));
  const ascii = (index, text) => [...text].forEach((value, i) => header.setUint8(index + i, value.charCodeAt(0)));
  ascii(0, 'RIFF');
  header.setUint32(4, 36 + size, true);
  ascii(8, 'WAVEfmt ');
  header.setUint32(16, 16, true);
  header.setUint16(20, 1, true);
  header.setUint16(22, 2, true);
  header.setUint32(24, sampleRate, true);
  header.setUint32(28, sampleRate * 4, true);
  header.setUint16(32, 4, true);
  header.setUint16(34, 16, true);
  ascii(36, 'data');
  header.setUint32(40, size, true);
  pushBytes(new Uint8Array(header.buffer));

  const left = buffer.getChannelData(0);
  const right = buffer.getChannelData(1);
  const chunkFrames = 8192;
  const bytes = new Uint8Array(chunkFrames * 4);
  const pcm = new DataView(bytes.buffer);
  const int16 = value => {
    const clipped = Math.max(-1, Math.min(1, value));
    return Math.round(clipped * (clipped < 0 ? 32768 : 32767));
  };
  for (let start = 0; start < frames; start += chunkFrames) {
    ensureExportActive(signal);
    const count = Math.min(chunkFrames, frames - start);
    for (let frame = 0; frame < count; frame++) {
      const index = start + frame;
      pcm.setInt16(frame * 4, int16(left[index]), true);
      pcm.setInt16(frame * 4 + 2, int16(right[index]), true);
    }
    pushBytes(bytes.subarray(0, count * 4));
    // Yield periodically so status and Android navigation still respond.
    if ((start / chunkFrames) % 8 === 7) {
      announceProgress('saving', 85 + 14 * (start + count) / frames);
      await new Promise(resolve => setTimeout(resolve, 0));
    }
  }
  announceProgress('finalizing', 99);
  await new Promise(resolve => setTimeout(resolve, 0));
  ensureExportActive(signal);
  if (!StudioAndroid.finishWav()) throw new Error('saveError');
}

async function exportTrack() {
  if (!sourceBuffer || exportTask) return;
  const settings = { ...effects };
  const controller = new AbortController();
  exportTask = controller;
  updateButtons();
  pausePreview();
  announceProgress('rendering', 0);
  try {
    // Let the progress indicator paint before allocating audio buffers.
    await new Promise(resolve => setTimeout(resolve, 0));
    ensureExportActive(controller.signal);
    const rendered = await renderAudio(sourceBuffer, settings, controller.signal);
    announceProgress('saving', 85);
    await writeWav(rendered, controller.signal);
    announceProgress('saved', 100);
  } catch (error) {
    StudioAndroid.cancelWav();
    byId('exportProgress').hidden = true;
    if (controller.signal.aborted) {
      status('cancelled');
    } else {
      const messages = ['tooLong', 'exportPitchError', 'saveError', 'renderTimeout'];
      showError(messages.includes(error.message) ? error.message : 'renderError');
    }
  } finally {
    exportTask = undefined;
    updateButtons();
  }
}

async function initialize() {
  const dictionaries = await fetch('strings.json').then(response => response.json());
  const requested = new URLSearchParams(location.search).get('lang');
  const language = Object.prototype.hasOwnProperty.call(dictionaries, requested) ? requested : 'pt';
  words = dictionaries[language];
  document.documentElement.lang = language;
  number = {
    fixed: new Intl.NumberFormat(language, { minimumFractionDigits: 2, maximumFractionDigits: 2 }),
    decimal: new Intl.NumberFormat(language, { maximumFractionDigits: 1 }),
  };
  for (const element of document.querySelectorAll('[data-text]')) element.textContent = t(element.dataset.text);
  for (const element of document.querySelectorAll('[data-label]')) element.setAttribute('aria-label', t(element.dataset.label));
  renderControls();
  byId('dismissNotice').onclick = () => byId('notice').close();
  byId('pick').onclick = () => StudioAndroid.pickAudio();
  byId('play').onclick = togglePlay;
  byId('save').onclick = exportTrack;
  byId('cancelExport').onclick = () => exportTask?.abort();
  byId('markA').onclick = () => markLoop(true);
  byId('markB').onclick = () => markLoop(false);
  byId('clearLoop').onclick = () => { loopStart = loopEnd = undefined; loopLabels(); };
  seek.oninput = () => { if (ready) audio.currentTime = Number(seek.value); };
  audio.addEventListener('play', () => {
    byId('playLabel').textContent = t('pause');
    byId('playIcon').textContent = '❚❚';
    cancelAnimationFrame(animation);
    frame();
  });
  for (const event of ['pause', 'ended']) audio.addEventListener(event, () => {
    byId('playLabel').textContent = t('play');
    byId('playIcon').textContent = '▶';
    cancelAnimationFrame(animation);
    updatePosition();
  });
  audio.addEventListener('seeked', updatePosition);
  addEventListener('resize', drawWave);
  updatePosition();
  StudioAndroid.ready();
}

window.NickStudio = {
  selectSource,
  pause: pausePreview,
  deactivate() {
    pausePreview();
    exportTask?.abort();
  },
  error: () => showError('readError'),
  palette(values) {
    for (const [name, value] of Object.entries(values)) {
      document.documentElement.style.setProperty('--' + name, value);
    }
    drawWave();
  },
};
initialize();
