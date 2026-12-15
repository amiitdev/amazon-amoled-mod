package com.amazon.theme;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.drawable.ColorDrawable;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.View;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebView;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;

/**
 * AMOLED dark-theme engine for the Amazon shopping app.
 *
 * The theme itself lives in assets/amoled/theme.js so it can be iterated without
 * touching Java. This class loads it once, substitutes the selected accent and
 * the current page URL, and pushes it into every WebView after each page load.
 * Choice is persisted in SharedPreferences, so switching accent needs no rebuild.
 *
 * A small JavascriptInterface is attached to each WebView so injected UI (the
 * "Theme" row on the Settings page and the floating shortcut) can open the
 * chooser from inside the app instead of relying on the separate launcher icon.
 */
public final class AmoledTheme {

    public static final String PREFS = "amoled_theme";
    public static final String KEY = "accent_index";
    private static final String TAG = "AMOLED";
    private static final String ASSET = "amoled/theme.js";
    private static final String BRIDGE = "AmoledBridge";
    private static final int TAG_BRIDGE = 0x7f0f0100;
    private static final int TAG_REGISTERED = 0x7f0f0102;
    private static final int TAG_SHADE = 0x7f0f0103;

    // Live WebViews are tracked so a new accent can be pushed into screens that
    // are already open, instead of waiting for a reload/app restart.
    private static final List<WeakReference<WebView>> sViews =
            Collections.synchronizedList(new ArrayList<WeakReference<WebView>>());

    public static final String[] NAMES = {
        "Amazon Amber", "Cyber Cyan", "Emerald Green", "Ultra Violet", "Crimson Red"
    };

    public static final int[] COLORS = {
        0xFFFF9900, 0xFF00E5FF, 0xFF00E676, 0xFFB388FF, 0xFFFF1744
    };

    private static final int[] HUE = {0, 120, 95, 250, 330};

    private static String sTemplate;
    private static boolean sDebugEnabled;
    private static boolean sLoggedTemplate;

    private AmoledTheme() {
    }

    public static int index(Context context) {
        if (context == null) {
            return 0;
        }
        try {
            SharedPreferences sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            int i = sp.getInt(KEY, 0);
            return (i < 0 || i >= COLORS.length) ? 0 : i;
        } catch (Throwable t) {
            return 0;
        }
    }

    public static int accent(Context context) {
        return COLORS[index(context)];
    }

    public static void setIndex(Context context, int i) {
        try {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .edit().putInt(KEY, i).apply();
        } catch (Throwable ignored) {
        }
    }

    /** Bridge exposed to page JavaScript as window.AmoledBridge. */
    public static final class Bridge {
        private final Activity activity;

        Bridge(Activity activity) {
            this.activity = activity;
        }

        @JavascriptInterface
        public void openTheme() {
            if (activity == null) {
                return;
            }
            activity.runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    try {
                        activity.startActivity(new Intent(activity, ThemeChooserActivity.class));
                    } catch (Throwable t) {
                        Log.w(TAG, "openTheme failed: " + t);
                    }
                }
            });
        }

        @JavascriptInterface
        public String accentName() {
            return NAMES[index(activity)];
        }

        @JavascriptInterface
        public int accentColor() {
            return accent(activity);
        }
    }

    private static String template(Context context) {
        if (sTemplate != null) {
            return sTemplate;
        }
        InputStream in = null;
        try {
            in = context.getAssets().open(ASSET);
            ByteArrayOutputStream bos = new ByteArrayOutputStream(16384);
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                bos.write(buf, 0, n);
            }
            sTemplate = bos.toString("UTF-8");
        } catch (Throwable t) {
            Log.w(TAG, "theme asset missing: " + t);
            sTemplate = "";
        } finally {
            if (in != null) {
                try {
                    in.close();
                } catch (Throwable ignored) {
                }
            }
        }
        return sTemplate;
    }

    /**
     * Called from WebViewClient.onPageStarted, long before onPageFinished.
     * Amazon's HTML ships white backgrounds, so the WebView paints white while
     * the document is still loading. A black overlay (drawn on the WebView
     * itself, not added to its parent) hides that flash; inject() removes it
     * once the dark stylesheet is in place.
     */
    public static void prepare(WebView view) {
        if (view == null) {
            return;
        }
        try {
            view.setBackgroundColor(0xFF000000);
            if (view.getTag(TAG_SHADE) != null) {
                return;
            }
            final ColorDrawable shade = new ColorDrawable(0xFF000000);
            shade.setBounds(0, 0, view.getWidth(), view.getHeight());
            view.getOverlay().add(shade);
            view.setTag(TAG_SHADE, shade);
            view.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
                @Override
                public void onLayoutChange(View v, int l, int t, int r, int b,
                                           int ol, int ot, int or_, int ob) {
                    shade.setBounds(0, 0, v.getWidth(), v.getHeight());
                }
            });
            // Safety valve: never leave a permanently black screen if a page
            // fails to finish loading.
            view.postDelayed(new Runnable() {
                @Override
                public void run() {
                    clearShade(view);
                }
            }, 12000);
        } catch (Throwable ignored) {
        }
    }

    private static void clearShade(WebView view) {
        try {
            Object tag = view.getTag(TAG_SHADE);
            if (tag instanceof ColorDrawable) {
                view.getOverlay().remove((ColorDrawable) tag);
                view.setTag(TAG_SHADE, null);
            }
        } catch (Throwable ignored) {
        }
    }

    private static void register(WebView view) {
        if (view == null || view.getTag(TAG_REGISTERED) != null) {
            return;
        }
        synchronized (sViews) {
            for (WeakReference<WebView> ref : sViews) {
                if (ref.get() == view) {
                    view.setTag(TAG_REGISTERED, Boolean.TRUE);
                    return;
                }
            }
            sViews.add(new WeakReference<WebView>(view));
        }
        view.setTag(TAG_REGISTERED, Boolean.TRUE);
    }

    /**
     * Push the currently selected accent into every WebView that is open right
     * now. Safe to call from any thread; WebView calls are marshalled to UI.
     */
    public static void refresh(final Context context) {
        if (context == null) {
            return;
        }
        Runnable job = new Runnable() {
            @Override
            public void run() {
                int i = index(context);
                String hex = String.format("#%06X", COLORS[i] & 0xFFFFFF);
                // Inline styles are already applied, so re-running the whole
                // engine would not help: call the in-place updater instead.
                final String js = "if(window.__amoledUpdate){window.__amoledUpdate("
                        + quote(hex) + "," + HUE[i] + ");}";
                synchronized (sViews) {
                    Iterator<WeakReference<WebView>> it = sViews.iterator();
                    while (it.hasNext()) {
                        WebView v = it.next().get();
                        if (v == null) {
                            it.remove();
                            continue;
                        }
                        try {
                            v.evaluateJavascript(js, null);
                        } catch (Throwable ignored) {
                            it.remove();
                        }
                    }
                }
            }
        };
        if (Looper.myLooper() == Looper.getMainLooper()) {
            job.run();
        } else {
            new Handler(Looper.getMainLooper()).post(job);
        }
    }

    /** Minimal JSON string escaping for the URL passed into JavaScript. */
    private static String quote(String s) {
        StringBuilder b = new StringBuilder(s.length() + 2).append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"': b.append("\\\""); break;
                case '\\': b.append("\\\\"); break;
                case '\n': b.append("\\n"); break;
                case '\r': b.append("\\r"); break;
                case '\t': b.append("\\t"); break;
                default:
                    if (c < 0x20) {
                        b.append(String.format("\\u%04x", (int) c));
                    } else {
                        b.append(c);
                    }
            }
        }
        return b.append('"').toString();
    }

    /** Entry point: called from every WebViewClient.onPageFinished. */
    public static void inject(WebView view) {
        if (view == null) {
            return;
        }
        register(view);
        try {
            if (!sDebugEnabled) {
                sDebugEnabled = true;
                WebView.setWebContentsDebuggingEnabled(true);
            }
            Context ctx = view.getContext();
            final int i = index(ctx);
            String js = template(ctx);
            if (js.length() == 0) {
                return;
            }
            if (!sLoggedTemplate) {
                sLoggedTemplate = true;
                Log.i(TAG, "theme engine loaded (" + js.length() + " bytes)");
            }
            try {
                NativeDark.attach(NativeDark.activityOf(ctx));
            } catch (Throwable ignored) {
            }
            // One bridge per WebView so the injected in-app UI can open the chooser.
            try {
                if (view.getTag(TAG_BRIDGE) == null) {
                    Activity act = NativeDark.activityOf(ctx);
                    if (act != null) {
                        view.addJavascriptInterface(new Bridge(act), BRIDGE);
                        view.setTag(TAG_BRIDGE, Boolean.TRUE);
                    }
                }
            } catch (Throwable t) {
                Log.w(TAG, "bridge attach failed: " + t);
            }
            String url = "";
            try {
                String u = view.getUrl();
                if (u != null) {
                    url = u;
                }
            } catch (Throwable ignored) {
            }
            js = js.replace("__ACCENT__", String.format("#%06X", COLORS[i] & 0xFFFFFF))
                   .replace("__HUE__", Integer.toString(HUE[i]))
                   .replace("__URL__", quote(url));
            view.evaluateJavascript(js, new ValueCallback<String>() {
                @Override
                public void onReceiveValue(String value) {
                    clearShade(view);
                    Log.i(TAG, "theme result=" + value);
                }
            });
        } catch (Throwable t) {
            Log.w(TAG, "inject failed: " + t);
        }
    }
}
