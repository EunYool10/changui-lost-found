package kr.hs.changui.lostfound;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.app.Dialog;
import android.app.TimePickerDialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.MediaStore;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextView;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;

import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.ListenerRegistration;
import com.google.firebase.firestore.Query;

import java.io.File;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;

/** 물건을 두고 두 사람이 나누는 채팅. 오른쪽 위 메뉴에서 사진 모아보기, 약속 잡기, 신고, 차단, 나가기 */
public class ChatActivity extends Activity implements Repo.Listener {
    static final String EXTRA_CHAT = "chat";
    /** 지금 화면에 열려 있는 대화방. 이 대화의 알림은 띄우지 않습니다. */
    static volatile String openChatId;
    private static final int REQ_CAMERA = 11;
    private static final int REQ_GALLERY = 12;
    private static final int MAX_CHAT_PHOTO_CHARS = 600_000;
    static final String[] REASONS = {"욕설·비하", "거짓 정보·사기", "개인정보를 물어봄", "광고·도배", "성적·불쾌한 사진", "기타"};
    static final String PHOTO_REASON = "성적·불쾌한 사진";

    interface ReasonCallback {
        void picked(String reason);
    }

    private Repo repo;
    private String chatId;
    private String me;
    private Chat chat;
    private ListenerRegistration chatReg;
    private ListenerRegistration messagesReg;
    private final List<Message> messages = new ArrayList<>();
    private final MessageAdapter adapter = new MessageAdapter();
    private ListView list;
    private EditText input;
    private View drawer;
    private View scrim;
    private boolean drawerOpen;
    private long markedLastAt;
    private Object backCallback;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_chat);
        repo = Repo.get(this);
        chatId = getIntent().getStringExtra(EXTRA_CHAT);
        me = repo.uid();
        if (chatId == null || me == null) {
            finish();
            return;
        }
        Ui.appBar(this, "", this::finish);
        Ui.appBarIcon(this, R.drawable.ic_menu, "채팅방 메뉴", this::openDrawer);
        Ui.fitSystemBars(findViewById(R.id.frame), findViewById(R.id.input_area));

        list = findViewById(R.id.messages);
        // 맨 위 안내: 운영자가 대화를 볼 수 있다는 것을 알립니다.
        TextView privacy = (TextView) getLayoutInflater().inflate(R.layout.item_chat_notice, list, false);
        list.addHeaderView(privacy, null, false);
        list.setAdapter(adapter);
        input = findViewById(R.id.input);
        drawer = findViewById(R.id.drawer);
        scrim = findViewById(R.id.drawer_scrim);

        findViewById(R.id.btn_send).setOnClickListener(v -> sendText());
        findViewById(R.id.btn_photo).setOnClickListener(v -> choosePhoto());
        findViewById(R.id.chat_item_bar).setOnClickListener(v -> openItem());
        scrim.setOnClickListener(v -> closeDrawer());
        findViewById(R.id.drawer_item).setOnClickListener(v -> openItem());
        findViewById(R.id.menu_detail).setOnClickListener(v -> openItem());
        findViewById(R.id.drawer_photos_all).setOnClickListener(v -> showGallery());
        findViewById(R.id.menu_meet).setOnClickListener(v -> askMeet());
        findViewById(R.id.menu_resolve).setOnClickListener(v -> toggleResolved());
        findViewById(R.id.menu_report).setOnClickListener(v -> reportUser());
        findViewById(R.id.menu_block).setOnClickListener(v -> toggleBlock());
        findViewById(R.id.menu_leave).setOnClickListener(v -> leave());
        findViewById(R.id.menu_admin_sanction).setOnClickListener(v -> adminSanction(false));
        findViewById(R.id.menu_admin_expel).setOnClickListener(v -> adminSanction(true));

        if (Build.VERSION.SDK_INT >= 33) {
            OnBackInvokedCallback cb = this::back;
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, cb);
            backCallback = cb;
        }
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (repo.expelled()) {
            ExpelledActivity.show(this);
            return;
        }
        repo.addListener(this);
        openChatId = chatId;
        PushService.cancel(this, chatId);
        chatReg = repo.chatRef(chatId).addSnapshotListener((d, e) -> {
            if (d == null || !d.exists()) return;
            chat = Chat.from(d);
            // 대화방이 서버에 있는 것을 확인한 뒤에 메시지를 구독합니다 (권한 확인에 대화방이 필요해요).
            if (messagesReg == null) listenMessages();
            render();
            markRead();
        });
    }

    private void listenMessages() {
        messagesReg = repo.chatRef(chatId).collection("messages")
                .orderBy("at", Query.Direction.ASCENDING)
                .limitToLast(300)
                .addSnapshotListener((snap, e) -> {
                    if (snap == null) {
                        // 구독이 끊기면 다음 대화방 변경 때 다시 엽니다.
                        if (messagesReg != null) messagesReg.remove();
                        messagesReg = null;
                        return;
                    }
                    messages.clear();
                    for (DocumentSnapshot d : snap.getDocuments()) messages.add(Message.from(d));
                    adapter.notifyDataSetChanged();
                    renderPhotos();
                    markRead();
                });
    }

    @Override
    protected void onStop() {
        if (chatId != null && chatId.equals(openChatId)) openChatId = null;
        if (chatReg != null) chatReg.remove();
        if (messagesReg != null) messagesReg.remove();
        chatReg = null;
        messagesReg = null;
        repo.removeListener(this);
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        if (Build.VERSION.SDK_INT >= 33 && backCallback != null) {
            getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback((OnBackInvokedCallback) backCallback);
        }
        super.onDestroy();
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        back();
    }

    private void back() {
        if (drawerOpen) closeDrawer();
        else finish();
    }

    @Override
    public void onRepoChanged() {
        render(); // 물건 상태가 바뀌면 위쪽 막대와 메뉴를 고칩니다.
    }

    private void markRead() {
        if (chat == null || !chat.isUnread(me) || chat.lastAt == markedLastAt) return;
        markedLastAt = chat.lastAt;
        repo.markRead(chat);
    }

    // ---- 화면 ----

    private void render() {
        if (chat == null) return;
        Report item = repo.item(chat.itemId);
        String other = chat.otherName(me);
        Ui.appBar(this, chat.itemName + " · " + other, this::finish);

        String thumb = item != null ? item.thumb : chat.itemThumb;
        String thumbKey = item != null ? item.id + item.updatedAt : "chat" + chat.itemId;
        Ui.showThumb(findViewById(R.id.bar_photo), thumbKey, thumb);
        Ui.showThumb(findViewById(R.id.drawer_item_photo), thumbKey, thumb);
        ((TextView) findViewById(R.id.bar_name)).setText(chat.itemName);
        ((TextView) findViewById(R.id.drawer_item_name)).setText(chat.itemName);
        String kindLabel = Report.LOST.equals(chat.itemKind) ? "분실물" : "습득물";
        String sub = item != null ? kindLabel + " · " + item.statusLabel() : kindLabel;
        sub += " · 나는 " + chat.myRole(me);
        ((TextView) findViewById(R.id.bar_status)).setText(sub);
        ((TextView) findViewById(R.id.drawer_item_sub)).setText(sub);

        // 입력창: 차단되었거나 상대가 나가면 보낼 수 없습니다.
        String closed = null;
        if (!repo.bannedReason().isEmpty()) closed = repo.bannedText();
        else if (me.equals(chat.blockedBy)) closed = "내가 차단한 대화예요. 메뉴에서 차단을 풀 수 있어요.";
        else if (!chat.blockedBy.isEmpty()) closed = "상대가 대화를 차단했어요.";
        else if (chat.otherLeft(me)) closed = "상대가 대화방을 나갔어요.";
        TextView closedView = findViewById(R.id.input_closed);
        findViewById(R.id.input_bar).setVisibility(closed == null ? View.VISIBLE : View.GONE);
        closedView.setVisibility(closed == null ? View.GONE : View.VISIBLE);
        if (closed != null) closedView.setText(closed);

        // 메뉴
        TextView resolve = findViewById(R.id.menu_resolve);
        boolean owner = item != null && item.isMine(me);
        resolve.setVisibility(owner ? View.VISIBLE : View.GONE);
        if (owner) {
            if (item.isResolved()) resolve.setText(item.isLost() ? "다시 찾는 중으로 바꾸기" : "다시 보관 중으로 바꾸기");
            else resolve.setText(item.isLost() ? "물건을 찾았어요" : "주인에게 돌려줬어요");
        }
        TextView block = findViewById(R.id.menu_block);
        boolean blockedByOther = !chat.blockedBy.isEmpty() && !me.equals(chat.blockedBy);
        block.setVisibility(blockedByOther ? View.GONE : View.VISIBLE);
        block.setText(me.equals(chat.blockedBy) ? "차단 풀기" : "차단하기");
        findViewById(R.id.menu_meet).setVisibility(closed == null ? View.VISIBLE : View.GONE);
        findViewById(R.id.menu_admin).setVisibility(repo.isAdmin() ? View.VISIBLE : View.GONE);
    }

    /** 운영자: 대화 상대를 경고·제한하거나 영구 추방합니다. */
    private void adminSanction(boolean expel) {
        if (chat == null || !repo.isAdmin()) return;
        closeDrawer();
        AdminTools.sanction(this, chat.otherUid(me), chat.otherName(me), expel);
    }

    private void openItem() {
        if (chat == null) return;
        closeDrawer();
        startActivity(new Intent(this, DetailActivity.class).putExtra(DetailActivity.EXTRA_ID, chat.itemId));
    }

    // ---- 보내기 ----

    private boolean canSend() {
        if (chat == null) {
            Ui.toast(this, "대화방을 불러오는 중이에요.");
            return false;
        }
        return findViewById(R.id.input_bar).getVisibility() == View.VISIBLE;
    }

    private void sendText() {
        String text = input.getText().toString().trim();
        if (text.isEmpty() || !canSend()) return;
        if (!repo.send(chat, Message.TEXT, text, "")) return;
        input.setText("");
        list.post(() -> list.setSelection(list.getCount() - 1));
        Push.offer(this, "상대가 답장하면 알림으로 알려 드릴 수 있어요.");
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        Push.onResult(this, requestCode, grantResults);
    }

    private void choosePhoto() {
        if (!canSend()) return;
        int gate = repo.photoGate();
        if (gate == 2) {
            // 인증 메일의 링크를 다른 곳에서 눌렀을 수 있어 새로 확인합니다.
            repo.recheckPhotoGate((g, e) -> {
                if (isFinishing() || isDestroyed()) return;
                if (g != null && g == 0) choosePhoto();
                else photoNeedsLogin(g == null ? 1 : g);
            });
            return;
        }
        if (gate != 0) {
            photoNeedsLogin(gate);
            return;
        }
        // 모르는 사람이 갑자기 사진을 보내지 못하게, 상대가 메시지를 보낸 대화에서만
        if (!chat.otherSent(me)) {
            new AlertDialog.Builder(this)
                    .setTitle("상대가 답장하면 사진을 보낼 수 있어요")
                    .setMessage("모르는 사람이 갑자기 사진을 보내는 걸 막기 위해, 상대가 이 대화에서 메시지를 한 번 보낸 뒤부터 사진을 보낼 수 있어요. 먼저 글자로 물어봐 주세요.")
                    .setPositiveButton("확인", null)
                    .show();
            return;
        }
        new AlertDialog.Builder(this)
                .setItems(new String[] {"사진 찍기", "앨범에서 고르기"}, (d, which) -> {
                    if (which == 0) takePhoto();
                    else pickPhoto();
                })
                .show();
    }

    /** 사진은 로그인한 계정만 보낼 수 있다고 알립니다. gate 2: 이메일 인증 필요 */
    private void photoNeedsLogin(int gate) {
        AlertDialog.Builder b = new AlertDialog.Builder(this).setTitle("사진은 로그인하면 보낼 수 있어요");
        if (gate == 2) {
            b.setMessage("이메일 인증을 마치면 사진을 보낼 수 있어요. 메일함에서 '이메일을 인증하세요' 메일의 링크를 눌러 주세요.")
                    .setPositiveButton("확인", null);
        } else {
            b.setMessage("이상한 사진을 막기 위해 채팅 사진은 Google, 카카오 또는 인증을 마친 이메일 계정만 보낼 수 있어요. 글자 메시지는 그대로 보낼 수 있어요.")
                    .setNegativeButton("닫기", null)
                    .setPositiveButton("로그인", (d, w) -> LoginActivity.open(this, LoginActivity.LOGIN));
        }
        b.show();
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
            Ui.toast(this, "카메라 앱을 열 수 없어요.");
        }
    }

    private void pickPhoto() {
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
        if (source == null) return;
        Uri from = source;
        Context app = getApplicationContext();
        Ui.toast(this, "사진을 보내는 중이에요.");
        new Thread(() -> {
            String b64 = "";
            try {
                b64 = Photos.toBase64(Photos.load(app, from, Photos.MAX_SIDE), MAX_CHAT_PHOTO_CHARS);
            } catch (Exception | OutOfMemoryError ignored) {
                // 아래에서 알립니다.
            }
            String result = b64;
            runOnUiThread(() -> {
                if (result.isEmpty()) Ui.toast(app, "사진을 보내지 못했어요.");
                else if (chat != null) repo.send(chat, Message.IMAGE, "", result);
            });
        }).start();
    }

    // ---- 메뉴 서랍 ----

    private void openDrawer() {
        if (drawerOpen) return;
        drawerOpen = true;
        Ui.hideKeyboard(input);
        scrim.setVisibility(View.VISIBLE);
        scrim.setAlpha(0f);
        scrim.animate().alpha(1f).setDuration(180).start();
        drawer.setVisibility(View.VISIBLE);
        drawer.setTranslationX(Ui.dp(this, 300));
        drawer.animate().translationX(0).setDuration(220).start();
        renderPhotos();
    }

    private void closeDrawer() {
        if (!drawerOpen) return;
        drawerOpen = false;
        scrim.animate().alpha(0f).setDuration(160).withEndAction(() -> scrim.setVisibility(View.GONE)).start();
        drawer.animate().translationX(Ui.dp(this, 300)).setDuration(200)
                .withEndAction(() -> drawer.setVisibility(View.GONE)).start();
    }

    private List<Message> photoMessages() {
        List<Message> photos = new ArrayList<>();
        for (Message m : messages) if (Message.IMAGE.equals(m.type) && !m.image.isEmpty() && !m.hidden) photos.add(m);
        return photos;
    }

    private void renderPhotos() {
        List<Message> photos = photoMessages();
        ((TextView) findViewById(R.id.drawer_photos_title)).setText("사진 " + photos.size());
        findViewById(R.id.drawer_photos_all).setVisibility(photos.size() > 6 ? View.VISIBLE : View.GONE);
        LinearLayout grid = findViewById(R.id.drawer_photos);
        grid.removeAllViews();
        if (photos.isEmpty()) {
            TextView none = new TextView(this);
            none.setText("주고받은 사진이 여기에 모여요.");
            none.setTextColor(getColor(R.color.text3));
            none.setTextSize(13);
            none.setPadding(Ui.dp(this, 4), 0, 0, Ui.dp(this, 4));
            grid.addView(none);
            return;
        }
        // 최근 사진 6장
        List<Message> recent = photos.subList(Math.max(0, photos.size() - 6), photos.size());
        fillGrid(grid, recent, Ui.dp(this, 84));
    }

    private void fillGrid(LinearLayout grid, List<Message> photos, int size) {
        int gap = Ui.dp(this, 4);
        LinearLayout row = null;
        for (int i = 0; i < photos.size(); i++) {
            if (i % 3 == 0) {
                row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                rp.bottomMargin = gap;
                grid.addView(row, rp);
            }
            Message m = photos.get(i);
            ImageView v = new ImageView(this);
            v.setBackgroundResource(R.drawable.bg_thumb);
            v.setClipToOutline(true);
            v.setScaleType(ImageView.ScaleType.CENTER_CROP);
            v.setImageBitmap(Photos.decode(m.id, m.image, 320));
            v.setContentDescription("사진 " + (i + 1));
            v.setOnClickListener(x -> openPhoto(m));
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, size, 1f);
            if (i % 3 != 2) p.setMarginEnd(gap);
            row.addView(v, p);
        }
        // 마지막 줄 빈칸 채우기
        if (row != null) {
            for (int i = photos.size() % 3; i != 0 && i < 3; i++) {
                View blank = new View(this);
                LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, size, 1f);
                if (i != 2) p.setMarginEnd(gap);
                row.addView(blank, p);
            }
        }
    }

    private void showGallery() {
        List<Message> photos = photoMessages();
        Dialog d = new Dialog(this, android.R.style.Theme_Material_Light_NoActionBar);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(getColor(R.color.surface));
        View bar = getLayoutInflater().inflate(R.layout.app_bar, root, false);
        ((TextView) bar.findViewById(R.id.app_bar_title)).setText("사진 " + photos.size() + "장");
        View back = bar.findViewById(R.id.app_bar_back);
        back.setVisibility(View.VISIBLE);
        back.setOnClickListener(v -> d.dismiss());
        root.addView(bar);
        ScrollView scroll = new ScrollView(this);
        LinearLayout grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        int pad = Ui.dp(this, 4);
        grid.setPadding(pad, pad, pad, pad);
        scroll.addView(grid);
        root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        int size = (getResources().getDisplayMetrics().widthPixels - pad * 4) / 3;
        List<Message> newestFirst = new ArrayList<>(photos);
        java.util.Collections.reverse(newestFirst);
        fillGrid(grid, newestFirst, size);
        d.setContentView(root);
        d.show();
    }

    private void askMeet() {
        if (!canSend()) return;
        closeDrawer();
        View form = getLayoutInflater().inflate(R.layout.dialog_meet, null);
        EditText place = form.findViewById(R.id.meet_place);
        TextView dateView = form.findViewById(R.id.meet_date);
        TextView timeView = form.findViewById(R.id.meet_time);
        Calendar when = Calendar.getInstance();
        // 기본값: 다음 정각이나 30분
        when.set(Calendar.SECOND, 0);
        when.add(Calendar.MINUTE, 30 - when.get(Calendar.MINUTE) % 30);
        Runnable show = () -> {
            dateView.setText(Dates.full(Dates.iso(when)));
            timeView.setText(Ui.clock(when.getTimeInMillis()));
        };
        show.run();
        dateView.setOnClickListener(v -> {
            DatePickerDialog dp = new DatePickerDialog(this, (view, y, m, dd) -> {
                when.set(y, m, dd);
                show.run();
            }, when.get(Calendar.YEAR), when.get(Calendar.MONTH), when.get(Calendar.DAY_OF_MONTH));
            dp.getDatePicker().setMinDate(System.currentTimeMillis() - 1000);
            dp.show();
        });
        timeView.setOnClickListener(v -> new TimePickerDialog(this, (view, h, min) -> {
            when.set(Calendar.HOUR_OF_DAY, h);
            when.set(Calendar.MINUTE, min);
            show.run();
        }, when.get(Calendar.HOUR_OF_DAY), when.get(Calendar.MINUTE), false).show());
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("약속 잡기")
                .setView(form)
                .setPositiveButton("보내기", null)
                .setNegativeButton("취소", null)
                .create();
        dialog.setOnShowListener(x -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String where = place.getText().toString().trim();
            if (where.isEmpty()) {
                place.setError("만날 장소를 적어 주세요.");
                return;
            }
            String time = Dates.full(Dates.iso(when)) + " " + Ui.clock(when.getTimeInMillis());
            repo.send(chat, Message.MEET, where + "\n" + time, "");
            dialog.dismiss();
        }));
        dialog.show();
    }

    private void toggleResolved() {
        Report item = chat == null ? null : repo.item(chat.itemId);
        if (item == null || !item.isMine(me)) return;
        closeDrawer();
        if (item.isResolved()) {
            repo.setResolved(item, false);
            return;
        }
        String message = item.isLost() ? "물건을 찾았다고 표시할까요?" : "주인에게 물건을 돌려줬다고 표시할까요?";
        new AlertDialog.Builder(this)
                .setMessage(message + " 목록에서 '" + (item.isLost() ? "찾음" : "돌려줌") + "'으로 바뀌어요.")
                .setPositiveButton("표시하기", (d, w) -> {
                    repo.setResolved(item, true);
                    repo.send(chat, Message.NOTICE, item.isLost()
                            ? "주인이 물건을 찾았다고 표시했어요." : "주운 사람이 물건을 돌려줬다고 표시했어요.", "");
                })
                .setNegativeButton("취소", null)
                .show();
    }

    static void askReport(Activity a, ReasonCallback cb) {
        final int[] choice = {-1};
        AlertDialog dialog = new AlertDialog.Builder(a)
                .setTitle("신고하기")
                .setSingleChoiceItems(REASONS, -1, (d, which) -> choice[0] = which)
                .setPositiveButton("신고", (d, w) -> {
                    if (choice[0] >= 0) cb.picked(REASONS[choice[0]]);
                })
                .setNegativeButton("취소", null)
                .create();
        dialog.setOnShowListener(x -> {
            View ok = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
            ok.setEnabled(false);
            dialog.getListView().setOnItemClickListener((p, v, pos, id) -> {
                choice[0] = pos;
                ok.setEnabled(true);
            });
        });
        dialog.show();
    }

    private void reportUser() {
        if (chat == null) return;
        closeDrawer();
        askReport(this, reason -> {
            if (!repo.report(chat.otherUid(me), chat.itemId, chat.id, reason, "")) return;
            if (me.equals(chat.blockedBy) || !chat.blockedBy.isEmpty()) {
                Ui.toast(this, "신고했어요. 운영자가 확인할게요.");
                return;
            }
            new AlertDialog.Builder(this)
                    .setTitle("신고했어요")
                    .setMessage("운영자가 확인할게요. 이 사람과 더 대화하지 않으려면 차단할 수 있어요.")
                    .setPositiveButton("차단하기", (d, w) -> repo.setBlocked(chat, true))
                    .setNegativeButton("닫기", null)
                    .show();
        });
    }

    /** 사진을 크게 보여 줍니다. 상대가 보낸 사진이면 아래에 '이 사진 신고하기' 버튼이 붙어요. */
    private void openPhoto(Message m) {
        boolean theirs = !me.equals(m.sender) && !m.hidden && !m.pending;
        Ui.showPhoto(this, Photos.decode(m.id, m.image, 2048), theirs ? "이 사진 신고하기" : null, theirs ? () -> reportPhoto(m) : null);
    }

    /** 받은 사진을 신고하면 두 사람 화면에서 바로 가려지고 운영자가 확인해요. */
    private void reportPhoto(Message m) {
        if (chat == null || isFinishing()) return;
        new AlertDialog.Builder(this)
                .setTitle("이 사진을 신고할까요?")
                .setMessage("신고하면 이 사진이 바로 가려져서 나와 상대 모두 볼 수 없게 되고, 운영자가 확인해요. 사진이 가려진 것은 상대 화면에도 보여요.")
                .setNegativeButton("취소", null)
                .setPositiveButton("신고하고 가리기", (d, w) -> {
                    if (!repo.report(chat.otherUid(me), chat.itemId, chat.id, PHOTO_REASON, "사진 신고: " + m.id, m.id)) return;
                    if (!chat.blockedBy.isEmpty()) {
                        Ui.toast(this, "신고했어요. 사진을 가렸어요.");
                        return;
                    }
                    new AlertDialog.Builder(this)
                            .setTitle("사진을 가렸어요")
                            .setMessage("운영자가 확인할게요. 이 사람과 더 대화하지 않으려면 차단할 수 있어요.")
                            .setPositiveButton("차단하기", (d2, w2) -> repo.setBlocked(chat, true))
                            .setNegativeButton("닫기", null)
                            .show();
                })
                .show();
    }

    private void toggleBlock() {
        if (chat == null) return;
        closeDrawer();
        if (me.equals(chat.blockedBy)) {
            repo.setBlocked(chat, false);
            Ui.toast(this, "차단을 풀었어요.");
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("차단할까요?")
                .setMessage("차단하면 이 대화에서 서로 메시지를 보낼 수 없어요. 메뉴에서 언제든 풀 수 있어요.")
                .setPositiveButton("차단", (d, w) -> repo.setBlocked(chat, true))
                .setNegativeButton("취소", null)
                .show();
    }

    private void leave() {
        if (chat == null) return;
        closeDrawer();
        new AlertDialog.Builder(this)
                .setTitle("채팅방을 나갈까요?")
                .setMessage("대화 목록에서 사라지고, 상대도 더 이상 메시지를 보낼 수 없어요.")
                .setPositiveButton("나가기", (d, w) -> {
                    repo.leave(chat);
                    finish();
                })
                .setNegativeButton("취소", null)
                .show();
    }

    // ---- 메시지 목록 ----

    private final class MessageAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return messages.size();
        }

        @Override
        public Message getItem(int position) {
            return messages.get(position);
        }

        @Override
        public long getItemId(int position) {
            return messages.get(position).id.hashCode();
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            View v = convertView != null ? convertView
                    : getLayoutInflater().inflate(R.layout.item_msg, parent, false);
            bind(v, position);
            return v;
        }

        private void bind(View v, int i) {
            Message m = messages.get(i);
            Message prev = i > 0 ? messages.get(i - 1) : null;
            Message next = i + 1 < messages.size() ? messages.get(i + 1) : null;
            boolean newDay = prev == null || !Dates.iso(cal(prev.at)).equals(Dates.iso(cal(m.at)));

            TextView date = v.findViewById(R.id.msg_date);
            date.setVisibility(newDay ? View.VISIBLE : View.GONE);
            if (newDay) date.setText(Dates.full(Dates.iso(cal(m.at))));

            TextView notice = v.findViewById(R.id.msg_notice);
            View line = v.findViewById(R.id.msg_line);
            TextView name = v.findViewById(R.id.msg_name);
            if (Message.NOTICE.equals(m.type)) {
                notice.setVisibility(View.VISIBLE);
                notice.setText(m.text);
                line.setVisibility(View.GONE);
                name.setVisibility(View.GONE);
                return;
            }
            notice.setVisibility(View.GONE);
            line.setVisibility(View.VISIBLE);

            boolean mine = me.equals(m.sender);
            boolean firstOfGroup = newDay || prev == null || !prev.sender.equals(m.sender)
                    || Message.NOTICE.equals(prev.type);
            boolean lastOfGroup = next == null || !next.sender.equals(m.sender) || Message.NOTICE.equals(next.type)
                    || next.at / 60000 != m.at / 60000;

            name.setVisibility(!mine && firstOfGroup ? View.VISIBLE : View.GONE);
            if (chat != null) name.setText(chat.otherName(me));
            ((LinearLayout) line).setGravity((mine ? Gravity.END : Gravity.START) | Gravity.BOTTOM);

            String time = m.pending ? "보내는 중" : Ui.clock(m.at);
            TextView before = v.findViewById(R.id.msg_time_before);
            TextView after = v.findViewById(R.id.msg_time_after);
            before.setVisibility(mine && lastOfGroup ? View.VISIBLE : View.GONE);
            after.setVisibility(!mine && lastOfGroup ? View.VISIBLE : View.GONE);
            before.setText(time);
            after.setText(time);

            LinearLayout bubble = v.findViewById(R.id.msg_bubble);
            TextView label = v.findViewById(R.id.msg_meet_label);
            TextView text = v.findViewById(R.id.msg_text);
            ImageView image = v.findViewById(R.id.msg_image);
            int textColor = getColor(mine ? R.color.bubble_me_text : R.color.text);
            text.setTextColor(textColor);
            label.setTextColor(textColor);
            text.setMaxWidth((int) (getResources().getDisplayMetrics().widthPixels * 0.68f));

            TextView maskedNote = v.findViewById(R.id.msg_masked);
            // 받은 사람이 신고해서 가린 사진은 두 사람 모두에게 글자로만 보여요.
            boolean hiddenPhoto = Message.IMAGE.equals(m.type) && m.hidden && !m.masked;
            maskedNote.setVisibility(m.masked || hiddenPhoto ? View.VISIBLE : View.GONE);
            maskedNote.setText(hiddenPhoto ? "운영자가 확인하고 있어요" : "운영자가 가렸어요");
            maskedNote.setGravity(mine ? Gravity.END : Gravity.START);

            if (Message.IMAGE.equals(m.type) && !m.masked && !m.hidden) {
                bubble.setBackground(null);
                label.setVisibility(View.GONE);
                text.setVisibility(View.GONE);
                image.setVisibility(View.VISIBLE);
                image.setBackgroundResource(R.drawable.bg_thumb);
                image.setClipToOutline(true);
                Bitmap b = Photos.decode(m.id, m.image, 640);
                image.setImageBitmap(b);
                int w = Ui.dp(ChatActivity.this, 220);
                int h = b == null ? w : Math.max(Ui.dp(ChatActivity.this, 120),
                        Math.min(Ui.dp(ChatActivity.this, 300), w * b.getHeight() / Math.max(1, b.getWidth())));
                ViewGroup.LayoutParams p = image.getLayoutParams();
                p.width = w;
                p.height = h;
                image.setLayoutParams(p);
                image.setOnClickListener(x -> openPhoto(m));
            } else {
                bubble.setBackgroundResource(mine ? R.drawable.bg_bubble_me : R.drawable.bg_bubble_other);
                image.setVisibility(View.GONE);
                image.setOnClickListener(null);
                text.setVisibility(View.VISIBLE);
                boolean meet = Message.MEET.equals(m.type);
                label.setVisibility(meet ? View.VISIBLE : View.GONE);
                text.setText(hiddenPhoto ? "신고되어 가려진 사진이에요" : meet ? "장소  " + m.text.replace("\n", "\n시간  ") : m.text);
                if (hiddenPhoto) {
                    bubble.setBackgroundResource(R.drawable.bg_bubble_other);
                    text.setTextColor(getColor(R.color.text2));
                }
                text.setPadding(text.getPaddingLeft(), Ui.dp(ChatActivity.this, meet ? 4 : 9),
                        text.getPaddingRight(), text.getPaddingBottom());
            }
        }

        private Calendar cal(long millis) {
            Calendar c = Calendar.getInstance();
            c.setTimeInMillis(millis);
            return c;
        }
    }
}
