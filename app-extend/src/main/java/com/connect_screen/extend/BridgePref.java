package com.connect_screen.extend;

import android.content.Context;
import android.content.SharedPreferences;

public class BridgePref {

    public static boolean rotatesWithContent;

    public static void save(Context context) {
        SharedPreferences prefs = context.getSharedPreferences("bridge_settings", Context.MODE_PRIVATE);
        SharedPreferences.Editor editor = prefs.edit();

        editor.putBoolean("rotates_with_content", rotatesWithContent);

        editor.apply();
    }
    public static void load(Context context) {
        SharedPreferences prefs = context.getSharedPreferences("bridge_settings", Context.MODE_PRIVATE);
        rotatesWithContent = prefs.getBoolean("rotates_with_content", true);
    }
}
