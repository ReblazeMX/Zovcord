package dev.vendicated.vencord;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.net.Uri;
import android.net.VpnService;
import android.os.Build;
import android.os.Bundle;
import android.os.StrictMode;
import android.view.KeyEvent;
import android.view.WindowInsets;
import android.webkit.ValueCallback;
import android.webkit.WebView;
import android.widget.Button;
import android.widget.RadioGroup;
import android.widget.Switch;
import android.widget.Toast;

import java.io.IOException;
import java.util.Objects;

import io.github.romanvht.byedpi.activities.BypassSettingsActivity;
import io.github.romanvht.byedpi.data.Mode;
import io.github.romanvht.byedpi.services.ByeDpiProxyService;
import io.github.romanvht.byedpi.services.ByeDpiVpnService;
import io.github.romanvht.byedpi.services.ServiceManager;

public class MainActivity extends Activity {
    public static final int FILECHOOSER_RESULTCODE = 8485;
    private static final int BYPASS_VPN_REQUEST = 8486;
    private static final int WEB_PERMISSION_REQUEST = 8487;
    private boolean wvInitialized = false;
    private WebView wv;
    private String defaultUserAgent;
    private Switch pendingBypassSwitch;
    private boolean bypassFallbackShown = false;
    private boolean lastBypassState = false;
    private android.webkit.PermissionRequest pendingWebRequest;
    private String[] pendingWebResources;
    private final android.content.BroadcastReceiver bypassReloadReceiver = new android.content.BroadcastReceiver() {
        @Override
        public void onReceive(android.content.Context context, Intent intent) {
            if (wv != null) wv.reload();
        }
    };

    public ValueCallback<Uri[]> filePathCallback;

    @SuppressLint("SetJavaScriptEnabled") // mad? watch this swag
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        // https://developer.chrome.com/docs/devtools/remote-debugging/webviews/
        WebView.setWebContentsDebuggingEnabled(BuildConfig.DEBUG);

        setContentView(R.layout.activity_main);

        wv = findViewById(R.id.webview);

        applyWindowInsets();
        explodeAndroid();

        var isDarkMode = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        wv.setBackgroundColor(isDarkMode ? 0xff313338 : 0xffffffff);

        wv.setWebViewClient(new VWebviewClient(this));
        wv.setWebChromeClient(new VChromeClient(this));

        var s = wv.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(false);
        s.setMediaPlaybackRequiresUserGesture(false);

        defaultUserAgent = s.getUserAgentString();
        applyUserAgent();

        wv.addJavascriptInterface(new VendroidNative(this, wv), "VendroidNative");
        try {
            HttpClient.fetchVencord(this);
        } catch (IOException ex) {
            Logger.e("Failed to fetch Vencord", ex);
            Toast.makeText(this, R.string.vencord_download_failed, Toast.LENGTH_LONG).show();
            finish();
            return;
        }

        Intent intent = getIntent();
        if (Objects.equals(intent.getAction(), Intent.ACTION_VIEW)) {
            Uri data = intent.getData();
            if (data != null) handleUrl(intent.getData());
        } else {
            loadWhenReady(DiscordBranch.getWebUrl(this) + "channels/@me");
        }

        wvInitialized = true;

        lastBypassState = VendroidSettings.isBypassEnabled(this);
        maybeAutoStartBypass();
    }

    @Override
    protected void onResume() {
        super.onResume();
        ServiceManager.INSTANCE.refresh(this);

        // Returning from the bypass settings (or the VPN permission dialog)
        // with a changed toggle: reload so a previously blocked page retries
        // through the tunnel.
        boolean bypassState = VendroidSettings.isBypassEnabled(this);
        if (bypassState != lastBypassState) {
            lastBypassState = bypassState;
            if (wv != null) wv.reload();
        }

        androidx.core.content.ContextCompat.registerReceiver(
                this,
                bypassReloadReceiver,
                new android.content.IntentFilter(io.github.romanvht.byedpi.receiver.AutoStrategyReceiver.RELOAD_ACTION),
                androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED);
    }

    @Override
    protected void onPause() {
        unregisterReceiver(bypassReloadReceiver);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        if (isFinishing()) {
            ServiceManager.INSTANCE.stop();
            // The main process may die right after finish(); make sure the
            // native engine process is torn down even if the async stop
            // coroutine never gets to run.
            stopService(new Intent(this, ByeDpiVpnService.class));
            stopService(new Intent(this, ByeDpiProxyService.class));
        }
        super.onDestroy();
    }

    // Starting navigation before ciadpi listens makes Chromium retry with
    // long backoffs; wait for the SOCKS port (bounded) before the first load.
    private void loadWhenReady(String url) {
        if (!VendroidSettings.isBypassEnabled(this)) {
            wv.loadUrl(url);
            return;
        }
        var prefs = androidx.preference.PreferenceManager.getDefaultSharedPreferences(this);
        var host = prefs.getString("byedpi_proxy_ip", "127.0.0.1");
        var port = Integer.parseInt(prefs.getString("byedpi_proxy_port", "1080"));
        new Thread(() -> {
            var deadline = android.os.SystemClock.elapsedRealtime() + 3000;
            while (android.os.SystemClock.elapsedRealtime() < deadline) {
                try (var probe = new java.net.Socket()) {
                    probe.connect(new java.net.InetSocketAddress(host, port), 200);
                    break;
                } catch (IOException ex) {
                    android.os.SystemClock.sleep(50);
                }
            }
            runOnUiThread(() -> wv.loadUrl(url));
        }, "BypassReadyProbe").start();
    }

    private void maybeAutoStartBypass() {
        if (!VendroidSettings.isBypassEnabled(this)) return;

        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[] { Manifest.permission.POST_NOTIFICATIONS }, 1);
        }

        enableBypass(null);
    }

    private void enableBypass(Switch switchView) {
        Intent prepare = VpnService.prepare(this);
        if (prepare != null) {
            pendingBypassSwitch = switchView;
            startActivityForResult(prepare, BYPASS_VPN_REQUEST);
        } else {
            VendroidSettings.setBypassEnabled(this, true);
            ServiceManager.INSTANCE.start(this, Mode.VPN);
        }
    }

    void onMainFrameError() {
        if (bypassFallbackShown || VendroidSettings.isBypassEnabled(this)) return;
        bypassFallbackShown = true;
        runOnUiThread(() -> new AlertDialog.Builder(this)
                .setTitle(R.string.bypass_load_failed_title)
                .setMessage(R.string.bypass_load_failed_message)
                .setPositiveButton(R.string.bypass_enable_retry, (d, w) -> {
                    enableBypass(null);
                    if (wv != null) wv.reload();
                })
                .setNeutralButton(R.string.open_bypass_settings, (d, w) ->
                        startActivity(new Intent(this, BypassSettingsActivity.class)))
                .setNegativeButton(android.R.string.cancel, null)
                .show());
    }

    void onMainFrameLoaded() {
        bypassFallbackShown = false;
    }

    void requestWebPermissions(android.webkit.PermissionRequest request, String[] resources, String[] missing) {
        pendingWebRequest = request;
        pendingWebResources = resources;
        requestPermissions(missing, WEB_PERMISSION_REQUEST);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != WEB_PERMISSION_REQUEST || pendingWebRequest == null) return;

        boolean granted = grantResults.length > 0;
        for (int result : grantResults) {
            if (result != PackageManager.PERMISSION_GRANTED) granted = false;
        }
        if (granted) {
            pendingWebRequest.grant(pendingWebResources);
        } else {
            pendingWebRequest.deny();
        }
        pendingWebRequest = null;
        pendingWebResources = null;
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_BACK && wv != null) {
            runOnUiThread(() -> wv.evaluateJavascript("VencordMobile.onBackPress()", r -> {
                if ("false".equals(r))
                    this.onBackPressed ();
            }));
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent intent) {
        if (requestCode == BYPASS_VPN_REQUEST) {
            if (resultCode == RESULT_OK) {
                VendroidSettings.setBypassEnabled(this, true);
                ServiceManager.INSTANCE.start(this, Mode.VPN);
            } else {
                VendroidSettings.setBypassEnabled(this, false);
                if (pendingBypassSwitch != null) pendingBypassSwitch.setChecked(false);
                Toast.makeText(this, R.string.vpn_permission_denied, Toast.LENGTH_SHORT).show();
            }
            pendingBypassSwitch = null;
            return;
        }

        if (requestCode != FILECHOOSER_RESULTCODE || filePathCallback == null)
            return;

        if (resultCode != RESULT_OK || intent == null) {
            filePathCallback.onReceiveValue(null);
        } else {
            Uri[] uris;
            try {
                var clipData = intent.getClipData();
                if (clipData != null) { // multiple items
                    uris = new Uri[clipData.getItemCount()];
                    for (int i = 0; i < clipData.getItemCount(); i++) {
                        uris[i] = clipData.getItemAt(i).getUri();
                    }
                } else { // single item
                    uris = new Uri[] { intent.getData() };
                }
            } catch (Exception ex) {
                Logger.e("Error during file upload", ex);
                uris = null;
            }

            filePathCallback.onReceiveValue(uris);
        }
        filePathCallback = null;
    }

    private void applyWindowInsets() {
        var root = findViewById(R.id.root);
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            int left, top, right, bottom;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                var bars = insets.getInsets(
                        WindowInsets.Type.systemBars()
                                | WindowInsets.Type.displayCutout()
                                | WindowInsets.Type.ime()
                );
                left = bars.left;
                top = bars.top;
                right = bars.right;
                bottom = bars.bottom;
            } else {
                left = insets.getSystemWindowInsetLeft();
                top = insets.getSystemWindowInsetTop();
                right = insets.getSystemWindowInsetRight();
                bottom = insets.getSystemWindowInsetBottom();
            }
            view.setPadding(left, top, right, bottom);
            return Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
                    ? WindowInsets.CONSUMED
                    : insets.consumeSystemWindowInsets();
        });
    }

    private void explodeAndroid() {
        StrictMode.setThreadPolicy(
                new StrictMode.ThreadPolicy.Builder()
                        // trolley
                        .permitNetwork()
                        .build()
        );
    }

    private void applyUserAgent() {
        var s = wv.getSettings();
        s.setUserAgentString(
                VendroidSettings.isDesktopUiEnabled(this)
                        ? VendroidSettings.desktopUserAgent(defaultUserAgent)
                        : defaultUserAgent
        );
    }

    public void openVendroidSettings() {
        var view = getLayoutInflater().inflate(R.layout.dialog_vendroid_settings, null);

        Switch desktopUiSwitch = view.findViewById(R.id.desktop_ui_switch);
        desktopUiSwitch.setChecked(VendroidSettings.isDesktopUiEnabled(this));
        desktopUiSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
            VendroidSettings.setDesktopUiEnabled(this, isChecked);
            applyUserAgent();
            wv.reload();
        });

        Switch bypassSwitch = view.findViewById(R.id.bypass_switch);
        bypassSwitch.setChecked(VendroidSettings.isBypassEnabled(this));
        bypassSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (isChecked) {
                enableBypass(bypassSwitch);
            } else {
                VendroidSettings.setBypassEnabled(this, false);
                ServiceManager.INSTANCE.stop();
            }
        });

        Button bypassSettingsButton = view.findViewById(R.id.bypass_settings_button);
        bypassSettingsButton.setOnClickListener(v ->
                startActivity(new Intent(this, BypassSettingsActivity.class)));

        RadioGroup branchRadio = view.findViewById(R.id.branch_group);
        branchRadio.check(DiscordBranch.getRadioButtonId(this));

        final var dialog = new AlertDialog.Builder(this)
                .setTitle(R.string.vendroid_settings)
                .setView(view)
                .setPositiveButton(android.R.string.ok, null)
                .show();

        branchRadio.setOnCheckedChangeListener((group, checkedId) -> {
            if (checkedId == DiscordBranch.getRadioButtonId(this)) return;

            DiscordBranch.setFromRadioButtonId(this, checkedId);
            Toast.makeText(this, R.string.switching_discord_branch, Toast.LENGTH_SHORT).show();
            wv.loadUrl(DiscordBranch.getWebUrl(this) + "channels/@me");
            dialog.dismiss();
        });
    }

    public void openUpdaterDialog() {
        VencordUpdaterDialog.show(this, wv::reload, null);
    }

    public void handleUrl(Uri url) {
        if (url != null) {
            if (!Utils.isDiscordUrl(url)) return;
            if (!wvInitialized) {
                loadWhenReady(url.toString());
            } else {
                wv.evaluateJavascript("Vencord.Webpack.Common.NavigationRouter.transitionTo(\"" + url.getPath() + "\")", null);
            }
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        Uri data = intent.getData();
        if (data != null) handleUrl(data);
    }
}
