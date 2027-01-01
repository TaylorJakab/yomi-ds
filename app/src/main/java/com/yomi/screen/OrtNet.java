package com.yomi.screen;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtSession;

import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import java.nio.LongBuffer;
import java.util.Collections;

/** Runs the two recognition models with ONNX Runtime, one after the other, never both at once. */
final class OrtNet implements Ocr.Net {
    private final OrtEnvironment env = OrtEnvironment.getEnvironment();
    private final ByteBuffer detModel, recModel;
    private final boolean live;
    private OrtSession rec, kept;

    /** live: keep both models open between pictures, and leave most of the processor to the game */
    OrtNet(ByteBuffer d, ByteBuffer r, boolean live) { detModel = d; recModel = r; this.live = live; }

    private OrtSession open(ByteBuffer model) throws Exception {
        OrtSession.SessionOptions o = new OrtSession.SessionOptions();
        o.setIntraOpNumThreads(live ? 2 : 4);
        o.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT);
        // The arena keeps every peak allocation forever. Without it memory is returned after each step.
        o.setCPUArenaAllocator(false);
        o.setMemoryPatternOptimization(false);
        o.addConfigEntry("session.use_device_allocator_for_initializers", "1");
        return env.createSession(model, o);
    }

    @Override public float[] detect(FloatBuffer in, int h, int w) throws Exception {
        float[] out = new float[h * w];
        OrtSession det = kept != null ? kept : open(detModel);
        try (OnnxTensor t = OnnxTensor.createTensor(env, in, new long[]{1, 3, h, w});
             OrtSession.Result r = det.run(Collections.singletonMap("x", t))) {
            ((OnnxTensor) r.get(0)).getFloatBuffer().get(out);
        } finally {
            if (live) kept = det; else det.close();
        }
        return out;
    }

    @Override public int recognize(FloatBuffer in, int w, long[][] idx, float[][] prob) throws Exception {
        if (rec == null) rec = open(recModel);
        try (OnnxTensor t = OnnxTensor.createTensor(env, in, new long[]{1, 3, 48, w});
             OrtSession.Result r = rec.run(Collections.singletonMap("x", t))) {
            LongBuffer a = ((OnnxTensor) r.get(0)).getLongBuffer();
            FloatBuffer b = ((OnnxTensor) r.get(1)).getFloatBuffer();
            idx[0] = new long[a.remaining()];
            a.get(idx[0]);
            prob[0] = new float[b.remaining()];
            b.get(prob[0]);
            return idx[0].length;
        }
    }
}
