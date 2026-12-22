package com.grassyogi.app;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import androidx.webkit.WebViewAssetLoader;
import java.io.ByteArrayInputStream;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

public class MainActivity extends Activity {
    static final String APP_HOST = "appassets.androidplatform.net";
    static final String START_URL = "https://appassets.androidplatform.net/assets/www/index.html?native=1";
    static final long SPLASH_FALLBACK_MS = 1500L;

    private WebView webView;
    private View splash;
    private WebViewAssetLoader assetLoader;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable splashFallback = this::dismissSplash;
    private boolean splashDismissed;

    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        webView = findViewById(R.id.webview);
        splash = findViewById(R.id.splash);

        assetLoader = new WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", new OfflineAssetsPathHandler(this))
            .build();

        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setAllowFileAccessFromFileURLs(false);
        settings.setAllowUniversalAccessFromFileURLs(false);
        settings.setCacheMode(WebSettings.LOAD_DEFAULT);
        settings.setMediaPlaybackRequiresUserGesture(true);
        settings.setUserAgentString(settings.getUserAgentString() + " GrassYogiNative/1.0");

        webView.addJavascriptInterface(new AppBridge(), "GrassYogiAndroid");
        webView.setWebViewClient(new OfflineWebViewClient());

        splash.setOnClickListener(v -> dismissSplash());
        handler.postDelayed(splashFallback, SPLASH_FALLBACK_MS);
        webView.loadUrl(START_URL);
    }

    private WebResourceResponse intercept(Uri uri) {
        if (uri != null && APP_HOST.equalsIgnoreCase(uri.getHost())) {
            WebResourceResponse local = assetLoader.shouldInterceptRequest(uri);
            if (local != null) {
                return local;
            }
        }
        // Offline APK: serve a local 404 instead of touching the network.
        return notFound();
    }

    private static WebResourceResponse notFound() {
        WebResourceResponse response = new WebResourceResponse(
            "text/plain",
            "utf-8",
            new ByteArrayInputStream(new byte[0])
        );
        response.setStatusCodeAndReasonPhrase(404, "Not Found");
        return response;
    }

    private void dismissSplash() {
        if (splashDismissed) {
            return;
        }
        splashDismissed = true;
        handler.removeCallbacks(splashFallback);
        if (splash != null) {
            splash.setVisibility(View.GONE);
        }
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacks(splashFallback);
        if (webView != null) {
            webView.destroy();
        }
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        if (webView != null && webView.canGoBack()) {
            webView.goBack();
        } else {
            super.onBackPressed();
        }
    }

    private final class OfflineWebViewClient extends WebViewClient {
        @Override
        public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
            return intercept(request.getUrl());
        }

        @Override
        @SuppressWarnings("deprecation")
        public WebResourceResponse shouldInterceptRequest(WebView view, String url) {
            return intercept(Uri.parse(url));
        }

        @Override
        public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
            Uri uri = request.getUrl();
            return uri == null || !APP_HOST.equalsIgnoreCase(uri.getHost());
        }

        @Override
        public void onPageCommitVisible(WebView view, String url) {
            dismissSplash();
        }

        @Override
        public void onPageFinished(WebView view, String url) {
            dismissSplash();
        }
    }

    private final class AppBridge {
        @JavascriptInterface
        public void onAppReady() {
            handler.post(MainActivity.this::dismissSplash);
        }
    }

    private static final class OfflineAssetsPathHandler implements WebViewAssetLoader.PathHandler {
        private final WebViewAssetLoader.AssetsPathHandler delegate;

        OfflineAssetsPathHandler(Activity activity) {
            this.delegate = new WebViewAssetLoader.AssetsPathHandler(activity);
        }

        @Override
        public WebResourceResponse handle(String path) {
            WebResourceResponse response = delegate.handle(path);
            if (response == null || response.getData() == null) {
                return notFound();
            }
            String mime = mimeTypeFor(path);
            if (mime != null) {
                response.setMimeType(mime);
            }
            String resolvedMime = mime != null ? mime : response.getMimeType();
            if (needsUtf8(resolvedMime)) {
                response.setEncoding("utf-8");
            }
            Map<String, String> headers = new HashMap<>();
            headers.put("Cache-Control", "no-store");
            response.setResponseHeaders(headers);
            return response;
        }
    }

    private static boolean needsUtf8(String mime) {
        if (mime == null) {
            return false;
        }
        return mime.startsWith("text/")
            || mime.contains("javascript")
            || mime.contains("json")
            || mime.contains("xml")
            || mime.contains("manifest");
    }

    static String mimeTypeFor(String path) {
        String lower = path == null ? "" : path.toLowerCase(Locale.US);
        if (lower.endsWith(".html") || lower.endsWith(".htm")) return "text/html";
        if (lower.endsWith(".js") || lower.endsWith(".mjs")) return "text/javascript";
        if (lower.endsWith(".css")) return "text/css";
        if (lower.endsWith(".json")) return "application/json";
        if (lower.endsWith(".webmanifest")) return "application/manifest+json";
        if (lower.endsWith(".svg")) return "image/svg+xml";
        if (lower.endsWith(".png")) return "image/png";
        if (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) return "image/jpeg";
        if (lower.endsWith(".webp")) return "image/webp";
        if (lower.endsWith(".woff2")) return "font/woff2";
        return null;
    }
}
