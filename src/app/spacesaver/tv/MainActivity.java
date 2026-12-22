package app.spacesaver.tv;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.graphics.Typeface;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** What you see when you open the app from the TV's app row: status, a shortcut to the settings, and the fallback commands. */
public class MainActivity extends Activity {
    private static final String COMPONENT = "app.spacesaver.tv/.SaverService";
    private TextView status;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        Typeface light = font("Manrope-Light.ttf", "sans-serif-light"), thin = font("Manrope-ExtraLight.ttf", "sans-serif-thin");
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(96), dp(56), dp(96), dp(40));
        col.setBackgroundColor(Color.BLACK);

        col.addView(text("SPACE SCREENSAVER", 34, 0xF2FFFFFF, thin, 0.2f));
        status = text("", 18, 0xFF9FB4D8, light, 0.02f);
        status.setPadding(0, dp(10), 0, dp(24));
        col.addView(status);

        col.addView(text("Random pictures from NASA's image library, with the title, the credit and the date, and the time in the corner. "
            + "Pictures are downloaded when the screensaver runs, so the first start can take a minute.", 18, 0xCCFFFFFF, light, 0.01f));

        Button open = new Button(this);
        open.setText("Open screensaver settings");
        open.setAllCaps(false); open.setTextSize(18); open.setTypeface(light);
        StateListDrawable bg = new StateListDrawable();                    // clear focus highlight for a remote control
        bg.addState(new int[] {android.R.attr.state_focused}, pill(0xFFFFFFFF));
        bg.addState(new int[] {}, pill(0xFF20242C));
        open.setBackground(bg);
        open.setTextColor(new ColorStateList(new int[][] {{android.R.attr.state_focused}, {}}, new int[] {0xFF000000, 0xFFFFFFFF}));
        open.setPadding(dp(32), dp(14), dp(32), dp(14));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(24), 0, dp(24));
        open.setLayoutParams(lp);
        open.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { openSettings(); } });
        col.addView(open);

        col.addView(text("On most TVs: Settings → Device Preferences → Screen saver → Space Screensaver.\n\n"
            + "If it is not listed, or does not start, run these on a computer (adb over the network):", 16, 0xB3FFFFFF, light, 0.01f));
        TextView cmds = text("adb connect <tv-ip>:5555\n"
            + "adb shell settings put secure screensaver_components " + COMPONENT + "\n"
            + "adb shell cmd appops set app.spacesaver.tv AUTO_START allow\n"
            + "(the last line is only needed on TCL and a few other brands)", 14, 0xFFB8C7E6, Typeface.MONOSPACE, 0f);
        cmds.setPadding(0, dp(12), 0, 0);
        col.addView(cmds);

        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        sv.addView(col);
        setContentView(sv);
        open.requestFocus();
    }

    @Override protected void onResume() {
        super.onResume();
        String cur = null;
        try { cur = Settings.Secure.getString(getContentResolver(), "screensaver_components"); } catch (Exception ignored) { }
        boolean active = cur != null && cur.contains("app.spacesaver.tv");
        status.setText(active ? "● Selected as your screensaver" : "○ Not selected yet");
        status.setTextColor(active ? 0xFF8FD6A8 : 0xFF9FB4D8);
    }

    private void openSettings() {
        String[] actions = {"android.settings.DREAM_SETTINGS", "android.settings.DISPLAY_SETTINGS", Settings.ACTION_SETTINGS};
        for (String a : actions) {
            try { startActivity(new Intent(a)); return; } catch (ActivityNotFoundException | SecurityException ignored) { }
        }
    }

    private Typeface font(String file, String fallback) {
        try { return Typeface.createFromAsset(getAssets(), "fonts/" + file); } catch (Exception e) { return Typeface.create(fallback, Typeface.NORMAL); }
    }

    private TextView text(String s, int sp, int color, Typeface tf, float spacing) {
        TextView t = new TextView(this);
        t.setText(s); t.setTextSize(sp); t.setTextColor(color); t.setTypeface(tf); t.setLetterSpacing(spacing);
        t.setGravity(Gravity.START); t.setLineSpacing(0, 1.25f);
        return t;
    }

    private GradientDrawable pill(int color) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color); d.setCornerRadius(dp(10));
        return d;
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
}
