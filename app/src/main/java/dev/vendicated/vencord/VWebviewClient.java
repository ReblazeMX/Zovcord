package dev.vendicated.vencord;

import android.content.Intent;
import android.graphics.Bitmap;
import android.view.View;
import android.webkit.*;

import androidx.annotation.Nullable;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URL;
import java.util.*;

public class VWebviewClient extends WebViewClient {
    private final MainActivity activity;

    public VWebviewClient(MainActivity activity) {
        this.activity = activity;
    }

    @Override
    public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
        if (request.isForMainFrame()) {
            activity.onMainFrameError();
        }
        super.onReceivedError(view, request, error);
    }

    @SuppressWarnings("deprecation")
    @Override
    public void onReceivedError(WebView view, int errorCode, String description, String failingUrl) {
        if (failingUrl != null && failingUrl.equals(view.getUrl())) {
            activity.onMainFrameError();
        }
        super.onReceivedError(view, errorCode, description, failingUrl);
    }

    @Override
    public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
        var url = request.getUrl();
        if (Utils.isDiscordUrl(url) || "about:blank".equals(url.toString())) {
            return false;
        }

        Intent intent = new Intent(Intent.ACTION_VIEW, url);
        view.getContext().startActivity(intent);
        return true;
    }

    @Override
    public void onPageStarted(WebView view, String url, Bitmap favicon) {
        view.evaluateJavascript(HttpClient.VencordRuntime, null);
        view.evaluateJavascript(HttpClient.VencordMobileRuntime, null);
    }

    @Override
    public void onPageFinished(WebView view, String url) {
        view.setVisibility(View.VISIBLE);
        activity.onMainFrameLoaded();
        super.onPageFinished(view, url);
    }

    @Nullable
    @Override
    public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest req) {
        var path = req.getUrl().getPath();
        if (req.isForMainFrame() || (path != null && path.endsWith(".css"))) {
            long start = android.os.SystemClock.elapsedRealtime();
            try {
                var resp = doFetch(req);
                if (req.isForMainFrame()) {
                    io.github.romanvht.byedpi.utility.AutoStrategy.INSTANCE
                            .onFetchFinished(activity, android.os.SystemClock.elapsedRealtime() - start, false);
                }
                return resp;
            } catch (Exception ex) {
                Logger.e("Error during shouldInterceptRequest", ex);
                if (req.isForMainFrame()) {
                    io.github.romanvht.byedpi.utility.AutoStrategy.INSTANCE
                            .onFetchFinished(activity, android.os.SystemClock.elapsedRealtime() - start, true);
                    activity.onMainFrameError();
                }
            }
        }
        return null;
    }

    private WebResourceResponse doFetch(WebResourceRequest req) throws IOException {
        var prefs = androidx.preference.PreferenceManager.getDefaultSharedPreferences(activity);
        var proxyHost = prefs.getString("byedpi_proxy_ip", "127.0.0.1");
        var proxyPort = Integer.parseInt(prefs.getString("byedpi_proxy_port", "1080"));
        var dnsServer = prefs.getString("dns_ip", "1.1.1.1");
        var bypass = VendroidSettings.isBypassEnabled(activity);

        var url = req.getUrl().toString();
        for (int redirect = 0; ; redirect++) {
            if (redirect > 5) throw new IOException("Too many redirects");
            var target = new URL(url);
            var host = target.getHost();
            var port = target.getPort() == -1 ? target.getDefaultPort() : target.getPort();

            InetAddress address;
            try {
                address = bypass ? TunnelDns.resolve(host, dnsServer) : InetAddress.getByName(host);
            } catch (IOException ex) {
                address = InetAddress.getByName(host);
            }

            // The engine may still be starting when the first request arrives.
            Socket socket = null;
            for (int attempt = 0; ; attempt++) {
                try {
                    socket = new Socket();
                    socket.connect(new InetSocketAddress(proxyHost, proxyPort), 5000);
                    break;
                } catch (IOException ex) {
                    try {
                        if (socket != null) socket.close();
                    } catch (IOException ignored) {
                    }
                    if (attempt >= 20 || !bypass) throw ex;
                    android.os.SystemClock.sleep(250);
                }
            }
            socket.setSoTimeout(15000);
            var out = socket.getOutputStream();
            var in = socket.getInputStream();

            out.write(new byte[] { 5, 1, 0 });
            var greeting = readFully(in, 2);
            if (greeting[0] != 5 || greeting[1] != 0) throw new IOException("SOCKS5 handshake failed");

            var ip = address.getAddress();
            var request = new byte[4 + ip.length + 2];
            request[0] = 5;
            request[1] = 1;
            request[2] = 0;
            request[3] = (byte) (ip.length == 4 ? 1 : 4);
            System.arraycopy(ip, 0, request, 4, ip.length);
            request[4 + ip.length] = (byte) (port >> 8);
            request[5 + ip.length] = (byte) port;
            out.write(request);

            var reply = readFully(in, 4);
            if (reply[1] != 0) throw new IOException("SOCKS5 connect failed: " + reply[1]);
            var addrLen = reply[3] == 1 ? 4 : reply[3] == 4 ? 16 : readFully(in, 1)[0] & 0xFF;
            readFully(in, addrLen + 2);

            Socket stream = socket;
            if ("https".equals(target.getProtocol())) {
                var sslFactory = (javax.net.ssl.SSLSocketFactory) javax.net.ssl.SSLSocketFactory.getDefault();
                stream = sslFactory.createSocket(socket, host, port, true);
                stream.setSoTimeout(15000);
            }
            var streamOut = stream.getOutputStream();
            var streamIn = stream.getInputStream();

            var path = target.getFile();
            if (path.isEmpty()) path = "/";
            var head = new StringBuilder();
            head.append(req.getMethod()).append(' ').append(path).append(" HTTP/1.1\r\n");
            head.append("Host: ").append(host).append("\r\n");
            for (var h : req.getRequestHeaders().entrySet()) {
                var name = h.getKey();
                if ("Host".equalsIgnoreCase(name)
                        || "Accept-Encoding".equalsIgnoreCase(name)
                        || "Connection".equalsIgnoreCase(name)) continue;
                head.append(name).append(": ").append(h.getValue()).append("\r\n");
            }
            head.append("Connection: close\r\n\r\n");
            streamOut.write(head.toString().getBytes(java.nio.charset.StandardCharsets.ISO_8859_1));
            streamOut.flush();

            var statusLine = readLine(streamIn);
            var parts = statusLine.split(" ", 3);
            if (parts.length < 2) throw new IOException("Bad status line: " + statusLine);
            var code = Integer.parseInt(parts[1]);
            var msg = parts.length > 2 ? parts[2] : "";

            var headers = new HashMap<String, String>();
            String line;
            while (!(line = readLine(streamIn)).isEmpty()) {
                var sep = line.indexOf(':');
                if (sep > 0) headers.put(line.substring(0, sep).trim(), line.substring(sep + 1).trim());
            }

            if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                var location = headers.get("Location");
                stream.close();
                socket.close();
                if (location == null) throw new IOException("Redirect without Location");
                url = new URL(target, location).toString();
                continue;
            }

            headers.remove("Content-Security-Policy");
            if (url.endsWith(".css")) headers.put("Content-Type", "text/css");
            var contentType = headers.get("Content-Type");
            if (contentType == null) contentType = "application/octet-stream";

            return new WebResourceResponse(contentType, "utf-8", code, msg, headers, streamIn);
        }
    }

    private static byte[] readFully(InputStream in, int count) throws IOException {
        var buf = new byte[count];
        var off = 0;
        while (off < count) {
            var n = in.read(buf, off, count - off);
            if (n < 0) throw new IOException("Stream closed early");
            off += n;
        }
        return buf;
    }

    private static String readLine(InputStream in) throws IOException {
        var sb = new StringBuilder();
        int c;
        while ((c = in.read()) != -1 && c != '\n') {
            if (c != '\r') sb.append((char) c);
        }
        return sb.toString();
    }
}
