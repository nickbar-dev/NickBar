import { PitchChannel, pitchLatency } from './pitch-core.js';

const input = new Float32Array(128);
const output = new Float32Array(input.length);
let channel;

// Keep only the current source/target chunk in this worker.
self.onmessage = ({ data: { source, sourceOffset, start, count, speed, shift, sampleRate } }) => {
  if (start === 0) channel = new PitchChannel(sampleRate);
  const discarded = Math.min(count, Math.max(0, pitchLatency - start));
  const result = new Float32Array(count - discarded);

  for (let offset = 0; offset < count; offset += input.length) {
    const blockFrames = Math.min(output.length, count - offset);
    for (let i = 0; i < blockFrames; i++) {
      const position = (start + offset + i) * speed - sourceOffset;
      const index = Math.floor(position);
      const first = source[index] ?? 0;
      const second = source[index + 1] ?? first;
      input[i] = first + (second - first) * (position - index);
    }
    channel.process(input, output.subarray(0, blockFrames), shift);
    if (offset + blockFrames > discarded) {
      const skip = Math.max(0, discarded - offset);
      result.set(output.subarray(skip, blockFrames), offset + skip - discarded);
    }
  }

  self.postMessage({
    result,
    offset: Math.max(0, start - pitchLatency),
    completed: start + count,
  }, [result.buffer]);
};
