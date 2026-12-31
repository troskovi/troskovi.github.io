package troskovi.app;

import android.content.res.Configuration;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.webkit.ValueCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.PickVisualMediaRequest;
import androidx.activity.result.contract.ActivityResultContracts;
import com.getcapacitor.BridgeActivity;
import java.util.List;

/* Troškovi — Android omotač (Capacitor 8.5.2, uzor Zakazivanje). Stranica se učitava sa https://troskovi.github.io/
   (capacitor.config.json server.url), pa izmene stižu kao i u Chrome-u; nov APK samo kad se menja Android deo.
   Most ka telefonu: cap/tr-native.js u veb aplikaciji. */
public class MainActivity extends BridgeActivity {
    private ValueCallback<Uri[]> slikePovratak;
    private final ActivityResultLauncher<PickVisualMediaRequest> biracVise =
        registerForActivityResult(new ActivityResultContracts.PickMultipleVisualMedia(), (List<Uri> uris) ->
            vratiSlike(uris == null || uris.isEmpty() ? null : uris.toArray(new Uri[0])));
    private final ActivityResultLauncher<PickVisualMediaRequest> biracJedan =
        registerForActivityResult(new ActivityResultContracts.PickVisualMedia(), (Uri uri) ->
            vratiSlike(uri == null ? null : new Uri[] { uri }));

    @Override
    public void onCreate(Bundle savedInstanceState) {
        registerPlugin(SacuvajKaoPlugin.class);   // pre super.onCreate (zvanična dokumentacija Capacitor-a)
        registerPlugin(TrakePlugin.class);
        registerPlugin(SpoljnoPlugin.class);
        registerPlugin(PrijemPlugin.class);
        super.onCreate(savedInstanceState);
        // Galerija: Androidov birač fotografija (kao u Chrome-u) umesto opšteg birača fajlova
        getBridge().getWebView().setWebChromeClient(new BiracSlika(getBridge(), this));
        getBridge().getWebView().setOverScrollMode(View.OVER_SCROLL_NEVER);
        // slova kao u Chrome-u: WebView ih inače uvećava po podešavanju telefona (Zakazivanje v111)
        getBridge().getWebView().getSettings().setTextZoom(100);
        getWindow().getDecorView().post(() -> TrakePlugin.primeni(this));
    }

    void izaberiSlike(ValueCallback<Uri[]> povratak, boolean vise) {
        vratiSlike(null);
        slikePovratak = povratak;
        PickVisualMediaRequest zahtev = new PickVisualMediaRequest.Builder()
            .setMediaType(ActivityResultContracts.PickVisualMedia.ImageOnly.INSTANCE)
            .build();
        try {
            if (vise) biracVise.launch(zahtev); else biracJedan.launch(zahtev);
        } catch (Exception e) {
            vratiSlike(null);
        }
    }

    private void vratiSlike(Uri[] uris) {
        ValueCallback<Uri[]> p = slikePovratak;
        slikePovratak = null;
        if (p != null) p.onReceiveValue(uris);
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        getWindow().getDecorView().post(() -> TrakePlugin.primeni(this));
    }
}
