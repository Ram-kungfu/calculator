package com.calc.vault;

import android.annotation.SuppressLint;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.util.Base64;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.webkit.WebViewAssetLoader;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;

public class MainActivity extends AppCompatActivity {

    private WebView webView;
    private ValueCallback<Uri[]> filePathCallback;
    private static final int FILE_CHOOSER_REQUEST = 1001;

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        webView = new WebView(this);
        setContentView(webView);

        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setAllowFileAccess(true);
        settings.setAllowContentAccess(true);
        settings.setMediaPlaybackRequiresUserGesture(false);
        settings.setLoadWithOverviewMode(true);
        settings.setUseWideViewPort(true);

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, String url) {
                if (url.startsWith("tel:")) {
                    Intent intent = new Intent(Intent.ACTION_DIAL, Uri.parse(url));
                    startActivity(intent);
                    return true;
                }
                return false;
            }
        });

        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView webView,
                                             ValueCallback<Uri[]> filePathCallback,
                                             FileChooserParams fileChooserParams) {
                if (MainActivity.this.filePathCallback != null) {
                    MainActivity.this.filePathCallback.onReceiveValue(null);
                }
                MainActivity.this.filePathCallback = filePathCallback;
                Intent intent = fileChooserParams.createIntent();
                intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
                try {
                    startActivityForResult(intent, FILE_CHOOSER_REQUEST);
                } catch (Exception e) {
                    MainActivity.this.filePathCallback = null;
                    return false;
                }
                return true;
            }
        });

        // ✅ JavaScript bridge — file को Gallery में भेजने के लिए
        webView.addJavascriptInterface(new WebAppInterface(this), "AndroidBridge");

        final WebViewAssetLoader assetLoader = new WebViewAssetLoader.Builder()
                .addPathHandler("/assets/", new WebViewAssetLoader.AssetsPathHandler(this))
                .build();

        webView.loadUrl("https://appassets.androidplatform.net/assets/index.html");
    }

    // ✅ यह class HTML से Gallery में file भेजने के लिए use होगी
    public class WebAppInterface {
        Context mContext;

        WebAppInterface(Context c) {
            mContext = c;
        }

        /**
         * File को Gallery में save करेगा
         * @param base64Data Base64 encoded file content
         * @param fileName File name with extension
         * @param mimeType File MIME type (image/jpeg, video/mp4, etc.)
         * @return Success message या error
         */
        @JavascriptInterface
        public String saveToGallery(String base64Data, String fileName, String mimeType) {
            try {
                byte[] fileBytes = Base64.decode(base64Data, Base64.DEFAULT);

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    // Android 10+ : MediaStore API (कोई permission नहीं चाहिए)
                    return saveToGalleryModern(fileBytes, fileName, mimeType);
                } else {
                    // Android 9 और नीचे : Direct file save
                    return saveToGalleryLegacy(fileBytes, fileName, mimeType);
                }
            } catch (Exception e) {
                return "❌ Error: " + e.getMessage();
            }
        }

        // Android 10+ के लिए
        private String saveToGalleryModern(byte[] fileBytes, String fileName, String mimeType) {
            try {
                ContentResolver resolver = mContext.getContentResolver();
                ContentValues values = new ContentValues();
                values.put(MediaStore.MediaColumns.DISPLAY_NAME, fileName);
                values.put(MediaStore.MediaColumns.MIME_TYPE, mimeType);

                Uri collection;
                if (mimeType.startsWith("image/")) {
                    collection = MediaStore.Images.Media.EXTERNAL_CONTENT_URI;
                    values.put(MediaStore.Images.Media.RELATIVE_PATH,
                        Environment.DIRECTORY_PICTURES + "/VaultExport");
                } else if (mimeType.startsWith("video/")) {
                    collection = MediaStore.Video.Media.EXTERNAL_CONTENT_URI;
                    values.put(MediaStore.Video.Media.RELATIVE_PATH,
                        Environment.DIRECTORY_MOVIES + "/VaultExport");
                } else {
                    collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI;
                    values.put(MediaStore.Downloads.RELATIVE_PATH,
                        Environment.DIRECTORY_DOWNLOADS + "/VaultExport");
                }

                Uri uri = resolver.insert(collection, values);
                if (uri == null) return "❌ Failed to create file";

                try (OutputStream out = resolver.openOutputStream(uri)) {
                    if (out == null) return "❌ Failed to open output stream";
                    out.write(fileBytes);
                    out.flush();
                }

                return "✅ Gallery में save हो गई!\n\nLocation: " +
                       (mimeType.startsWith("image/") ? "Pictures/VaultExport" :
                        mimeType.startsWith("video/") ? "Movies/VaultExport" : "Download/VaultExport") +
                       "\n\nअब इसे Gallery/Files app में देख सकते हैं।";

            } catch (Exception e) {
                return "❌ Error: " + e.getMessage();
            }
        }

        // Android 9 और नीचे के लिए
        private String saveToGalleryLegacy(byte[] fileBytes, String fileName, String mimeType) {
            try {
                File dir;
                if (mimeType.startsWith("image/")) {
                    dir = new File(Environment.getExternalStoragePublicDirectory(
                        Environment.DIRECTORY_PICTURES), "VaultExport");
                } else if (mimeType.startsWith("video/")) {
                    dir = new File(Environment.getExternalStoragePublicDirectory(
                        Environment.DIRECTORY_MOVIES), "VaultExport");
                } else {
                    dir = new File(Environment.getExternalStoragePublicDirectory(
                        Environment.DIRECTORY_DOWNLOADS), "VaultExport");
                }

                if (!dir.exists()) dir.mkdirs();
                File file = new File(dir, fileName);

                try (FileOutputStream fos = new FileOutputStream(file)) {
                    fos.write(fileBytes);
                    fos.flush();
                }

                // Media scanner को बताएँ कि नई file आई है
                android.media.MediaScannerConnection.scanFile(mContext,
                    new String[]{file.getAbsolutePath()},
                    new String[]{mimeType}, null);

                return "✅ Gallery में save हो गई!\n\nLocation: " + file.getAbsolutePath();

            } catch (Exception e) {
                return "❌ Error: " + e.getMessage();
            }
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == FILE_CHOOSER_REQUEST && filePathCallback != null) {
            Uri[] results = null;
            if (resultCode == RESULT_OK && data != null) {
                if (data.getClipData() != null) {
                    int count = data.getClipData().getItemCount();
                    results = new Uri[count];
                    for (int i = 0; i < count; i++) {
                        results[i] = data.getClipData().getItemAt(i).getUri();
                    }
                } else if (data.getData() != null) {
                    results = new Uri[]{data.getData()};
                }
            }
            filePathCallback.onReceiveValue(results);
            filePathCallback = null;
        }
    }

    @Override
    public void onBackPressed() {
        if (webView != null && webView.canGoBack()) {
            webView.goBack();
        } else {
            super.onBackPressed();
        }
    }

    @Override
    protected void onDestroy() {
        if (webView != null) webView.destroy();
        super.onDestroy();
    }
}
