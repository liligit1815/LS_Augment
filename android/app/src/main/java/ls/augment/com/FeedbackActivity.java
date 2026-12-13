package ls.augment.com;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.net.http.SslError;
import android.os.Bundle;
import android.webkit.JsPromptResult;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.*;
import android.widget.*;

public final class FeedbackActivity extends Activity implements ModuleNavigation.AncestorHandler {
    private FeedbackForm form;
    private FeedbackAttachments attachments;
    private WebView web;
    private LinearLayout root, error;
    private ProgressBar progress;
    private TextView message;
    private UiKit ui;
    private AlertDialog leaving;
    private boolean loaded;
    private String formScript;
    private final String requestKey = UUID.randomUUID().toString();
    private final android.window.OnBackInvokedCallback back = this::navigateBack;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        form = FeedbackForm.fromRoute(getIntent().getStringExtra(ModuleNavigation.EXTRA_ROUTE));
        if (form == null || OnboardingActivity.needsConsent(this)) { finish(); return; }
        ui = new UiKit(this);
        ui.setBackAction(this::navigateBack);
        root = ui.compactDetailChrome(ModuleHierarchy.title(form.route));
        ui.setContentView(root);
        ui.applyGestureInset(root, 0);
        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        root.addView(progress, new LinearLayout.LayoutParams(-1, ui.dp(3)));
        error = ui.card();
        message = ui.text("", 14, ui.text, false);
        error.addView(message);
        Button retry = ui.tonalButton("重试");
        retry.setOnClickListener(v -> startForm());
        error.addView(retry);
        root.addView(error, ui.margins(16, 0, 16, 0));
        error.setVisibility(View.GONE);
        attachments = new FeedbackAttachments(this, form, state == null ? 0 : state.getInt("last-picker"));
        getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, back);
        startForm();
    }

    private void startForm() {
        error.setVisibility(View.GONE);
        progress.setVisibility(View.VISIBLE);
        try {
            if (web == null) {
                try (InputStream asset = getAssets().open("feedback-form.js")) {
                    formScript = new String(asset.readAllBytes(), StandardCharsets.UTF_8);
                }
                web = new WebView(this);
                web.setTag("feedback-web");
                WebSettings settings = web.getSettings();
                settings.setJavaScriptEnabled(true);
                settings.setDomStorageEnabled(true);
                settings.setAllowFileAccess(false);
                settings.setAllowContentAccess(false);
                settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
                settings.setTextZoom(Math.round(getResources().getConfiguration().fontScale * 100));
                web.setWebViewClient(new FormClient());
                web.setWebChromeClient(new WebChromeClient() {
                    @Override public void onProgressChanged(WebView view, int value) {
                        if (view != web) return;
                        progress.setProgress(value);
                        progress.setVisibility(value < 100 && error.getVisibility() != View.VISIBLE ? View.VISIBLE : View.GONE);
                    }
                    @Override public boolean onJsPrompt(WebView view, String url, String command,
                            String initial, JsPromptResult result) {
                        if (view == web && form == FeedbackForm.BUG && allowed(url) && allowed(view.getUrl())
                                && requestKey.equals(command)) {
                            attachments.confirmSubmission(result);
                            return true;
                        }
                        return super.onJsPrompt(view, url, command, initial, result);
                    }
                    @Override public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback, FileChooserParams params) {
                        if (view == web && allowed(view.getUrl())) attachments.show(callback, params);
                        else callback.onReceiveValue(null);
                        return true;
                    }
                });
                root.addView(web, new LinearLayout.LayoutParams(-1, 0, 1));
            }
            web.setVisibility(View.VISIBLE);
            web.loadUrl(form.address().toString());
        } catch (IOException | RuntimeException unavailable) {
            destroyWeb();
            showError("无法启动系统 WebView，请检查系统 WebView 后重试。");
        }
    }

    private boolean allowed(String url) { return url != null && form.accepts(Uri.parse(url)); }

    private void configureForm(WebView view, String url) {
        if (view != web || !allowed(url) || error.getVisibility() == View.VISIBLE) return;
        String page = Uri.parse(url).buildUpon().clearQuery().fragment(null).build().toString();
        view.evaluateJavascript(formScript + "(" + org.json.JSONObject.quote(page) + ","
                + (form == FeedbackForm.BUG) + "," + org.json.JSONObject.quote(requestKey) + ")", null);
    }

    private void showError(String reason) {
        progress.setVisibility(View.GONE);
        error.setVisibility(View.VISIBLE);
        message.setText(reason);
        if (web != null) web.setVisibility(View.GONE);
    }

    private final class FormClient extends WebViewClient {
        @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
            if (!request.isForMainFrame()) return !"https".equals(request.getUrl().getScheme());
            if (form.allowsNavigation(request.getUrl())) return false;
            String notice = "此页面超出反馈表单范围；若飞书要求登录，请联系维护者检查分享权限。";
            if (loaded) Toast.makeText(FeedbackActivity.this, notice, Toast.LENGTH_LONG).show();
            else showError(notice);
            return true;
        }
        @Override public void onPageStarted(WebView view, String url, android.graphics.Bitmap icon) {
            if (view != web) return;
            attachments.cancel();
            if (url == null || !form.allowsNavigation(Uri.parse(url))) {
                view.stopLoading();
                showError("此地址不属于当前反馈表单，请检查飞书分享权限。");
            }
        }
        @Override public void onPageCommitVisible(WebView view, String url) {
            if (view == web && allowed(url) && error.getVisibility() != View.VISIBLE) loaded = true;
            configureForm(view, url);
        }
        @Override public void onPageFinished(WebView view, String url) {
            configureForm(view, url);
        }
        @Override public void onReceivedError(WebView view, WebResourceRequest req, WebResourceError failure) {
            if (view == web && req.isForMainFrame()) showError(loaded
                    ? "网络连接中断。若刚刚提交，请先核对飞书回执。重试将重新打开表单。"
                    : "暂时无法连接飞书，请检查网络后重试。");
        }
        @Override public void onReceivedHttpError(WebView view, WebResourceRequest req, WebResourceResponse response) {
            if (view == web && req.isForMainFrame()) showError("飞书未能打开表单（HTTP " + response.getStatusCode()
                    + "），请检查网络或联系维护者核对分享权限。");
        }
        @Override public void onReceivedSslError(WebView view, SslErrorHandler handler, SslError failure) {
            handler.cancel();
            if (view == web && allowed(failure.getUrl())) showError("飞书连接的证书验证失败，请检查网络和系统时间。");
        }
        @Override public boolean onRenderProcessGone(WebView view, RenderProcessGoneDetail detail) {
            if (view == web) {
                attachments.cancel();
                destroyWeb();
                showError("系统 WebView 已停止。重开表单后，请核对填写内容。");
            }
            return true;
        }
        @Override public void onFormResubmission(WebView view, android.os.Message dontResend, android.os.Message resend) {
            dontResend.sendToTarget();
        }
    }

    private void navigateBack() {
        if (web != null && web.getVisibility() == View.VISIBLE && web.canGoBack()) {
            attachments.cancel();
            web.goBack();
        } else leave(this::finish);
    }
    @Override public void navigateToAncestor(String route) {
        leave(() -> ModuleNavigation.returnTo(this, route));
    }
    private void leave(Runnable action) {
        if (!loaded) { action.run(); return; }
        if (leaving != null && leaving.isShowing()) return;
        leaving = AppDialogs.builder(this).setTitle("离开反馈表单？")
                .setMessage("尚未提交的内容可能丢失。")
                .setPositiveButton("离开", (dialog, which) -> action.run()).setNegativeButton("留在表单", null).show();
    }
    @Override protected void onSaveInstanceState(Bundle state) {
        if (attachments != null) state.putInt("last-picker", attachments.lastCode());
        super.onSaveInstanceState(state);
    }
    @Override protected void onActivityResult(int code, int result, Intent data) {
        super.onActivityResult(code, result, data);
        if (attachments != null) attachments.result(code, result, data);
    }
    private void destroyWeb() {
        WebView old = web;
        web = null;
        if (old == null) return;
        if (old.getParent() instanceof ViewGroup group) group.removeView(old);
        old.destroy();
    }
    @Override protected void onDestroy() {
        if (attachments != null) {
            getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(back);
            attachments.close();
        }
        if (leaving != null) leaving.dismiss();
        destroyWeb();
        super.onDestroy();
    }
}
