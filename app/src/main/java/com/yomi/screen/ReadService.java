package com.yomi.screen;

import android.app.Service;
import android.content.Intent;
import android.content.res.AssetFileDescriptor;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Message;
import android.os.Messenger;
import android.os.Process;
import android.os.SharedMemory;

import java.io.ByteArrayOutputStream;
import java.io.FileInputStream;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.util.List;

/**
 * Finds and reads the text in one picture. Runs in its own process, which exits as soon as the answer
 * is delivered, so the models and everything they allocated go back to the system every time.
 */
public class ReadService extends Service {
    private HandlerThread thread;
    private Handler work;
    private Ocr live;
    private Dict dict;

    @Override public void onCreate() {
        super.onCreate();
        thread = new HandlerThread("read");
        thread.start();
        work = new Handler(thread.getLooper(), this::handle);
    }

    @Override public IBinder onBind(Intent i) { return new Messenger(work).getBinder(); }

    @Override public boolean onUnbind(Intent i) {
        stopSelf();
        Process.killProcess(Process.myPid());
        return false;
    }

    private boolean handle(Message m) {
        Bundle in = m.getData(), out = new Bundle();
        in.setClassLoader(getClassLoader());
        try {
            int w = in.getInt("w"), h = in.getInt("h");
            int[] px = new int[w * h];
            SharedMemory mem = in.getParcelable("px");
            ByteBuffer b = mem.mapReadOnly();
            b.order(java.nio.ByteOrder.nativeOrder()).asIntBuffer().get(px);
            SharedMemory.unmap(b);
            mem.close();
            // Bitmap memory is RGBA bytes, so red and blue arrive swapped.
            for (int i = 0; i < px.length; i++) { int c = px[i]; px[i] = c & 0xFF00FF00 | (c & 255) << 16 | c >> 16 & 255; }
            boolean stay = in.getBoolean("live");
            Ocr ocr = live;
            if (ocr == null) {
                if (stay) Process.setThreadPriority(5);
                ocr = new Ocr(new OrtNet(map("ocr/det.onnx"), map("ocr/rec.onnx"), stay), chars());
                if (stay) { ocr.remember(); live = ocr; }
                dict = new Dict(map("ja/words.dict"));
            }
            List<Ocr.Line> lines = ocr.run(px, w, h);
            out.putByteArray("text", Sentence.pack(Sentence.from(Blocks.group(lines), px, w, h, dict)));
        } catch (OutOfMemoryError e) {
            out.putString("error", "memory");
        } catch (Throwable e) {
            android.util.Log.e("Yomi", "read", e);
            out.putString("error", "error");
        }
        try {
            Message r = Message.obtain();
            r.setData(out);
            m.replyTo.send(r);
        } catch (Exception ignored) { }
        return true;
    }

    /** Models stay in the APK and are paged in from there, so they never count as app memory twice. */
    private ByteBuffer map(String name) throws Exception {
        try (AssetFileDescriptor f = getAssets().openFd(name); FileInputStream s = new FileInputStream(f.getFileDescriptor())) {
            return s.getChannel().map(FileChannel.MapMode.READ_ONLY, f.getStartOffset(), f.getLength());
        }
    }

    private String[] chars() throws Exception {
        try (InputStream in = getAssets().open("ocr/chars.txt")) {
            ByteArrayOutputStream o = new ByteArrayOutputStream(1 << 17);
            byte[] buf = new byte[1 << 14];
            for (int n; (n = in.read(buf)) > 0; ) o.write(buf, 0, n);
            return o.toString("UTF-8").split("\n");
        }
    }
}
