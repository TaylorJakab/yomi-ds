package com.yomi.screen;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Message;
import android.os.Messenger;

/** One question to a helper process. Letting go of it ends that process. Main thread only. */
final class Call implements ServiceConnection {
    /** null means the helper died or took too long */
    interface Reply { void got(Bundle b); }

    private final Handler main;
    private final Context c;
    private final long limit;
    private Messenger to;
    private Bundle ask, sent;
    private final Intent what;
    private boolean retried;
    private Reply reply;
    private boolean bound;
    private final Runnable late = this::lost;

    /** Starts the helper right away, so it can warm up while the picture is taken. */
    Call(Class<?> service, long limitMs) {
        c = App.self;
        limit = limitMs;
        main = new Handler(Looper.getMainLooper(), m -> {
            Reply r = reply;
            reply = null;
            main().removeCallbacks(late);
            if (r != null) r.got(m.getData());
            return true;
        });
        what = new Intent(c, service);
        bound = c.bindService(what, this, Context.BIND_AUTO_CREATE);
    }

    private Handler main() { return main; }
    boolean alive() { return bound; }

    void send(Bundle b, Reply r) {
        reply = r;
        ask = b;
        main.postDelayed(late, limit);
        if (!bound) main.post(late); else flush();
    }

    private void flush() {
        if (to == null || ask == null) return;
        Message m = Message.obtain();
        m.setData(ask);
        m.replyTo = new Messenger(main);
        sent = ask;
        ask = null;
        try { to.send(m); } catch (Exception e) { lost(); }
    }

    void end() {
        reply = null;
        ask = null;
        to = null;
        main.removeCallbacksAndMessages(null);
        if (bound) { bound = false; try { c.unbindService(this); } catch (Exception ignored) { } }
    }

    private void lost() {
        Reply r = reply;
        end();
        if (r != null) r.got(null);
    }

    @Override public void onServiceConnected(ComponentName n, IBinder b) { to = new Messenger(b); flush(); }
    /** The helper went away without answering. Try once more: it may have been the previous one shutting down. */
    @Override public void onServiceDisconnected(ComponentName n) {
        to = null;
        if (retried) { lost(); return; }
        retried = true;
        if (ask == null && reply != null) ask = sent;
        try { c.unbindService(this); } catch (Exception ignored) { }
        bound = c.bindService(what, this, Context.BIND_AUTO_CREATE);
    }
}
