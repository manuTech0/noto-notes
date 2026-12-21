package com.notonotes.app;

import static org.junit.Assert.assertEquals;

import android.content.Context;
import android.content.res.Configuration;
import java.util.Locale;
import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33)
public final class AppLocaleTest {
    private final Locale originalLocale = Locale.getDefault();

    @After public void restoreLocale() {
        Locale.setDefault(originalLocale);
    }

    @Test public void explicitLanguageSwitchesStringsAndPersists() {
        Context context = RuntimeEnvironment.getApplication();
        AppLocale.set(context, AppLocale.INDONESIAN);
        Context indonesian = AppLocale.wrap(context);
        assertEquals("Pengaturan", indonesian.getString(R.string.settings));
        assertEquals("Tanpa judul", indonesian.getString(R.string.untitled));

        AppLocale.set(context, AppLocale.ENGLISH);
        Context english = AppLocale.wrap(context);
        assertEquals("Settings", english.getString(R.string.settings));
        assertEquals("Untitled", english.getString(R.string.untitled));
    }

    @Test public void systemLanguageFollowsDeviceLocale() {
        Context context = RuntimeEnvironment.getApplication();
        AppLocale.set(context, AppLocale.SYSTEM);
        Configuration configuration = new Configuration(context.getResources().getConfiguration());
        configuration.setLocale(Locale.forLanguageTag("id-ID"));
        Context indonesianSystem = context.createConfigurationContext(configuration);
        Context wrapped = AppLocale.wrap(indonesianSystem);
        assertEquals("Pengaturan", wrapped.getString(R.string.settings));
    }
}
