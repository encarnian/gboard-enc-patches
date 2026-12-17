package dev.custom.gboardpatches.ui;

import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.graphics.Typeface;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * Selector dialog for Frosted & Liquid Glass optical style:
 *   0 = Liquid Glass (live blur + curved specular rim, top meniscus refraction glow, glass sheen)
 *   1 = Classic Frosted (clean live behind-keyboard blur + translucent surfaces)
 */
public final class GlassStyleDialog {

    private static final String[] TITLES = new String[] {
        "Liquid Glass",
        "Classic Frosted"
    };

    private static final String[] DESCS = new String[] {
        "Live behind-keyboard blur with curved specular glass rim, top refraction meniscus glow, glass sheen, and optional glossy keycaps",
        "Clean live behind-keyboard Gaussian blur with uniform translucent surfaces and zero specular overlays"
    };

    private GlassStyleDialog() {}

    public static void show(final Context context, final Object preference) {
        if (context == null) return;

        int initial = GlideTrailPreferences.getPrefInt(
            context, GlideTrailPreferences.PREF_GLASS_STYLE, FrostedGlassRuntime.STYLE_LIQUID_GLASS);
        if (initial < 0 || initial > 1) initial = FrostedGlassRuntime.STYLE_LIQUID_GLASS;
        final int[] selected = new int[] { initial };

        ScrollView scroll = new ScrollView(context);
        LinearLayout layout = new LinearLayout(context);
        layout.setOrientation(LinearLayout.VERTICAL);
        int pad = UiThemeHelper.dpToPx(context, 16);
        layout.setPadding(pad, pad, pad, pad);
        scroll.addView(layout);

        final LinearLayout[] cards = new LinearLayout[2];
        final TextView[] titleViews = new TextView[2];

        final Runnable refreshCards = new Runnable() {
            @Override
            public void run() {
                for (int i = 0; i < 2; i++) {
                    boolean isSel = (selected[0] == i);
                    cards[i].setBackground(UiThemeHelper.makePillDrawable(context, isSel, 12));
                    titleViews[i].setTextColor(UiThemeHelper.chipText(context, isSel));
                }
            }
        };

        for (int i = 0; i < 2; i++) {
            final int idx = i;
            LinearLayout card = new LinearLayout(context);
            card.setOrientation(LinearLayout.VERTICAL);
            int cPadH = UiThemeHelper.dpToPx(context, 14);
            int cPadV = UiThemeHelper.dpToPx(context, 12);
            card.setPadding(cPadH, cPadV, cPadH, cPadV);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = UiThemeHelper.dpToPx(context, 10);
            card.setLayoutParams(lp);
            card.setClickable(true);

            TextView title = new TextView(context);
            title.setText(TITLES[i]);
            title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
            title.setTypeface(null, Typeface.BOLD);
            card.addView(title);

            TextView desc = new TextView(context);
            desc.setText(DESCS[i]);
            desc.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            desc.setTextColor(UiThemeHelper.mutedText(context));
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            dlp.topMargin = UiThemeHelper.dpToPx(context, 3);
            desc.setLayoutParams(dlp);
            card.addView(desc);

            card.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    selected[0] = idx;
                    refreshCards.run();
                }
            });

            cards[i] = card;
            titleViews[i] = title;
            layout.addView(card);
        }

        refreshCards.run();

        AlertDialog.Builder builder = new AlertDialog.Builder(context);
        builder.setTitle("Glass Style");
        builder.setView(scroll);
        builder.setPositiveButton("Apply", new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface dialog, int which) {
                int chosen = selected[0];
                GlideTrailPreferences.savePrefInt(context, GlideTrailPreferences.PREF_GLASS_STYLE, chosen);
                GlideTrailPreferences.setSummary(preference, GlideTrailPreferences.formatGlassStyleSummary(chosen));
            }
        });
        builder.setNegativeButton("Cancel", null);
        builder.create().show();
    }
}
