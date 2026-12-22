package com.despertadorflash;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

/** Static feature preview. No capture, recognition or permission requests. */
public final class LipReadingPreviewActivity extends Activity {
    private int dp(int value) { return AuroraDesign.dp(this, value); }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        ScrollView scroll = new ScrollView(this);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(16), dp(12), dp(16), dp(24));
        scroll.addView(page);
        ViewCompat.setOnApplyWindowInsetsListener(scroll, (view, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars()
                    | WindowInsetsCompat.Type.displayCutout());
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });
        AuroraDesign.heading(page, getString(R.string.lips_title), this::finish);
        LinearLayout.LayoutParams icon = new LinearLayout.LayoutParams(dp(76), dp(76));
        icon.gravity = Gravity.CENTER_HORIZONTAL;
        page.addView(new NeonHomeIcon(this, NeonHomeIcon.LIPS), icon);
        TextView status = text(R.string.lips_soon, 20, AuroraDesign.CYAN);
        status.setGravity(Gravity.CENTER);
        status.setTypeface(Typeface.DEFAULT_BOLD);
        page.addView(status);
        TextView intro = text(R.string.lips_intro, 18, Color.WHITE);
        intro.setGravity(Gravity.CENTER);
        intro.setPadding(0, dp(8), 0, dp(16));
        page.addView(intro);

        LinearLayout features = new LinearLayout(this);
        features.setOrientation(LinearLayout.VERTICAL);
        AuroraDesign.panel(features, 0xff101c2a, 0xff14101f);
        feature(features, R.string.lips_captions, R.string.lips_captions_detail);
        feature(features, R.string.lips_noise, R.string.lips_noise_detail);
        feature(features, R.string.lips_silent, R.string.lips_silent_detail);
        page.addView(features);
        TextView privacy = text(R.string.lips_privacy, 16, AuroraDesign.SOFT);
        privacy.setPadding(dp(4), dp(16), dp(4), 0);
        page.addView(privacy);
        setContentView(AuroraDesign.menuFrame(this, scroll));
    }

    private void feature(LinearLayout parent, int title, int description) {
        TextView heading = text(title, 18, AuroraDesign.CYAN);
        heading.setTypeface(Typeface.DEFAULT_BOLD);
        ViewCompat.setAccessibilityHeading(heading, true);
        heading.setPadding(0, parent.getChildCount() == 0 ? 0 : dp(18), 0, dp(4));
        parent.addView(heading);
        parent.addView(text(description, 17, Color.WHITE));
    }

    private TextView text(int resource, int size, int color) {
        TextView label = new TextView(this);
        label.setText(resource);
        label.setTextSize(size);
        label.setTextColor(color);
        label.setLineSpacing(0, 1.1f);
        return label;
    }
}
