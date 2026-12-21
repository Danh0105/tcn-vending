package vn.tcn.vending;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.File;

/** Customer-screen banner image, configured from the "Quảng cáo" admin screen. Falls back to the
 *  built-in ShopArtwork illustration when no banner is set or it is turned off. */
final class BannerConfig {
    private BannerConfig() {}

    static File bannerFile(Context context) {
        return new File(context.getFilesDir(), "banner.jpg");
    }

    static boolean enabled(Context context) {
        return prefs(context).getBoolean("banner_enabled", true);
    }

    static void setEnabled(Context context, boolean value) {
        prefs(context).edit().putBoolean("banner_enabled", value).apply();
    }

    static boolean hasBanner(Context context) {
        return enabled(context) && bannerFile(context).exists();
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("banner-config", Context.MODE_PRIVATE);
    }
}
