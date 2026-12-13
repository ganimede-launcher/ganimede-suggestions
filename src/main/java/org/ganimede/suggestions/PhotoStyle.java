package org.ganimede.suggestions;

import android.app.Activity;
import android.os.Build;
import android.graphics.Color;
import android.graphics.Insets;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.content.Context;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.content.res.TypedArray;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.content.res.ColorStateList;
import android.os.Bundle;
import android.view.ContextThemeWrapper;
import android.widget.TextView;

import java.util.Locale;

/** Only the closed style keys of CONTRACT.md §3; all missing values come from DeviceDefault. */
final class PhotoStyle {
    final Context context;
    final int scrim, sheet, card, text, ripple, accent, accentText, onAccent;
    private final Typeface face;
    private final boolean defaultFont;

    PhotoStyle(Context host, Bundle given) {
        Bundle style = given == null ? new Bundle() : given;
        String lang = style.getString("lang", "");
        Configuration configuration = new Configuration(host.getResources().getConfiguration());
        if (lang.matches("en|it|fr|es|pt")) configuration.setLocale(Locale.forLanguageTag(lang));
        context = new ContextThemeWrapper(host.createConfigurationContext(configuration), host.getTheme());
        int background = color(android.R.attr.colorBackground);
        scrim = style.getInt("scrim", background);
        sheet = style.getInt("sheet", background);
        card = style.getInt("card", color(android.R.attr.colorBackgroundFloating));
        text = style.getInt("text", color(android.R.attr.textColorPrimary));
        ripple = style.getInt("ripple", color(android.R.attr.colorControlHighlight));
        accent = style.getInt("accent", color(android.R.attr.colorAccent));
        accentText = style.getInt("accentText", accent);
        onAccent = style.getInt("onAccent", color(android.R.attr.textColorPrimaryInverse));
        String family = style.getString("fontFamily", "sans-serif");
        defaultFont = "sans-serif".equals(family) && !style.containsKey("fontAsset");
        Typeface font = Typeface.create(family, Typeface.NORMAL);
        String asset = style.getString("fontAsset");
        if (asset != null && host.getPackageManager().checkSignatures(host.getPackageName(), "org.ganimede.launcher")
                == PackageManager.SIGNATURE_MATCH) {
            try {
                Context launcher = host.createPackageContext("org.ganimede.launcher", 0);
                Typeface.Builder builder = new Typeface.Builder(launcher.getAssets(), asset)
                        .setWeight(Math.max(1, Math.min(1000, style.getInt("fontWeight", 400))));
                String axes = style.getString("fontAxes", "");
                if (!axes.isEmpty()) builder.setFontVariationSettings(axes);
                Typeface loaded = builder.build();
                if (loaded != null) font = loaded;
            } catch (PackageManager.NameNotFoundException | RuntimeException e) {
                // The system family is the contract's fallback for an unavailable font.
            }
        }
        face = font;
    }

    static void window(Activity host) {
        if (Build.VERSION.SDK_INT >= 30) host.getWindow().setDecorFitsSystemWindows(false);
        else host.getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                | (host.getWindow().getDecorView().getSystemUiVisibility()
                    & (View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR)));
        if (Build.VERSION.SDK_INT >= 29) {
            host.getWindow().setStatusBarContrastEnforced(false);
            host.getWindow().setNavigationBarContrastEnforced(false);
        }
    }

    void insets(Activity host, View root) {
        root.setOnApplyWindowInsetsListener((v, in) -> {
            boolean lightIconsBackground = Color.luminance(text) < 0.5;
            if (Build.VERSION.SDK_INT >= 30) {
                Insets safe = Insets.max(in.getInsetsIgnoringVisibility(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout()),
                        in.getInsets(WindowInsets.Type.mandatorySystemGestures()));
                root.setPadding(safe.left, safe.top, safe.right, safe.bottom);
                WindowInsetsController controller = root.getWindowInsetsController();
                int lightBars = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                if (controller != null) controller.setSystemBarsAppearance(lightIconsBackground ? lightBars : 0, lightBars);
            } else {
                root.setPadding(in.getSystemWindowInsetLeft(), in.getSystemWindowInsetTop(),
                        in.getSystemWindowInsetRight(), in.getSystemWindowInsetBottom());
                View decor = host.getWindow().getDecorView();
                int lightBars = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
                decor.setSystemUiVisibility((decor.getSystemUiVisibility() & ~lightBars) | (lightIconsBackground ? lightBars : 0));
            }
            return in;
        });
    }

    private int color(int attribute) {
        TypedArray values = context.obtainStyledAttributes(new int[] {attribute});
        try { return values.getColor(0, 0); }
        finally { values.recycle(); }
    }

    int dp(float value) { return Math.round(value * context.getResources().getDisplayMetrics().density); }

    TextView text(String value, int size, int color, boolean medium) {
        TextView view = new TextView(context);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        view.setTypeface(defaultFont && medium ? Typeface.create("sans-serif-medium", Typeface.NORMAL) : face);
        return view;
    }

    GradientDrawable round(int color, int radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(radius));
        return shape;
    }

    RippleDrawable button(int color, int radius) {
        return new RippleDrawable(ColorStateList.valueOf(ripple), round(color, radius), round(0xFFFFFFFF, radius));
    }
}
