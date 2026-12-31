package troskovi.app;

import android.app.Activity;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.view.View;
import android.view.Window;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

/* Trake telefona (gore sat i baterija, dole dugmići) u boji pozadine teme — kao u Chrome aplikaciji.
   Capacitor 8 (SystemBars, podrazumevano) odmakne stranicu od traka; iza traka se vidi pozadina prozora (decorView),
   pa se njoj postavi boja teme. Ikonice trake: tamne na svetloj boji, svetle na tamnoj. Boja se pamti za sledeće
   pokretanje (pre nego što se stranica učita). Uzor: Arhiva TrakePlugin (pojednostavljeno, bez providne donje trake). */
@CapacitorPlugin(name = "Trake")
public class TrakePlugin extends Plugin {
    static final String PREFS = "tr_trake", KLJUC = "boja";

    static boolean svetla(int boja) {
        return (Color.red(boja) * 299 + Color.green(boja) * 587 + Color.blue(boja) * 114) / 1000 >= 128;
    }

    static void primeni(Activity a) {
        if (a == null) return;
        SharedPreferences sp = a.getSharedPreferences(PREFS, Activity.MODE_PRIVATE);
        if (!sp.contains(KLJUC)) return;
        int boja = sp.getInt(KLJUC, Color.BLACK);
        Window w = a.getWindow();
        View d = w.getDecorView();
        d.setBackgroundColor(boja);
        WindowInsetsControllerCompat c = WindowCompat.getInsetsController(w, d);
        c.setAppearanceLightStatusBars(svetla(boja));
        c.setAppearanceLightNavigationBars(svetla(boja));
    }

    @PluginMethod
    public void boja(PluginCall call) {
        int boja;
        try { boja = Color.parseColor(call.getString("boja", "")) | 0xFF000000; }
        catch (Exception e) { call.reject("LOSA_BOJA"); return; }
        getActivity().getSharedPreferences(PREFS, Activity.MODE_PRIVATE).edit().putInt(KLJUC, boja).apply();
        getBridge().executeOnMainThread(() -> { primeni(getActivity()); call.resolve(); });
    }
}
