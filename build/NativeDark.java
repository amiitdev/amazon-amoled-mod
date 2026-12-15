package com.amazon.theme;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.RenderEffect;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;
import android.webkit.WebView;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.TextView;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;

/**
 * Darkens native (non-WebView) screens.
 *
 * Two complementary passes:
 *
 * 1. Per-view touch-ups: ship-light backgrounds become black and dark labels
 *    become light. Works for ordinary widgets that expose their drawables.
 *
 * 2. Window-level hue-preserving inversion (RenderEffect, API 31+). Some Amazon
 *    screens - the "Shop by category" menu, the sign-in flow - are drawn with a
 *    custom Canvas and expose no per-view colours at all. Inverting the window
 *    (invert + 180 deg hue rotation, so brand orange stays orange) darkens them;
 *    WebViews and photos get the same effect applied locally so they cancel out
 *    and keep their true colours.
 */
public final class NativeDark {

    private static final String TAG = "AMOLED";
    private static final int LIGHT_TEXT = 0xFFEDEDED;
    private static final int DIM_TEXT = 0xFFC7CBCF;
    private static final int ICON_TINT = 0xFFB4B8BC;

    private static final int TAG_HOOKED = 0x7f0f00fe;
    private static final int TAG_EFFECT = 0x7f0f00ff;
    private static final int TAG_THEME_BTN = 0x7f0f0101;

    private static RenderEffect sEffect;
    private static View sHost;
    private static boolean sRegistered;

    /** Live activities, so an accent change can repaint them immediately. */
    private static final List<WeakReference<Activity>> sActivities =
            Collections.synchronizedList(new ArrayList<WeakReference<Activity>>());

    private NativeDark() {
    }

    public static Activity activityOf(Context c) {
        while (c instanceof ContextWrapper) {
            if (c instanceof Activity) {
                return (Activity) c;
            }
            c = ((ContextWrapper) c).getBaseContext();
        }
        return null;
    }

    // ---------------------------------------------------------------- effects

    /**
     * Invert lightness while preserving hue: hueRotate(180) * invert.
     * Applying it twice returns (approximately) the original image.
     */
    private static RenderEffect effect() {
        if (sEffect != null) {
            return sEffect;
        }
        ColorMatrix invert = new ColorMatrix(new float[]{
                -1, 0, 0, 0, 255,
                0, -1, 0, 0, 255,
                0, 0, -1, 0, 255,
                0, 0, 0, 1, 0
        });
        // CSS hue-rotate(180deg): rotation about the luminance axis, which keeps
        // brand hues intact while lightness is flipped. ColorMatrix.setRotate()
        // rotates about a channel axis instead and turns everything red.
        ColorMatrix hue = new ColorMatrix(new float[]{
                -0.574f, 1.430f, 0.144f, 0, 0,
                0.426f, 0.430f, 0.144f, 0, 0,
                0.426f, 1.430f, -0.856f, 0, 0,
                0, 0, 0, 1, 0
        });
        invert.postConcat(hue);
        sEffect = RenderEffect.createColorFilterEffect(new ColorMatrixColorFilter(invert));
        return sEffect;
    }

    private static boolean supported() {
        return Build.VERSION.SDK_INT >= 31;
    }

    private static boolean isOurActivity(Activity a) {
        return a.getClass().getName().startsWith("com.amazon.theme.");
    }

    private static void applyWindowEffect(View v) {
        // Deprecated path: the container-scoped effect below is used instead.
    }

    /**
     * The content host is the frame that swaps between the WebView storefront and
     * native screens. Inverting only that subtree leaves the (already black)
     * app chrome alone, and web content is skipped entirely.
     */
    private static View contentHost(View decor) {
        // Fallback only: fragment-scoped host is preferred (see topFragmentView).
        if (decor == null) {
            return null;
        }
        try {
            return decor.findViewById(android.R.id.content);
        } catch (Throwable ignored) {
            return null;
        }
    }

    /**
     * View of the fragment currently on top. Inverting a fragment view keeps the
     * native app chrome (app bar, sub-nav, tabs) untouched, which a container-wide
     * inversion would flip to white.
     */
    private static View topFragmentView(Activity activity) {
        if (activity == null) {
            return null;
        }
        try {
            java.lang.reflect.Method getFm = activity.getClass().getMethod("getSupportFragmentManager");
            Object fm = getFm.invoke(activity);
            if (fm == null) {
                return null;
            }
            java.lang.reflect.Method getFragments = fm.getClass().getMethod("getFragments");
            Object res = getFragments.invoke(fm);
            if (!(res instanceof java.util.List)) {
                return null;
            }
            java.util.List<?> list = (java.util.List<?>) res;
            for (int i = list.size() - 1; i >= 0; i--) {
                Object f = list.get(i);
                if (f == null) {
                    continue;
                }
                Object v = f.getClass().getMethod("getView").invoke(f);
                if (v instanceof View && ((View) v).getVisibility() == View.VISIBLE
                        && ((View) v).getWidth() > 0) {
                    return (View) v;
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static void syncHostEffect(Activity activity, View decor) {
        if (!supported()) {
            return;
        }
        try {
            View host = topFragmentView(activity);
            if (host == null) {
                host = contentHost(decor);
            }
            if (host == null) {
                return;
            }
            sHost = host;
            // A WebView screen is already themed through CSS; inverting it would
            // only fight the stylesheet.
            if (containsWebView(host)) {
                if (host.getTag(TAG_EFFECT) != null) {
                    host.setRenderEffect(null);
                    host.setTag(TAG_EFFECT, null);
                }
                return;
            }
            if (host.getTag(TAG_EFFECT) == null) {
                host.setRenderEffect(effect());
                host.setTag(TAG_EFFECT, Boolean.TRUE);
            }
            counterApply(host);
        } catch (Throwable t) {
            Log.w(TAG, "host effect failed: " + t);
        }
    }

    private static boolean containsWebView(View v) {
        if (v instanceof WebView) {
            return true;
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                if (containsWebView(g.getChildAt(i))) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Media keeps true colours: a second, identical effect cancels the first. */
    private static void counterApply(View v) {
        if (!supported() || v == null) {
            return;
        }
        try {
            boolean media = v instanceof WebView || v instanceof ImageView;
            if (media) {
                v.setRenderEffect(effect());
                // children of a WebView are not app views; nothing else to do
                if (v instanceof WebView) {
                    return;
                }
            }
            if (v instanceof ViewGroup) {
                ViewGroup g = (ViewGroup) v;
                for (int i = 0; i < g.getChildCount(); i++) {
                    counterApply(g.getChildAt(i));
                }
            }
        } catch (Throwable ignored) {
        }
    }

    // ------------------------------------------------------------- lifecycle

    /** Registers once for every activity resumed in the process. */
    public static void install(Context context) {
        if (sRegistered || context == null) {
            return;
        }
        try {
            Context app = context.getApplicationContext();
            if (!(app instanceof Application)) {
                return;
            }
            sRegistered = true;
            ((Application) app).registerActivityLifecycleCallbacks(
                    new Application.ActivityLifecycleCallbacks() {
                        @Override
                        public void onActivityCreated(Activity activity, Bundle bundle) {
                        }

                        @Override
                        public void onActivityStarted(Activity activity) {
                        }

                        @Override
                        public void onActivityResumed(final Activity activity) {
                            if (isOurActivity(activity)) {
                                return;
                            }
                            track(activity, true);
                            hook(activity);
                        }

                        @Override
                        public void onActivityPaused(Activity activity) {
                        }

                        @Override
                        public void onActivityStopped(Activity activity) {
                        }

                        @Override
                        public void onActivitySaveInstanceState(Activity activity, Bundle bundle) {
                        }

                        @Override
                        public void onActivityDestroyed(Activity activity) {
                            track(activity, false);
                        }
                    });
            Log.i(TAG, "activity lifecycle hooks installed");
        } catch (Throwable t) {
            Log.w(TAG, "lifecycle install failed: " + t);
        }
    }

    private static void track(Activity activity, boolean add) {
        if (activity == null || isOurActivity(activity)) {
            return;
        }
        synchronized (sActivities) {
            Iterator<WeakReference<Activity>> it = sActivities.iterator();
            while (it.hasNext()) {
                Activity a = it.next().get();
                if (a == null || a == activity) {
                    it.remove();
                }
            }
            if (add) {
                sActivities.add(new WeakReference<Activity>(activity));
            }
        }
    }

    /**
     * Re-accent the native Theme button and re-run the per-view darkening pass
     * on every open screen. Called right after the user picks a new accent.
     */
    public static void refresh(final Context context) {
        if (context == null) {
            return;
        }
        Runnable job = new Runnable() {
            @Override
            public void run() {
                final int accent = AmoledTheme.accent(context);
                synchronized (sActivities) {
                    Iterator<WeakReference<Activity>> it = sActivities.iterator();
                    while (it.hasNext()) {
                        Activity a = it.next().get();
                        if (a == null || a.isFinishing() || a.getWindow() == null) {
                            it.remove();
                            continue;
                        }
                        try {
                            View decor = a.getWindow().getDecorView();
                            View tag = (View) decor.getTag(TAG_THEME_BTN);
                            if (tag instanceof TextView) {
                                TextView btn = (TextView) tag;
                                SpannableString label = new SpannableString("●  Theme");
                                label.setSpan(new ForegroundColorSpan(accent), 0, 1,
                                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                                btn.setText(label);
                                float d = a.getResources().getDisplayMetrics().density;
                                GradientDrawable bg = new GradientDrawable();
                                bg.setColor(0xE60A0A0A);
                                bg.setCornerRadius(Math.round(22 * d));
                                bg.setStroke(Math.max(1, Math.round(d)), accent);
                                btn.setBackground(bg);
                            }
                            apply(decor);
                        } catch (Throwable ignored) {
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

    /**
     * A native "Theme" shortcut on top of every screen, including custom-Canvas
     * native screens (e.g. Shop by category / Settings) that host no WebView and
     * therefore cannot receive the injected HTML entry point.
     */
    private static void addThemeButton(final Activity activity, View decor) {
        if (activity == null || decor == null || isOurActivity(activity)) {
            return;
        }
        try {
            if (decor.getTag(TAG_THEME_BTN) != null) {
                return;
            }
            if (!(decor instanceof ViewGroup)) {
                return;
            }
            final TextView btn = new TextView(activity);
            int accent = AmoledTheme.accent(activity);
            SpannableString label = new SpannableString("●  Theme");
            label.setSpan(new ForegroundColorSpan(accent), 0, 1,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            btn.setText(label);
            btn.setTextColor(LIGHT_TEXT);
            btn.setTextSize(13);
            btn.setGravity(Gravity.CENTER);
            int pad = Math.round(10 * activity.getResources().getDisplayMetrics().density);
            btn.setPadding(pad, pad / 2, pad, pad / 2);
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(0xE60A0A0A);
            bg.setCornerRadius(Math.round(22
                    * activity.getResources().getDisplayMetrics().density));
            bg.setStroke(Math.max(1,
                    Math.round(activity.getResources().getDisplayMetrics().density)), accent);
            btn.setBackground(bg);
            btn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    try {
                        activity.startActivity(new Intent(activity, ThemeChooserActivity.class));
                    } catch (Throwable ignored) {
                    }
                }
            });
            int right = Math.round(12 * activity.getResources().getDisplayMetrics().density);
            int bottom = Math.round(92 * activity.getResources().getDisplayMetrics().density);
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM | Gravity.END);
            lp.rightMargin = right;
            lp.bottomMargin = bottom;
            ((ViewGroup) decor).addView(btn, lp);
            decor.setTag(TAG_THEME_BTN, btn);
        } catch (Throwable t) {
            Log.w(TAG, "theme button failed: " + t);
        }
    }

    /** Hooks one activity: view-tree repaint plus window inversion. */
    public static void hook(final Activity activity) {
        if (activity == null || isOurActivity(activity)) {
            return;
        }
        try {
            if (activity.getWindow() == null) {
                return;
            }
            final View decor = activity.getWindow().getDecorView();
            if (decor == null) {
                return;
            }
            addThemeButton(activity, decor);
            if (decor.getTag(TAG_HOOKED) == null) {
                decor.setTag(TAG_HOOKED, Boolean.TRUE);
                decor.getViewTreeObserver().addOnGlobalLayoutListener(
                        new ViewTreeObserver.OnGlobalLayoutListener() {
                            private long last;

                            @Override
                            public void onGlobalLayout() {
                                long now = System.currentTimeMillis();
                                if (now - last < 400) {
                                    return;
                                }
                                last = now;
                                syncHostEffect(activity, decor);
                                apply(decor);
                            }
                        });
            }
            decor.post(new Runnable() {
                @Override
                public void run() {
                    syncHostEffect(activity, decor);
                    apply(decor);
                }
            });
        } catch (Throwable t) {
            Log.w(TAG, "hook failed: " + t);
        }
    }

    // ------------------------------------------------------------ per-view pass

    private static double luminance(int c) {
        return (0.2126 * Color.red(c) + 0.7152 * Color.green(c) + 0.0722 * Color.blue(c)) / 255.0;
    }

    private static double saturation(int c) {
        int max = Math.max(Color.red(c), Math.max(Color.green(c), Color.blue(c)));
        int min = Math.min(Color.red(c), Math.min(Color.green(c), Color.blue(c)));
        return max == 0 ? 0 : (max - min) / (double) max;
    }

    private static int drawableColor(Drawable d) {
        try {
            if (d instanceof ColorDrawable) {
                return ((ColorDrawable) d).getColor();
            }
            if (d instanceof GradientDrawable) {
                android.content.res.ColorStateList cs = ((GradientDrawable) d).getColor();
                return cs != null ? cs.getDefaultColor() : 0;
            }
        } catch (Throwable ignored) {
        }
        return 0;
    }

    private static void darkenBackground(View v) {
        Drawable d = v.getBackground();
        if (d == null) {
            return;
        }
        int c = drawableColor(d);
        if (Color.alpha(c) < 40) {
            return;
        }
        double l = luminance(c);
        if (l <= 0.32) {
            return;
        }
        int target = l > 0.70 ? Color.BLACK : 0xFF0A0A0A;
        try {
            Drawable m = d.mutate();
            if (m instanceof GradientDrawable) {
                ((GradientDrawable) m).setColor(target);
                return;
            }
            if (m instanceof ColorDrawable) {
                ((ColorDrawable) m).setColor(target);
                return;
            }
        } catch (Throwable ignored) {
        }
        v.setBackgroundColor(target);
    }

    private static void lightenText(TextView tv) {
        try {
            int c = tv.getCurrentTextColor();
            if (saturation(c) <= 0.35 && luminance(c) < 0.45) {
                tv.setTextColor(luminance(c) < 0.14 ? LIGHT_TEXT : DIM_TEXT);
            }
            if (tv instanceof EditText) {
                tv.setHintTextColor(0xFF8A8F94);
            }
        } catch (Throwable ignored) {
        }
    }

    private static void tintIcon(View v) {
        if (!(v instanceof ImageView)) {
            return;
        }
        ImageView iv = (ImageView) v;
        try {
            Drawable d = iv.getDrawable();
            if (d == null || d instanceof BitmapDrawable) {
                return;
            }
            if (iv.getColorFilter() != null) {
                return;
            }
            iv.setColorFilter(ICON_TINT);
        } catch (Throwable ignored) {
        }
    }

    public static void apply(View root) {
        if (root == null) {
            return;
        }
        try {
            // A subtree carrying the inversion effect must not be repainted:
            // black would come back as white.
            if (root.getTag(TAG_EFFECT) != null) {
                return;
            }
            darkenBackground(root);
            if (root instanceof TextView) {
                lightenText((TextView) root);
            } else if (!(root instanceof WebView)) {
                tintIcon(root);
            }
            if (root instanceof ViewGroup) {
                ViewGroup g = (ViewGroup) root;
                for (int i = 0; i < g.getChildCount(); i++) {
                    apply(g.getChildAt(i));
                }
            }
        } catch (Throwable ignored) {
        }
    }

    /** Called from the WebView hook: installs global hooks and darkens now. */
    public static void attach(Activity activity) {
        if (activity == null) {
            return;
        }
        install(activity.getApplicationContext());
        hook(activity);
    }
}
