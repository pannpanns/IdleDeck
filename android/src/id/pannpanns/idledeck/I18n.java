package id.pannpanns.idledeck;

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
            SharedPreferences p = ctx.getSharedPreferences("idledeck_prefs", Context.MODE_PRIVATE);
            String saved = p.getString(PREF_LANG, EN);
            return ID.equals(saved) ? id : en;
        }
        return tr(en, id);
    }

    public static String localizeDisplayKind(String raw) {
        if (raw == null || raw.trim().isEmpty()) return tr("Stopped", "Belum dibuka");
        String s = raw.trim();
        if ("Belum dibuka".equalsIgnoreCase(s)) return tr("Stopped", "Belum dibuka");
        if ("Latar belakang".equalsIgnoreCase(s)) return tr("Background", "Latar belakang");
        if ("Di layar HP".equalsIgnoreCase(s)) return tr("On phone screen", "Di layar HP");
        if ("Layar virtual".equalsIgnoreCase(s)) return tr("Virtual display", "Layar virtual");
        if (s.startsWith("Layar virtual")) {
            return tr(s.replace("Layar virtual", "Virtual display"), s);
        }
        if ("Container saja".equalsIgnoreCase(s)) return tr("Container only", "Container saja");
        return s;
    }
}
