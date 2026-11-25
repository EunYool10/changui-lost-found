package kr.hs.changui.lostfound;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.Build;
import android.util.Base64;
import android.util.LruCache;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * 사진 처리. 서버(Firestore)에는 JPEG를 base64 문자열로 넣습니다.
 *  - 물건 사진: 긴 변 1024px, 목록용 정사각 썸네일 200px
 *  - 채팅 사진: 긴 변 1024px
 */
final class Photos {
    static final String AUTHORITY_SUFFIX = ".photos";
    static final int MAX_SIDE = 1024;
    static final int THUMB_SIDE = 200;
    /** Firestore 문서 하나가 1MiB를 넘지 않게 잡은 한도 (규칙과 같아야 합니다) */
    static final int MAX_PHOTO_CHARS = 700_000;
    static final int MAX_THUMB_CHARS = 30_000;

    private static final LruCache<String, Bitmap> CACHE = new LruCache<String, Bitmap>(16 * 1024 * 1024) {
        @Override
        protected int sizeOf(String key, Bitmap value) {
            return value.getByteCount();
        }
    };

    private Photos() {}

    // ---- 파일 위치 ----

    /** 카메라 앱이 찍은 사진을 받아 둘 임시 파일 */
    static File cameraFile(Context c) {
        return new File(folder(c, "camera"), "capture.jpg");
    }

    static Uri cameraUri(Context c) {
        return Uri.parse("content://" + c.getPackageName() + AUTHORITY_SUFFIX + "/camera/capture.jpg");
    }

    /** 등록 화면에서 고른 사진을 저장 전까지 들고 있는 파일 */
    static File pendingFile(Context c, String name) {
        return new File(folder(c, "pending"), name + ".jpg");
    }

    /** 공유하기로 다른 앱에 넘길 사진 */
    static File shareFile(Context c, String name) {
        return new File(folder(c, "share"), name + ".jpg");
    }

    static Uri shareUri(Context c, String name) {
        return Uri.parse("content://" + c.getPackageName() + AUTHORITY_SUFFIX + "/share/" + name + ".jpg");
    }

    static File folder(Context c, String name) {
        File d = new File(c.getCacheDir(), name);
        //noinspection ResultOfMethodCallIgnored
        d.mkdirs();
        return d;
    }

    // ---- 불러오기 ----

    /** 카메라/앨범 사진을 긴 변 maxSide로 줄이고 방향을 바로잡습니다. 백그라운드에서 부르세요. */
    static Bitmap load(Context c, Uri source, int maxSide) throws IOException {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        try (InputStream in = open(c, source)) {
            BitmapFactory.decodeStream(in, null, bounds);
        }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw new IOException("not an image");
        int sample = 1;
        while (Math.max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2;
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inSampleSize = sample;
        Bitmap decoded;
        try (InputStream in = open(c, source)) {
            decoded = BitmapFactory.decodeStream(in, null, options);
        }
        if (decoded == null) throw new IOException("decode failed");
        return fit(decoded, maxSide, rotation(c, source));
    }

    static Bitmap squareThumb(Bitmap b) {
        int side = Math.min(b.getWidth(), b.getHeight());
        int x = (b.getWidth() - side) / 2;
        int y = (b.getHeight() - side) / 2;
        float scale = Math.min(1f, THUMB_SIDE / (float) side);
        Matrix m = new Matrix();
        m.postScale(scale, scale);
        return Bitmap.createBitmap(b, x, y, side, side, m, true);
    }

    // ---- base64 ----

    /** maxChars 안에 들어올 때까지 화질을 낮춰 가며 JPEG base64로 바꿉니다. */
    static String toBase64(Bitmap b, int maxChars) {
        Bitmap current = b;
        for (int round = 0; round < 3; round++) {
            for (int q = 82; q >= 46; q -= 12) {
                String s = Base64.encodeToString(jpeg(current, q), Base64.NO_WRAP);
                if (s.length() <= maxChars) return s;
            }
            current = fit(current, Math.max(current.getWidth(), current.getHeight()) * 3 / 4, 0);
        }
        return "";
    }

    static byte[] jpeg(Bitmap b, int quality) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        b.compress(Bitmap.CompressFormat.JPEG, quality, out);
        return out.toByteArray();
    }

    /** base64 JPEG를 maxSide 이하로 풀어 캐시해 둡니다. key가 같으면 캐시를 씁니다. */
    static Bitmap decode(String key, String base64, int maxSide) {
        if (base64 == null || base64.isEmpty()) return null;
        String cacheKey = key + "@" + maxSide;
        Bitmap cached = CACHE.get(cacheKey);
        if (cached != null) return cached;
        try {
            byte[] bytes = Base64.decode(base64, Base64.DEFAULT);
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(bytes, 0, bytes.length, bounds);
            int sample = 1;
            while (Math.max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2;
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inSampleSize = sample;
            Bitmap b = BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
            if (b != null) CACHE.put(cacheKey, b);
            return b;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    static void writeJpeg(Bitmap b, File file, int quality) throws IOException {
        try (OutputStream out = new FileOutputStream(file)) {
            if (!b.compress(Bitmap.CompressFormat.JPEG, quality, out)) throw new IOException("compress failed");
        }
    }

    static void writeBase64(String base64, File file) throws IOException {
        try (OutputStream out = new FileOutputStream(file)) {
            out.write(Base64.decode(base64, Base64.DEFAULT));
        }
    }

    static String fileToBase64(File file) throws IOException {
        byte[] data = new byte[(int) file.length()];
        try (InputStream in = new FileInputStream(file)) {
            int off = 0;
            while (off < data.length) {
                int n = in.read(data, off, data.length - off);
                if (n < 0) break;
                off += n;
            }
        }
        return Base64.encodeToString(data, Base64.NO_WRAP);
    }

    // ---- 내부 ----

    private static InputStream open(Context c, Uri uri) throws IOException {
        if ("file".equals(uri.getScheme())) return new FileInputStream(uri.getPath());
        InputStream in = c.getContentResolver().openInputStream(uri);
        if (in == null) throw new IOException("cannot open " + uri);
        return in;
    }

    private static int rotation(Context c, Uri uri) {
        try {
            ExifInterface exif;
            if ("file".equals(uri.getScheme())) {
                exif = new ExifInterface(uri.getPath());
            } else if (Build.VERSION.SDK_INT >= 24) {
                try (InputStream in = open(c, uri)) {
                    exif = new ExifInterface(in);
                }
            } else {
                return 0;
            }
            switch (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                case ExifInterface.ORIENTATION_ROTATE_90: return 90;
                case ExifInterface.ORIENTATION_ROTATE_180: return 180;
                case ExifInterface.ORIENTATION_ROTATE_270: return 270;
                default: return 0;
            }
        } catch (IOException | RuntimeException e) {
            return 0;
        }
    }

    private static Bitmap fit(Bitmap b, int maxSide, int degrees) {
        float scale = Math.min(1f, maxSide / (float) Math.max(b.getWidth(), b.getHeight()));
        if (scale >= 1f && degrees == 0) return b;
        Matrix m = new Matrix();
        m.postScale(scale, scale);
        if (degrees != 0) m.postRotate(degrees);
        return Bitmap.createBitmap(b, 0, 0, b.getWidth(), b.getHeight(), m, true);
    }
}
