package dz.ademfitt.app;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.print.PrintAttributes;
import android.print.PrintDocumentAdapter;
import android.print.PrintManager;
import android.provider.Settings;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.core.app.NotificationCompat;
import androidx.core.content.FileProvider;

import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.HttpURLConnection;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Adem Fitt Tourisme — application Android de l'agence.
 * Elle trouve le PC principal sur le Wi-Fi de l'agence (même méthode que les autres PC : message UDP sur le port 8788),
 * puis affiche l'application servie par le PC (http://PC:8787/). Rien n'est stocké sur le téléphone :
 * toutes les données restent sur le PC.
 */
public class MainActivity extends Activity {
    static final int PORT = 8787, PORT_UDP = 8788;
    WebView web;
    FrameLayout racine;
    LinearLayout ecran;
    TextView etat;
    ProgressBar roue;
    SharedPreferences prefs;
    final Handler ui = new Handler(Looper.getMainLooper());
    final ExecutorService fils = Executors.newCachedThreadPool();
    String serveur = null;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences("ademfitt", MODE_PRIVATE);
        racine = new FrameLayout(this);
        setContentView(racine);
        web = new WebView(this);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setCacheMode(WebSettings.LOAD_DEFAULT);
        s.setTextZoom(100);
        web.addJavascriptInterface(new Pont(), "AndroidApp");
        web.setWebChromeClient(new WebChromeClient());
        web.setWebViewClient(new Client());
        web.setVisibility(View.GONE);
        racine.addView(web, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        construireEcran();
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
        }
        demarrer();
    }

    // ------------------------------------------------------------------ écran « recherche du PC »
    void construireEcran() {
        ecran = new LinearLayout(this);
        ecran.setOrientation(LinearLayout.VERTICAL);
        ecran.setGravity(Gravity.CENTER);
        ecran.setPadding(dp(28), dp(28), dp(28), dp(28));
        ecran.setBackgroundColor(Color.WHITE);
        ImageView logo = new ImageView(this);
        logo.setImageResource(R.mipmap.ic_launcher);
        ecran.addView(logo, new LinearLayout.LayoutParams(dp(110), dp(110)));
        TextView t = new TextView(this);
        t.setText("Adem Fitt Tourisme");
        t.setTextSize(22);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setTextColor(Color.parseColor("#172953"));
        t.setGravity(Gravity.CENTER);
        ecran.addView(t);
        roue = new ProgressBar(this);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(48), dp(48));
        lp.topMargin = dp(18);
        ecran.addView(roue, lp);
        etat = new TextView(this);
        etat.setTextSize(15);
        etat.setGravity(Gravity.CENTER);
        etat.setTextColor(Color.parseColor("#374151"));
        etat.setPadding(0, dp(14), 0, dp(14));
        ecran.addView(etat);
        Button chercher = bouton("🔎  البحث عن الحاسوب  •  Rechercher le PC", "#F28C28");
        chercher.setOnClickListener(v -> rechercher());
        ecran.addView(chercher);
        Button manuel = bouton("✎  كتابة عنوان الحاسوب  •  Taper l'adresse", "#172953");
        manuel.setOnClickListener(v -> adresseManuelle());
        LinearLayout.LayoutParams lm = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lm.topMargin = dp(10);
        ecran.addView(manuel, lm);
        racine.addView(ecran, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    Button bouton(String txt, String couleur) {
        Button b = new Button(this);
        b.setText(txt);
        b.setAllCaps(false);
        b.setTextColor(Color.WHITE);
        b.setTextSize(15);
        b.setBackgroundColor(Color.parseColor(couleur));
        b.setPadding(dp(12), dp(12), dp(12), dp(12));
        return b;
    }

    int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    void afficherEcran(String msg, boolean attente) {
        ui.post(() -> {
            ecran.setVisibility(View.VISIBLE);
            web.setVisibility(View.GONE);
            etat.setText(msg);
            roue.setVisibility(attente ? View.VISIBLE : View.INVISIBLE);
        });
    }

    void ouvrir(String base) {
        serveur = base;
        prefs.edit().putString("serveur", base).apply();
        ui.post(() -> {
            ecran.setVisibility(View.GONE);
            web.setVisibility(View.VISIBLE);
            web.loadUrl(base + "/app/");
        });
    }

    // ------------------------------------------------------------------ connexion au PC
    void demarrer() {
        String s = prefs.getString("serveur", null);
        if (s == null) { rechercher(); return; }
        afficherEcran("جارٍ الاتصال بالحاسوب…\nConnexion au PC…", true);
        fils.execute(() -> {
            if (repond(s, 2500)) ouvrir(s);
            else rechercher();
        });
    }

    boolean repond(String base, int delai) {
        try {
            HttpURLConnection c = (HttpURLConnection) new URL(base + "/api/ping").openConnection();
            c.setConnectTimeout(delai);
            c.setReadTimeout(delai);
            int code = c.getResponseCode();
            c.disconnect();
            return code == 200;
        } catch (Exception e) {
            return false;
        }
    }

    void rechercher() {
        afficherEcran("البحث عن حاسوب الوكالة على الـ Wi-Fi…\nRecherche du PC de l'agence sur le Wi-Fi…", true);
        fils.execute(() -> {
            String trouve = chercherUdp();
            if (trouve == null) trouve = chercherBalayage();
            if (trouve != null) ouvrir(trouve);
            else afficherEcran("لم يتم العثور على الحاسوب.\nتأكد أن الهاتف على Wi-Fi الوكالة، وأن الحاسوب الرئيسي مشغل والبرنامج مفتوح.\n\n"
                    + "PC introuvable. Vérifiez le Wi-Fi de l'agence, et que le PC principal est allumé, programme ouvert.", false);
        });
    }

    /** Même méthode que les autres PC : « ADEMFITT? » en diffusion, le PC principal répond « ADEMFITT!{...} ». */
    String chercherUdp() {
        WifiManager.MulticastLock verrou = null;
        try {
            WifiManager wm = (WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            if (wm != null) { verrou = wm.createMulticastLock("ademfitt"); verrou.acquire(); }
            DatagramSocket s = new DatagramSocket();
            s.setBroadcast(true);
            s.setSoTimeout(400);
            byte[] q = "ADEMFITT?".getBytes("UTF-8");
            List<InetAddress> cibles = new ArrayList<>();
            cibles.add(InetAddress.getByName("255.255.255.255"));
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback()) continue;
                for (InterfaceAddress ia : ni.getInterfaceAddresses()) if (ia.getBroadcast() != null) cibles.add(ia.getBroadcast());
            }
            long fin = System.currentTimeMillis() + 3500;
            int envois = 0;
            byte[] buf = new byte[1024];
            while (System.currentTimeMillis() < fin) {
                if (envois < 4) {
                    for (InetAddress c : cibles) try { s.send(new DatagramPacket(q, q.length, c, PORT_UDP)); } catch (Exception ignored) { }
                    envois++;
                }
                try {
                    DatagramPacket p = new DatagramPacket(buf, buf.length);
                    s.receive(p);
                    String r = new String(p.getData(), 0, p.getLength(), "UTF-8");
                    if (r.startsWith("ADEMFITT!")) {
                        int port = PORT;
                        try { port = new JSONObject(r.substring(9)).optInt("port", PORT); } catch (Exception ignored) { }
                        String base = "http://" + p.getAddress().getHostAddress() + ":" + port;
                        if (repond(base, 2500)) { s.close(); return base; }
                    }
                } catch (java.net.SocketTimeoutException ignored) { }
            }
            s.close();
        } catch (Exception ignored) {
        } finally {
            if (verrou != null) try { verrou.release(); } catch (Exception ignored) { }
        }
        return null;
    }

    /** Si la diffusion est bloquée par le routeur : on essaie chaque adresse du réseau (x.x.x.1 à x.x.x.254). */
    String chercherBalayage() {
        String prefixe = null;
        try {
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback()) continue;
                for (InterfaceAddress ia : ni.getInterfaceAddresses()) {
                    InetAddress a = ia.getAddress();
                    if (a instanceof Inet4Address && a.isSiteLocalAddress()) {
                        String ip = a.getHostAddress();
                        prefixe = ip.substring(0, ip.lastIndexOf('.') + 1);
                    }
                }
            }
        } catch (Exception ignored) { }
        if (prefixe == null) return null;
        AtomicReference<String> trouve = new AtomicReference<>();
        ExecutorService pool = Executors.newFixedThreadPool(32);
        for (int i = 1; i < 255; i++) {
            final String base = "http://" + prefixe + i + ":" + PORT;
            pool.execute(() -> { if (trouve.get() == null && repond(base, 700)) trouve.compareAndSet(null, base); });
        }
        pool.shutdown();
        try { pool.awaitTermination(25, TimeUnit.SECONDS); } catch (InterruptedException ignored) { }
        return trouve.get();
    }

    void adresseManuelle() {
        EditText e = new EditText(this);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        e.setHint("192.168.1.10");
        String s = prefs.getString("serveur", "");
        e.setText(s.replace("http://", "").replace(":" + PORT, ""));
        new AlertDialog.Builder(this)
                .setTitle("عنوان الحاسوب الرئيسي • Adresse du PC")
                .setMessage("يظهر في البرنامج : Paramètres ← Téléphones")
                .setView(e)
                .setPositiveButton("OK", (d, w) -> {
                    String x = e.getText().toString().trim();
                    if (x.isEmpty()) return;
                    if (!x.startsWith("http")) x = "http://" + x;
                    if (!x.substring(7).contains(":")) x = x + ":" + PORT;
                    final String base = x.replaceAll("/+$", "");
                    afficherEcran("جارٍ الاتصال…\nConnexion…", true);
                    fils.execute(() -> {
                        if (repond(base, 4000)) ouvrir(base);
                        else afficherEcran("الحاسوب لا يجيب على هذا العنوان.\nLe PC ne répond pas à cette adresse : " + base, false);
                    });
                })
                .setNegativeButton("إلغاء", null)
                .show();
    }

    // ------------------------------------------------------------------ navigateur intégré
    class Client extends WebViewClient {
        @Override
        public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
            Uri u = r.getUrl();
            String sc = u.getScheme() == null ? "" : u.getScheme();
            if (sc.equals("http") || sc.equals("https")) {
                if (serveur != null && u.toString().startsWith(serveur)) return false;
                try { startActivity(new Intent(Intent.ACTION_VIEW, u)); } catch (Exception ignored) { }
                return true;
            }
            try {
                Intent i;
                if (sc.equals("sms") || sc.equals("smsto")) {
                    // « sms:0550…?body=… » est une adresse opaque : getQueryParameter() y lève une exception (corrigé v2)
                    String reste = u.getEncodedSchemeSpecificPart();
                    String num = reste, corps = null;
                    int q = reste.indexOf('?');
                    if (q >= 0) {
                        num = reste.substring(0, q);
                        for (String kv : reste.substring(q + 1).split("&"))
                            if (kv.startsWith("body=")) corps = Uri.decode(kv.substring(5));
                    }
                    i = new Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + Uri.decode(num)));
                    if (corps != null) i.putExtra("sms_body", corps);
                } else {
                    i = sc.equals("tel") ? new Intent(Intent.ACTION_DIAL, u) : new Intent(Intent.ACTION_VIEW, u);
                }
                startActivity(i);
            } catch (Exception e) {
                Toast.makeText(MainActivity.this, "Impossible : " + u, Toast.LENGTH_SHORT).show();
            }
            return true;
        }

        @Override
        public void onPageFinished(WebView v, String url) {
            // les documents (facture, feuille du guide…) : le bouton « Imprimer » utilise l'impression Android
            v.evaluateJavascript("window.print=function(){AndroidApp.imprimer();};", null);
        }

        @Override
        public void onReceivedError(WebView v, WebResourceRequest r, WebResourceError e) {
            if (r.isForMainFrame()) {
                afficherEcran("انقطع الاتصال بالحاسوب الرئيسي.\nConnexion au PC perdue.", false);
            }
        }
    }

    @Override
    public void onBackPressed() {
        if (web.getVisibility() == View.VISIBLE && web.canGoBack()) web.goBack();
        else super.onBackPressed();
    }

    // ------------------------------------------------------------------ pont JavaScript (application <-> Android)
    class Pont {
        @JavascriptInterface
        public int version() {
            try {
                PackageInfo pi = getPackageManager().getPackageInfo(getPackageName(), 0);
                return pi.versionCode;
            } catch (Exception e) { return 0; }
        }

        @JavascriptInterface
        public void sms(String numero, String texte) {
            runOnUiThread(() -> {
                try {
                    Intent i = new Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + (numero == null ? "" : numero)));
                    i.putExtra("sms_body", texte == null ? "" : texte);
                    startActivity(i);
                } catch (Exception e) {
                    Toast.makeText(MainActivity.this, "Aucune application SMS", Toast.LENGTH_SHORT).show();
                }
            });
        }

        @JavascriptInterface
        public void changerServeur() {
            ui.post(() -> { prefs.edit().remove("serveur").apply(); rechercher(); });
        }

        @JavascriptInterface
        public void imprimer() {
            ui.post(() -> {
                PrintManager pm = (PrintManager) getSystemService(Context.PRINT_SERVICE);
                String nom = "Adem Fitt - " + web.getTitle();
                PrintDocumentAdapter ad = web.createPrintDocumentAdapter(nom);
                pm.print(nom, ad, new PrintAttributes.Builder().setMediaSize(PrintAttributes.MediaSize.ISO_A4).build());
            });
        }

        @JavascriptInterface
        public void notifier(String titre, String texte) {
            ui.post(() -> notification(titre, texte));
        }

        @JavascriptInterface
        public void telechargerMaj(String url) {
            ui.post(() -> Toast.makeText(MainActivity.this, "جارٍ تحميل التحديث… • Téléchargement…", Toast.LENGTH_LONG).show());
            fils.execute(() -> telecharger(url));
        }
    }

    void notification(String titre, String texte) {
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(new NotificationChannel("maj", "Mises à jour", NotificationManager.IMPORTANCE_DEFAULT));
        }
        Intent i = new Intent(this, MainActivity.class).setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent pi = PendingIntent.getActivity(this, 0, i, PendingIntent.FLAG_IMMUTABLE);
        nm.notify(1, new NotificationCompat.Builder(this, "maj")
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle(titre).setContentText(texte).setContentIntent(pi).setAutoCancel(true).build());
    }

    void telecharger(String url) {
        try {
            File dir = new File(getExternalFilesDir(null), "maj");
            dir.mkdirs();
            File f = new File(dir, "AdemFitt.apk");
            HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(8000);
            c.setReadTimeout(60000);
            try (InputStream in = c.getInputStream(); FileOutputStream out = new FileOutputStream(f)) {
                byte[] b = new byte[65536];
                int n;
                while ((n = in.read(b)) > 0) out.write(b, 0, n);
            }
            ui.post(() -> installer(f));
        } catch (Exception e) {
            ui.post(() -> Toast.makeText(this, "تعذّر التحميل • Échec : " + e.getMessage(), Toast.LENGTH_LONG).show());
        }
    }

    void installer(File f) {
        if (Build.VERSION.SDK_INT >= 26 && !getPackageManager().canRequestPackageInstalls()) {
            Toast.makeText(this, "اسمح بتثبيت التطبيقات من هذا المصدر ثم اضغط « تثبيت » من جديد", Toast.LENGTH_LONG).show();
            startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + getPackageName())));
            return;
        }
        Uri u = FileProvider.getUriForFile(this, "dz.ademfitt.app.fichiers", f);
        Intent i = new Intent(Intent.ACTION_VIEW);
        i.setDataAndType(u, "application/vnd.android.package-archive");
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
        startActivity(i);
    }
}
