package kr.hs.changui.lostfound;

import android.app.Activity;
import android.app.AlertDialog;
import android.text.InputFilter;
import android.text.SpannableStringBuilder;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.TextView;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 운영자 메뉴: 관리자 페이지가 아닌 글·채팅 화면에서도 경고·제한·영구 추방과 글 삭제를 해요. (웹과 같은 단계) */
final class AdminTools {
    private AdminTools() {
    }

    static final String[] LEVELS = {"warn", "1d", "7d", "perm"};
    private static final String[] LABELS = {"경고", "1일 제한", "7일 제한", "영구 추방"};
    private static final String[] DESCS = {
            "제한 없이 경고만 보내요. 본인 앱에 사유가 떠요.",
            "24시간 동안 글쓰기와 채팅을 막아요.",
            "7일 동안 글쓰기와 채팅을 막아요.",
            "앱을 더는 쓸 수 없게 막아요. 화면에 '영구 추방되었습니다.'만 보여요."};
    private static final Map<String, String> KIND_LABEL = new LinkedHashMap<>();

    static {
        KIND_LABEL.put("warn", "경고");
        KIND_LABEL.put("1d", "1일 제한");
        KIND_LABEL.put("7d", "7일 제한");
        KIND_LABEL.put("perm", "영구 추방");
        KIND_LABEL.put("auto", "자동 24시간 제한");
    }

    /** 지난 조치를 '경고 1번 · 1일 제한 1번'처럼 줄여 씁니다. */
    static String history(List<Map<String, Object>> log) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (Map<String, Object> m : log) {
            Object k = m.get("kind");
            if (!(k instanceof String) || "lift".equals(k)) continue;
            counts.put((String) k, counts.containsKey(k) ? counts.get(k) + 1 : 1);
        }
        if (counts.isEmpty()) return "없음";
        StringBuilder s = new StringBuilder();
        for (Map.Entry<String, Integer> e : counts.entrySet()) {
            if (s.length() > 0) s.append(" · ");
            String label = KIND_LABEL.get(e.getKey());
            s.append(label == null ? e.getKey() : label).append(' ').append(e.getValue()).append("번");
        }
        return s.toString();
    }

    /** 경고·제한 창. expel이면 영구 추방을 골라 둔 채로 엽니다. */
    static void sanction(Activity a, String targetUid, String name, boolean expel) {
        Repo repo = Repo.get(a);
        if (targetUid == null || targetUid.isEmpty()) return;
        if (targetUid.equals(repo.uid())) {
            Ui.toast(a, "내 계정은 제한할 수 없어요.");
            return;
        }
        repo.loadSanctions(targetUid, (log, err) -> {
            if (a.isFinishing()) return;
            if (log == null) {
                Ui.toast(a, err);
                return;
            }
            int done = 0;
            for (Map<String, Object> m : log) {
                Object k = m.get("kind");
                if ("warn".equals(k) || "1d".equals(k) || "7d".equals(k) || "perm".equals(k)) done++;
            }
            int suggest = expel ? 3 : Math.min(done, 3);
            int pad = Ui.dp(a, 20);
            LinearLayout box = new LinearLayout(a);
            box.setOrientation(LinearLayout.VERTICAL);
            box.setPadding(pad, Ui.dp(a, 8), pad, 0);
            TextView hist = new TextView(a);
            hist.setText(name + " · 지난 조치: " + history(log));
            hist.setTextColor(a.getColor(R.color.text2));
            hist.setTextSize(14);
            box.addView(hist);
            RadioGroup group = new RadioGroup(a);
            group.setPadding(0, Ui.dp(a, 8), 0, Ui.dp(a, 8));
            for (int i = 0; i < LEVELS.length; i++) {
                RadioButton b = new RadioButton(a);
                b.setId(1000 + i);
                SpannableStringBuilder sb = new SpannableStringBuilder(LABELS[i] + (!expel && i == suggest ? " (다음 단계)" : ""));
                sb.append('\n');
                int start = sb.length();
                sb.append(DESCS[i]);
                sb.setSpan(new RelativeSizeSpan(0.85f), start, sb.length(), 0);
                sb.setSpan(new ForegroundColorSpan(a.getColor(R.color.text2)), start, sb.length(), 0);
                b.setText(sb);
                b.setPadding(Ui.dp(a, 6), Ui.dp(a, 8), 0, Ui.dp(a, 8));
                group.addView(b);
            }
            group.check(1000 + suggest);
            box.addView(group);
            EditText reason = new EditText(a);
            reason.setHint("사유 (본인에게 보여요)");
            reason.setFilters(new InputFilter[] {new InputFilter.LengthFilter(100)});
            reason.setSingleLine(true);
            box.addView(reason);
            AlertDialog dialog = new AlertDialog.Builder(a)
                    .setTitle(expel ? "영구 추방할까요?" : "경고하거나 이용을 제한할까요?")
                    .setView(box)
                    .setPositiveButton("보내기", null)
                    .setNegativeButton("취소", null)
                    .create();
            dialog.setOnShowListener(x -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                int picked = group.getCheckedRadioButtonId() - 1000;
                String why = reason.getText().toString().trim();
                if (picked < 0 || picked >= LEVELS.length) {
                    Ui.toast(a, "단계를 골라 주세요.");
                    return;
                }
                if (why.isEmpty()) {
                    reason.setError("사유를 적어 주세요.");
                    return;
                }
                dialog.dismiss();
                String level = LEVELS[picked];
                if (!"perm".equals(level)) {
                    apply(a, repo, targetUid, level, why, log, name);
                    return;
                }
                new AlertDialog.Builder(a)
                        .setTitle("정말 영구 추방할까요?")
                        .setMessage(name + " 계정은 앱 화면을 더는 볼 수 없고 '영구 추방되었습니다.'와 추방 번호만 보게 돼요. 웹 관리자 페이지의 '추방 명단'에서 풀 수 있어요.")
                        .setPositiveButton("영구 추방", (d, w) -> apply(a, repo, targetUid, level, why, log, name))
                        .setNegativeButton("취소", null)
                        .show();
            }));
            dialog.show();
        });
    }

    private static void apply(Activity a, Repo repo, String uid, String level, String reason, List<Map<String, Object>> log, String nick) {
        repo.applySanction(uid, level, reason, log, nick, (caseId, err) -> {
            if (caseId == null) {
                Ui.toast(a, err);
            } else if (!caseId.isEmpty()) {
                if (a.isFinishing()) return;
                new AlertDialog.Builder(a)
                        .setTitle("영구 추방했어요")
                        .setMessage("추방 번호는 " + caseId + "예요. 이의신청이 오면 웹 관리자 페이지의 '추방 명단'에서 이 번호로 찾을 수 있어요.")
                        .setPositiveButton("확인", null)
                        .show();
            } else {
                Ui.toast(a, "warn".equals(level) ? "경고를 보냈어요." : "이용을 제한했어요.");
            }
        });
    }

    /** 관리자가 글을 지웁니다. 내용과 사진은 운영자 보관함에 남아요. */
    static void deleteItem(Activity a, Report r, Runnable done) {
        new AlertDialog.Builder(a)
                .setTitle("이 글을 지울까요?")
                .setMessage("'" + r.name + "' 글과 사진이 목록에서 사라져요. 내용과 사진은 운영자 보관함에 남아요.")
                .setPositiveButton("삭제", (d, w) -> Repo.get(a).adminDeleteItem(r, (ok, err) -> {
                    Ui.toast(a, Boolean.TRUE.equals(ok) ? "글을 지웠어요. 내용과 사진은 보관함에 남아 있어요." : err);
                    if (Boolean.TRUE.equals(ok) && done != null) done.run();
                }))
                .setNegativeButton("취소", null)
                .show();
    }
}
