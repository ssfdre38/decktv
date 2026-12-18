package com.decktv.launcher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.Outline;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

public final class UiFactory {

    public static final int COLOR_BG_TOP = Color.parseColor("#0A101E");
    public static final int COLOR_BG_MID = Color.parseColor("#0D1526");
    public static final int COLOR_BG_BOT = Color.parseColor("#070B14");

    public static final int COLOR_SURFACE = Color.parseColor("#E0121C30");
    public static final int COLOR_SURFACE_FOCUSED = Color.parseColor("#EC182844");
    public static final int COLOR_BORDER = Color.parseColor("#21324D");
    public static int COLOR_FOCUS = Color.parseColor("#22D3EE");
    public static final int COLOR_FOCUS_SOFT = Color.parseColor("#38BDF8");

    public static final int COLOR_TEXT_PRIMARY = Color.parseColor("#F8FAFC");
    public static final int COLOR_TEXT_SECONDARY = Color.parseColor("#94A3B8");
    public static final int COLOR_TEXT_MUTED = Color.parseColor("#64748B");

    public static final int COLOR_EMERALD = Color.parseColor("#34D399");
    public static final int COLOR_AMBER = Color.parseColor("#FBBF24");
    public static final int COLOR_CORAL = Color.parseColor("#F87171");

    public static int dp(Context ctx, float dp) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, dp, ctx.getResources().getDisplayMetrics()));
    }

    public static Drawable createAmbientBackground() {
        return new Drawable() {
            private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            private final Paint glowPaint2 = new Paint(Paint.ANTI_ALIAS_FLAG);
            private int lastW = -1, lastH = -1;

            @Override
            public void draw(Canvas canvas) {
                int w = getBounds().width();
                int h = getBounds().height();
                if (w <= 0 || h <= 0) return;
                if (w != lastW || h != lastH) {
                    lastW = w;
                    lastH = h;
                    bgPaint.setShader(new LinearGradient(
                            0, 0, w * 0.25f, h,
                            new int[]{COLOR_BG_TOP, COLOR_BG_MID, COLOR_BG_BOT},
                            new float[]{0f, 0.5f, 1f},
                            Shader.TileMode.CLAMP));
                    glowPaint.setShader(new RadialGradient(
                            w * 0.16f, h * 0.06f, w * 0.42f,
                            new int[]{Color.argb(38, 34, 211, 238), Color.argb(0, 34, 211, 238)},
                            null, Shader.TileMode.CLAMP));
                    glowPaint2.setShader(new RadialGradient(
                            w * 0.85f, h * 0.12f, w * 0.36f,
                            new int[]{Color.argb(26, 56, 189, 248), Color.argb(0, 56, 189, 248)},
                            null, Shader.TileMode.CLAMP));
                }
                canvas.drawRect(getBounds(), bgPaint);
                canvas.drawRect(getBounds(), glowPaint);
                canvas.drawRect(getBounds(), glowPaint2);
            }

            @Override public void setAlpha(int alpha) {}
            @Override public void setColorFilter(android.graphics.ColorFilter colorFilter) {}
            @Override public int getOpacity() { return android.graphics.PixelFormat.OPAQUE; }
        };
    }

    public static GradientDrawable roundedRect(Context ctx, int fillColor, int strokeColor, float strokeDp, float radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.RECTANGLE);
        d.setColor(fillColor);
        d.setCornerRadius(dp(ctx, radiusDp));
        if (strokeDp > 0) {
            d.setStroke(dp(ctx, strokeDp), strokeColor);
        }
        return d;
    }

    public static GradientDrawable gradientCard(Context ctx, int startColor, int endColor, float radiusDp) {
        GradientDrawable d = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{startColor, endColor});
        d.setCornerRadius(dp(ctx, radiusDp));
        return d;
    }

    public static void clipRounded(final View v, final float radiusPx) {
        v.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), radiusPx);
            }
        });
        v.setClipToOutline(true);
    }

    public static int usageColor(int pct) {
        if (pct >= 88) return COLOR_CORAL;
        if (pct >= 72) return COLOR_AMBER;
        return COLOR_FOCUS;
    }

    public static final class TelemetryPill {
        public final LinearLayout root;
        public final TextView titleView;
        public final TextView valueView;
        public final TextView subView;
        public final View barTrack;
        public final View barFill;
        public final View statusDot;

        public TelemetryPill(LinearLayout root, TextView titleView, TextView valueView,
                             TextView subView, View barTrack, View barFill, View statusDot) {
            this.root = root;
            this.titleView = titleView;
            this.valueView = valueView;
            this.subView = subView;
            this.barTrack = barTrack;
            this.barFill = barFill;
            this.statusDot = statusDot;
        }

        public void setProgress(Context ctx, int pct) {
            if (barTrack == null || barFill == null) return;
            int clamped = Math.max(2, Math.min(100, pct));
            LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) barFill.getLayoutParams();
            lp.weight = clamped;
            barFill.setLayoutParams(lp);
            View spacer = ((LinearLayout) barTrack).getChildAt(1);
            if (spacer != null) {
                LinearLayout.LayoutParams slp = (LinearLayout.LayoutParams) spacer.getLayoutParams();
                slp.weight = 100 - clamped;
                spacer.setLayoutParams(slp);
            }
            barFill.setBackground(roundedRect(ctx, usageColor(pct), 0, 0, 2));
        }

        public void setDotColor(Context ctx, int color) {
            if (statusDot == null) return;
            GradientDrawable d = new GradientDrawable();
            d.setShape(GradientDrawable.OVAL);
            d.setColor(color);
            statusDot.setBackground(d);
        }
    }

    public static TelemetryPill createTelemetryPill(Context ctx, String label, boolean withBar, boolean withDot) {
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_VERTICAL);
        box.setPadding(dp(ctx, 11), dp(ctx, 6), dp(ctx, 11), dp(ctx, 6));
        box.setBackground(roundedRect(ctx, COLOR_SURFACE, COLOR_BORDER, 1f, 10f));

        LinearLayout headerRow = new LinearLayout(ctx);
        headerRow.setOrientation(LinearLayout.HORIZONTAL);
        headerRow.setGravity(Gravity.CENTER_VERTICAL);

        View dot = null;
        if (withDot) {
            dot = new View(ctx);
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(dp(ctx, 6), dp(ctx, 6));
            dlp.rightMargin = dp(ctx, 5);
            dot.setLayoutParams(dlp);
            GradientDrawable dd = new GradientDrawable();
            dd.setShape(GradientDrawable.OVAL);
            dd.setColor(COLOR_EMERALD);
            dot.setBackground(dd);
            headerRow.addView(dot);
        }

        TextView tvTitle = new TextView(ctx);
        tvTitle.setText(label);
        tvTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f);
        tvTitle.setTextColor(COLOR_TEXT_MUTED);
        tvTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvTitle.setLetterSpacing(0.08f);
        tvTitle.setSingleLine(true);
        headerRow.addView(tvTitle);
        box.addView(headerRow);

        TextView tvVal = new TextView(ctx);
        tvVal.setText("--");
        tvVal.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        tvVal.setTextColor(COLOR_TEXT_PRIMARY);
        tvVal.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvVal.setSingleLine(true);
        LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        vlp.topMargin = dp(ctx, 2);
        box.addView(tvVal, vlp);

        LinearLayout barTrack = null;
        View barFill = null;
        if (withBar) {
            barTrack = new LinearLayout(ctx);
            barTrack.setOrientation(LinearLayout.HORIZONTAL);
            barTrack.setBackground(roundedRect(ctx, Color.parseColor("#1E293B"), 0, 0, 2));
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, dp(ctx, 5));
            tlp.topMargin = dp(ctx, 4);
            tlp.bottomMargin = dp(ctx, 3);

            barFill = new View(ctx);
            barFill.setBackground(roundedRect(ctx, COLOR_FOCUS, 0, 0, 2));
            barTrack.addView(barFill, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 50));

            View empty = new View(ctx);
            barTrack.addView(empty, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 50));

            box.addView(barTrack, tlp);
        }

        TextView tvSub = new TextView(ctx);
        tvSub.setText("");
        tvSub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f);
        tvSub.setTextColor(COLOR_TEXT_SECONDARY);
        tvSub.setSingleLine(true);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        if (!withBar) {
            slp.topMargin = dp(ctx, 2);
        }
        box.addView(tvSub, slp);

        return new TelemetryPill(box, tvTitle, tvVal, tvSub, barTrack, barFill, dot);
    }

    public static TextView createToolPill(final Context ctx, String text, final Runnable onClick) {
        final TextView btn = new TextView(ctx);
        btn.setText(text);
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        btn.setTextColor(Color.parseColor("#CBD5E1"));
        btn.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        btn.setGravity(Gravity.CENTER);
        btn.setSingleLine(true);
        btn.setPadding(dp(ctx, 10.5f), dp(ctx, 6), dp(ctx, 10.5f), dp(ctx, 6));
        btn.setFocusable(true);
        btn.setFocusableInTouchMode(false);
        btn.setClickable(true);

        final Drawable normalBg = roundedRect(ctx, Color.parseColor("#131E33"), COLOR_BORDER, 1f, 18f);
        final Drawable focusedBg = roundedRect(ctx, Color.parseColor("#134E6B"), COLOR_FOCUS, 2f, 18f);
        btn.setBackground(normalBg);

        btn.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean hasFocus) {
                btn.setBackground(hasFocus ? focusedBg : normalBg);
                btn.setTextColor(hasFocus ? COLOR_TEXT_PRIMARY : Color.parseColor("#CBD5E1"));
                animateFocus(v, hasFocus, 1.05f, dp(ctx, 8));
            }
        });
        btn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (onClick != null) onClick.run();
            }
        });
        return btn;
    }

    public static View createAppCard(final Context ctx, final AppRepository.AppEntry app,
                                     final boolean heroStyle, final boolean pinned,
                                     final int widthDp, final int heightDp,
                                     final View.OnClickListener onClick,
                                     final View.OnLongClickListener onLongClick,
                                     final View.OnFocusChangeListener extraFocusListener) {

        final FrameLayout outer = new FrameLayout(ctx);
        outer.setFocusable(true);
        outer.setFocusableInTouchMode(false);
        outer.setClickable(true);
        outer.setLongClickable(true);
        outer.setTag(app);

        final int pad = dp(ctx, 2.5f);
        outer.setPadding(pad, pad, pad, pad);

        final Drawable normalRing = roundedRect(ctx, Color.TRANSPARENT, COLOR_BORDER, 1f, 13f);
        final Drawable focusedRing = roundedRect(ctx, Color.argb(40, 34, 211, 238), COLOR_FOCUS, 2.5f, 13f);
        outer.setBackground(normalRing);

        LinearLayout inner = new LinearLayout(ctx);
        inner.setOrientation(LinearLayout.VERTICAL);
        inner.setBackgroundColor(COLOR_SURFACE);
        clipRounded(inner, dp(ctx, 11f));

        boolean hasWideBanner = app.banner != null
                && app.banner.getIntrinsicWidth() > 0
                && app.banner.getIntrinsicHeight() > 0
                && app.banner.getIntrinsicWidth() >= app.banner.getIntrinsicHeight() * 1.25f;

        FrameLayout artBox = new FrameLayout(ctx);
        LinearLayout.LayoutParams artLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);

        if (hasWideBanner) {
            ImageView iv = new ImageView(ctx);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            iv.setImageDrawable(app.banner);
            artBox.addView(iv, new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        } else {
            int darkEnd = Color.rgb(
                    Math.max(12, Color.red(app.accentColor) / 2),
                    Math.max(16, Color.green(app.accentColor) / 2),
                    Math.max(26, Color.blue(app.accentColor) / 2));
            artBox.setBackground(gradientCard(ctx, app.accentColor, darkEnd, 0));

            ImageView iconView = new ImageView(ctx);
            iconView.setScaleType(ImageView.ScaleType.FIT_CENTER);
            if (app.icon != null) {
                iconView.setImageDrawable(app.icon);
            }
            int iconSize = dp(ctx, heroStyle ? 46 : 40);
            FrameLayout.LayoutParams ilp = new FrameLayout.LayoutParams(iconSize, iconSize);
            ilp.gravity = Gravity.CENTER;
            if (heroStyle) {
                ilp.bottomMargin = dp(ctx, 8);
            }
            artBox.addView(iconView, ilp);
        }

        // Top-right micro badge for pinned or sideloaded
        if (pinned && !heroStyle) {
            TextView badge = new TextView(ctx);
            badge.setText("PIN");
            badge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 8f);
            badge.setTextColor(COLOR_FOCUS);
            badge.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            badge.setPadding(dp(ctx, 5), dp(ctx, 1.5f), dp(ctx, 5), dp(ctx, 1.5f));
            badge.setBackground(roundedRect(ctx, Color.argb(200, 9, 14, 26), Color.argb(140, 34, 211, 238), 1f, 6f));
            FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT);
            blp.gravity = Gravity.TOP | Gravity.END;
            blp.topMargin = dp(ctx, 6);
            blp.rightMargin = dp(ctx, 6);
            artBox.addView(badge, blp);
        } else if (!app.isTvApp) {
            TextView badge = new TextView(ctx);
            badge.setText("3P");
            badge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 8f);
            badge.setTextColor(COLOR_AMBER);
            badge.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            badge.setPadding(dp(ctx, 5), dp(ctx, 1.5f), dp(ctx, 5), dp(ctx, 1.5f));
            badge.setBackground(roundedRect(ctx, Color.argb(200, 9, 14, 26), Color.argb(140, 251, 191, 36), 1f, 6f));
            FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT);
            blp.gravity = Gravity.TOP | Gravity.END;
            blp.topMargin = dp(ctx, 6);
            blp.rightMargin = dp(ctx, 6);
            artBox.addView(badge, blp);
        }

        final TextView titleView;
        if (heroStyle) {
            // Subtle bottom gradient scrim with label
            GradientDrawable scrim = new GradientDrawable(
                    GradientDrawable.Orientation.TOP_BOTTOM,
                    new int[]{Color.TRANSPARENT, Color.argb(215, 7, 11, 20)});
            LinearLayout scrimBox = new LinearLayout(ctx);
            scrimBox.setOrientation(LinearLayout.HORIZONTAL);
            scrimBox.setGravity(Gravity.CENTER_VERTICAL);
            scrimBox.setBackground(scrim);
            scrimBox.setPadding(dp(ctx, 9), dp(ctx, 12), dp(ctx, 9), dp(ctx, 6));

            View pinDot = new View(ctx);
            GradientDrawable pd = new GradientDrawable();
            pd.setShape(GradientDrawable.OVAL);
            pd.setColor(COLOR_FOCUS);
            pinDot.setBackground(pd);
            LinearLayout.LayoutParams pdlp = new LinearLayout.LayoutParams(dp(ctx, 5), dp(ctx, 5));
            pdlp.rightMargin = dp(ctx, 6);
            scrimBox.addView(pinDot, pdlp);

            titleView = new TextView(ctx);
            titleView.setText(app.label);
            titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
            titleView.setTextColor(Color.parseColor("#E2E8F0"));
            titleView.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            titleView.setSingleLine(true);
            titleView.setEllipsize(android.text.TextUtils.TruncateAt.END);
            scrimBox.addView(titleView, new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

            FrameLayout.LayoutParams slp = new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT);
            slp.gravity = Gravity.BOTTOM;
            artBox.addView(scrimBox, slp);
            inner.addView(artBox, artLp);
        } else {
            inner.addView(artBox, artLp);

            LinearLayout footer = new LinearLayout(ctx);
            footer.setOrientation(LinearLayout.HORIZONTAL);
            footer.setGravity(Gravity.CENTER_VERTICAL);
            footer.setBackgroundColor(Color.parseColor("#111A2C"));
            footer.setPadding(dp(ctx, 9), dp(ctx, 0), dp(ctx, 9), dp(ctx, 0));

            titleView = new TextView(ctx);
            titleView.setText(app.label);
            titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
            titleView.setTextColor(Color.parseColor("#CBD5E1"));
            titleView.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            titleView.setSingleLine(true);
            titleView.setEllipsize(android.text.TextUtils.TruncateAt.END);
            footer.addView(titleView, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

            inner.addView(footer, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, dp(ctx, 24)));
        }

        outer.addView(inner, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        outer.setLayoutParams(new LinearLayout.LayoutParams(dp(ctx, widthDp), dp(ctx, heightDp)));

        outer.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean hasFocus) {
                outer.setBackground(hasFocus ? focusedRing : normalRing);
                titleView.setTextColor(hasFocus ? COLOR_TEXT_PRIMARY : Color.parseColor("#CBD5E1"));
                animateFocus(v, hasFocus, 1.06f, dp(ctx, 12));
                if (extraFocusListener != null) {
                    extraFocusListener.onFocusChange(v, hasFocus);
                }
            }
        });
        outer.setOnClickListener(onClick);
        outer.setOnLongClickListener(onLongClick);
        return outer;
    }

    public static void animateFocus(View v, boolean hasFocus, float scale, float elevationPx) {
        v.animate()
                .scaleX(hasFocus ? scale : 1.0f)
                .scaleY(hasFocus ? scale : 1.0f)
                .setDuration(120)
                .setInterpolator(new DecelerateInterpolator())
                .start();
        v.setElevation(hasFocus ? elevationPx : 0f);
        v.setZ(hasFocus ? elevationPx : 0f);
    }

    public static TextView createSectionLabel(Context ctx, String text) {
        TextView tv = new TextView(ctx);
        tv.setText(text);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        tv.setTextColor(COLOR_TEXT_SECONDARY);
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tv.setLetterSpacing(0.12f);
        return tv;
    }

    public static TextView createModalButton(final Context ctx, String label, final boolean primary, final Runnable action) {
        final TextView btn = new TextView(ctx);
        btn.setText(label);
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        btn.setTextColor(primary ? COLOR_TEXT_PRIMARY : Color.parseColor("#CBD5E1"));
        btn.setTypeface(Typeface.create("sans-serif-medium", primary ? Typeface.BOLD : Typeface.NORMAL));
        btn.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        btn.setPadding(dp(ctx, 16), dp(ctx, 11), dp(ctx, 16), dp(ctx, 11));
        btn.setFocusable(true);
        btn.setFocusableInTouchMode(false);
        btn.setClickable(true);

        final Drawable normal = roundedRect(ctx,
                primary ? Color.parseColor("#16314A") : Color.parseColor("#131D31"),
                COLOR_BORDER, 1f, 10f);
        final Drawable focused = roundedRect(ctx,
                Color.parseColor("#0E7490"), COLOR_FOCUS, 2f, 10f);
        btn.setBackground(normal);

        btn.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean hasFocus) {
                btn.setBackground(hasFocus ? focused : normal);
                btn.setTextColor(hasFocus ? Color.WHITE : (primary ? COLOR_TEXT_PRIMARY : Color.parseColor("#CBD5E1")));
                animateFocus(v, hasFocus, 1.02f, dp(ctx, 6));
            }
        });
        btn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (action != null) action.run();
            }
        });
        return btn;
    }
}
