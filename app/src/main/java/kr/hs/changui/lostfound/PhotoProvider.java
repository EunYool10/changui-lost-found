package kr.hs.changui.lostfound;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;
import java.util.List;
import java.util.regex.Pattern;

/**
 * 다른 앱과 사진을 주고받는 통로. 외부에 공개되지 않고, 이 앱이 권한을 준 주소만 열 수 있습니다.
 *  - camera/capture.jpg : 카메라 앱이 찍은 사진을 써 넣는 곳 (읽기/쓰기)
 *  - share/NAME.jpg     : 공유하기로 보내는 물건 사진 (읽기 전용)
 */
public class PhotoProvider extends ContentProvider {
    private static final Pattern NAME = Pattern.compile("[A-Za-z0-9_]+\\.jpg");

    @Override
    public boolean onCreate() {
        return true;
    }

    private File fileFor(Uri uri, boolean write) throws FileNotFoundException {
        List<String> segments = uri.getPathSegments();
        if (segments.size() != 2 || !NAME.matcher(segments.get(1)).matches()) {
            throw new FileNotFoundException(uri.toString());
        }
        String folder = segments.get(0);
        String name = segments.get(1);
        if ("camera".equals(folder) && "capture.jpg".equals(name)) {
            return Photos.cameraFile(getContext());
        }
        if ("share".equals(folder) && !write) {
            return new File(Photos.folder(getContext(), "share"), name);
        }
        throw new FileNotFoundException(uri.toString());
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        boolean write = mode.contains("w") || mode.contains("a");
        File file = fileFor(uri, write);
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.parseMode(mode));
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs,
                        String sortOrder) {
        File file;
        try {
            file = fileFor(uri, false);
        } catch (FileNotFoundException e) {
            return null;
        }
        String[] columns = projection != null ? projection
                : new String[] {OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE};
        MatrixCursor cursor = new MatrixCursor(columns, 1);
        Object[] row = new Object[columns.length];
        for (int i = 0; i < columns.length; i++) {
            if (OpenableColumns.DISPLAY_NAME.equals(columns[i])) row[i] = file.getName();
            else if (OpenableColumns.SIZE.equals(columns[i])) row[i] = file.length();
        }
        cursor.addRow(row);
        return cursor;
    }

    @Override
    public String getType(Uri uri) {
        return "image/jpeg";
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        throw new UnsupportedOperationException();
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        return 0;
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        return 0;
    }
}
