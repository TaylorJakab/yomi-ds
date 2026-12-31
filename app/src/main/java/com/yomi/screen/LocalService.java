package com.yomi.screen;

import android.annotation.SuppressLint;
import android.app.Service;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Message;
import android.os.Messenger;
import android.os.Process;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import org.json.JSONArray;

import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** The offline translator, in a process that exists only while it is being used. */
public class LocalService extends Service {
    private final Handler main = new Handler(Looper.getMainLooper(), this::handle);
    private final Map<Integer, Messenger> waiting = new HashMap<>();
    private final List<String> early = new ArrayList<>();
    private WebView web;
    private boolean loaded;
    private int seq;

    @SuppressLint("SetJavaScriptEnabled")
    @Override public void onCreate() {
        super.onCreate();
        WebView.setDataDirectorySuffix("local");
        web = new WebView(this);
        web.getSettings().setJavaScriptEnabled(true);
        web.addJavascriptInterface(this, "Yomi");
        web.setWebViewClient(new WebViewClient() {
            @Override public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
                String p = r.getUrl().getPath();
                String type = p.endsWith(".html") ? "text/html" : p.endsWith(".js") ? "text/javascript" : "application/octet-stream";
                try { return new WebResourceResponse(type, type.startsWith("text") ? "utf-8" : null, getAssets().open("mt" + p)); }
                catch (Exception e) { return new WebResourceResponse("text/plain", "utf-8", 404, "Not found", null, new ByteArrayInputStream(new byte[0])); }
            }
            @Override public void onPageFinished(WebView v, String u) {
                loaded = true;
                for (String s : early) web.evaluateJavascript(s, null);
                early.clear();
            }
            @Override public boolean onRenderProcessGone(WebView v, android.webkit.RenderProcessGoneDetail d) {
                Process.killProcess(Process.myPid());
                return true;
            }
        });
        web.loadUrl("https://yomi.local/local.html");
    }

    @Override public IBinder onBind(Intent i) { return new Messenger(main).getBinder(); }

    @Override public boolean onUnbind(Intent i) {
        web.destroy();
        stopSelf();
        main.postDelayed(() -> Process.killProcess(Process.myPid()), 300);
        return false;
    }

    private boolean handle(Message m) {
        int id = ++seq;
        waiting.put(id, m.replyTo);
        String js = "run(" + id + "," + new JSONArray(m.getData().getStringArrayList("lines")) + ")";
        if (loaded) web.evaluateJavascript(js, null); else early.add(js);
        return true;
    }

    @JavascriptInterface public void done(int id, String out) {
        main.post(() -> {
            Bundle b = new Bundle();
            try {
                JSONArray a = new JSONArray(out);
                ArrayList<String> l = new ArrayList<>();
                for (int i = 0; i < a.length(); i++) l.add(a.getString(i));
                b.putStringArrayList("lines", l);
            } catch (Exception ignored) { }
            try {
                Message r = Message.obtain();
                r.setData(b);
                waiting.remove(id).send(r);
            } catch (Exception ignored) { }
        });
    }
}
