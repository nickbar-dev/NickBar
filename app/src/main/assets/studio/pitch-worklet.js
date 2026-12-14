import { PitchChannel } from './pitch-core.js';

class PitchProcessor extends AudioWorkletProcessor {
  static get parameterDescriptors() {
    return [{ name: 'shift', defaultValue: 1, minValue: .25, maxValue: 4, automationRate: 'k-rate' }];
  }

  constructor() {
    super();
    this.channels = [new PitchChannel(sampleRate), new PitchChannel(sampleRate)];
  }

  process(inputs, outputs, parameters) {
    const input = inputs[0];
    const output = outputs[0];
    for (let channel = 0; channel < output.length; channel++) {
      this.channels[channel].process(input[Math.min(channel, input.length - 1)], output[channel], parameters.shift[0]);
    }
    return true;
  }
}

registerProcessor('ps', PitchProcessor);
