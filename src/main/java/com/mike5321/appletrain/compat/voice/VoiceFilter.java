package com.mike5321.appletrain.compat.voice;

/** One stateful filter per Simple Voice Chat channel. Input is mono 48 kHz PCM. */
public final class VoiceFilter {
    private static final double SAMPLE_RATE = 48_000;
    private static final double FOLLOW = 1 - Math.exp(-1 / (.025 * SAMPLE_RATE));

    /** A muffled path through the material plus a clearer fraction through the seam. */
    public record Path(double gain, double cutoffHz, double leak) {
        public static final Path CLEAR = new Path(1, 0, 1);

        private double coefficient() {
            return leak == 1 ? 1 : 1 - Math.exp(-2 * Math.PI * cutoffHz / SAMPLE_RATE);
        }
    }

    private double gain;
    private double leak;
    private double coefficient;
    private double first;
    private double second;

    public VoiceFilter(Path initial) {
        // Never play the beginning of an occluded word at full volume.
        gain = initial.gain();
        leak = initial.leak();
        coefficient = initial.coefficient();
    }

    public short[] apply(short[] samples, Path target) {
        if (target == Path.CLEAR && leak > .9999) {
            gain = leak = coefficient = 1;
            if (samples.length > 0) {
                first = second = samples[samples.length - 1];
            }
            return samples;
        }
        double desired = target.coefficient();
        short[] output = new short[samples.length];
        for (int i = 0; i < samples.length; i++) {
            // Smooth changes across packets so a closing door never cuts at a frame boundary.
            gain += FOLLOW * (target.gain() - gain);
            leak += FOLLOW * (target.leak() - leak);
            coefficient += FOLLOW * (desired - coefficient);
            first += coefficient * (samples[i] - first);
            second += coefficient * (first - second);
            output[i] = (short) Math.round(gain * (second + leak * (samples[i] - second)));
        }
        return output;
    }
}
