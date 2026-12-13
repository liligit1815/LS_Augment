package ls.augment.com;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Build;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Short-lived, read-only attachments. Only complete feedback archives are addressable. */
public final class FeedbackLogProvider extends ContentProvider {
    private static final long DAY = 86_400_000L;
    private static final String ZIP = "[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}\\.zip";
    private static final Pattern FATAL = Pattern.compile("(?m)^APP_FATAL [^\n]*? wall=(\\d+) [^\n]*\n");
    private static final String NAME = "RedMagicDuo-运行日志.zip";

    static byte[] snapshot(Context context) throws IOException {
        synchronized (LogHistory.LOCK) {
            long cutoff = LogHistory.cutoff(context);
            String stages = FeedbackStages.since(cutoff);
            long now = System.currentTimeMillis();
            String events = recentEvents(context, cutoff, now);
            String crash = AppCrashDiagnostics.readForExport(context);
            Matcher match = FATAL.matcher(crash);
            boolean hasCrash = crash.contains("\nstatus=READ;") && match.find()
                    && Long.parseLong(match.group(1)) > cutoff;
            if (stages.isEmpty() && events.isEmpty() && !hasCrash) throw new IOException("暂无可附加的应用运行记录");
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
                entry(zip, "environment.txt", "型号 " + Build.MODEL + "\n" + FeedbackForm.androidVersion()
                        + "\n系统 " + Build.DISPLAY + "\n红魔Duo " + BuildConfig.VERSION_NAME + "\n");
                if (!stages.isEmpty()) entry(zip, "app_runtime.log", "本次主进程启动后的相对时间\n" + stages);
                if (!events.isEmpty()) entry(zip, "feature_events.log",
                        "最近一小时功能状态抽样（重复事件限频，缺少记录不代表没有发生）\n"
                        + "export_wall_ms=" + now + "\nevent_wall_ms area code hook_build\n" + events);
                if (hasCrash) entry(zip, "crash_trace.txt", "最近一次应用异常\n" + crash.substring(match.end()));
            }
            return bytes.toByteArray();
        }
    }

    private static String recentEvents(Context context, long cutoff, long now) {
        File file = new File(context.getFilesDir(), FeedbackEvents.FILE);
        StringBuilder result = new StringBuilder();
        try {
            if (Files.isSymbolicLink(file.toPath()) || !file.isFile()) return "";
            String tail = new String(BoundedLog.tail(file, FeedbackEvents.MAX_BYTES), StandardCharsets.UTF_8);
            // Ignore a torn last line and reject all fields outside the feedback protocol.
            for (int start = 0, end; (end = tail.indexOf('\n', start)) >= 0; start = end + 1) {
                if (end - start > 96) continue;
                String line = tail.substring(start, end);
                int split = line.lastIndexOf(' ');
                if (split <= 0 || !FeedbackEvents.valid(line.substring(0, split), cutoff, now)) continue;
                if (line.substring(split + 1).matches("unknown|[0-9]{1,9}")) result.append(line).append('\n');
            }
        } catch (IOException | SecurityException unavailable) {
            // Optional evidence must never prevent submission of the existing crash and stage logs.
        }
        return result.toString();
    }

    private static void entry(ZipOutputStream zip, String name, String value) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(value.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }

    private static File directory(Context context) throws IOException {
        File root = context.getCacheDir().getCanonicalFile();
        File dir = new File(root, "feedback");
        if (!dir.equals(dir.getCanonicalFile())) throw new IOException("反馈缓存路径异常");
        return dir;
    }

    private static void prune(File dir, boolean all) {
        File[] files = dir.listFiles();
        if (files == null) return;
        long cutoff = System.currentTimeMillis() - DAY;
        for (File file : files) if (all || file.lastModified() < cutoff) file.delete();
    }

    static void clear(Context context) throws IOException { prune(directory(context), true); }
    static void expire(Context context) throws IOException {
        synchronized (LogHistory.LOCK) { prune(directory(context), false); }
    }

    private File file(Uri uri) throws FileNotFoundException {
        String name = uri.getLastPathSegment();
        if (name == null || !name.matches(ZIP) || uri.getPathSegments().size() != 1) throw new FileNotFoundException();
        try {
            File file = new File(directory(getContext()), name);
            if (file.isFile() && !Files.isSymbolicLink(file.toPath()) && file.lastModified() >= System.currentTimeMillis() - DAY) return file;
        } catch (IOException ignored) { }
        throw new FileNotFoundException();
    }

    @Override public boolean onCreate() { return true; }
    @Override public String getType(Uri uri) { return "application/zip"; }
    @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (!"r".equals(mode)) throw new FileNotFoundException("只读附件");
        return ParcelFileDescriptor.open(file(uri), ParcelFileDescriptor.MODE_READ_ONLY);
    }
    @Override public Cursor query(Uri uri, String[] columns, String selection, String[] args, String order) {
        if (columns == null) columns = new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE};
        MatrixCursor cursor = new MatrixCursor(columns, 1);
        try {
            File file = file(uri);
            MatrixCursor.RowBuilder row = cursor.newRow();
            for (String column : columns) {
                if (OpenableColumns.DISPLAY_NAME.equals(column)) row.add(NAME);
                else if (OpenableColumns.SIZE.equals(column)) row.add(file.length());
                else row.add(null);
            }
        } catch (FileNotFoundException ignored) { }
        return cursor;
    }
    @Override public Uri insert(Uri uri, ContentValues values) { throw new UnsupportedOperationException(); }
    @Override public int delete(Uri uri, String where, String[] args) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri uri, ContentValues values, String where, String[] args) { throw new UnsupportedOperationException(); }
}
