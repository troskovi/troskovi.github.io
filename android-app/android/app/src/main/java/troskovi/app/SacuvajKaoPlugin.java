package troskovi.app;

import android.app.Activity;
import android.content.ContentResolver;
import android.content.Intent;
import android.content.UriPermission;
import android.database.Cursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.DocumentsContract;
import android.provider.OpenableColumns;
import android.util.Base64;
import androidx.activity.result.ActivityResult;
import com.getcapacitor.JSArray;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.ActivityCallback;
import com.getcapacitor.annotation.CapacitorPlugin;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/* „Sačuvaj kao“ (uzor Arhiva): Android sam pita gde i pod kojim imenom (ACTION_CREATE_DOCUMENT, Storage Access Framework).
   Stranica prvo upiše fajl u keš aplikacije (Filesystem, CACHE); ovde se prepiše u izabrano mesto i obriše iz keša.
   Koristi se za rezervnu kopiju i Excel (WebView ne ume <a download>). */
@CapacitorPlugin(name = "SacuvajKao")
public class SacuvajKaoPlugin extends Plugin {

    private File kesFajl(PluginCall call) {
        String p = call.getString("putanja");
        if (p == null || p.contains("..")) return null;
        File f = new File(getContext().getCacheDir(), p);
        return f.isFile() ? f : null;
    }

    @PluginMethod
    public void sacuvaj(PluginCall call) {
        File f = kesFajl(call);
        if (f == null) { call.reject("NEMA_FAJLA"); return; }
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType(call.getString("mime", "application/octet-stream"));
        i.putExtra(Intent.EXTRA_TITLE, call.getString("ime", "fajl"));
        startActivityForResult(call, i, "posleIzbora");
    }

    @ActivityCallback
    private void posleIzbora(PluginCall call, ActivityResult result) {
        if (call == null) return;
        final File f = kesFajl(call);
        Intent data = result.getData();
        if (result.getResultCode() != Activity.RESULT_OK || data == null || data.getData() == null) {
            if (f != null) f.delete();
            JSObject r = new JSObject();
            r.put("otkazano", true);
            call.resolve(r);
            return;
        }
        if (f == null) { call.reject("NEMA_FAJLA"); return; }
        final Uri uri = data.getData();
        new Thread(() -> {
            try (InputStream in = new FileInputStream(f);
                 OutputStream out = getContext().getContentResolver().openOutputStream(uri, "w")) {
                if (out == null) throw new Exception("NEMA_IZLAZA");
                byte[] b = new byte[1 << 16];
                int n;
                while ((n = in.read(b)) > 0) out.write(b, 0, n);
                out.flush();
            } catch (Exception e) {
                f.delete();
                call.reject("UPIS: " + e.getMessage());
                return;
            }
            f.delete();
            JSObject r = new JSObject();
            r.put("ime", ime(uri));
            call.resolve(r);
        }).start();
    }

    private String ime(Uri uri) {
        try (Cursor c = getContext().getContentResolver().query(uri, new String[] { OpenableColumns.DISPLAY_NAME }, null, null, null)) {
            if (c != null && c.moveToFirst()) return c.getString(0);
        } catch (Exception e) { /* ime nije obavezno */ }
        return "";
    }

    /* ---------- v120 (Zakazivanje v127, Arhiva v442): fascikla za rezervnu kopiju ---------- */
    private static final Pattern KOPIJA = Pattern.compile("^troskovi-kopija-(\\d{4}-\\d{2}-\\d{2})\\.json$");
    private static String datum(String ime) { Matcher m = KOPIJA.matcher(ime); return m.matches() ? m.group(1) : ""; }
    private static final int PRAVA = Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION;

    @PluginMethod
    public void izaberiFasciklu(PluginCall call) {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        i.addFlags(PRAVA | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        startActivityForResult(call, i, "posleFascikle");
    }

    @ActivityCallback
    private void posleFascikle(PluginCall call, ActivityResult result) {
        if (call == null) return;
        Intent data = result.getData();
        if (result.getResultCode() != Activity.RESULT_OK || data == null || data.getData() == null) {
            JSObject r = new JSObject();
            r.put("otkazano", true);
            call.resolve(r);
            return;
        }
        Uri tree = data.getData();
        try {
            getContext().getContentResolver().takePersistableUriPermission(tree, PRAVA);
        } catch (Exception e) {
            call.reject("PRAVO: " + e.getMessage());
            return;
        }
        JSObject r = new JSObject();
        r.put("uri", tree.toString());
        r.put("ime", imeFascikle(tree));
        call.resolve(r);
    }

    private boolean mozeUpis(String uri) {
        if (uri == null || uri.isEmpty()) return false;
        for (UriPermission p : getContext().getContentResolver().getPersistedUriPermissions())
            if (p.isWritePermission() && p.getUri().toString().equals(uri)) return true;
        return false;
    }

    @PluginMethod
    public void proveriFasciklu(PluginCall call) {
        JSObject r = new JSObject();
        r.put("ok", mozeUpis(call.getString("uri")));
        call.resolve(r);
    }

    @PluginMethod
    public void otpustiFasciklu(PluginCall call) {
        try {
            getContext().getContentResolver().releasePersistableUriPermission(Uri.parse(call.getString("uri", "")), PRAVA);
        } catch (Exception e) { /* već otpušteno */ }
        call.resolve();
    }

    @PluginMethod
    public void uFasciklu(PluginCall call) {
        final File f = kesFajl(call);
        if (f == null) { call.reject("NEMA_FAJLA"); return; }
        final String uri = call.getString("uri");
        if (!mozeUpis(uri)) { f.delete(); call.reject("PRAVO: nema prava upisa"); return; }
        final String ime = call.getString("ime", "fajl");
        final String mime = call.getString("mime", "application/octet-stream");
        final int zadrzi = Math.max(1, call.getInt("zadrzi", 3));
        new Thread(() -> {
            ContentResolver cr = getContext().getContentResolver();
            Uri tree = Uri.parse(uri);
            try {
                String koren = DocumentsContract.getTreeDocumentId(tree);
                /* v442: upis uvek u nov fajl „u-toku-…“, pa provera veličine; tek onda se stara kopija istog dana briše i nova dobija
                   pravo ime. Prekid u bilo kom trenutku ostavlja staru kopiju celu. (DocumentsContract.renameDocument) */
                Uri kor = DocumentsContract.buildDocumentUriUsingTree(tree, koren);
                for (String[] d : deca(tree, koren)) if (d[1] != null && d[1].startsWith("u-toku-"))
                    try { DocumentsContract.deleteDocument(cr, DocumentsContract.buildDocumentUriUsingTree(tree, d[0])); } catch (Exception e) { /* ostatak prekinutog upisa */ }
                Uri cilj = DocumentsContract.createDocument(cr, kor, mime, "u-toku-" + ime);
                if (cilj == null) throw new Exception("fajl nije napravljen");
                try {
                    try (InputStream in = new FileInputStream(f); OutputStream out = cr.openOutputStream(cilj, "wt")) {
                        if (out == null) throw new Exception("NEMA_IZLAZA");
                        byte[] b = new byte[1 << 16];
                        int n;
                        while ((n = in.read(b)) > 0) out.write(b, 0, n);
                        out.flush();
                    }
                    try (Cursor c = cr.query(cilj, new String[] { DocumentsContract.Document.COLUMN_SIZE }, null, null, null)) {
                        if (c == null || !c.moveToFirst() || c.isNull(0) || c.getLong(0) != f.length()) throw new Exception("kopija nije cela");
                    }
                } catch (Exception e) {
                    try { DocumentsContract.deleteDocument(cr, cilj); } catch (Exception x) { /* briše se sledeći put */ }
                    throw e;
                }
                for (String[] d : deca(tree, koren)) if (ime.equals(d[1])) DocumentsContract.deleteDocument(cr, DocumentsContract.buildDocumentUriUsingTree(tree, d[0]));
                if (DocumentsContract.renameDocument(cr, cilj, ime) == null) throw new Exception("preimenovanje nije uspelo");
                /* starije naše kopije (samo po imenu troskovi-kopija-…), čuva se poslednjih `zadrzi` */
                try {
                    List<String[]> kop = new ArrayList<>();
                    for (String[] d : deca(tree, koren)) if (d[1] != null && KOPIJA.matcher(d[1]).matches()) kop.add(d);
                    Collections.sort(kop, (a, c) -> { int r = datum(c[1]).compareTo(datum(a[1])); return r != 0 ? r : c[1].compareTo(a[1]); });   /* v354: po datumu, ne po slovima */
                    for (int i = zadrzi; i < kop.size(); i++)
                        DocumentsContract.deleteDocument(cr, DocumentsContract.buildDocumentUriUsingTree(tree, kop.get(i)[0]));
                } catch (Exception e) { /* brisanje starih nije obavezno */ }
            } catch (Exception e) {
                f.delete();
                call.reject("PRAVO: " + e.getMessage());
                return;
            }
            f.delete();
            JSObject r = new JSObject();
            r.put("ime", imeFascikle(tree));
            call.resolve(r);
        }).start();
    }

    /* v122 (APK 6): „vrati sa telefona“ — samo NAŠE kopije (troskovi-kopija-DATUM.json) iz izabrane fascikle; ništa se ne menja */
    private boolean mozeCitanje(String uri) {
        if (uri == null || uri.isEmpty()) return false;
        for (UriPermission p : getContext().getContentResolver().getPersistedUriPermissions())
            if (p.isReadPermission() && p.getUri().toString().equals(uri)) return true;
        return false;
    }

    @PluginMethod
    public void spisakFascikle(PluginCall call) {
        final String uri = call.getString("uri");
        if (!mozeCitanje(uri)) { JSObject r = new JSObject(); r.put("nemaPrava", true); call.resolve(r); return; }
        new Thread(() -> {
            try {
                Uri tree = Uri.parse(uri);
                JSArray l = new JSArray();
                for (String[] d : deca(tree, DocumentsContract.getTreeDocumentId(tree))) if (d[1] != null && KOPIJA.matcher(d[1]).matches()) {
                    JSObject o = new JSObject();
                    o.put("ime", d[1]);
                    l.put(o);
                }
                JSObject r = new JSObject();
                r.put("fajlovi", l);
                call.resolve(r);
            } catch (Exception e) { call.reject("SPISAK: " + e.getMessage()); }
        }).start();
    }

    private static final int DEO = 3 * 256 * 1024;   // deljivo sa 3: svaki deo je ceo base64

    @PluginMethod
    public void citajIzFascikle(PluginCall call) {
        final String uri = call.getString("uri"), ime = call.getString("ime");
        final long od = call.getInt("od", 0);
        if (!mozeCitanje(uri) || ime == null || !KOPIJA.matcher(ime).matches()) { call.reject("PRAVO: nema prava čitanja"); return; }
        new Thread(() -> {
            try {
                Uri tree = Uri.parse(uri);
                String id = null;
                for (String[] d : deca(tree, DocumentsContract.getTreeDocumentId(tree))) if (ime.equals(d[1])) id = d[0];
                if (id == null) throw new Exception("NEMA_FAJLA");
                try (ParcelFileDescriptor pfd = getContext().getContentResolver().openFileDescriptor(DocumentsContract.buildDocumentUriUsingTree(tree, id), "r")) {
                    if (pfd == null) throw new Exception("NEMA_ULAZA");
                    try (FileInputStream in = new FileInputStream(pfd.getFileDescriptor())) {
                        long vel = in.getChannel().size();
                        in.getChannel().position(od);
                        byte[] b = new byte[(int) Math.max(0, Math.min(DEO, vel - od))];
                        int n = 0, r;
                        while (n < b.length && (r = in.read(b, n, b.length - n)) > 0) n += r;
                        if (n < b.length) throw new Exception("fajl je kraći");
                        JSObject o = new JSObject();
                        o.put("podaci", Base64.encodeToString(b, Base64.NO_WRAP));
                        o.put("kraj", od + n >= vel);
                        call.resolve(o);
                    }
                }
            } catch (Exception e) { call.reject("CITANJE: " + e.getMessage()); }
        }).start();
    }

    /* deca fascikle: [id dokumenta, ime] */
    private List<String[]> deca(Uri tree, String koren) {
        List<String[]> l = new ArrayList<>();
        Uri u = DocumentsContract.buildChildDocumentsUriUsingTree(tree, koren);
        try (Cursor c = getContext().getContentResolver().query(u, new String[] {
                DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME }, null, null, null)) {
            while (c != null && c.moveToNext()) l.add(new String[] { c.getString(0), c.getString(1) });
        }
        return l;
    }

    private String imeFascikle(Uri tree) {
        try {
            Uri doc = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree));
            try (Cursor c = getContext().getContentResolver().query(doc, new String[] { DocumentsContract.Document.COLUMN_DISPLAY_NAME }, null, null, null)) {
                if (c != null && c.moveToFirst() && !c.isNull(0)) return c.getString(0);
            }
        } catch (Exception e) { /* ime nije obavezno */ }
        return "";
    }
}
