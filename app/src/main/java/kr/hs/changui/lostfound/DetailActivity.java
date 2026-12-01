package kr.hs.changui.lostfound;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;

/** 물건 한 건. 내 글이면 상태·수정·삭제·받은 대화, 남의 글이면 채팅하기·신고 */
public class DetailActivity extends Activity implements Repo.Listener {
    static final String EXTRA_ID = "id";
    static final String EXTRA_JUST_SAVED = "just_saved";

    private Repo repo;
    private String id;
    private Report report;
    private String photo;
    private String photoFor = "";
    private boolean opening;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_detail);
        repo = Repo.get(this);
        id = getIntent().getStringExtra(EXTRA_ID);
        if (id == null) {
            finish();
            return;
        }
        Ui.appBar(this, "", this::finish);
        Ui.fitSystemBars(findViewById(R.id.root), findViewById(R.id.scroll));

        findViewById(R.id.btn_primary).setOnClickListener(v -> primary());
        findViewById(R.id.btn_share).setOnClickListener(v -> {
            if (report != null) Ui.share(this, report, photo);
        });
        findViewById(R.id.btn_bottom).setOnClickListener(v -> bottomAction());
        // 운영자 메뉴 (관리자 계정에만 보여요)
        findViewById(R.id.admin_sanction).setOnClickListener(v -> {
            if (report != null) AdminTools.sanction(this, report.ownerUid, report.ownerName, false);
        });
        findViewById(R.id.admin_expel).setOnClickListener(v -> {
            if (report != null) AdminTools.sanction(this, report.ownerUid, report.ownerName, true);
        });
        findViewById(R.id.admin_delete).setOnClickListener(v -> {
            if (report != null) AdminTools.deleteItem(this, report, this::finish);
        });
        findViewById(R.id.detail_photo).setOnClickListener(v ->
                Ui.showPhoto(this, Photos.decode("full" + id, photo, 2048)));

        if (savedInstanceState == null && getIntent().getBooleanExtra(EXTRA_JUST_SAVED, false)) {
            Ui.toast(this, "올렸어요. 이제 다른 학생도 볼 수 있어요.");
            Push.offer(this, "내 글과 비슷한 물건이 올라오거나 누가 채팅을 보내면 알림으로 알려 드릴 수 있어요.");
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        Push.onResult(this, requestCode, grantResults);
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (repo.expelled()) {
            ExpelledActivity.show(this);
            return;
        }
        repo.addListener(this);
        repo.start();
        load();
    }

    @Override
    protected void onStop() {
        repo.removeListener(this);
        super.onStop();
    }

    @Override
    public void onRepoChanged() {
        load();
    }

    private void load() {
        Report r = repo.item(id);
        if (r != null) {
            show(r);
        } else if (report == null) {
            // 최근 150건 밖의 글이거나 아직 목록을 받기 전입니다.
            repo.loadItem(id, (value, error) -> {
                if (isFinishing()) return;
                if (value != null) show(value);
                else if (error == null) {
                    Ui.toast(this, "삭제된 글이에요.");
                    finish();
                }
            });
        } else if (repo.itemsLoaded() && repo.item(id) == null && report.isMine(repo.uid())) {
            finish(); // 방금 삭제함
        }
    }

    private void show(Report r) {
        report = r;
        String me = repo.uid();
        boolean mine = r.isMine(me);

        Ui.appBar(this, r.kindLabel(), this::finish);
        Ui.appBarAction(this, getString(R.string.edit), mine ? () -> startActivity(
                new Intent(this, FormActivity.class).putExtra(FormActivity.EXTRA_ID, id)) : null);

        ((TextView) findViewById(R.id.detail_kind)).setText(
                r.kindLabel() + " · " + Dates.brief(r.createdAt) + " 올림 · " + r.ownerName);
        ((TextView) findViewById(R.id.detail_name)).setText(r.name);
        TextView status = findViewById(R.id.detail_status);
        String statusText = r.statusLabel();
        if (r.isResolved() && r.resolvedAt > 0) statusText += " · " + Dates.brief(r.resolvedAt);
        status.setText(statusText);
        status.setTextColor(getColor(r.isResolved() ? R.color.text3 : R.color.accent));

        Button primary = findViewById(R.id.btn_primary);
        TextView note = findViewById(R.id.detail_note);
        if (mine) {
            if (r.isResolved()) primary.setText(r.isLost() ? "다시 찾는 중으로" : "다시 보관 중으로");
            else primary.setText(r.isLost() ? "찾았어요" : "주인에게 돌려줬어요");
            note.setText("내가 올린 글이에요. 채팅이 오면 아래 '이 물건으로 온 대화'와 채팅 탭에 보여요.");
        } else {
            primary.setText(r.isLost() ? "제가 주웠어요 · 채팅" : "제 물건이에요 · 채팅");
            note.setText(r.isLost()
                    ? "이 물건을 주웠다면 채팅으로 주인에게 알려 주세요. 로그인하지 않아도 돼요."
                    : "내 물건이라면 채팅으로 주운 사람과 돌려받을 장소와 시간을 정해 보세요. 로그인하지 않아도 돼요.");
        }

        LinearLayout table = findViewById(R.id.detail_table);
        table.removeAllViews();
        LayoutInflater inflater = getLayoutInflater();
        addField(inflater, table, "종류", r.category);
        addField(inflater, table, r.placeTitle(), r.place);
        addField(inflater, table, r.dateTitle(), r.dateText());
        if (!r.isLost()) addField(inflater, table, "맡긴 곳", r.storage);
        addField(inflater, table, "특징", r.detail);
        addField(inflater, table, "올린 사람", r.ownerName);

        renderChats(inflater, mine);
        renderMatches(inflater);
        loadPhoto(r);

        TextView bottom = findViewById(R.id.btn_bottom);
        bottom.setText(mine ? "삭제하기" : "이 글 신고하기");
        boolean admin = repo.isAdmin() && !mine;
        findViewById(R.id.admin_header).setVisibility(admin ? View.VISIBLE : View.GONE);
        findViewById(R.id.admin_box).setVisibility(admin ? View.VISIBLE : View.GONE);
    }

    private void addField(LayoutInflater inflater, LinearLayout table, String label, String value) {
        if (table.getChildCount() > 0) Ui.addDivider(table);
        View row = inflater.inflate(R.layout.item_field, table, false);
        ((TextView) row.findViewById(R.id.field_label)).setText(label);
        TextView v = row.findViewById(R.id.field_value);
        if (value == null || value.isEmpty()) {
            v.setText("적지 않음");
            v.setTextColor(getColor(R.color.text3));
        } else {
            v.setText(value);
            v.setTextColor(getColor(R.color.text));
        }
        table.addView(row);
    }

    private void loadPhoto(Report r) {
        ImageView view = findViewById(R.id.detail_photo);
        if (!r.hasPhoto) {
            view.setVisibility(View.GONE);
            photo = null;
            return;
        }
        view.setVisibility(View.VISIBLE);
        String key = r.id + r.updatedAt;
        if (key.equals(photoFor)) return;
        photoFor = key;
        Bitmap thumb = Photos.decode(key, r.thumb, Photos.THUMB_SIDE);
        if (thumb != null) view.setImageBitmap(thumb);
        repo.loadPhoto(r.id, (value, error) -> {
            if (isFinishing() || value == null || value.isEmpty()) return;
            photo = value;
            Bitmap full = Photos.decode("full" + id + r.updatedAt, value, 1280);
            if (full != null) view.setImageBitmap(full);
        });
    }

    private void renderChats(LayoutInflater inflater, boolean mine) {
        View header = findViewById(R.id.chats_header);
        LinearLayout list = findViewById(R.id.chats_list);
        list.removeAllViews();
        header.setVisibility(mine ? View.VISIBLE : View.GONE);
        list.setVisibility(mine ? View.VISIBLE : View.GONE);
        if (!mine) return;
        List<Chat> chats = repo.chatsFor(id);
        if (chats.isEmpty()) {
            Ui.addEmptyRow(list, "아직 온 대화가 없어요.");
            return;
        }
        for (int i = 0; i < chats.size(); i++) {
            if (i > 0) Ui.addDivider(list);
            Chat c = chats.get(i);
            View row = inflater.inflate(R.layout.item_chat, list, false);
            Ui.bindChatRow(row, c, repo.uid());
            row.setOnClickListener(v -> openChat(c.id));
            list.addView(row);
        }
    }

    private void renderMatches(LayoutInflater inflater) {
        TextView header = findViewById(R.id.matches_header);
        LinearLayout list = findViewById(R.id.matches_list);
        list.removeAllViews();
        if (report.isResolved()) {
            header.setVisibility(View.GONE);
            list.setVisibility(View.GONE);
            return;
        }
        header.setVisibility(View.VISIBLE);
        list.setVisibility(View.VISIBLE);
        String other = report.isLost() ? "습득물" : "분실물";
        header.setText("비슷한 " + other);
        List<Report> matches = repo.matches(report);
        if (matches.isEmpty()) {
            Ui.addEmptyRow(list, "아직 비슷한 " + other + "이 없어요. 종류와 이름이 비슷한 물건이 올라오면 여기에 보여요.");
            return;
        }
        for (int i = 0; i < matches.size(); i++) {
            if (i > 0) Ui.addDivider(list);
            Report m = matches.get(i);
            View row = Ui.reportRow(inflater, list, m);
            row.setOnClickListener(v -> startActivity(
                    new Intent(this, DetailActivity.class).putExtra(EXTRA_ID, m.id)));
            list.addView(row);
        }
    }

    private void primary() {
        if (report == null) return;
        if (report.isMine(repo.uid())) {
            boolean resolve = !report.isResolved();
            repo.setResolved(report, resolve);
            Ui.toast(this, resolve ? "해결로 바꿨어요." : "다시 진행 중으로 바꿨어요.");
            return;
        }
        if (opening) return;
        String existing = Chat.idFor(report.id, repo.uid());
        for (Chat c : repo.chats()) {
            if (c.id.equals(existing)) {
                openChat(existing);
                return;
            }
        }
        if (repo.blockedByBan()) return;
        opening = true;
        repo.openChat(report, (chatId, error) -> {
            opening = false;
            if (isFinishing()) return;
            if (chatId == null) Ui.toast(this, error);
            else openChat(chatId);
        });
    }

    private void openChat(String chatId) {
        startActivity(new Intent(this, ChatActivity.class).putExtra(ChatActivity.EXTRA_CHAT, chatId));
    }

    private void bottomAction() {
        if (report == null) return;
        if (report.isMine(repo.uid())) {
            new AlertDialog.Builder(this)
                    .setTitle("삭제할까요?")
                    .setMessage("'" + report.name + "' 글과 사진을 지웁니다. 이 물건으로 나눈 대화는 남아요.")
                    .setPositiveButton("삭제", (d, w) -> {
                        repo.deleteItem(report);
                        Ui.toast(this, "삭제했어요.");
                        finish();
                    })
                    .setNegativeButton("취소", null)
                    .show();
        } else {
            ChatActivity.askReport(this, reason -> {
                if (repo.report(report.ownerUid, report.id, "", reason, "")) {
                    Ui.toast(this, "신고했어요. 운영자가 확인할게요.");
                }
            });
        }
    }
}
