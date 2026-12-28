package app.campusconnect.wifi;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.net.Uri;
import android.net.http.SslCertificate;
import android.net.http.SslError;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.InputType;
import android.text.method.PasswordTransformationMethod;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.webkit.CookieManager;
import android.webkit.JsResult;
import android.webkit.SslErrorHandler;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebStorage;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;
import org.json.JSONTokener;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Scanner;

/**
 * One tap Wi-Fi login: find Wi-Fi -> check if internet already works -> open the portal ->
 * let portal.js fill the login, tick the terms, press Login and Continue -> check the internet again.
 */
public class MainActivity extends Activity {
    private static final String VERSION = "1.5";
    private static final String CHECK_URL = "http://connectivitycheck.gstatic.com/generate_204";
    /** Plain http pages a Wi-Fi portal normally redirects. The second is the one Apple devices use. */
    private static final String[] PROBES = {CHECK_URL, "http://captive.apple.com/hotspot-detect.html", "http://neverssl.com/"};
    private static final String PORTAL_URL = "https://jionet2.jio.in/";
    private static final String PORTAL_URL_2 = "https://jionet2.jio.in:8443/";   // used on college JioNet
    private static final int MAX_TRIES = 3;
    private static final int TICK_MS = 700;
    private static final int TRY_TICKS = 45;        // about 30 seconds

    private static final String HANDS_OFF = "Please don\u2019t touch the screen. You will be connected automatically.";

    private final Handler ui = new Handler(Looper.getMainLooper());
    private Vault vault;
    private ConnectivityManager cm;
    private WifiHelper wifiHelper;
    private boolean askedForWifi;       // the "turn on Wi-Fi" message is on screen
    private final BroadcastReceiver wifiSwitch = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            continueIfWifiOn();
        }
    };
    private ConnectivityManager.NetworkCallback wifiWatcher;
    private Network wifi;
    private String script;

    private WebView web;
    private Stage stage;                // null while a form is on screen
    private FrameLayout area;
    private LinearLayout links;
    private Button connect;
    private TextView page, details;
    private Typeface display, textFont, medium;

    private final StringBuffer report = new StringBuffer();
    private volatile String redirect;   // where the Wi-Fi sent our http request, i.e. the portal
    private volatile boolean wifiAnswered;
    private String problem = "";
    private String lastState = "";
    private String dataLeft = "";

    private boolean running;
    private int session;                // one per tap on Connect
    private int run;                    // goes up on every page try, so late callbacks from old ones are ignored
    private int checkingRun = -1;
    private int tries;
    private int ticks;
    private int logins;                 // passwords submitted in this session, at most 2

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(Stage.TOP);
        getWindow().setNavigationBarColor(Stage.BOTTOM);
        display = Typeface.createFromAsset(getAssets(), "fonts/display.ttf");
        textFont = Typeface.createFromAsset(getAssets(), "fonts/text.ttf");
        medium = Typeface.createFromAsset(getAssets(), "fonts/medium.ttf");
        vault = new Vault(this);
        cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
        script = readAsset("portal.js");
        wifiHelper = new WifiHelper(this);
        registerReceiver(wifiSwitch, new IntentFilter(WifiManager.WIFI_STATE_CHANGED_ACTION));
        if (vault.hasLogin()) {
            showHome();
            start();
        } else {
            showForm(true);
        }
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        if (stage != null && !running) start();
    }

    @Override
    protected void onResume() {
        super.onResume();
        continueIfWifiOn();
    }

    @Override
    protected void onDestroy() {
        unregisterReceiver(wifiSwitch);
        stopRun();
        cm.bindProcessToNetwork(null);
        if (web != null) web.destroy();
        web = null;
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        if (stage == null && vault.hasLogin()) {
            showHome();                             // leave the Account page
        } else if (stage != null && stage.getVisibility() != View.VISIBLE) {
            showJioPage(false);
        } else if (running) {
            stopRun();
            ready();
        } else {
            super.onBackPressed();
        }
    }

    // ---------- screens ----------

    /** The page to enter the login: once on the first day, and later from Account. */
    private void showForm(final boolean firstTime) {
        stopRun();
        askedForWifi = false;
        stage = null;
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(28), dp(56), dp(28), dp(40));

        box.addView(text(firstTime ? "Campus Connect" : "Account", 17, Stage.GOLD, medium, 0));
        box.addView(text(firstTime ? "Enter it once. Stay connected." : "Change your login", 40, Stage.PEARL, display, 10));
        TextView intro = text(firstTime
                ? "Type your JioID and password just this one time. From tomorrow, the app signs you in by itself."
                : "Type your new JioID or password here. It replaces the one saved on this phone.", 17, Stage.MIST, textFont, 14);
        intro.setLineSpacing(0, 1.15f);
        box.addView(intro);

        final EditText user = field(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        final EditText pass = field(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        if (!firstTime) {
            try {
                user.setText(vault.user());
            } catch (Exception ignored) {
            }
        }
        box.addView(text("JioID", 15, Stage.GOLD, medium, 32));
        box.addView(user, row(8));
        box.addView(text("Password", 15, Stage.GOLD, medium, 20));
        box.addView(pass, row(8));

        final EditText wifiName = field(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        wifiName.setText(vault.wifiName());

        CheckBox show = check("Show password");
        show.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            public void onCheckedChanged(CompoundButton v, boolean on) {
                pass.setTransformationMethod(on ? null : PasswordTransformationMethod.getInstance());
                pass.setSelection(pass.length());
            }
        });
        box.addView(show, row(8));
        final CheckBox agree = check("I agree to the JioNet terms and privacy policy. Accept them for me each time I sign in.");
        agree.setChecked(!firstTime);
        if (firstTime) {
            box.addView(agree, row(4));
        } else {
            box.addView(text("College Wi-Fi name", 15, Stage.GOLD, medium, 16));
            box.addView(wifiName, row(8));
            box.addView(text("Type it exactly as it appears in your Wi-Fi list.", 15, Stage.MIST, textFont, 8));
        }

        final TextView error = text("", 15, Color.rgb(255, 170, 150), textFont, 8);
        box.addView(error);
        Button save = gold(firstTime ? "Continue" : "Save changes");
        save.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                String u = user.getText().toString().trim();
                String p = pass.getText().toString();
                if (u.isEmpty() || p.isEmpty()) {
                    error.setText("Enter both your JioID and password.");
                } else if (!agree.isChecked()) {
                    error.setText("Tick the terms box to continue.");
                } else {
                    try {
                        vault.save(u, p);
                        String name = wifiName.getText().toString().trim();
                        if (!name.equals(vault.wifiName())) {
                            wifiHelper.withdraw();
                            vault.saveWifiName(name);
                        }
                        showHome();
                    } catch (Exception e) {
                        error.setText("This phone could not save the login securely. " + e.getMessage());
                    }
                }
            }
        });
        box.addView(save, new LinearLayout.LayoutParams(-1, dp(58)));
        ((LinearLayout.LayoutParams) save.getLayoutParams()).topMargin = dp(12);

        if (firstTime) {
            TextView note = text("You can change these anytime in Account. They stay encrypted on this phone and go only to the Jio login page.", 15, Stage.MIST, textFont, 20);
            note.setLineSpacing(0, 1.15f);
            box.addView(note);
        } else {
            LinearLayout more = new LinearLayout(this);
            TextView cancel = link("Cancel");
            cancel.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) { showHome(); }
            });
            TextView remove = link("Remove login");
            remove.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    vault.clear();
                    showForm(true);
                }
            });
            more.addView(cancel, new LinearLayout.LayoutParams(0, dp(52), 1));
            more.addView(remove, new LinearLayout.LayoutParams(0, dp(52), 1));
            box.addView(more, row(8));
        }

        ScrollView s = new ScrollView(this);
        s.setFillViewport(true);
        s.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{Stage.TOP, Stage.BOTTOM}));
        s.addView(box);
        setContentView(s);
    }

    private void showHome() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Stage.BOTTOM);

        // The Jio page works behind the stage, so nobody can touch it by accident
        area = new FrameLayout(this);
        boolean still = Settings.Global.getFloat(getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f;
        stage = new Stage(this, getResources().getDisplayMetrics().density, display, textFont, still);
        area.addView(stage, new FrameLayout.LayoutParams(-1, -1));
        root.addView(area, new LinearLayout.LayoutParams(-1, 0, 1));
        if (web != null) web.destroy();
        web = null;

        connect = gold("Connect");
        connect.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (askedForWifi && !wifiHelper.isOn()) {
                    startActivity(WifiHelper.switchScreen());
                } else if (!running) {
                    start();
                }
            }
        });
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(-1, dp(58));
        cp.setMargins(dp(28), dp(8), dp(28), 0);
        root.addView(connect, cp);

        links = new LinearLayout(this);
        links.setPadding(dp(16), dp(6), dp(16), dp(14));
        TextView account = link("Account");
        account.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { showForm(false); }
        });
        TextView settings = link("Wi-Fi");
        settings.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { startActivity(new Intent(Settings.ACTION_WIFI_SETTINGS)); }
        });
        page = link("Jio page");
        page.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { showJioPage(stage.getVisibility() == View.VISIBLE); }
        });
        details = link("Report");
        details.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { showReport(); }
        });
        for (TextView l : new TextView[]{account, settings, page, details}) {
            links.addView(l, new LinearLayout.LayoutParams(0, dp(48), 1));
        }
        root.addView(links);
        setContentView(root);
        ready();
    }

    private void ready() {
        controls("Connect", false);
        stage.set(Stage.IDLE, "Ready to connect", "", "Tap Connect, then leave the screen alone. The app does everything for you.", 0);
    }

    /** button null hides everything under the stage, so there is nothing to press while connecting. */
    private void controls(String button, boolean failed) {
        stage.setVisibility(View.VISIBLE);
        page.setText("Jio page");
        connect.setVisibility(button == null ? View.INVISIBLE : View.VISIBLE);
        links.setVisibility(button == null ? View.INVISIBLE : View.VISIBLE);
        if (button != null) connect.setText(button);
        page.setVisibility(failed && web != null ? View.VISIBLE : View.GONE);
        details.setVisibility(failed ? View.VISIBLE : View.GONE);
    }

    private void showJioPage(boolean on) {
        stage.setVisibility(on ? View.INVISIBLE : View.VISIBLE);
        page.setText(on ? "Hide page" : "Jio page");
    }

    private void showReport() {
        new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle("Error report")
                .setMessage(report.toString())
                .setPositiveButton("Copy", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int which) {
                        ClipboardManager cb = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                        cb.setPrimaryClip(ClipData.newPlainText("Campus Connect report", report.toString()));
                        Toast.makeText(MainActivity.this, "Report copied", Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("Close", null)
                .show();
    }

    /** Made after the app is tied to Wi-Fi, so the browser engine starts on the right network. */
    private void newWebView() {
        if (web != null) {
            area.removeView(web);
            web.destroy();
        }
        // Start every login like the very first one, with nothing remembered from an earlier try
        CookieManager.getInstance().removeAllCookies(null);
        WebStorage.getInstance().deleteAllData();
        web = new WebView(this);
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setDomStorageEnabled(true);
        web.getSettings().setSaveFormData(false);
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onJsAlert(WebView v, String url, String message, JsResult r) {
                pageSaid(message);
                r.confirm();
                return true;
            }

            @Override
            public boolean onJsConfirm(WebView v, String url, String message, JsResult r) {
                pageSaid(message);
                r.cancel();     // never agree to a question on the user's behalf
                return true;
            }
        });
        web.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView v, String url) {
                if (running) log("page: " + clean(url));
            }

            @Override
            public void onReceivedError(WebView v, WebResourceRequest q, WebResourceError e) {
                if (!running || !q.isForMainFrame()) return;
                log("page error: " + e.getDescription() + " (" + e.getErrorCode() + ") " + clean(q.getUrl().toString()));
                if (problem.isEmpty()) problem = "The login page did not open (" + e.getDescription() + ").";
                ticks = Math.max(ticks, TRY_TICKS - 4);   // do not wait for the full timeout
            }

            @Override
            public void onReceivedSslError(WebView v, SslErrorHandler h, SslError e) {
                h.cancel();     // never type a password into a page we cannot verify
                if (!running) return;
                String[] kinds = {"not yet valid", "expired", "wrong host name", "not trusted", "bad date", "invalid"};
                int k = e.getPrimaryError();
                String kind = k >= 0 && k < kinds.length ? kinds[k] : "error " + k;
                SslCertificate c = e.getCertificate();
                log("certificate " + kind + ": " + clean(e.getUrl()));
                log("  for " + c.getIssuedTo().getCName() + ", by " + c.getIssuedBy().getCName()
                        + ", until " + c.getValidNotAfterDate());
                problem = "Android could not verify the Jio page's security certificate (" + kind + "), so your password was not sent.";
                ticks = Math.max(ticks, TRY_TICKS - 4);
            }
        });
        area.addView(web, 0, new FrameLayout.LayoutParams(-1, -1));
    }

    // ---------- the one-tap flow ----------

    private void askForWifi() {
        stopRun();
        askedForWifi = true;
        controls("Turn on Wi-Fi", false);
        stage.set(Stage.FAILED, "Please turn on Wi-Fi", "", "Switch it on and the app does the rest. It joins JioNet and signs you in automatically.", 0);
    }

    private void continueIfWifiOn() {
        if (askedForWifi && stage != null && wifiHelper.isOn()) start();
    }

    private void start() {
        if (!wifiHelper.isOn()) {
            askForWifi();
            return;
        }
        stopRun();
        askedForWifi = false;
        running = true;
        tries = 0;
        logins = 0;
        dataLeft = "";
        problem = "";
        lastState = "";
        wifi = null;
        redirect = null;
        wifiAnswered = false;
        report.setLength(0);
        log("Campus Connect " + VERSION + ", Android " + Build.VERSION.RELEASE + ", " + Build.MODEL);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        controls(null, false);
        say("Finding your Wi-Fi", HANDS_OFF, 0.08f);
        final int me = ++session;

        wifiWatcher = new ConnectivityManager.NetworkCallback() {
            @Override
            public void onAvailable(final Network n) {
                ui.post(new Runnable() {
                    public void run() {
                        if (me == session && running && wifi == null) wifiFound(n);
                    }
                });
            }

            @Override
            public void onLost(final Network n) {
                ui.post(new Runnable() {
                    public void run() {
                        if (me != session || !running || !n.equals(wifi)) return;
                        log("wifi dropped by the phone");
                        wifi = null;
                        MainActivity.this.run++;    // pause the page steps until Wi-Fi is back
                        say("Wi-Fi dropped", "Waiting for JioNet to come back. Please don\u2019t touch the screen.", 0.08f);
                        waitForWifi(me, 20000);
                    }
                });
            }
        };
        // Asking for Wi-Fi (not just watching it) stops Android from leaving JioNet for mobile data mid-login
        cm.requestNetwork(new NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build(), wifiWatcher);
        log("join college wifi: " + wifiHelper.suggest(vault.wifiName()));
        ui.postDelayed(new Runnable() {
            public void run() {
                if (me == session && running && wifi == null) {
                    say("Joining JioNet", "This can take a few seconds. If your phone asks to allow Wi-Fi from Campus Connect, tap Allow.", 0.12f);
                }
            }
        }, 2500);
        waitForWifi(me, 40000);
    }

    private void waitForWifi(final int me, int ms) {
        ui.postDelayed(new Runnable() {
            public void run() {
                if (me != session || !running || wifi != null) return;
                if (!wifiHelper.isOn()) {
                    askForWifi();
                } else {
                    fail("JioNet did not connect", "Join JioNet in Wi-Fi settings, then tap Try again. If it says IP configuration failure, forget JioNet there and join it again.");
                }
            }
        }, ms);
    }

    private void wifiFound(Network n) {
        wifi = n;
        run++;
        // Send everything through Wi-Fi even if mobile data is on
        log("wifi found, bound: " + cm.bindProcessToNetwork(n));
        describe(n);
        say("Checking your Wi-Fi", HANDS_OFF, 0.18f);
        checkInternet(true);
    }

    /** Asks a tiny Google page that returns 204 only when the internet really works. */
    private void checkInternet(final boolean first) {
        if (checkingRun == run) return;
        checkingRun = run;
        final int me = run;
        final Network net = wifi;
        new Thread(new Runnable() {
            public void run() {
                final boolean online = probe(net, CHECK_URL, first) == 204;
                if (first && !online) {
                    for (int i = 1; i < PROBES.length && redirect == null; i++) probe(net, PROBES[i], true);
                }
                ui.post(new Runnable() {
                    public void run() {
                        if (checkingRun == me) checkingRun = -1;
                        if (!running || me != MainActivity.this.run) return;
                        if (online) {
                            done();
                        } else if (first) {
                            openPortal();
                        }
                    }
                });
            }
        }).start();
    }

    /** One request over Wi-Fi without following redirects. Returns the status code, or -1 if it failed. */
    private int probe(Network net, String url, boolean write) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) net.openConnection(new URL(url));
            c.setInstanceFollowRedirects(false);
            c.setUseCaches(false);
            c.setConnectTimeout(6000);
            c.setReadTimeout(6000);
            int code = c.getResponseCode();
            String to = c.getHeaderField("Location");
            wifiAnswered = true;
            if (write) log(code + " from " + clean(url) + (to == null ? "" : " -> " + clean(to)));
            if (code >= 300 && code < 400 && to != null && redirect == null && url.startsWith("http:")) {
                redirect = new URL(new URL(url), to).toString();
            }
            return code;
        } catch (Exception e) {
            if (write) {
                Throwable t = e;
                while (t.getCause() != null && t.getCause() != t) t = t.getCause();
                log("failed " + clean(url) + ": " + e.getClass().getSimpleName() + ", " + t.getMessage());
            }
            return -1;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private void describe(Network n) {
        NetworkCapabilities nc = cm.getNetworkCapabilities(n);
        if (nc != null) {
            log("login page seen by Android: " + nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL)
                    + ", internet works: " + nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED));
        }
        try {   // Android 9+; called by name because we compile against an older SDK
            Object lp = cm.getLinkProperties(n);
            log("private DNS: " + lp.getClass().getMethod("isPrivateDnsActive").invoke(lp)
                    + " " + lp.getClass().getMethod("getPrivateDnsServerName").invoke(lp));
        } catch (Exception ignored) {
        }
    }

    private void log(String line) {
        report.append(line).append('\n');
    }

    /** Address without its values: portal links can carry the phone's MAC address and session codes. */
    private static String clean(String url) {
        if (url == null) return "none";
        int cut = url.length();
        for (char x : new char[]{'?', '#', ';'}) {
            int at = url.indexOf(x);
            if (at >= 0) cut = Math.min(cut, at);
        }
        return url.substring(0, cut) + (cut < url.length() ? "?..." : "");
    }

    private void openPortal() {
        if (tries >= MAX_TRIES) {
            if (problem.isEmpty()) {
                problem = wifiAnswered ? "The Jio page did not finish loading." : "JioNet is connected but not answering.";
            }
            fail("Could not log in", problem);
            return;
        }
        tries++;
        // First the address the Wi-Fi gave us, then the two known portal addresses
        openPage(tries == 1 && redirect != null ? redirect : tries == 3 ? PORTAL_URL_2 : PORTAL_URL);
    }

    private void openPage(String url) {
        ticks = 0;
        run++;
        say("Opening JioNet", HANDS_OFF, 0.3f);
        newWebView();
        log("try " + tries + ": " + clean(url));
        web.loadUrl(url);
        tick(run);
    }

    private void tick(final int me) {
        ui.postDelayed(new Runnable() {
            public void run() {
                if (me != run || !running) return;
                ticks++;
                if (ticks > TRY_TICKS) {
                    log("no result in time");
                    openPortal();
                    return;
                }
                step(me);
                tick(me);
            }
        }, TICK_MS);
    }

    private void step(final int me) {
        if (web == null) return;
        String url = web.getUrl();
        if (url == null) return;
        Uri u = Uri.parse(url);
        String host = u.getHost() == null ? "" : u.getHost().toLowerCase();
        boolean jio = host.equals("jio.in") || host.endsWith(".jio.in")
                || host.equals("jio.com") || host.endsWith(".jio.com");
        if (!jio) return;
        if (!"https".equals(u.getScheme())) {
            if (ticks < 9) return;      // may still be redirecting to https
            fail("Jio page is not secure", "It opened without https, so your password was not filled in.");
            return;
        }
        String call;
        try {
            // At most two password submissions per tap, and none after Jio says the login is wrong
            int attempt = logins >= 2 ? 0 : logins + 1;
            call = script + "(" + JSONObject.quote(vault.user()) + "," + JSONObject.quote(vault.pass())
                    + "," + attempt + ")";
        } catch (Exception e) {
            vault.clear();
            showForm(true);
            return;
        }
        web.evaluateJavascript(call, new ValueCallback<String>() {
            public void onReceiveValue(String raw) {
                if (me == run && running) handle(raw);
            }
        });
    }

    private void handle(String raw) {
        String state = "unknown", info = "";
        JSONObject o = null;
        try {
            o = new JSONObject((String) new JSONTokener(raw).nextValue());
            state = o.getString("state");
            info = o.getString("info");
        } catch (Exception ignored) {
        }
        if (!(state + info).equals(lastState)) {
            lastState = state + info;
            log("step: " + state + (info.isEmpty() ? "" : " (" + hideId(info) + ")"));
        }
        if (o != null && o.has("x")) tap((float) o.optDouble("x"), (float) o.optDouble("y"));

        if (state.equals("filled")) {
            say("Entering your details", HANDS_OFF, 0.45f);
        } else if (state.equals("terms")) {
            say("Accepting the terms", HANDS_OFF, 0.55f);
        } else if (state.equals("login")) {
            logins++;
            ticks = 0;      // Jio gets the full time to answer
            say("Signing you in", HANDS_OFF, 0.7f);
        } else if (state.equals("agree")) {
            logins--;       // the page itself refused, so Jio never received this login
            say("Accepting the terms", HANDS_OFF, 0.55f);
        } else if (state.equals("waiting")) {
            checkInternet(false);   // the internet may already be on, whatever the page shows
        } else if (state.equals("cleared")) {
            openPage(PORTAL_URL);   // a fresh page behaves like the first time; a used one may not
        } else if (state.equals("plan")) {
            dataLeft = info;
            say("Starting your plan", HANDS_OFF, 0.86f);
        } else if (state.equals("connected")) {
            say("Almost there", HANDS_OFF, 0.95f);
            checkInternet(false);
        } else if (state.equals("rejected")) {
            fail("Jio did not accept this login", hideId(info) + ". Check it in Account.");
        } else if (state.equals("stopped")) {
            fail("Jio asked for the login again", problem.isEmpty() ? hideId(info) : problem);
        }
    }

    /** A real touch on the page, for buttons that ignore clicks made by a script. */
    private void tap(float x, float y) {
        if (web == null || x < 0 || y < 0 || x > web.getWidth() || y > web.getHeight()) return;
        long t = SystemClock.uptimeMillis();
        MotionEvent down = MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, x, y, 0);
        MotionEvent up = MotionEvent.obtain(t, t + 60, MotionEvent.ACTION_UP, x, y, 0);
        web.dispatchTouchEvent(down);
        web.dispatchTouchEvent(up);
        down.recycle();
        up.recycle();
    }

    private void pageSaid(String message) {
        problem = "Jio says: " + hideId(message);
        log("page message: " + hideId(message));
    }

    private String hideId(String s) {
        try {
            return s.replace(vault.pass(), "***").replace(vault.user(), "***");
        } catch (Exception e) {
            return "";
        }
    }

    private void done() {
        Network n = wifi;
        boolean already = logins == 0 && dataLeft.isEmpty();
        stopRun();
        cm.reportNetworkConnectivity(n, true); // tells Android to re-check, so its sign-in warning goes away
        String big = "", more = "Your Wi-Fi is ready. Enjoy.";
        int at = dataLeft.indexOf(" left");
        if (at > 0) {
            int ends = dataLeft.indexOf("plan ends ");
            big = dataLeft.substring(0, at);
            more = "Data left." + (ends > 0 ? " Plan ends " + dataLeft.substring(ends + 10) : "");
        }
        controls("Check again", false);
        stage.set(Stage.DONE, already ? "Already connected" : "Connected", big, more, 1);
        stage.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
    }

    private void fail(String title, String why) {
        stopRun();
        controls("Try again", true);
        stage.set(Stage.FAILED, title, "", why.isEmpty() ? "Tap Try again. If it keeps happening, open Report." : why, 0);
    }

    private void stopRun() {
        running = false;
        run++;
        session++;
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (wifiWatcher != null) {
            cm.unregisterNetworkCallback(wifiWatcher);
            wifiWatcher = null;
        }
    }

    private void say(String title, String more, float progress) {
        stage.set(Stage.WORKING, title, "", more, progress);
    }

    // ---------- small helpers ----------

    private String readAsset(String name) {
        try {
            InputStream in = getAssets().open(name);
            String s = new Scanner(in, "UTF-8").useDelimiter("\\A").next();
            in.close();
            return s.trim();
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private LinearLayout.LayoutParams row(int top) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = dp(top);
        return p;
    }

    private GradientDrawable shape(int fill, int edge) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(dp(12));
        g.setStroke(Math.max(1, dp(1)), edge);
        return g;
    }

    private TextView text(String s, int size, int color, Typeface face, int top) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        t.setTypeface(face);
        t.setLayoutParams(row(top));
        return t;
    }

    private EditText field(int type) {
        EditText e = new EditText(this);
        e.setInputType(type);
        e.setTypeface(textFont);        // after the input type, which resets the font for passwords
        e.setTextSize(18);
        e.setTextColor(Stage.PEARL);
        e.setMinHeight(dp(58));
        e.setBackground(shape(Color.argb(90, 20, 3, 10), Color.argb(130, 232, 200, 146)));
        e.setPadding(dp(18), dp(14), dp(18), dp(14));
        return e;
    }

    private CheckBox check(String s) {
        CheckBox c = new CheckBox(this);
        c.setText(s);
        c.setTextSize(15);
        c.setTypeface(textFont);
        c.setTextColor(Stage.PEARL);
        c.setButtonTintList(ColorStateList.valueOf(Stage.GOLD));
        c.setMinHeight(dp(48));
        c.setPadding(dp(8), dp(4), 0, dp(4));
        return c;
    }

    private Button gold(String s) {
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextSize(19);
        b.setTypeface(medium);
        b.setTextColor(Color.rgb(48, 8, 24));
        b.setGravity(Gravity.CENTER);
        b.setStateListAnimator(null);
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Color.rgb(247, 224, 180), Color.rgb(217, 178, 118)});
        g.setCornerRadius(dp(29));
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x50FFFFFF), g, null));
        return b;
    }

    private TextView link(String s) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(16);
        t.setTypeface(medium);
        t.setTextColor(Stage.GOLD);
        t.setGravity(Gravity.CENTER);
        t.setClickable(true);
        t.setFocusable(true);
        t.setBackground(new RippleDrawable(ColorStateList.valueOf(0x40E8C892), null, shape(Color.WHITE, Color.WHITE)));
        return t;
    }
}
