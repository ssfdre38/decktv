package com.decktv.launcher;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;

import java.io.File;

public final class DeckThemeStore {

    private static final String PREFS = "decktv_theme";
    private static final String KEY_SCRIM_PCT = "scrim_pct";
    private static final String KEY_ACCENT = "accent_hex";
    private static final String WALLPAPER_NAME = "custom_wallpaper.img";

    public static File getWallpaperFile(Context ctx) {
        return new File(ctx.getFilesDir(), WALLPAPER_NAME);
    }

    public static File getApksDir(Context ctx) {
        File dir = new File(ctx.getFilesDir(), "apks");
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    public static boolean hasCustomWallpaper(Context ctx) {
        File f = getWallpaperFile(ctx);
        return f.exists() && f.length() > 0;
    }

    public static void clearWallpaper(Context ctx) {
        File f = getWallpaperFile(ctx);
        if (f.exists()) f.delete();
    }

    public static Bitmap loadWallpaperBitmap(Context ctx, int reqW, int reqH) {
        File f = getWallpaperFile(ctx);
        if (!f.exists() || f.length() == 0) return null;
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(f.getAbsolutePath(), bounds);
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;

            int sample = 1;
            while (bounds.outWidth / sample > reqW * 2 || bounds.outHeight / sample > reqH * 2) {
                sample *= 2;
            }
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = sample;
            return BitmapFactory.decodeFile(f.getAbsolutePath(), opts);
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static int getScrimPct(Context ctx) {
        SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        return Math.max(15, Math.min(90, sp.getInt(KEY_SCRIM_PCT, 58)));
    }

    public static void setScrimPct(Context ctx, int pct) {
        int clamped = Math.max(15, Math.min(90, pct));
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putInt(KEY_SCRIM_PCT, clamped).apply();
    }

    public static String getAccentHex(Context ctx) {
        SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String hex = sp.getString(KEY_ACCENT, "#22D3EE");
        return (hex == null || hex.isEmpty()) ? "#22D3EE" : hex;
    }

    public static int getAccentColor(Context ctx) {
        try {
            return Color.parseColor(getAccentHex(ctx));
        } catch (Throwable ignored) {
            return UiFactory.COLOR_FOCUS;
        }
    }

    public static void setAccentHex(Context ctx, String hex) {
        if (hex == null) return;
        String clean = hex.trim();
        if (!clean.startsWith("#")) clean = "#" + clean;
        try {
            Color.parseColor(clean);
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .edit().putString(KEY_ACCENT, clean.toUpperCase()).apply();
        } catch (Throwable ignored) {
        }
    }
}
