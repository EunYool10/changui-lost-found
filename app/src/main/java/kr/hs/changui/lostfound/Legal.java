package kr.hs.changui.lostfound;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Typeface;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.BulletSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/**
 * 이용약관·개인정보 처리방침. 글은 웹과 같은 파일(web/legal/*.txt)을 앱 assets로 넣어 씁니다.
 */
final class Legal {
    /** 약관 버전 (시행일). 글을 바꾸면 함께 바꿉니다. */
    static final String VERSION = "2026-11-30";
    static final String TERMS = "terms";
    static final String PRIVACY = "privacy";
    static final String POLICY = "policy";

    private Legal() {
    }

    static String title(String kind) {
        if (TERMS.equals(kind)) return "이용약관";
        if (POLICY.equals(kind)) return "운영 정책";
        return "개인정보 처리방침";
    }

    /** 약관 전문을 지금 화면 위에 띄웁니다. */
    static void show(Activity a, String kind) {
        TextView body = new TextView(a);
        int pad = Ui.dp(a, 22);
        body.setPadding(pad, Ui.dp(a, 4), pad, Ui.dp(a, 12));
        body.setTextColor(a.getColor(R.color.text2));
        body.setTextSize(14.5f);
        body.setLineSpacing(Ui.dp(a, 3), 1f);
        // 낱말 중간에서 줄이 바뀌지 않게
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            // 한국어 기준 띄어쓰기 단위로 (휴대폰 언어가 영어여도)
            body.setTextLocale(java.util.Locale.KOREAN);
            body.setLineBreakWordStyle(android.graphics.text.LineBreakConfig.LINE_BREAK_WORD_STYLE_PHRASE);
        }
        body.setText(format(a, read(a, kind)));
        body.setMovementMethod(android.text.method.LinkMovementMethod.getInstance());
        body.setLinkTextColor(a.getColor(R.color.accent));
        ScrollView scroll = new ScrollView(a);
        scroll.addView(body);
        new AlertDialog.Builder(a)
                .setTitle(title(kind))
                .setView(scroll)
                .setPositiveButton("닫기", null)
                .show();
    }

    private static String read(Activity a, String kind) {
        StringBuilder sb = new StringBuilder();
        try (BufferedReader in = new BufferedReader(new InputStreamReader(a.getAssets().open(kind + ".txt"), StandardCharsets.UTF_8))) {
            String line;
            while ((line = in.readLine()) != null) sb.append(line).append('\n');
        } catch (IOException e) {
            return "불러오지 못했어요. 웹사이트의 '" + title(kind) + "'에서도 볼 수 있어요.";
        }
        return sb.toString();
    }

    /** 첫 줄은 건너뛰고(대화상자 제목과 같음), '제1조'·'1.' 줄은 굵게, '- '는 목록으로 */
    private static CharSequence format(Activity a, String text) {
        SpannableStringBuilder sb = new SpannableStringBuilder();
        String[] lines = text.split("\n");
        for (int i = 1; i < lines.length; i++) {
            String t = lines[i].trim();
            if (t.isEmpty()) continue;
            int start = sb.length();
            if (t.startsWith("시행일")) {
                sb.append(t).append("\n");
                sb.setSpan(new ForegroundColorSpan(a.getColor(R.color.text3)), start, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                sb.setSpan(new RelativeSizeSpan(0.9f), start, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            } else if (t.matches("^(제\\d+조|\\d+\\.)\\s.*")) {
                sb.append("\n").append(t).append("\n");
                sb.setSpan(new StyleSpan(Typeface.BOLD), start, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                sb.setSpan(new ForegroundColorSpan(a.getColor(R.color.text)), start, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            } else if (t.startsWith("- ")) {
                String item = t.substring(2);
                java.util.regex.Matcher key = KEY.matcher(item);
                if (key.matches()) {
                    // '항목: 설명' 꼴이면 항목을 굵게
                    int k = sb.length();
                    sb.append(key.group(1));
                    sb.setSpan(new StyleSpan(Typeface.BOLD), k, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    sb.setSpan(new ForegroundColorSpan(a.getColor(R.color.text)), k, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    sb.append(": ");
                    appendWithLinks(a, sb, key.group(2));
                } else {
                    appendWithLinks(a, sb, item);
                }
                sb.append("\n");
                sb.setSpan(new BulletSpan(Ui.dp(a, 8)), start, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            } else {
                appendWithLinks(a, sb, t);
                sb.append("\n");
            }
        }
        return sb;
    }

    private static final java.util.regex.Pattern KEY = java.util.regex.Pattern.compile("^([^:\\[\\]]{1,24}): (.+)$");
    private static final java.util.regex.Pattern LINK =java.util.regex.Pattern.compile("\\[([^\\]]+)\\]\\((https://[^)\\s]+)\\)");

    /** [글자](https://주소)를 누를 수 있는 링크로 붙입니다. 누르면 외부로 갈지 먼저 묻습니다. */
    private static void appendWithLinks(Activity a, SpannableStringBuilder sb, String t) {
        java.util.regex.Matcher m = LINK.matcher(t);
        int last = 0;
        while (m.find()) {
            sb.append(t, last, m.start());
            int s = sb.length();
            sb.append(m.group(1));
            final String url = m.group(2);
            sb.setSpan(new android.text.style.ClickableSpan() {
                @Override
                public void onClick(android.view.View widget) {
                    confirmOpen(a, url);
                }
            }, s, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            last = m.end();
        }
        sb.append(t, last, t.length());
    }

    /** 외부 사이트로 이동할까요? → 이동을 누르면 브라우저로 엽니다. */
    static void confirmOpen(Activity a, String url) {
        if (a.isFinishing() || a.isDestroyed()) return;
        String where = url.replaceFirst("^https://", "").replaceFirst("/$", "");
        new AlertDialog.Builder(a)
                .setTitle("외부 사이트로 이동할까요?")
                .setMessage(where + "\n이 페이지가 브라우저로 열려요.")
                .setPositiveButton("이동", (d, w) -> Ui.openUrl(a, url))
                .setNegativeButton("취소", null)
                .show();
    }
}
