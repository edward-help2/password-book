package com.passwordbook.app;

import android.app.Activity;
import android.content.ClipData;
import android.content.ContentValues;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.util.Base64;
import android.view.ViewGroup;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

/**
 * 我的密码本 — native shell around the single-file web app in assets/index.html.
 * All data stays on the phone (localStorage in the WebView, no INTERNET permission).
 * Save/share/import are bridged to native code because blob downloads and
 * navigator.share do not work inside a plain WebView.
 */
public class MainActivity extends Activity {

    private static final int REQ_FILE_CHOOSER = 1001;

    private WebView webView;
    private ValueCallback<Uri[]> fileCallback;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        webView = new WebView(this);
        webView.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        setContentView(webView);

        WebSettings s = webView.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);          // localStorage persistence
        s.setDatabaseEnabled(true);
        s.setAllowFileAccess(true);            // file:///android_asset/index.html
        s.setAllowContentAccess(true);         // content:// URIs from file picker
        s.setSupportZoom(false);
        s.setBuiltInZoomControls(false);
        s.setDisplayZoomControls(false);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);
        s.setMediaPlaybackRequiresUserGesture(true);
        if (Build.VERSION.SDK_INT >= 26) {
            s.setSafeBrowsingEnabled(true);
        }

        webView.setWebViewClient(new WebViewClient());
        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback,
                                             FileChooserParams params) {
                if (fileCallback != null) {
                    fileCallback.onReceiveValue(null);
                }
                fileCallback = callback;
                Intent intent = buildChooserIntent(params);
                try {
                    startActivityForResult(intent, REQ_FILE_CHOOSER);
                } catch (Exception e) {
                    fileCallback = null;
                    callback.onReceiveValue(null);
                    toast("打不开文件选择器");
                }
                return true;
            }
        });

        webView.addJavascriptInterface(new Bridge(), "AndroidBridge");

        registerPredictiveBack();
        webView.loadUrl("file:///android_asset/index.html");
    }

    /** Map the page's accept attribute to a system file picker. */
    private Intent buildChooserIntent(WebChromeClient.FileChooserParams params) {
        String[] accept = params.getAcceptTypes();
        boolean multiple = params.getMode() == WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE;
        boolean imagesOnly = accept != null && accept.length > 0;
        List<String> mimeTypes = new ArrayList<>();
        if (accept != null) {
            for (String a : accept) {
                if (a == null) continue;
                String t = a.trim().toLowerCase();
                if (t.isEmpty()) continue;
                if (t.startsWith("image/")) {
                    mimeTypes.add(t);
                } else {
                    // .pbk / .zip and friends: extensions map to unreliable MIME
                    // types on many phones, so let the user pick any file and
                    // let the page validate the content.
                    imagesOnly = false;
                }
            }
        }
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        if (imagesOnly && !mimeTypes.isEmpty()) {
            intent.setType("image/*");
        } else {
            intent.setType("*/*");
        }
        if (multiple) {
            intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        }
        return intent;
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_FILE_CHOOSER || fileCallback == null) return;
        List<Uri> uris = new ArrayList<>();
        if (resultCode == RESULT_OK && data != null) {
            if (data.getClipData() != null) {
                ClipData clip = data.getClipData();
                for (int i = 0; i < clip.getItemCount(); i++) {
                    Uri u = clip.getItemAt(i).getUri();
                    if (u != null) uris.add(u);
                }
            } else if (data.getData() != null) {
                uris.add(data.getData());
            }
        }
        fileCallback.onReceiveValue(uris.isEmpty() ? null : uris.toArray(new Uri[0]));
        fileCallback = null;
    }

    /** Back key / back gesture: walk the page history first, exit at the home view. */
    private void handleBack() {
        if (webView != null && webView.canGoBack()) {
            webView.goBack();
        } else {
            finish();
        }
    }

    @Override
    public void onBackPressed() {
        handleBack();
    }

    /** Android 13+ predictive back gesture, via reflection to stay safe on older versions. */
    private void registerPredictiveBack() {
        if (Build.VERSION.SDK_INT < 33) return;
        try {
            Class<?> callbackClass = Class.forName("android.window.OnBackInvokedCallback");
            Object callback = Proxy.newProxyInstance(
                    getClassLoader(), new Class<?>[]{callbackClass}, new InvocationHandler() {
                        @Override
                        public Object invoke(Object proxy, Method method, Object[] args) {
                            if ("onBackInvoked".equals(method.getName())) {
                                handleBack();
                            }
                            return null;
                        }
                    });
            Method getDispatcher = Activity.class.getMethod("getOnBackInvokedDispatcher");
            Object dispatcher = getDispatcher.invoke(this);
            Method register = dispatcher.getClass().getMethod(
                    "registerOnBackInvokedCallback", int.class, callbackClass);
            // PRIORITY_DEFAULT = 0
            register.invoke(dispatcher, 0, callback);
        } catch (Exception ignored) {
            // Legacy onBackPressed still applies (manifest opts out of predictive back).
        }
    }

    @Override
    protected void onDestroy() {
        if (webView != null) {
            webView.destroy();
            webView = null;
        }
        super.onDestroy();
    }

    private void toast(final String msg) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                Toast.makeText(MainActivity.this, msg, Toast.LENGTH_LONG).show();
            }
        });
    }

    private static String safeName(String name) {
        if (name == null || name.trim().isEmpty()) return "file";
        return name.replaceAll("[\\\\/:*?\"<>|]", "_");
    }

    /** Called from the page through window.AndroidBridge (see assets/index.html). */
    public class Bridge {

        /** Save a file to the public Downloads folder. */
        @JavascriptInterface
        public void saveFile(String name, String mime, String base64) {
            try {
                byte[] bytes = Base64.decode(base64, Base64.DEFAULT);
                String fileName = safeName(name);
                if (Build.VERSION.SDK_INT >= 29) {
                    ContentValues values = new ContentValues();
                    values.put(MediaStore.Downloads.DISPLAY_NAME, fileName);
                    values.put(MediaStore.Downloads.MIME_TYPE,
                            mime == null ? "application/octet-stream" : mime);
                    values.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
                    values.put(MediaStore.Downloads.IS_PENDING, 1);
                    Uri uri = getContentResolver().insert(
                            MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
                    if (uri == null) throw new Exception("insert failed");
                    OutputStream out = getContentResolver().openOutputStream(uri);
                    if (out == null) throw new Exception("open failed");
                    out.write(bytes);
                    out.close();
                    values.clear();
                    values.put(MediaStore.Downloads.IS_PENDING, 0);
                    getContentResolver().update(uri, values, null, null);
                    toast("已保存到「下载」文件夹：" + fileName);
                } else {
                    File dir = getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
                    if (dir == null) dir = getFilesDir();
                    File f = new File(dir, fileName);
                    FileOutputStream out = new FileOutputStream(f);
                    out.write(bytes);
                    out.close();
                    toast("已保存：" + f.getAbsolutePath());
                }
            } catch (Exception e) {
                toast("保存失败，请重试");
            }
        }

        /** Write to cache and open the system share sheet. */
        @JavascriptInterface
        public void shareFile(final String name, final String mime,
                              final String base64, final String title) {
            try {
                byte[] bytes = Base64.decode(base64, Base64.DEFAULT);
                String fileName = safeName(name);
                File dir = new File(getCacheDir(), "shared");
                if (!dir.exists()) dir.mkdirs();
                File f = new File(dir, fileName);
                FileOutputStream out = new FileOutputStream(f);
                out.write(bytes);
                out.close();

                Uri uri = new Uri.Builder()
                        .scheme("content")
                        .authority("com.passwordbook.app.fileprovider")
                        .appendPath("shared")
                        .appendPath(fileName)
                        .build();
                final Intent send = new Intent(Intent.ACTION_SEND);
                send.setType(mime == null ? "application/octet-stream" : mime);
                send.putExtra(Intent.EXTRA_STREAM, uri);
                send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        startActivity(Intent.createChooser(send,
                                title == null || title.isEmpty() ? "分享" : title));
                    }
                });
            } catch (Exception e) {
                toast("分享失败，请重试");
            }
        }
    }
}
