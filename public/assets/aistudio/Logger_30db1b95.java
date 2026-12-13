package com.premium.musetool;

import android.os.Handler;
import android.os.Looper;
import android.widget.TextView;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class Logger {
    private static TextView logView;
    private static Handler handler = new Handler(Looper.getMainLooper());
    private static SimpleDateFormat fmt = new SimpleDateFormat("HH:mm:ss", Locale.US);

    public static void attach(TextView v) { logView = v; }
    
    public static void clear() {
        handler.post(new Runnable() {
            @Override public void run() { if (logView != null) logView.setText(""); }
        });
    }
    
    public static void log(final String line) {
        String ts = fmt.format(new Date());
        final String full = "[" + ts + "] " + line;
        handler.post(new Runnable() {
            @Override public void run() {
                if (logView != null) logView.append(full + "\n");
            }
        });
    }
    
    public static void success(String l) { log("✔ " + l); }
    public static void fail(String l) { log("✘ " + l); }
    public static void info(String l) { log("• " + l); }
}