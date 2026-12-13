package ls.augment.com;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ProviderInfo;
import android.content.res.AssetFileDescriptor;
import android.database.Cursor;
import android.net.Uri;
import android.os.Process;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.webkit.MimeTypeMap;
import android.webkit.JsPromptResult;
import android.util.Base64;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient.FileChooserParams;
import android.widget.Toast;
import java.io.IOException;
import java.io.InputStream;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** One outstanding WebView request owns its native chooser, picker result and any async work. */
final class FeedbackAttachments {
    private enum Source {
        MEDIA("截图或录屏"), FILE("选择 LSPosed 日志");
        final String label;
        Source(String label) { this.label = label; }
    }
    private static final long MAX_BYTES = 100L * 1024 * 1024;
    private static final int MAX_ITEMS = 20;
    private final Activity owner;
    private final FeedbackForm form;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private JsPromptResult submitting;
    private AlertDialog submitDialog;
    private Request pending;
    private AlertDialog dialog;
    private int nextCode;

    private static final class Request {
        final int code;
        final ValueCallback<Uri[]> callback;
        final boolean multiple;
        final List<String> accepted = new ArrayList<>();
        Source source;

        Request(int code, ValueCallback<Uri[]> callback, FileChooserParams params) {
            this.code = code;
            this.callback = callback;
            multiple = params.getMode() == FileChooserParams.MODE_OPEN_MULTIPLE;
            for (String group : params.getAcceptTypes()) {
                if (group == null) continue;
                for (String raw : group.split(",")) {
                    String type = raw.trim().toLowerCase(Locale.ROOT);
                    if (!type.isEmpty()) accepted.add(type);
                }
            }
        }
        boolean any() { return accepted.isEmpty() || accepted.contains("*/*") || accepted.contains("*"); }
        boolean accepts(String mime, String extension) {
            if (any() || (!extension.isEmpty() && accepted.contains("." + extension))) return true;
            int slash = mime.indexOf('/');
            return accepted.contains(mime) || slash > 0 && accepted.contains(mime.substring(0, slash) + "/*");
        }
        boolean mediaFamily(String family) {
            if (any()) return true;
            for (String item : accepted) {
                if (item.startsWith(family + "/")) return true;
                if (item.startsWith(".")) {
                    String type = MimeTypeMap.getSingleton().getMimeTypeFromExtension(item.substring(1));
                    if (type != null && type.startsWith(family + "/")) return true;
                }
            }
            return false;
        }
        boolean zip() {
            return accepts("application/zip", "zip") || accepts("application/x-zip-compressed", "zip")
                    || accepts("application/octet-stream", "zip");
        }
    }

    FeedbackAttachments(Activity owner, FeedbackForm form, int lastCode) {
        this.owner = owner;
        this.form = form;
        this.nextCode = lastCode;
        worker.execute(() -> {
            try { FeedbackLogProvider.expire(owner); } catch (IOException ignored) { }
        });
    }

    int lastCode() { return nextCode; }

    void show(ValueCallback<Uri[]> callback, FileChooserParams params) {
        cancel();
        if (params.getMode() != FileChooserParams.MODE_OPEN && params.getMode() != FileChooserParams.MODE_OPEN_MULTIPLE) {
            callback.onReceiveValue(null);
            return;
        }
        nextCode = nextCode >= 65000 ? 1 : nextCode + 1;
        Request request = new Request(nextCode, callback, params);
        pending = request;
        List<Source> sources = new ArrayList<>();
        if (request.mediaFamily("image") || request.mediaFamily("video")) sources.add(Source.MEDIA);
        if (form == FeedbackForm.BUG) {
            if (request.zip() || request.accepts("text/plain", "txt") || request.accepts("text/plain", "log"))
                sources.add(Source.FILE);
        }
        if (sources.isEmpty()) { fail(request, "该附件栏未接受支持的文件类型"); return; }
        if (sources.size() == 1) { choose(request, sources.get(0)); return; }
        String[] labels = sources.stream().map(source -> source.label).toArray(String[]::new);
        dialog = AppDialogs.builder(owner).setTitle("为当前附件栏选择内容")
                .setItems(labels, (d, i) -> choose(request, sources.get(i)))
                .setNegativeButton("取消", (d, i) -> complete(request, null))
                .setOnCancelListener(d -> complete(request, null)).show();
    }

    private void choose(Request request, Source source) {
        if (pending != request) return;
        request.source = source;
        if (source == Source.MEDIA) {
            boolean images = request.mediaFamily("image"), videos = request.mediaFamily("video");
            Intent photo = new Intent(MediaStore.ACTION_PICK_IMAGES);
            if (images != videos) photo.setType(images ? "image/*" : "video/*");
            if (request.multiple) photo.putExtra(MediaStore.EXTRA_PICK_IMAGES_MAX,
                    Math.min(MAX_ITEMS, MediaStore.getPickImagesMaxLimit()));
            try { owner.startActivityForResult(photo, request.code); return; }
            catch (android.content.ActivityNotFoundException | SecurityException unavailable) { /* Use SAF. */ }
        }
        Intent document = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("*/*").putExtra(Intent.EXTRA_ALLOW_MULTIPLE, request.multiple)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        if (source == Source.MEDIA) {
            List<String> media = new ArrayList<>();
            if (request.mediaFamily("image")) media.add("image/*");
            if (request.mediaFamily("video")) media.add("video/*");
            document.putExtra(Intent.EXTRA_MIME_TYPES, media.toArray(new String[0]));
        }
        try { owner.startActivityForResult(document, request.code); }
        catch (android.content.ActivityNotFoundException | SecurityException unavailable) { fail(request, "没有可用的系统文件选择器"); }
    }

    void confirmSubmission(JsPromptResult result) {
        if (submitting != null || pending != null) { result.cancel(); return; }
        submitting = result;
        submitDialog = AppDialogs.builder(owner).setTitle("提交 Bug 反馈")
                .setMessage("如选择附带日志，红魔Duo 会将设备与版本信息、本次运行阶段、最近一小时的功能状态码和可用的应用崩溃记录上传到飞书。")
                .setPositiveButton("附带日志并提交", (d, i) -> generateForSubmission(result))
                .setNeutralButton("仅提交反馈", (d, i) -> finishSubmission(result, "skip"))
                .setNegativeButton("取消", (d, i) -> finishSubmission(result, null))
                .setOnCancelListener(d -> finishSubmission(result, null)).show();
    }

    private void generateForSubmission(JsPromptResult result) {
        worker.execute(() -> {
            String value = "failed";
            try {
                byte[] archive = FeedbackLogProvider.snapshot(owner);
                value = Base64.encodeToString(archive, Base64.NO_WRAP);
            } catch (IOException | RuntimeException ignored) { }
            String response = value;
            owner.runOnUiThread(() -> finishSubmission(result, response));
        });
    }

    private void finishSubmission(JsPromptResult result, String response) {
        if (result == null || submitting != result) return;
        submitting = null;
        if (submitDialog != null) { submitDialog.dismiss(); submitDialog = null; }
        if (response == null) result.cancel();
        else result.confirm(response);
    }

    void result(int code, int result, Intent data) {
        Request request = pending;
        if (request == null || code != request.code) return;
        if (result != Activity.RESULT_OK || data == null) { complete(request, null); return; }
        LinkedHashSet<Uri> files = new LinkedHashSet<>();
        ClipData clip = data.getClipData();
        if (clip != null) {
            if (clip.getItemCount() > MAX_ITEMS) { fail(request, "一次最多选择 " + MAX_ITEMS + " 个文件"); return; }
            for (int i = 0; i < clip.getItemCount(); i++) files.add(clip.getItemAt(i).getUri());
        }
        if (data.getData() != null) files.add(data.getData());
        if (files.isEmpty() || files.size() > (request.multiple ? MAX_ITEMS : 1)) {
            fail(request, "选择数量与当前附件栏不符"); return;
        }
        worker.execute(() -> {
            try {
                for (Uri file : files) verify(owner, request, file);
                owner.runOnUiThread(() -> complete(request, files.toArray(new Uri[0])));
            } catch (IOException | RuntimeException invalid) {
                owner.runOnUiThread(() -> fail(request, "文件无法读取、格式不符或超过 100 MB，请重新选择"));
            }
        });
    }

    private static void verify(Context context, Request request, Uri uri) throws IOException {
        if (uri == null || !"content".equals(uri.getScheme()) || uri.getAuthority() == null
                || uri.getUserInfo() != null) throw new IOException();
        ProviderInfo provider = context.getPackageManager().resolveContentProvider(uri.getAuthority(), 0);
        if (provider == null || provider.applicationInfo.uid == Process.myUid()) throw new IOException();
        if (context.checkUriPermission(uri, Process.myPid(), Process.myUid(), Intent.FLAG_GRANT_READ_URI_PERMISSION)
                != android.content.pm.PackageManager.PERMISSION_GRANTED) throw new IOException();
        ContentResolver resolver = context.getContentResolver();
        String name = "", mime = resolver.getType(uri);
        long size = -1;
        try (Cursor cursor = resolver.query(uri, new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int n = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME), s = cursor.getColumnIndex(OpenableColumns.SIZE);
                if (n >= 0 && !cursor.isNull(n)) name = cursor.getString(n);
                if (s >= 0 && !cursor.isNull(s)) size = cursor.getLong(s);
            }
        }
        int dot = name.lastIndexOf('.');
        String ext = dot < 0 ? "" : name.substring(dot + 1).toLowerCase(Locale.ROOT);
        if (mime == null) mime = "";
        mime = mime.toLowerCase(Locale.ROOT);
        if (request.source == Source.MEDIA) {
            if (!(mime.startsWith("image/") || mime.startsWith("video/")) || !request.accepts(mime, ext)) throw new IOException();
        } else {
            String canonical = switch (ext) { case "txt", "log" -> "text/plain"; case "zip" -> "application/zip"; default -> ""; };
            if (canonical.isEmpty() || !(mime.isEmpty() || mime.equals("application/octet-stream")
                    || mime.equals(canonical) || ("zip".equals(ext) && mime.equals("application/x-zip-compressed"))
                    || ("log".equals(ext) && mime.startsWith("text/")))) throw new IOException();
            if (!request.accepts(canonical, ext) && !request.accepts(mime, ext)) throw new IOException();
        }
        try (AssetFileDescriptor fd = resolver.openAssetFileDescriptor(uri, "r")) {
            if (fd == null || size > MAX_BYTES || fd.getLength() > MAX_BYTES) throw new IOException();
            if (fd.getLength() >= 0) size = fd.getLength();
            try (InputStream stream = fd.createInputStream()) {
                if (size == 0 || stream.read() < 0) throw new IOException();
                if (size < 0) {
                    byte[] buffer = new byte[32768];
                    long count = 1;
                    int read;
                    while ((read = stream.read(buffer)) != -1) {
                        count += read;
                        if (count > MAX_BYTES || Thread.currentThread().isInterrupted()) throw new IOException();
                    }
                }
            }
        }
    }

    private void fail(Request request, String reason) {
        if (pending != request) return;
        Toast.makeText(owner, reason, Toast.LENGTH_LONG).show();
        complete(request, null);
    }

    private void complete(Request request, Uri[] files) {
        if (request == null || pending != request) return;
        pending = null;
        if (dialog != null) { dialog.dismiss(); dialog = null; }
        request.callback.onReceiveValue(files);
    }

    void cancel() { complete(pending, null); finishSubmission(submitting, null); }
    void close() {
        cancel();
        worker.shutdownNow();
    }
}
