package kr.hs.changui.lostfound;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.MediaStore;
import android.text.TextUtils;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.ArrayAdapter;
import android.widget.AutoCompleteTextView;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.TextView;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Calendar;
import java.util.UUID;

/** 분실물 신고 / 습득물 등록 / 수정 */
public class FormActivity extends Activity {
    static final String EXTRA_KIND = "kind";
    static final String EXTRA_ID = "id";

    static final String[] CATEGORIES = {
            "학용품", "전자기기", "의류", "가방", "지갑·카드", "액세서리", "도서·교재", "체육용품", "기타"};
    private static final String[] STORAGES = {
            "교무실", "담임 선생님", "행정실", "학생부", "직접 보관 중"};
    private static final int REQ_CAMERA = 1;
    private static final int REQ_GALLERY = 2;

    /** 사진: 그대로 / 새 사진 / 없음 */
    private static final String PHOTO_KEEP = "keep";
    private static final String PHOTO_NEW = "new";
    private static final String PHOTO_NONE = "none";

    private Repo repo;
    private Report editing;
    private String kind;

    private EditText name;
    private TextView category;
    private EditText place;
    private TextView date;
    private AutoCompleteTextView storage;
    private EditText detail;
    private ImageView photoPreview;

    private String categoryValue = "";
    private String dateValue = "";
    private String photoState = PHOTO_NONE;
    private String pendingName = "";
    private boolean busy;
    private boolean saved;
    private String initial;
    private Object backCallback;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_form);
        repo = Repo.get(this);

        String id = getIntent().getStringExtra(EXTRA_ID);
        if (id != null) {
            editing = repo.item(id);
            if (editing == null || !editing.isMine(repo.uid())) {
                Ui.toast(this, "이 글을 고칠 수 없어요.");
                finish();
                return;
            }
            kind = editing.kind;
        } else {
            kind = Report.FOUND.equals(getIntent().getStringExtra(EXTRA_KIND)) ? Report.FOUND : Report.LOST;
        }
        boolean lost = Report.LOST.equals(kind);

        String title = editing != null ? (lost ? "분실물 수정" : "습득물 수정") : (lost ? "분실물 신고" : "습득물 등록");
        Ui.appBar(this, title, this::leave);
        Ui.fitSystemBars(findViewById(R.id.root), findViewById(R.id.bottom_bar));

        name = findViewById(R.id.input_name);
        category = findViewById(R.id.input_category);
        place = findViewById(R.id.input_place);
        date = findViewById(R.id.input_date);
        storage = findViewById(R.id.input_storage);
        detail = findViewById(R.id.input_detail);
        photoPreview = findViewById(R.id.photo_preview);
        photoPreview.setClipToOutline(true);

        ((TextView) findViewById(R.id.form_intro)).setText(lost
                ? "물건의 생김새와 잃어버린 곳을 자세히 적을수록 찾기 쉬워요. 비슷한 사진이 있으면 같이 올려 주세요."
                : "주운 물건은 교무실이나 담임 선생님께 맡기고, 맡긴 곳을 함께 적어 주세요.");
        ((TextView) findViewById(R.id.label_place)).setText(lost ? "잃어버린 장소" : "주운 장소");
        ((TextView) findViewById(R.id.label_date)).setText(lost ? "잃어버린 날짜" : "주운 날짜");
        place.setHint("예: 3층 1학년4반 복도");
        findViewById(R.id.group_storage).setVisibility(lost ? View.GONE : View.VISIBLE);
        if (lost) place.setImeOptions(EditorInfo.IME_ACTION_DONE);

        storage.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_dropdown_item_1line, STORAGES));
        storage.setOnClickListener(v -> showStorageSuggestions());
        storage.setOnFocusChangeListener((v, hasFocus) -> {
            if (hasFocus) v.post(this::showStorageSuggestions);
        });
        category.setOnClickListener(v -> pickCategory());
        date.setOnClickListener(v -> pickDate());
        findViewById(R.id.photo_box).setOnClickListener(v -> choosePhoto());
        findViewById(R.id.photo_remove).setOnClickListener(v -> removePhoto());

        if (savedInstanceState == null) {
            if (editing != null) {
                name.setText(editing.name);
                categoryValue = editing.category;
                place.setText(editing.place);
                dateValue = editing.date;
                storage.setText(editing.storage, false);
                detail.setText(editing.detail);
                photoState = editing.hasPhoto ? PHOTO_KEEP : PHOTO_NONE;
            } else {
                dateValue = Dates.today();
            }
        } else {
            categoryValue = savedInstanceState.getString("category", "");
            dateValue = savedInstanceState.getString("date", "");
            photoState = savedInstanceState.getString("photo", PHOTO_NONE);
            pendingName = savedInstanceState.getString("pending", "");
            initial = savedInstanceState.getString("initial");
        }
        renderCategory();
        renderDate();
        renderPhoto();

        Button submit = findViewById(R.id.btn_submit);
        submit.setText(editing != null ? "저장하기" : (lost ? "신고하기" : "등록하기"));
        submit.setOnClickListener(v -> submit());

        if (Build.VERSION.SDK_INT >= 33) {
            OnBackInvokedCallback callback = this::leave;
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    OnBackInvokedDispatcher.PRIORITY_DEFAULT, callback);
            backCallback = callback;
        }
    }

    @Override
    protected void onPostCreate(Bundle savedInstanceState) {
        super.onPostCreate(savedInstanceState);
        if (initial == null) initial = snapshot();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString("category", categoryValue);
        outState.putString("date", dateValue);
        outState.putString("photo", photoState);
        outState.putString("pending", pendingName);
        outState.putString("initial", initial);
    }

    @Override
    protected void onDestroy() {
        if (Build.VERSION.SDK_INT >= 33 && backCallback != null) {
            getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback((OnBackInvokedCallback) backCallback);
        }
        if (isFinishing()) deletePending(getApplicationContext(), pendingName);
        super.onDestroy();
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        leave();
    }

    private void leave() {
        if (saved || initial == null || initial.equals(snapshot())) {
            finish();
            return;
        }
        new AlertDialog.Builder(this)
                .setMessage(editing != null ? "고친 내용을 저장하지 않고 나갈까요?" : "작성 중인 내용을 지우고 나갈까요?")
                .setPositiveButton("나가기", (d, w) -> finish())
                .setNegativeButton("계속 작성", null)
                .show();
    }

    private String snapshot() {
        return TextUtils.join("\u0001", new String[] {
                text(name), categoryValue, text(place), dateValue, text(storage), text(detail),
                photoState, pendingName});
    }

    private static String text(TextView v) {
        return v.getText().toString().trim();
    }

    /** 고치기 전과 같으면 빈 문자열 (바뀐 칸만 검사하려고) */
    private static String changed(String now, String before) {
        return now.equals(before == null ? "" : before) ? "" : now;
    }

    private void showStorageSuggestions() {
        if (isFinishing() || storage.getWindowToken() == null || !storage.hasFocus()) return;
        if (storage.getText().length() == 0) storage.showDropDown();
    }

    // ---- 종류, 날짜 ----

    private void pickCategory() {
        int selected = Arrays.asList(CATEGORIES).indexOf(categoryValue);
        new AlertDialog.Builder(this)
                .setTitle("종류")
                .setSingleChoiceItems(CATEGORIES, selected, (d, which) -> {
                    categoryValue = CATEGORIES[which];
                    renderCategory();
                    d.dismiss();
                })
                .setNegativeButton("취소", null)
                .show();
    }

    private void pickDate() {
        Calendar c = Dates.parse(dateValue);
        if (c == null) c = Calendar.getInstance();
        DatePickerDialog dialog = new DatePickerDialog(this, (view, y, m, d) -> {
            dateValue = Dates.iso(y, m, d);
            renderDate();
        }, c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH));
        dialog.getDatePicker().setMaxDate(System.currentTimeMillis());
        dialog.show();
    }

    private void renderCategory() {
        if (categoryValue.isEmpty()) {
            category.setText("");
            category.setHint(R.string.choose);
        } else {
            category.setText(categoryValue);
        }
    }

    private void renderDate() {
        if (dateValue.isEmpty()) {
            date.setText("");
            date.setHint(R.string.choose);
        } else {
            String full = Dates.full(dateValue);
            date.setText(full.isEmpty() ? dateValue : full);
        }
    }

    // ---- 사진 ----

    private void choosePhoto() {
        if (busy) return;
        boolean has = !PHOTO_NONE.equals(photoState);
        String[] options = has
                ? new String[] {"사진 찍기", "앨범에서 고르기", "사진 빼기"}
                : new String[] {"사진 찍기", "앨범에서 고르기"};
        new AlertDialog.Builder(this)
                .setItems(options, (d, which) -> {
                    if (which == 0) takePhoto();
                    else if (which == 1) pickFromGallery();
                    else removePhoto();
                })
                .show();
    }

    private void takePhoto() {
        //noinspection ResultOfMethodCallIgnored
        Photos.cameraFile(this).delete();
        Uri uri = Photos.cameraUri(this);
        Intent i = new Intent(MediaStore.ACTION_IMAGE_CAPTURE)
                .putExtra(MediaStore.EXTRA_OUTPUT, uri)
                .addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_READ_URI_PERMISSION);
        i.setClipData(ClipData.newRawUri("photo", uri));
        try {
            startActivityForResult(i, REQ_CAMERA);
        } catch (ActivityNotFoundException e) {
            Ui.toast(this, "카메라 앱을 열 수 없어요. 앨범에서 골라 주세요.");
        }
    }

    private void pickFromGallery() {
        Intent i = Build.VERSION.SDK_INT >= 33
                ? new Intent(MediaStore.ACTION_PICK_IMAGES)
                : new Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE);
        try {
            startActivityForResult(i, REQ_GALLERY);
        } catch (ActivityNotFoundException e) {
            Ui.toast(this, "사진을 고를 수 있는 앱이 없어요.");
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK) return;
        Uri source = null;
        if (requestCode == REQ_CAMERA) {
            File f = Photos.cameraFile(this);
            if (f.length() > 0) source = Uri.fromFile(f);
        } else if (requestCode == REQ_GALLERY && data != null) {
            source = data.getData();
        }
        if (source == null) {
            Ui.toast(this, "사진을 받지 못했어요.");
            return;
        }
        importPhoto(source);
    }

    /** 사진을 줄여 base64로 만들어 임시 파일에 둡니다. 화면을 돌려도 남아 있게 하려고 파일을 씁니다. */
    private void importPhoto(Uri source) {
        busy = true;
        renderPhoto();
        Context app = getApplicationContext();
        new Thread(() -> {
            String name = null;
            try {
                Bitmap full = Photos.load(app, source, Photos.MAX_SIDE);
                String fullB64 = Photos.toBase64(full, Photos.MAX_PHOTO_CHARS);
                String thumbB64 = Photos.toBase64(Photos.squareThumb(full), Photos.MAX_THUMB_CHARS);
                if (!fullB64.isEmpty() && !thumbB64.isEmpty()) {
                    name = UUID.randomUUID().toString().replace("-", "");
                    writeText(pendingFull(app, name), fullB64);
                    writeText(pendingThumb(app, name), thumbB64);
                }
            } catch (IOException | RuntimeException | OutOfMemoryError e) {
                name = null;
            }
            String result = name;
            runOnUiThread(() -> {
                busy = false;
                if (isDestroyed()) {
                    deletePending(app, result);
                    return;
                }
                if (result == null) {
                    Ui.toast(this, "사진을 불러오지 못했어요. 다른 사진을 골라 주세요.");
                } else {
                    deletePending(app, pendingName);
                    pendingName = result;
                    photoState = PHOTO_NEW;
                }
                renderPhoto();
            });
        }).start();
    }

    private void removePhoto() {
        deletePending(this, pendingName);
        pendingName = "";
        photoState = PHOTO_NONE;
        renderPhoto();
    }

    private void renderPhoto() {
        TextView label = findViewById(R.id.photo_empty_text);
        View empty = findViewById(R.id.photo_empty);
        View remove = findViewById(R.id.photo_remove);
        Bitmap thumb = null;
        if (PHOTO_NEW.equals(photoState)) {
            thumb = Photos.decode("pending" + pendingName, readText(pendingThumb(this, pendingName)), Photos.THUMB_SIDE);
        } else if (PHOTO_KEEP.equals(photoState) && editing != null) {
            thumb = Photos.decode(editing.id + editing.updatedAt, editing.thumb, Photos.THUMB_SIDE);
        }
        boolean has = !PHOTO_NONE.equals(photoState);
        photoPreview.setVisibility(has && thumb != null ? View.VISIBLE : View.GONE);
        if (thumb != null) photoPreview.setImageBitmap(thumb);
        empty.setVisibility(has && thumb != null ? View.GONE : View.VISIBLE);
        label.setText(busy ? "불러오는 중…" : getString(R.string.photo_add));
        remove.setVisibility(has ? View.VISIBLE : View.GONE);
        findViewById(R.id.btn_submit).setEnabled(!busy);
    }

    private static File pendingFull(Context c, String name) {
        return new File(Photos.folder(c, "pending"), name + ".b64");
    }

    private static File pendingThumb(Context c, String name) {
        return new File(Photos.folder(c, "pending"), name + "_t.b64");
    }

    private static void deletePending(Context c, String name) {
        if (name == null || name.isEmpty()) return;
        //noinspection ResultOfMethodCallIgnored
        pendingFull(c, name).delete();
        //noinspection ResultOfMethodCallIgnored
        pendingThumb(c, name).delete();
    }

    private static void writeText(File f, String s) throws IOException {
        try (OutputStream out = new FileOutputStream(f)) {
            out.write(s.getBytes(StandardCharsets.US_ASCII));
        }
    }

    private static String readText(File f) {
        if (!f.isFile()) return "";
        byte[] data = new byte[(int) f.length()];
        try (java.io.InputStream in = new java.io.FileInputStream(f)) {
            int off = 0;
            while (off < data.length) {
                int read = in.read(data, off, data.length - off);
                if (read < 0) break;
                off += read;
            }
            return new String(data, 0, off, StandardCharsets.US_ASCII);
        } catch (IOException | RuntimeException e) {
            return "";
        }
    }

    // ---- 저장 ----

    private void submit() {
        if (busy) return;
        String n = text(name);
        if (n.isEmpty()) {
            name.setError("물건명을 적어 주세요.");
            name.requestFocus();
            return;
        }
        if (categoryValue.isEmpty()) {
            Ui.toast(this, "종류를 골라 주세요.");
            pickCategory();
            return;
        }
        boolean lost = Report.LOST.equals(kind);
        String kept = text(storage);
        if (!lost && kept.isEmpty()) {
            storage.setError("물건을 맡겨 둔 곳을 적어 주세요.");
            storage.requestFocus();
            return;
        }
        if (repo.uid() == null) {
            Ui.toast(this, "서버에 연결하는 중이에요. 잠시 뒤 다시 눌러 주세요.");
            repo.start();
            return;
        }

        // 쓸 수 없는 말 (고칠 때는 바뀐 칸만 봅니다)
        String placeText = text(place), detailText = text(detail), keptText = lost ? "" : kept;
        String bad = editing == null
                ? Repo.badWordIn(n, placeText, keptText, detailText)
                : Repo.badWordIn(changed(n, editing.name), changed(placeText, editing.place),
                        changed(keptText, editing.storage), changed(detailText, editing.detail));
        if (!bad.isEmpty()) {
            Ui.toast(this, Repo.badWordMsg(bad, true));
            return;
        }

        boolean isNew = editing == null;
        Report r = isNew ? new Report() : editing;
        if (isNew) {
            r.id = repo.newItemId();
            r.kind = kind;
            r.ownerName = repo.nickname();
        }
        r.name = n;
        r.category = categoryValue;
        r.place = text(place);
        r.date = dateValue;
        r.storage = lost ? "" : kept;
        r.detail = text(detail);

        String photoArg = null;
        if (PHOTO_NEW.equals(photoState)) {
            String full = readText(pendingFull(this, pendingName));
            String thumb = readText(pendingThumb(this, pendingName));
            if (full.isEmpty() || thumb.isEmpty()) {
                Ui.toast(this, "사진을 다시 골라 주세요.");
                removePhoto();
                return;
            }
            r.thumb = thumb;
            r.hasPhoto = true;
            photoArg = full;
        } else if (PHOTO_NONE.equals(photoState)) {
            if (r.hasPhoto) photoArg = "";
            r.thumb = "";
            r.hasPhoto = false;
        }

        if (isNew && repo.blockedByBan()) return;
        boolean upload = photoArg != null && !photoArg.isEmpty();
        if (upload) {
            busy = true;
            Ui.toast(this, "사진을 올리는 중이에요.");
        }
        repo.saveItem(r, isNew, photoArg, (ok, err) -> {
            busy = false;
            if (isFinishing() || isDestroyed()) return;
            if (!Boolean.TRUE.equals(ok)) {
                Ui.toast(this, err != null ? err : "저장하지 못했어요. 인터넷 연결을 확인해 주세요.");
                return;
            }
            saved = true;
            if (isNew) {
                startActivity(new Intent(this, DetailActivity.class)
                        .putExtra(DetailActivity.EXTRA_ID, r.id)
                        .putExtra(DetailActivity.EXTRA_JUST_SAVED, true));
            } else {
                Ui.toast(this, "저장했어요.");
            }
            finish();
        });
    }
}
