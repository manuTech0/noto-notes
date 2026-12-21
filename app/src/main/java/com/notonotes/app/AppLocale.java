package com.notonotes.app;

import android.content.Context;
import android.content.res.Configuration;
import java.util.Locale;

/** Stores and applies the app language using platform resources. */
final class AppLocale {
    static final String SYSTEM = "system";
    static final String ENGLISH = "en";
    static final String INDONESIAN = "id";

    private static final String PREFS = "noto_notes_locale";
    private static final String KEY = "language";

    private AppLocale() { }

    static String get(Context context) {
        String code = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, SYSTEM);
        return valid(code) ? code : SYSTEM;
    }

    static void set(Context context, String code) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString(KEY, valid(code) ? code : SYSTEM).apply();
    }

    static Context wrap(Context context) {
        String code = get(context);
        if (SYSTEM.equals(code)) {
            Locale.setDefault(context.getResources().getConfiguration().getLocales().get(0));
            return context;
        }
        Locale locale = INDONESIAN.equals(code)
                ? Locale.forLanguageTag("id-ID") : Locale.forLanguageTag("en");
        Locale.setDefault(locale);
        Configuration configuration = new Configuration(context.getResources().getConfiguration());
        configuration.setLocale(locale);
        return context.createConfigurationContext(configuration);
    }

    private static boolean valid(String code) {
        return SYSTEM.equals(code) || ENGLISH.equals(code) || INDONESIAN.equals(code);
    }
}
