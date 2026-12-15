package com.amazon.theme;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/**
 * Tiny chooser surfaced as its own launcher icon ("AMOLED Theme").
 * Writes the accent preference; the injected WebView CSS reads it on next load.
 */
public class ThemeChooserActivity extends Activity {

    private LinearLayout list;
    private LinearLayout preview;
    private TextView previewTitle;
    private TextView previewPrice;
    private TextView previewButton;

    private static int dp(Activity a, int v) {
        return Math.round(v * a.getResources().getDisplayMetrics().density);
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Color.BLACK);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.BLACK);
        root.setPadding(dp(this, 24), dp(this, 32), dp(this, 24), dp(this, 32));
        scroll.addView(root, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView title = new TextView(this);
        title.setText("AMOLED Theme");
        title.setTextColor(Color.WHITE);
        title.setTextSize(26);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        root.addView(title);

        TextView sub = new TextView(this);
        sub.setText("Pure black surfaces with your pick of accent. Applies to the Amazon storefront on the next page load.");
        sub.setTextColor(0xFF9AA0A6);
        sub.setTextSize(13);
        sub.setPadding(0, dp(this, 8), 0, dp(this, 24));
        root.addView(sub);

        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        root.addView(list);

        root.addView(sectionLabel("Preview"));
        preview = new LinearLayout(this);
        preview.setOrientation(LinearLayout.VERTICAL);
        preview.setPadding(dp(this, 16), dp(this, 16), dp(this, 16), dp(this, 16));
        preview.setBackgroundColor(Color.BLACK);
        GradientDrawable border = new GradientDrawable();
        border.setColor(Color.BLACK);
        border.setCornerRadius(dp(this, 14));
        border.setStroke(dp(this, 1), 0xFF2A2A2A);
        preview.setBackground(border);

        previewTitle = new TextView(this);
        previewTitle.setText("Echo Dot (5th Gen) | Smart speaker with Alexa");
        previewTitle.setTextColor(0xFFEDEDED);
        previewTitle.setTextSize(15);
        preview.addView(previewTitle);

        previewPrice = new TextView(this);
        previewPrice.setText("₹4,499  M.R.P: ₹5,999 (25% off)");
        previewPrice.setTextSize(17);
        previewPrice.setPadding(0, dp(this, 10), 0, dp(this, 14));
        preview.addView(previewPrice);

        previewButton = new TextView(this);
        previewButton.setText("Add to cart");
        previewButton.setTextSize(14);
        previewButton.setGravity(Gravity.CENTER);
        previewButton.setTextColor(Color.BLACK);
        previewButton.setPadding(dp(this, 18), dp(this, 10), dp(this, 18), dp(this, 10));
        preview.addView(previewButton);

        root.addView(preview);

        TextView foot = new TextView(this);
        foot.setText("\nSelection is saved instantly and pushed to every open screen - no reload needed.");
        foot.setTextColor(0xFF9AA0A6);
        foot.setTextSize(12);
        root.addView(foot);

        setContentView(scroll);
        buildList();
    }

    private TextView sectionLabel(String text) {
        TextView t = new TextView(this);
        t.setText(text.toUpperCase());
        t.setTextColor(0xFF6E7378);
        t.setTextSize(11);
        t.setLetterSpacing(0.12f);
        t.setPadding(0, dp(this, 8), 0, dp(this, 10));
        return t;
    }

    private void buildList() {
        list.removeAllViews();
        int selected = AmoledTheme.index(this);
        for (int i = 0; i < AmoledTheme.NAMES.length; i++) {
            final int idx = i;
            boolean on = (i == selected);

            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(this, 14), dp(this, 14), dp(this, 14), dp(this, 14));

            GradientDrawable rowBg = new GradientDrawable();
            rowBg.setColor(on ? 0xFF141414 : Color.BLACK);
            rowBg.setCornerRadius(dp(this, 12));
            rowBg.setStroke(dp(this, on ? 2 : 1), on ? AmoledTheme.COLORS[i] : 0xFF232323);
            row.setBackground(rowBg);

            View dot = new View(this);
            GradientDrawable circle = new GradientDrawable();
            circle.setShape(GradientDrawable.OVAL);
            circle.setColor(AmoledTheme.COLORS[i]);
            dot.setBackground(circle);
            LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(dp(this, 26), dp(this, 26));
            dotLp.rightMargin = dp(this, 16);
            row.addView(dot, dotLp);

            TextView name = new TextView(this);
            name.setText(AmoledTheme.NAMES[i]);
            name.setTextColor(Color.WHITE);
            name.setTextSize(16);
            LinearLayout.LayoutParams nameLp = new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            row.addView(name, nameLp);

            TextView hex = new TextView(this);
            hex.setText(String.format("#%06X", AmoledTheme.COLORS[i] & 0xFFFFFF));
            hex.setTextColor(0xFF6E7378);
            hex.setTextSize(12);
            hex.setTypeface(Typeface.MONOSPACE);
            row.addView(hex);

            if (on) {
                TextView check = new TextView(this);
                check.setText("  \u2713");
                check.setTextColor(AmoledTheme.COLORS[i]);
                check.setTextSize(18);
                row.addView(check);
            }

            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rowLp.bottomMargin = dp(this, 10);
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    AmoledTheme.setIndex(ThemeChooserActivity.this, idx);
                    // Push the new accent into open WebViews and native screens
                    // before closing, so the change is visible right away.
                    AmoledTheme.refresh(ThemeChooserActivity.this);
                    NativeDark.refresh(ThemeChooserActivity.this);
                    buildList();
                    updatePreview();
                    Toast.makeText(ThemeChooserActivity.this,
                            AmoledTheme.NAMES[idx] + " applied", Toast.LENGTH_SHORT).show();
                    finish();
                }
            });
            list.addView(row, rowLp);
        }
        updatePreview();
    }

    private void updatePreview() {
        int accent = AmoledTheme.accent(this);
        previewPrice.setTextColor(accent);
        GradientDrawable pill = new GradientDrawable();
        pill.setColor(accent);
        pill.setCornerRadius(dp(this, 24));
        previewButton.setBackground(pill);
    }
}
