package br.nb.conveniencia;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.webkit.JavascriptInterface;
import android.webkit.PermissionRequest;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import java.io.OutputStream;

public class MainActivity extends AppCompatActivity {

    private WebView webView;
    private ValueCallback<Uri[]> filePathCallback;
    private ActivityResultLauncher<Intent> fileChooserLauncher;
    private ActivityResultLauncher<Intent> saveFileLauncher;
    private String pendingBackupContent = null;

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        // registra o launcher para o seletor de arquivos (trocar logo)
        fileChooserLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            result -> {
                if (filePathCallback == null) return;
                Uri[] results = null;
                if (result.getResultCode() == RESULT_OK && result.getData() != null) {
                    Intent data = result.getData();
                    if (data.getDataString() != null) {
                        results = new Uri[]{ Uri.parse(data.getDataString()) };
                    } else if (data.getClipData() != null) {
                        int count = data.getClipData().getItemCount();
                        results = new Uri[count];
                        for (int i = 0; i < count; i++) {
                            results[i] = data.getClipData().getItemAt(i).getUri();
                        }
                    }
                }
                filePathCallback.onReceiveValue(results);
                filePathCallback = null;
            });

        // registra o launcher para SALVAR o backup onde o usuário escolher
        saveFileLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            result -> {
                if (result.getResultCode() == RESULT_OK && result.getData() != null
                        && pendingBackupContent != null) {
                    Uri uri = result.getData().getData();
                    try {
                        OutputStream os = getContentResolver().openOutputStream(uri);
                        os.write(pendingBackupContent.getBytes("UTF-8"));
                        os.flush();
                        os.close();
                        Toast.makeText(this, "Backup salvo com sucesso", Toast.LENGTH_LONG).show();
                    } catch (Exception e) {
                        Toast.makeText(this, "Erro ao salvar o backup", Toast.LENGTH_LONG).show();
                    }
                }
                pendingBackupContent = null;
            });

        webView = new WebView(this);
        setContentView(webView);

        WebSettings s = webView.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setAllowFileAccess(true);
        s.setAllowContentAccess(true);
        s.setCacheMode(WebSettings.LOAD_DEFAULT);
        s.setMediaPlaybackRequiresUserGesture(false);

        webView.setWebViewClient(new WebViewClient());

        // WebChromeClient: habilita <input type=file> (trocar logo)
        webView.setWebChromeClient(new WebChromeClient() {
            // permite a câmera dentro do WebView (leitura de QR Code)
            @Override
            public void onPermissionRequest(final PermissionRequest request) {
                runOnUiThread(() -> {
                    for (String res : request.getResources()) {
                        if (PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(res)) {
                            if (ContextCompat.checkSelfPermission(MainActivity.this, Manifest.permission.CAMERA)
                                    == PackageManager.PERMISSION_GRANTED) {
                                request.grant(new String[]{PermissionRequest.RESOURCE_VIDEO_CAPTURE});
                            } else {
                                ActivityCompat.requestPermissions(MainActivity.this,
                                        new String[]{Manifest.permission.CAMERA}, 101);
                                request.deny();
                            }
                            return;
                        }
                    }
                    request.deny();
                });
            }

            @Override
            public boolean onShowFileChooser(WebView view,
                                             ValueCallback<Uri[]> callback,
                                             FileChooserParams params) {
                if (filePathCallback != null) {
                    filePathCallback.onReceiveValue(null);
                }
                filePathCallback = callback;
                try {
                    // descobre o tipo pedido pelo <input accept="...">
                    boolean querImagem = false;
                    String[] aceita = params.getAcceptTypes();
                    if (aceita != null) {
                        for (String a : aceita) {
                            if (a != null && a.contains("image")) { querImagem = true; break; }
                        }
                    }
                    Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
                    intent.addCategory(Intent.CATEGORY_OPENABLE);
                    if (querImagem) {
                        intent.setType("image/*");
                    } else {
                        // backup .json e outros: mostra todos os arquivos
                        intent.setType("*/*");
                        intent.putExtra(Intent.EXTRA_MIME_TYPES,
                            new String[]{"application/json", "text/plain", "application/octet-stream", "*/*"});
                    }
                    String titulo = querImagem ? "Selecionar imagem" : "Selecionar arquivo";
                    fileChooserLauncher.launch(Intent.createChooser(intent, titulo));
                } catch (Exception e) {
                    filePathCallback = null;
                    return false;
                }
                return true;
            }
        });

        // ponte JS -> Android para compartilhar texto (WhatsApp, e-mail, etc.)
        webView.addJavascriptInterface(new WebAppBridge(), "Android");

        // pede permissão de câmera (para ler QR Code de sincronização)
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
                != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, new String[]{Manifest.permission.CAMERA}, 101);
        }

        webView.loadUrl("file:///android_asset/www/index.html");
    }

    public class WebAppBridge {
        @JavascriptInterface
        public void compartilhar(String texto) {
            try {
                Intent send = new Intent(Intent.ACTION_SEND);
                send.setType("text/plain");
                send.putExtra(Intent.EXTRA_TEXT, texto);
                Intent chooser = Intent.createChooser(send, "Compartilhar relatório");
                chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(chooser);
            } catch (Exception e) {
                // ignora
            }
        }

        @JavascriptInterface
        public void salvarBackup(String nomeArquivo, String conteudo) {
            pendingBackupContent = conteudo;
            runOnUiThread(() -> {
                try {
                    Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
                    intent.addCategory(Intent.CATEGORY_OPENABLE);
                    intent.setType("application/json");
                    intent.putExtra(Intent.EXTRA_TITLE, nomeArquivo);
                    saveFileLauncher.launch(intent);
                } catch (Exception e) {
                    pendingBackupContent = null;
                    Toast.makeText(MainActivity.this, "Não foi possível abrir o seletor", Toast.LENGTH_LONG).show();
                }
            });
        }

        @JavascriptInterface
        public void compartilharBackup(String nomeArquivo, String conteudo) {
            // alternativa: compartilhar o JSON como anexo via apps
            pendingBackupContent = conteudo;
            runOnUiThread(() -> {
                try {
                    Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
                    intent.addCategory(Intent.CATEGORY_OPENABLE);
                    intent.setType("application/json");
                    intent.putExtra(Intent.EXTRA_TITLE, nomeArquivo);
                    saveFileLauncher.launch(intent);
                } catch (Exception e) {
                    pendingBackupContent = null;
                }
            });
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
}
