package ls.augment.com;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.os.SystemClock;
import android.util.Base64;
import android.view.MotionEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.json.JSONArray;
import org.json.JSONObject;
import org.json.JSONTokener;

/** Runs the signed app's native confirmation and ZIP handoff against an offline form. */
final class FeedbackSubmissionCases {
    private static final String HTML = """
            <meta name="viewport" content="width=device-width, initial-scale=1">
            <div class="form-content"><form>
            <div class="ud__form__item"><label title="相册附件">相册附件</label><input type=file></div>
            <div class="ud__form__item"><label title="APP运行日志">APP运行日志</label>
            <div class="ud__form__item__control"><input id="zip" type=file></div></div>
            <div class="ud__form__item"><label title="LSPosed日志">LSPosed日志</label><input type=file></div>
            <button type="button" class="form-submit" style="height:50px;width:100%">提交</button>
            </form></div>
            <script>
            let submits=0, payload='';
            document.querySelector('button').onclick=()=>submits++;
            const zip=document.getElementById('zip');
            zip.onchange=()=>{const file=zip.files[0],reader=new FileReader();
              reader.onload=()=>{payload=reader.result.split(',')[1];
                const item=document.createElement('span');item.className='attach-item-title';
                item.textContent=file.name;zip.after(item);};
              reader.readAsDataURL(file);};
            </script>
            """;

    static JSONObject run(Instrumentation test) throws Exception {
        Intent start = new Intent(test.getTargetContext(), FeedbackActivity.class)
                .putExtra(ModuleNavigation.EXTRA_ROUTE, FeedbackForm.BUG.route).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        Activity activity = test.startActivitySync(start);
        try {
            WebView web = activity.getWindow().getDecorView().findViewWithTag("feedback-web");
            if (web == null) throw new AssertionError("Feedback page unavailable");
            String page = FeedbackForm.BUG.address().buildUpon().appendQueryParameter("fixture", "offline").build().toString();
            test.runOnMainSync(() -> {
                web.stopLoading();
                WebViewClient client = web.getWebViewClient();
                web.setWebViewClient(new WebViewClient() {
                    @Override public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest request) {
                        String body = request.isForMainFrame() && page.equals(request.getUrl().toString()) ? HTML : "";
                        return new WebResourceResponse("text/html", "utf-8", 200, "OK",
                                java.util.Map.of("Cache-Control", "no-store"),
                                new ByteArrayInputStream(body.getBytes(StandardCharsets.UTF_8)));
                    }
                    @Override public void onPageStarted(WebView v, String url, android.graphics.Bitmap icon) {
                        client.onPageStarted(v,url,icon);
                    }
                    @Override public void onPageFinished(WebView v, String url) { client.onPageFinished(v,url); }
                });
                web.loadUrl(page);
            });
            await(test, web, "!!document.querySelector('.duo-log-note')");
            JSONArray point = new JSONArray(js(test, web, """
                    (()=>{const r=document.querySelector('button').getBoundingClientRect();
                    return [(r.x+r.width/2)/innerWidth,(r.y+r.height/2)/innerWidth]})()
                    """));
            int[] offset = new int[2];
            test.runOnMainSync(() -> web.getLocationOnScreen(offset));
            float x = offset[0] + (float) point.getDouble(0) * web.getWidth();
            float y = offset[1] + (float) point.getDouble(1) * web.getWidth();
            long now = SystemClock.uptimeMillis();
            for (int action : new int[]{MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP}) {
                MotionEvent event = MotionEvent.obtain(now, SystemClock.uptimeMillis(), action, x, y, 0);
                test.sendPointerSync(event); event.recycle();
            }
            long limit = SystemClock.uptimeMillis() + 7000;
            boolean confirmed = false;
            while (!confirmed && SystemClock.uptimeMillis() < limit) {
                AccessibilityNodeInfo root = test.getUiAutomation().getRootInActiveWindow();
                if (root != null) {
                    List<AccessibilityNodeInfo> nodes = root.findAccessibilityNodeInfosByText("附带日志并提交");
                    for (AccessibilityNodeInfo node : nodes)
                        if (node.isClickable() && node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) { confirmed = true; break; }
                }
                SystemClock.sleep(80);
            }
            if (!confirmed) throw new AssertionError("Native confirmation unavailable");
            await(test, web, "submits===1 && !!payload");
            if (!"true".equals(js(test, web, "[...document.querySelectorAll('input:not(#zip)')].every(i=>!i.files.length)")))
                throw new AssertionError("An unrelated field was populated");
            byte[] bytes = Base64.decode((String) new JSONTokener(js(test, web, "payload")).nextValue(), Base64.DEFAULT);
            JSONArray entries = new JSONArray();
            boolean environment = false, runtime = false;
            try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(bytes))) {
                for (ZipEntry entry; (entry = zip.getNextEntry()) != null;) {
                    if (zip.read() < 0) throw new AssertionError("Empty log entry");
                    entries.put(entry.getName());
                    environment |= entry.getName().equals("environment.txt");
                    runtime |= entry.getName().equals("app_runtime.log") || entry.getName().equals("crash_trace.txt");
                }
            }
            if (!environment || !runtime) throw new AssertionError("Missing runtime diagnostics");
            return new JSONObject().put("bytes", bytes.length).put("entries", entries).put("submissions", 1);
        } finally { test.runOnMainSync(activity::finish); }
    }
    private static void await(Instrumentation test, WebView web, String predicate) throws Exception {
        long limit = SystemClock.uptimeMillis() + 8000;
        do {
            if ("true".equals(js(test, web, predicate))) return;
            SystemClock.sleep(100);
        } while (SystemClock.uptimeMillis() < limit);
        throw new AssertionError("Timeout: " + predicate);
    }
    private static String js(Instrumentation test, WebView web, String code) throws Exception {
        ArrayBlockingQueue<String> value = new ArrayBlockingQueue<>(1);
        test.runOnMainSync(() -> web.evaluateJavascript(code, value::offer));
        String reply = value.poll(3, TimeUnit.SECONDS);
        if (reply == null) throw new AssertionError("WebView did not reply");
        return reply;
    }
}
