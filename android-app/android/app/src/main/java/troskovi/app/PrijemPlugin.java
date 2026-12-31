package troskovi.app;

import android.content.ContentResolver;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;
import android.util.Base64;
import androidx.core.content.IntentCompat;
import com.getcapacitor.JSArray;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/* „Podeli“ iz galerije ili aplikacije banke → Troškovi (u Chrome-u to radi share_target iz manifest.json, u aplikaciji ne).
   ACTION_SEND / ACTION_SEND_MULTIPLE (slike i PDF; developer.android.com „Receive simple data from other apps“).
   Dozvola za čitanje važi samo dok traje ova aktivnost → fajl se odmah prepisuje u keš aplikacije; stranica ga uzme
   (uzmi → citaj po delovima → gotovo). */
@CapacitorPlugin(name = "Prijem")
public class PrijemPlugin extends Plugin {
    private static final String OBRADJENO = "troskovi.app.OBRADJENO", FASCIKLA = "prijem";
    private static final long NAJVISE = 40L * 1024 * 1024;
    private static final int NAJVISE_FAJLOVA = 20, DEO = 3 * 1024 * 1024;   // DEO deljiv sa 3: ceo base64
    private final List<JSObject> red = new ArrayList<>();
    private int greske = 0;

    @Override
    public void load() {
        File d = new File(getContext().getCacheDir(), FASCIKLA);   // ostaci prekinutog prijema
        File[] l = d.listFiles();
        if (l != null) for (File f : l) f.delete();
        primi(getActivity().getIntent());
    }

    @Override
    protected void handleOnNewIntent(Intent intent) {
        super.handleOnNewIntent(intent);
        primi(intent);
    }

    private void primi(Intent i) {
        if (i == null || i.getBooleanExtra(OBRADJENO, false)) return;
        // otvaranje iz spiska skorašnjih aplikacija ponavlja stari zahtev — nije novo deljenje
        if ((i.getFlags() & Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0) return;
        final List<Uri> uris = new ArrayList<>();
        if (Intent.ACTION_SEND.equals(i.getAction())) {
            Uri u = IntentCompat.getParcelableExtra(i, Intent.EXTRA_STREAM, Uri.class);
            if (u != null) uris.add(u);
        } else if (Intent.ACTION_SEND_MULTIPLE.equals(i.getAction())) {
            List<Uri> l = IntentCompat.getParcelableArrayListExtra(i, Intent.EXTRA_STREAM, Uri.class);
            if (l != null) for (Uri u : l) if (u != null) uris.add(u);
        } else return;
        i.putExtra(OBRADJENO, true);
        final String vrsta = i.getType();
        new Thread(() -> {
            int lose = uris.isEmpty() ? 1 : 0;
            List<JSObject> nov = new ArrayList<>();
            for (Uri u : uris) {
                JSObject o = nov.size() < NAJVISE_FAJLOVA ? prepisi(u, vrsta) : null;
                if (o == null) lose++; else nov.add(o);
            }
            synchronized (red) { red.addAll(nov); greske += lose; }
            notifyListeners("stiglo", new JSObject(), true);
        }).start();
    }

    private JSObject prepisi(Uri u, String vrsta) {
        // samo tuđi content:// — nikad putanja do fajla ni sopstveni podaci aplikacije
        if (!ContentResolver.SCHEME_CONTENT.equals(u.getScheme())) return null;
        String a = u.getAuthority();
        if (a == null || a.endsWith(getContext().getPackageName() + ".fileprovider")) return null;
        ContentResolver cr = getContext().getContentResolver();
        File cilj = null;
        try {
            String mime = cr.getType(u);
            if (mime == null || mime.equals("application/octet-stream")) mime = vrsta;
            String ime = ime(cr, u);
            if (mime == null || mime.contains("*") || mime.equals("application/octet-stream"))
                mime = ime.toLowerCase().endsWith(".pdf") ? "application/pdf" : "image/jpeg";
            if (!mime.startsWith("image/") && !mime.equals("application/pdf")) return null;
            File d = new File(getContext().getCacheDir(), FASCIKLA);
            d.mkdirs();
            String id = UUID.randomUUID().toString();
            cilj = new File(d, id);
            long ukupno = 0;
            try (InputStream in = cr.openInputStream(u); OutputStream out = new FileOutputStream(cilj)) {
                if (in == null) throw new Exception("nema fajla");
                byte[] b = new byte[1 << 16];
                int n;
                while ((n = in.read(b)) > 0) {
                    ukupno += n;
                    if (ukupno > NAJVISE) throw new Exception("prevelik");
                    out.write(b, 0, n);
                }
            }
            if (ukupno == 0) throw new Exception("prazan");
            JSObject o = new JSObject();
            o.put("id", id);
            o.put("ime", ime.isEmpty() ? (mime.equals("application/pdf") ? "izvod.pdf" : "slika.jpg") : ime);
            o.put("mime", mime);
            return o;
        } catch (Exception e) {
            if (cilj != null) cilj.delete();
            return null;
        }
    }

    private static String ime(ContentResolver cr, Uri u) {
        try (Cursor c = cr.query(u, new String[] { OpenableColumns.DISPLAY_NAME }, null, null, null)) {
            if (c != null && c.moveToFirst() && !c.isNull(0)) return c.getString(0);
        } catch (Exception e) { /* ime nije obavezno */ }
        return "";
    }

    private File fajl(PluginCall call) {
        String id = call.getString("id", "");
        if (!id.matches("[0-9a-f-]{36}")) return null;
        File f = new File(new File(getContext().getCacheDir(), FASCIKLA), id);
        return f.isFile() ? f : null;
    }

    /* šta je stiglo od prošlog poziva: {fajlovi:[{id, ime, mime}], greske} */
    @PluginMethod
    public void uzmi(PluginCall call) {
        JSObject r = new JSObject();
        JSArray l = new JSArray();
        synchronized (red) {
            for (JSObject o : red) l.put(o);
            red.clear();
            r.put("greske", greske);
            greske = 0;
        }
        r.put("fajlovi", l);
        call.resolve(r);
    }

    @PluginMethod
    public void citaj(PluginCall call) {
        File f = fajl(call);
        if (f == null) { call.reject("NEMA_FAJLA"); return; }
        long od = call.getInt("od", 0);
        try (RandomAccessFile r = new RandomAccessFile(f, "r")) {
            int n = (int) Math.max(0, Math.min(DEO, r.length() - od));
            byte[] b = new byte[n];
            r.seek(od);
            r.readFully(b);
            JSObject o = new JSObject();
            o.put("podaci", Base64.encodeToString(b, Base64.NO_WRAP));
            o.put("kraj", od + n >= r.length());
            call.resolve(o);
        } catch (Exception e) {
            call.reject("CITANJE: " + e.getMessage());
        }
    }

    @PluginMethod
    public void gotovo(PluginCall call) {
        File f = fajl(call);
        if (f != null) f.delete();
        call.resolve();
    }
}
