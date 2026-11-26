package kr.hs.changui.lostfound;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Bundle;
import android.text.SpannableStringBuilder;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.google.firebase.Timestamp;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.ListenerRegistration;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;

/** 문의하기: 운영자에게 문의를 보내고, 내 문의와 답변을 봅니다. */
public class InquiryActivity extends Activity {
    private Repo repo;
    private TextView kindView;
    private EditText text;
    private LinearLayout list;
    private String kind = Repo.INQUIRY_KINDS[0];
    private ListenerRegistration reg;

    private static final class Inquiry {
        String kind = "";
        String text = "";
        String status = "open";
        String answer = "";
        long at;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_inquiry);
        repo = Repo.get(this);
        Ui.appBar(this, "문의하기", this::leave);
        Ui.fitSystemBars(findViewById(R.id.root), findViewById(R.id.scroll));
        kindView = findViewById(R.id.inq_kind);
        text = findViewById(R.id.inq_text);
        list = findViewById(R.id.inq_list);
        if (savedInstanceState != null) kind = savedInstanceState.getString("kind", kind);
        kindView.setText(kind);
        kindView.setOnClickListener(v -> pickKind());
        findViewById(R.id.inq_send).setOnClickListener(v -> send());
        Ui.addEmptyRow(list, "불러오는 중…");
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString("kind", kind);
    }

    @Override
    protected void onStart() {
        super.onStart();
        repo.start();
        if (repo.uid() == null) {
            list.removeAllViews();
            Ui.addEmptyRow(list, "서버에 연결하는 중이에요. 잠시 뒤 다시 열어 주세요.");
            return;
        }
        reg = repo.myInquiries().addSnapshotListener((snap, e) -> {
            if (snap == null) {
                list.removeAllViews();
                Ui.addEmptyRow(list, "불러오지 못했어요.");
                return;
            }
            List<Inquiry> items = new ArrayList<>();
            for (DocumentSnapshot d : snap.getDocuments()) {
                Inquiry q = new Inquiry();
                q.kind = str(d, "kind");
                q.text = str(d, "text");
                q.status = str(d, "status");
                q.answer = str(d, "answer");
                Timestamp at = d.getTimestamp("at", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE);
                q.at = at == null ? 0 : at.toDate().getTime();
                items.add(q);
            }
            java.util.Collections.sort(items, (a, b) -> Long.compare(b.at, a.at));
            render(items);
        });
    }

    @Override
    protected void onStop() {
        if (reg != null) reg.remove();
        reg = null;
        super.onStop();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        Push.onResult(this, requestCode, grantResults);
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        leave();
    }

    /** 적던 내용이 있으면 버릴지 묻습니다. */
    private void leave() {
        if (text.getText().toString().trim().isEmpty()) {
            finish();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("문의를 보내지 않고 나갈까요?")
                .setMessage("적은 내용은 저장되지 않아요.")
                .setPositiveButton("나가기", (d, w) -> finish())
                .setNegativeButton("계속 쓰기", null)
                .show();
    }

    private void pickKind() {
        int selected = Arrays.asList(Repo.INQUIRY_KINDS).indexOf(kind);
        new AlertDialog.Builder(this)
                .setTitle("종류")
                .setSingleChoiceItems(Repo.INQUIRY_KINDS, selected, (d, which) -> {
                    kind = Repo.INQUIRY_KINDS[which];
                    kindView.setText(kind);
                    d.dismiss();
                })
                .setNegativeButton("취소", null)
                .show();
    }

    private void send() {
        String body = text.getText().toString().trim();
        if (body.isEmpty()) {
            Ui.toast(this, "내용을 적어 주세요.");
            return;
        }
        if (!repo.sendInquiry(kind, body)) return;
        text.setText("");
        Ui.hideKeyboard(text);
        Ui.toast(this, "문의를 보냈어요. 답변이 오면 이 화면에서 볼 수 있어요.");
        Push.offer(this, "답변이 오면 알림으로 알려 드릴 수 있어요.");
    }

    private void render(List<Inquiry> items) {
        list.removeAllViews();
        if (items.isEmpty()) {
            Ui.addEmptyRow(list, "아직 보낸 문의가 없어요.");
            return;
        }
        int pad = Ui.dp(this, 16);
        for (int i = 0; i < items.size(); i++) {
            if (i > 0) Ui.addDivider(list);
            Inquiry q = items.get(i);
            TextView row = new TextView(this);
            row.setPadding(pad, Ui.dp(this, 14), pad, Ui.dp(this, 14));
            row.setTextSize(14);
            row.setTextColor(getColor(R.color.text));
            row.setLineSpacing(Ui.dp(this, 3), 1f);
            SpannableStringBuilder b = new SpannableStringBuilder();
            int s = b.length();
            b.append(q.kind).append(" · ").append(stamp(q.at));
            b.setSpan(new ForegroundColorSpan(getColor(R.color.text3)), s, b.length(), 0);
            b.append('\n').append(q.text);
            if (!q.answer.isEmpty()) {
                b.append("\n\n");
                s = b.length();
                b.append("답변");
                b.setSpan(new StyleSpan(android.graphics.Typeface.BOLD), s, b.length(), 0);
                b.setSpan(new ForegroundColorSpan(getColor(R.color.accent)), s, b.length(), 0);
                b.append('\n').append(q.answer);
            } else {
                b.append('\n');
                s = b.length();
                b.append("done".equals(q.status) ? "처리를 마쳤어요." : "답변을 기다리고 있어요.");
                b.setSpan(new ForegroundColorSpan(getColor(R.color.text3)), s, b.length(), 0);
            }
            row.setText(b);
            row.setTextIsSelectable(true);
            list.addView(row, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
    }

    private static String stamp(long ms) {
        if (ms <= 0) return "";
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(ms);
        return Dates.brief(ms) + String.format(Locale.ROOT, " %02d:%02d", c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE));
    }

    private static String str(DocumentSnapshot d, String key) {
        Object v = d.get(key);
        return v instanceof String ? (String) v : "";
    }
}
