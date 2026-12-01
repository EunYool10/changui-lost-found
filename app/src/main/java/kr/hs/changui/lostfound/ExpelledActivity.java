package kr.hs.changui.lostfound;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** 영구 추방된 계정: 다른 화면을 모두 닫고 '영구 추방되었습니다.'만 보여 줍니다. 운영자가 풀면 처음 화면으로 돌아가요. */
public class ExpelledActivity extends Activity implements Repo.Listener {
    static final String CONTACT = "eunyool100208@gmail.com";

    private Repo repo;
    private TextView reason;

    /** 지금 열린 화면을 모두 닫고 이 화면을 엽니다. */
    static void show(Context c) {
        Intent i = new Intent(c, ExpelledActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        try {
            c.startActivity(i);
        } catch (RuntimeException ignored) {
            // 앱이 뒤에 있을 때는 열리지 않을 수 있어요. 다시 앞으로 오면 첫 화면이 이 화면을 엽니다.
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        repo = Repo.get(this);
        int pad = Ui.dp(this, 28);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setPadding(pad, pad, pad, pad);

        TextView title = text(24, R.color.text);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setText("영구 추방되었습니다.");
        if (android.os.Build.VERSION.SDK_INT >= 28) title.setAccessibilityHeading(true);
        box.addView(title);

        TextView body = text(15, R.color.text2);
        body.setText("운영 정책을 어겨 이 계정은 창의경영고 분실물 센터를 더 이상 쓸 수 없어요.");
        body.setPadding(0, Ui.dp(this, 14), 0, 0);
        box.addView(body);

        reason = text(15, R.color.text);
        reason.setTypeface(Typeface.DEFAULT_BOLD);
        reason.setPadding(0, Ui.dp(this, 8), 0, 0);
        box.addView(reason);

        TextView contact = text(13, R.color.text3);
        contact.setText("잘못된 조치라고 생각하면 " + CONTACT + "로 알려 주세요.");
        contact.setPadding(0, Ui.dp(this, 22), 0, 0);
        box.addView(contact);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(getColor(R.color.surface));
        scroll.addView(box, new ScrollView.LayoutParams(ScrollView.LayoutParams.MATCH_PARENT, ScrollView.LayoutParams.MATCH_PARENT));
        setContentView(scroll);
    }

    private TextView text(int sp, int color) {
        TextView t = new TextView(this);
        t.setTextSize(sp);
        t.setTextColor(getColor(color));
        t.setGravity(Gravity.CENTER);
        t.setLineSpacing(Ui.dp(this, 3), 1f);
        return t;
    }

    @Override
    protected void onStart() {
        super.onStart();
        repo.addListener(this);
        repo.start();
        render();
    }

    @Override
    protected void onStop() {
        repo.removeListener(this);
        super.onStop();
    }

    @Override
    public void onRepoChanged() {
        render();
    }

    private void render() {
        // 서버에서 제한 정보를 받은 뒤, 추방이 풀렸으면 처음 화면으로 돌아갑니다.
        if (repo.banKnown() && !repo.expelled()) {
            startActivity(new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
            finish();
            return;
        }
        String r = repo.bannedReasonText();
        reason.setText(r.isEmpty() ? "" : "사유: " + r);
    }
}
