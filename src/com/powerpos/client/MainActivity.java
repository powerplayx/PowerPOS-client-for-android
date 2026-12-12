package com.powerpos.client;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.util.Base64;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {
    private static final String DEFAULT_URL = "https://powerplayx.com/PowerPOS/";
    private static final String CLIENT_SCRIPT =
            "window.__POWERPOS_CLIENT__='windows';window.__POWERPOS_ANDROID_CLIENT__=true;" +
            "window.chrome=window.chrome||{};window.chrome.webview={postMessage:function(m){" +
            "try{AndroidBridge.postMessage(JSON.stringify(m));}catch(e){}}};";
    private static final int REQ_FILE = 71;

    private WebView webView;
    private ProgressBar progress;
    private ValueCallback<Uri[]> fileCallback;
    private final ExecutorService printerExecutor = Executors.newSingleThreadExecutor();
    private boolean trustedPage;
    private String homeHost = "powerplayx.com";

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.WHITE);

        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(100);
        progress.setIndeterminate(false);
        root.addView(progress, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(3)));

        webView = new WebView(this);
        root.addView(webView, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);

        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setAllowFileAccess(true);
        settings.setLoadWithOverviewMode(true);
        settings.setUseWideViewPort(true);
        settings.setSupportZoom(false);
        settings.setBuiltInZoomControls(false);
        settings.setMediaPlaybackRequiresUserGesture(false);
        settings.setJavaScriptCanOpenWindowsAutomatically(true);
        settings.setUserAgentString(settings.getUserAgentString() + " PowerPOSAndroidClient/1.0");

        webView.addJavascriptInterface(new AndroidBridge(), "AndroidBridge");
        webView.setWebViewClient(new Client());
        webView.setWebChromeClient(new Chrome());
        String homepage = loadHomepage();
        webView.loadUrl(homepage);
    }

    private String loadHomepage() {
        String url = readHomepageFile(new File(getFilesDir(), "setting.json"));
        if (url == null) {
            File external = getExternalFilesDir(null);
            if (external != null) url = readHomepageFile(new File(external, "setting.json"));
        }
        if (url == null) url = readHomepageAsset();
        if (url == null) url = DEFAULT_URL;
        Uri parsed = Uri.parse(url);
        String host = parsed.getHost();
        if (host != null && host.length() > 0) homeHost = host.toLowerCase(Locale.US);
        return url;
    }

    private String readHomepageAsset() {
        try {
            InputStream input = getAssets().open("setting.json");
            try { return parseHomepage(read(input)); }
            finally { input.close(); }
        } catch (Exception ex) {
            return null;
        }
    }

    private String readHomepageFile(File file) {
        if (file == null || !file.isFile()) return null;
        try {
            InputStream input = new FileInputStream(file);
            try { return parseHomepage(read(input)); }
            finally { input.close(); }
        } catch (Exception ex) {
            return null;
        }
    }

    private static String read(InputStream input) throws Exception {
        BufferedReader reader = new BufferedReader(new InputStreamReader(input, Charset.forName("UTF-8")));
        StringBuilder builder = new StringBuilder();
        String line;
        while ((line = reader.readLine()) != null) builder.append(line).append('\n');
        return builder.toString();
    }

    private static String parseHomepage(String json) {
        try {
            JSONObject object = new JSONObject(json);
            Iterator<String> keys = object.keys();
            while (keys.hasNext()) {
                String key = keys.next();
                if (!"homepage".equalsIgnoreCase(key)) continue;
                String value = object.optString(key, "").trim();
                Uri uri = Uri.parse(value);
                String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.US);
                if ((scheme.equals("http") || scheme.equals("https")) && uri.getHost() != null) {
                    return value;
                }
            }
        } catch (Exception ignored) { }
        return null;
    }

    private final class Client extends WebViewClient {
        @Override public void onPageStarted(WebView view, String url, Bitmap favicon) {
            super.onPageStarted(view, url, favicon);
            Uri uri = Uri.parse(url);
            String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.US);
            trustedPage = isTrustedHost(host);
            progress.setVisibility(View.VISIBLE);
            progress.setProgress(15);
            view.evaluateJavascript(CLIENT_SCRIPT, null);
        }

        @Override public void onPageFinished(WebView view, String url) {
            super.onPageFinished(view, url);
            progress.setVisibility(View.GONE);
            view.evaluateJavascript(CLIENT_SCRIPT, null);
        }

        @Override public void onPageCommitVisible(WebView view, String url) {
            super.onPageCommitVisible(view, url);
            view.evaluateJavascript(CLIENT_SCRIPT, null);
        }

        @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
            return openUrl(request.getUrl());
        }

        @Override public boolean shouldOverrideUrlLoading(WebView view, String url) {
            return openUrl(Uri.parse(url));
        }

        @Override public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
            Uri uri = request.getUrl();
            if (isLocalPrint(uri)) {
                handleLocalPrint(uri.toString());
                return new WebResourceResponse("text/plain", "utf-8", new ByteArrayInputStream(new byte[0]));
            }
            return super.shouldInterceptRequest(view, request);
        }

        @Override public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
            super.onReceivedError(view, request, error);
            if (request.isForMainFrame() && progress != null) {
                progress.setVisibility(View.GONE);
                showRetry(error == null ? "The page could not be loaded." : error.getDescription().toString());
            }
        }
    }

    private boolean openUrl(Uri uri) {
        if (uri == null) return true;
        if (isLocalPrint(uri)) {
            handleLocalPrint(uri.toString());
            return true;
        }
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.US);
        String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.US);
        if ((scheme.equals("http") || scheme.equals("https")) &&
                isTrustedHost(host)) {
            return false;
        }
        if (scheme.equals("http") || scheme.equals("https")) {
            try { startActivity(new Intent(Intent.ACTION_VIEW, uri)); } catch (Exception ignored) { }
        }
        return true;
    }

    private boolean isTrustedHost(String host) {
        if (host == null) return false;
        String value = host.toLowerCase(Locale.US);
        String configured = homeHost == null ? "powerplayx.com" : homeHost.toLowerCase(Locale.US);
        return value.equals(configured) || value.endsWith("." + configured)
                || value.equals("powerplayx.com") || value.endsWith(".powerplayx.com");
    }

    private static boolean isLocalPrint(Uri uri) {
        return uri != null && "localprint".equalsIgnoreCase(uri.getScheme());
    }

    private final class Chrome extends WebChromeClient {
        @Override public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback,
                                                   FileChooserParams params) {
            if (fileCallback != null) fileCallback.onReceiveValue(null);
            fileCallback = callback;
            try {
                Intent intent = params.createIntent();
                intent.addCategory(Intent.CATEGORY_OPENABLE);
                startActivityForResult(intent, REQ_FILE);
                return true;
            } catch (Exception ex) {
                fileCallback = null;
                return false;
            }
        }
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_FILE) return;
        if (fileCallback == null) return;
        Uri[] result = null;
        if (resultCode == RESULT_OK && data != null) {
            if (data.getClipData() != null) {
                int count = data.getClipData().getItemCount();
                result = new Uri[count];
                for (int i = 0; i < count; i++) result[i] = data.getClipData().getItemAt(i).getUri();
            } else if (data.getData() != null) {
                result = new Uri[] { data.getData() };
            }
        }
        fileCallback.onReceiveValue(result);
        fileCallback = null;
    }

    private final class AndroidBridge {
        @JavascriptInterface public void postMessage(String message) {
            if (!trustedPage || message == null) return;
            try {
                JSONObject data = new JSONObject(message);
                if (!"localprint".equalsIgnoreCase(data.optString("type"))) return;
                String url = data.optString("url", "");
                if (url.startsWith("localprint://")) handleLocalPrint(url);
            } catch (Exception ignored) { }
        }

        @JavascriptInterface public void invoke(String command, String args) {
            if (!trustedPage || command == null) return;
            if (!"print_raw".equals(command)) return;
            try {
                JSONObject data = new JSONObject(args == null ? "{}" : args);
                final String host = data.optString("host", "");
                final int port = data.optInt("port", 9100);
                final byte[] payload = Base64.decode(data.optString("data", ""), Base64.DEFAULT);
                if (host.length() == 0 || payload.length == 0) return;
                printerExecutor.execute(new Runnable() {
                    @Override public void run() { printOne(host, port, payload); }
                });
            } catch (Exception ex) {
                toast("Print request could not be read: " + ex.getMessage());
            }
        }
    }

    private void handleLocalPrint(String url) {
        if (!trustedPage) return;
        printerExecutor.execute(new Runnable() {
            @Override public void run() {
                try {
                    PrintJob job = PrintJob.parse(url);
                    int ok = 0;
                    List<String> errors = new ArrayList<String>();
                    for (PrintTarget target : job.printers) {
                        try { sendRaw(target.host, target.port, job.payload); ok++; }
                        catch (Exception ex) {
                            errors.add(target.host + ":" + target.port + " — " + ex.getMessage());
                        }
                    }
                    final String message = errors.isEmpty()
                            ? "Sent to " + ok + " printer" + (ok == 1 ? "" : "s") + "."
                            : "Printed to " + ok + "; failed: " + join(errors);
                    toast(message);
                } catch (Exception ex) {
                    toast(ex.getMessage() == null ? "Print request failed." : ex.getMessage());
                }
            }
        });
    }

    private void printOne(String host, int port, byte[] payload) {
        try {
            sendRaw(host, port, payload);
            toast("Receipt sent to " + host + ":" + port + ".");
        } catch (Exception ex) {
            toast("Print failed: " + ex.getMessage());
        }
    }

    private static void sendRaw(String host, int port, byte[] payload) throws Exception {
        Socket socket = new Socket();
        try {
            socket.connect(new InetSocketAddress(host, port), 6000);
            socket.setSoTimeout(8000);
            OutputStream out = socket.getOutputStream();
            out.write(payload);
            out.flush();
        } finally {
            try { socket.close(); } catch (Exception ignored) { }
        }
    }

    private static String join(List<String> values) {
        StringBuilder builder = new StringBuilder();
        for (int i = 0; i < values.size() && i < 3; i++) {
            if (i > 0) builder.append("; ");
            builder.append(values.get(i));
        }
        return builder.toString();
    }

    private void toast(final String message) {
        runOnUiThread(new Runnable() {
            @Override public void run() { Toast.makeText(MainActivity.this, message, Toast.LENGTH_SHORT).show(); }
        });
    }

    private void showRetry(String message) {
        new AlertDialog.Builder(this)
                .setTitle("PowerPOS could not load")
                .setMessage(message + "\n\nCheck the internet connection and try again.")
                .setCancelable(false)
                .setNegativeButton("Close", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface dialog, int which) { finish(); }
                })
                .setPositiveButton("Retry", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface dialog, int which) { webView.loadUrl(loadHomepage()); }
                }).show();
    }

    @Override public void onBackPressed() {
        if (webView != null && webView.canGoBack()) webView.goBack();
        else super.onBackPressed();
    }

    private int dp(int value) {
        return Math.round(getResources().getDisplayMetrics().density * value);
    }

    @Override protected void onDestroy() {
        printerExecutor.shutdownNow();
        if (webView != null) webView.destroy();
        super.onDestroy();
    }

    private static final class PrintTarget {
        String host;
        int port;
    }

    private static final class PrintJob {
        final List<PrintTarget> printers = new ArrayList<PrintTarget>();
        byte[] payload;

        static PrintJob parse(String url) throws Exception {
            Uri uri = Uri.parse(url);
            String data = query(uri, "data");
            if (data == null || data.length() == 0) throw new Exception("The print request has no data.");
            String json = new String(Base64.decode(data, Base64.DEFAULT), Charset.forName("UTF-8"));
            JSONObject root = new JSONObject(json);
            JSONArray printers = root.optJSONArray("printers");
            if (printers == null || printers.length() == 0) throw new Exception("No printer is configured for this job.");
            PrintJob job = new PrintJob();
            for (int i = 0; i < printers.length(); i++) {
                JSONObject item = printers.optJSONObject(i);
                if (item == null) continue;
                String host = item.optString("host", "");
                if (host.length() == 0) continue;
                PrintTarget target = new PrintTarget();
                target.host = host;
                target.port = item.optInt("port", 9100);
                if (target.port < 1 || target.port > 65535) target.port = 9100;
                job.printers.add(target);
            }
            if (job.printers.isEmpty()) throw new Exception("No printer is configured for this job.");
            job.payload = Base64.decode(root.optString("payload", ""), Base64.DEFAULT);
            if (job.payload.length == 0) throw new Exception("The ESC/POS payload is empty.");
            return job;
        }

        private static String query(Uri uri, String key) {
            String query = uri.getEncodedQuery();
            if (query == null) return null;
            for (String part : query.split("&")) {
                int equals = part.indexOf('=');
                String name = equals >= 0 ? part.substring(0, equals) : part;
                if (!Uri.decode(name).equals(key)) continue;
                String value = equals >= 0 ? part.substring(equals + 1) : "";
                return Uri.decode(value);
            }
            return null;
        }
    }
}
