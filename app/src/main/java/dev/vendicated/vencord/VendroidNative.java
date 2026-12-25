package dev.vendicated.vencord;

import android.content.Intent;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;

import io.github.romanvht.byedpi.activities.BypassSettingsActivity;

public class VendroidNative {
    private final WebView wv;
    private final MainActivity activity;

    public VendroidNative(MainActivity activity, WebView wv) {
        this.activity = activity;
        this.wv = wv;
    }

    @JavascriptInterface
    public void goBack() {
        activity.runOnUiThread(() -> {
            if (wv.canGoBack())
                wv.goBack();
            else
                // no idea what i was smoking when I wrote this
                activity.getActionBar();
        });
    }

    @JavascriptInterface
    public void openVendroidSettings() {
        activity.runOnUiThread(activity::openVendroidSettings);
    }

    @JavascriptInterface
    public void openVencordUpdater() {
        activity.runOnUiThread(activity::openUpdaterDialog);
    }

    @JavascriptInterface
    public void openBypassSettings() {
        activity.runOnUiThread(() ->
                activity.startActivity(new Intent(activity, BypassSettingsActivity.class)));
    }

    @JavascriptInterface
    public String getVencordCss() {
        return HttpClient.VencordCss == null ? "" : HttpClient.VencordCss;
    }
}
