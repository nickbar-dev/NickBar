// Phase vocoder adapted from Phy Player, used with the creator's permission.
export const pitchLatency = 4096;
const frameSize = pitchLatency;
const overlap = 8;
const hop = frameSize / overlap;
const half = frameSize / 2;
const inputOffset = frameSize - hop;
const tau = 2 * Math.PI;
const windowWeights = Float32Array.from({ length: frameSize }, (_, i) =>
  .5 - .5 * Math.cos(tau * i / frameSize));

class FourierTransform {
  constructor(length) {
    const bits = Math.log2(length);
    this.reversed = Uint32Array.from({ length }, (_, i) => {
      let reversed = 0;
      for (let bit = 0; bit < bits; bit++) reversed = (reversed << 1) | ((i >> bit) & 1);
      return reversed;
    });
    this.cos = Float32Array.from({ length: length / 2 }, (_, i) => Math.cos(tau * i / length));
    this.sin = Float32Array.from({ length: length / 2 }, (_, i) => -Math.sin(tau * i / length));
  }

  apply(real, imaginary, inverse = false) {
    const length = real.length;
    for (let i = 0; i < length; i++) {
      const j = this.reversed[i];
      if (j <= i) continue;
      const re = real[i];
      const im = imaginary[i];
      real[i] = real[j];
      imaginary[i] = imaginary[j];
      real[j] = re;
      imaginary[j] = im;
    }
    for (let width = 2; width <= length; width *= 2) {
      const middle = width / 2;
      const step = length / width;
      for (let start = 0; start < length; start += width) {
        for (let i = 0; i < middle; i++) {
          const cos = this.cos[i * step];
          const sin = this.sin[i * step] * (inverse ? -1 : 1);
          const left = start + i;
          const right = left + middle;
          const re = real[right] * cos - imaginary[right] * sin;
          const im = real[right] * sin + imaginary[right] * cos;
          real[right] = real[left] - re;
          imaginary[right] = imaginary[left] - im;
          real[left] += re;
          imaginary[left] += im;
        }
      }
    }
  }
}

const fft = new FourierTransform(frameSize);

export class PitchChannel {
  constructor(sampleRate) {
    this.hertzPerBin = sampleRate / frameSize;
    this.real = new Float32Array(frameSize);
    this.imaginary = new Float32Array(frameSize);
    this.input = new Float32Array(frameSize);
    this.output = new Float32Array(hop);
    this.sum = new Float32Array(frameSize + hop);
    this.analysisPhase = new Float32Array(half + 1);
    this.synthesisPhase = new Float32Array(half + 1);
    this.shiftedAmplitude = new Float32Array(half + 1);
    this.shiftedFrequency = new Float32Array(half + 1);
    this.position = inputOffset;
  }

  processFrame(shift) {
    const { real, imaginary, input, sum, analysisPhase, synthesisPhase, shiftedAmplitude, shiftedFrequency } = this;
    const hertzPerBin = this.hertzPerBin;
    const expectedPhase = tau * hop / frameSize;
    for (let i = 0; i < frameSize; i++) {
      real[i] = input[i] * windowWeights[i];
      imaginary[i] = 0;
    }
    fft.apply(real, imaginary);

    shiftedAmplitude.fill(0);
    shiftedFrequency.fill(0);
    for (let i = 0; i <= half; i++) {
      const phase = Math.atan2(imaginary[i], real[i]);
      let difference = phase - analysisPhase[i] - i * expectedPhase;
      analysisPhase[i] = phase;
      difference -= tau * Math.round(difference / tau);
      const bin = Math.round(i * shift);
      if (bin > half) continue;
      shiftedAmplitude[bin] += 2 * Math.sqrt(real[i] * real[i] + imaginary[i] * imaginary[i]);
      shiftedFrequency[bin] = (i + overlap * difference / tau) * hertzPerBin * shift;
    }

    for (let i = 0; i <= half; i++) {
      const deviation = shiftedFrequency[i] / hertzPerBin - i;
      synthesisPhase[i] += tau * deviation / overlap + i * expectedPhase;
      real[i] = shiftedAmplitude[i] * Math.cos(synthesisPhase[i]);
      imaginary[i] = shiftedAmplitude[i] * Math.sin(synthesisPhase[i]);
    }
    real.fill(0, half + 1);
    imaginary.fill(0, half + 1);
    fft.apply(real, imaginary, true);

    for (let i = 0; i < frameSize; i++) {
      sum[i] += windowWeights[i] * real[i] * 4 / (3 * half * overlap);
    }
    this.output.set(sum.subarray(0, hop));
    sum.copyWithin(0, hop);
    input.copyWithin(0, hop);
  }

  process(input, output, shift) {
    for (let i = 0; i < output.length; i++) {
      this.input[this.position] = input?.[i] ?? 0;
      output[i] = this.output[this.position - inputOffset];
      if (++this.position === frameSize) {
        this.position = inputOffset;
        this.processFrame(shift);
      }
    }
  }
}
