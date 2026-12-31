package id.roaltsaku.launcher;

import android.content.Context;
import android.content.SharedPreferences;

public final class I18n {
    public static final String PREF_LANG = "ui_lang";
    public static final String EN = "en";
    public static final String ID = "id";

    private static volatile String current = EN;

    private I18n() {}

    public static void load(SharedPreferences prefs) {
        if (prefs == null) return;
        String saved = prefs.getString(PREF_LANG, EN);
        current = ID.equals(saved) ? ID : EN;
    }

    public static void set(SharedPreferences prefs, String lang) {
        current = ID.equals(lang) ? ID : EN;
        if (prefs != null) {
            prefs.edit().putString(PREF_LANG, current).apply();
        }
    }

    public static boolean isIndonesian() {
        return ID.equals(current);
    }

    public static String code() {
        return current;
    }

    public static String tr(String en, String id) {
        return ID.equals(current) ? id : en;
    }

    public static String tr(Context ctx, String en, String id) {
        if (ctx != null) {
            SharedPreferences p = ctx.getSharedPreferences("roaltsaku_prefs", Context.MODE_PRIVATE);
            String saved = p.getString(PREF_LANG, EN);
            return ID.equals(saved) ? id : en;
        }
        return tr(en, id);
    }
}
