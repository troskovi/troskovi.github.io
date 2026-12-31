package troskovi.app;

import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import androidx.browser.customtabs.CustomTabsIntent;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

/* Ono što Chrome ume, a WebView ne: strana stranica u Custom Tab-u i čitanje privremene memorije (uzor Arhiva, Zakazivanje). */
@CapacitorPlugin(name = "Spoljno")
public class SpoljnoPlugin extends Plugin {
    /* v116 (uzor Arhiva v416): stranica (Google AI Studio) u Custom Tab-u — sa prijavom iz Chrome-a; ✕ ili Nazad vraća
       pravo u aplikaciju. Bez pregledača sa Custom Tabs → obično otvaranje (ACTION_VIEW). */
    @PluginMethod
    public void otvori(PluginCall call) {
        String url = call.getString("url", "");
        if (!url.startsWith("https://")) { call.reject("url"); return; }
        try {
            new CustomTabsIntent.Builder().setShowTitle(true).build().launchUrl(getActivity(), Uri.parse(url));
            call.resolve();
            return;
        } catch (Exception e) { /* obično otvaranje */ }
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            getContext().startActivity(i);
            call.resolve();
        } catch (ActivityNotFoundException e) {
            call.reject("nema pregledaca");
        }
    }

    @PluginMethod
    public void nalepi(PluginCall call) {
        JSObject r = new JSObject();
        String tekst = "";
        try {
            ClipboardManager cm = (ClipboardManager) getContext().getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null && cm.hasPrimaryClip()) {
                ClipData c = cm.getPrimaryClip();
                if (c != null && c.getItemCount() > 0) {
                    CharSequence s = c.getItemAt(0).coerceToText(getContext());
                    if (s != null) tekst = s.toString();
                }
            }
        } catch (Exception e) { /* prazno */ }
        r.put("tekst", tekst);
        call.resolve(r);
    }
}
