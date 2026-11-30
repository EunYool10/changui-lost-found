package kr.hs.changui.lostfound;

import android.app.Activity;
import android.app.Dialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.net.Uri;
import android.os.Build;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.inputmethod.InputMethodManager;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.IOException;
import java.util.Calendar;

/** 여러 화면이 같이 쓰는 앱 바, 목록 행, 공유, 사진 보기 */
final class Ui {
    static final String HOMEPAGE = "https://cem-h.goegm.kr/cem-h/main.do";

    private Ui() {}

    static int dp(Context c, float value) {
        return Math.round(value * c.getResources().getDisplayMetrics().density);
    }

    // ---- 앱 바 ----

    static void appBar(Activity a, CharSequence title, Runnable onBack) {
        ((TextView) a.findViewById(R.id.app_bar_title)).setText(title);
        ImageButton back = a.findViewById(R.id.app_bar_back);
        if (onBack == null) {
            back.setVisibility(View.GONE);
        } else {
            back.setVisibility(View.VISIBLE);
            back.setOnClickListener(v -> onBack.run());
        }
    }

    static void appBarAction(Activity a, CharSequence label, Runnable action) {
        TextView button = a.findViewById(R.id.app_bar_action);
        if (action == null) {
            button.setVisibility(View.GONE);
            return;
        }
        button.setText(label);
        button.setVisibility(View.VISIBLE);
        button.setOnClickListener(v -> action.run());
    }

    static void appBarIcon(Activity a, int icon, CharSequence description, Runnable action) {
        ImageButton button = a.findViewById(R.id.app_bar_icon);
        if (action == null) {
            button.setVisibility(View.GONE);
            return;
        }
        button.setImageResource(icon);
        button.setContentDescription(description);
        button.setVisibility(View.VISIBLE);
        button.setOnClickListener(v -> action.run());
    }

    /**
     * Android 15부터는 화면이 상태 표시줄과 내비게이션 바 밑까지 그려집니다.
     * 위쪽은 root에, 아래쪽(키보드 포함)은 bottom에 여백을 줘서 겹치지 않게 합니다.
     * 그 아래 버전은 시스템이 알아서 비켜 주므로 손대지 않습니다.
     */
    static void fitSystemBars(View root, View bottom) {
        if (Build.VERSION.SDK_INT < 35) return;
        final int top = root.getPaddingTop();
        final int left = root.getPaddingLeft();
        final int right = root.getPaddingRight();
        final int base = bottom.getPaddingBottom();
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            Insets ime = insets.getInsets(WindowInsets.Type.ime());
            v.setPadding(left + bars.left, top + bars.top, right + bars.right, v.getPaddingBottom());
            bottom.setPadding(bottom.getPaddingLeft(), bottom.getPaddingTop(), bottom.getPaddingRight(),
                    base + Math.max(bars.bottom, ime.bottom));
            return WindowInsets.CONSUMED;
        });
        root.requestApplyInsets();
    }

    // ---- 물건 행 ----

    static View reportRow(LayoutInflater inflater, ViewGroup parent, Report r) {
        View row = inflater.inflate(R.layout.item_report, parent, false);
        bindRow(row, r);
        return row;
    }

    static void bindRow(View row, Report r) {
        Context c = row.getContext();
        showThumb(row.findViewById(R.id.row_photo), r.id + r.updatedAt, r.thumb);

        SpannableStringBuilder top = new SpannableStringBuilder(r.statusLabel());
        top.setSpan(new ForegroundColorSpan(c.getColor(r.isResolved() ? R.color.text3 : R.color.accent)),
                0, top.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        top.setSpan(new StyleSpan(Typeface.BOLD), 0, top.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        if (!r.category.isEmpty()) top.append(" · ").append(r.category);
        ((TextView) row.findViewById(R.id.row_top)).setText(top);
        ((TextView) row.findViewById(R.id.row_date)).setText(r.dateBrief());

        TextView title = row.findViewById(R.id.row_title);
        title.setText(r.name);
        title.setTextColor(c.getColor(r.isResolved() ? R.color.text3 : R.color.text));

        setLine(row.findViewById(R.id.row_line1), r.placeTitle(), r.place);
        if (r.isLost()) setLine(row.findViewById(R.id.row_line2), "특징", firstLine(r.detail));
        else setLine(row.findViewById(R.id.row_line2), "맡긴 곳", r.storage);
    }

    private static void setLine(TextView v, String label, String value) {
        if (value == null || value.isEmpty()) {
            v.setVisibility(View.GONE);
            return;
        }
        v.setVisibility(View.VISIBLE);
        SpannableStringBuilder s = new SpannableStringBuilder(label);
        s.setSpan(new ForegroundColorSpan(v.getContext().getColor(R.color.text3)), 0, s.length(),
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        s.append("  ").append(value);
        v.setText(s);
    }

    private static String firstLine(String s) {
        if (s == null) return "";
        int nl = s.indexOf('\n');
        return nl < 0 ? s : s.substring(0, nl);
    }

    static void showThumb(ImageView v, String key, String base64) {
        Bitmap b = Photos.decode(key, base64, Photos.THUMB_SIDE);
        v.setClipToOutline(true);
        if (b != null) {
            v.setScaleType(ImageView.ScaleType.CENTER_CROP);
            v.setImageBitmap(b);
        } else {
            v.setScaleType(ImageView.ScaleType.CENTER);
            v.setImageResource(R.drawable.ic_image);
        }
    }

    // ---- 채팅 행 ----

    static void bindChatRow(View row, Chat chat, String me) {
        Context c = row.getContext();
        showThumb(row.findViewById(R.id.chat_photo), "chat" + chat.itemId, chat.itemThumb);
        ((TextView) row.findViewById(R.id.chat_name)).setText(chat.otherName(me));
        ((TextView) row.findViewById(R.id.chat_item)).setText(chat.itemName);
        String last = chat.lastText.isEmpty() ? "대화를 시작해 보세요." : chat.lastText;
        if (!chat.blockedBy.isEmpty()) last = "차단된 대화";
        else if (chat.otherLeft(me)) last = "상대가 대화방을 나갔어요.";
        TextView lastView = row.findViewById(R.id.chat_last);
        lastView.setText(last);
        boolean unread = chat.isUnread(me);
        lastView.setTextColor(c.getColor(unread ? R.color.text : R.color.text3));
        ((TextView) row.findViewById(R.id.chat_time)).setText(chat.lastText.isEmpty() ? "" : timeLabel(chat.lastAt));
        row.findViewById(R.id.chat_dot).setVisibility(unread ? View.VISIBLE : View.GONE);
    }

    /** 오늘이면 "오후 3:05", 아니면 "11월 24일" */
    static String timeLabel(long millis) {
        Calendar now = Calendar.getInstance();
        Calendar t = Calendar.getInstance();
        t.setTimeInMillis(millis);
        if (now.get(Calendar.YEAR) == t.get(Calendar.YEAR)
                && now.get(Calendar.DAY_OF_YEAR) == t.get(Calendar.DAY_OF_YEAR)) {
            return clock(millis);
        }
        return Dates.brief(millis);
    }

    static String clock(long millis) {
        Calendar t = Calendar.getInstance();
        t.setTimeInMillis(millis);
        int h = t.get(Calendar.HOUR_OF_DAY);
        int m = t.get(Calendar.MINUTE);
        String ampm = h < 12 ? "오전" : "오후";
        int h12 = h % 12 == 0 ? 12 : h % 12;
        return ampm + " " + h12 + ":" + (m < 10 ? "0" : "") + m;
    }

    // ---- 구분선, 빈 줄 ----

    static void addDivider(LinearLayout parent) {
        Context c = parent.getContext();
        View v = new View(c);
        v.setBackgroundColor(c.getColor(R.color.line));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1);
        p.setMarginStart(dp(c, 16));
        parent.addView(v, p);
    }

    static void addEmptyRow(LinearLayout parent, CharSequence text) {
        Context c = parent.getContext();
        TextView v = new TextView(c);
        v.setText(text);
        v.setTextSize(14);
        v.setTextColor(c.getColor(R.color.text3));
        v.setLineSpacing(dp(c, 3), 1f);
        int h = dp(c, 16);
        v.setPadding(h, dp(c, 18), h, dp(c, 18));
        parent.addView(v, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    // ---- 공유 ----

    static final String SHARE_BASE = "https://eunyool10.github.io/changui-lost-found/app/";

    static String shareText(Report r) {
        StringBuilder s = new StringBuilder();
        s.append("[창의경영고 분실물 센터] ").append(r.kindLabel()).append(r.isLost() ? " 신고" : " 등록").append('\n');
        line(s, "물건명", r.name);
        line(s, "종류", r.category);
        line(s, r.placeTitle(), r.place);
        line(s, r.dateTitle(), r.dateText());
        if (!r.isLost()) line(s, "맡긴 곳", r.storage);
        line(s, "특징", r.detail);
        line(s, "상태", r.statusLabel());
        line(s, "올린 사람", r.ownerName);
        // 웹과 같은 깃허브 주소. 메신저에서 미리보기 카드가 보이고, 누르면 웹에서 이 글이 열려요.
        s.append(SHARE_BASE).append("#/item/").append(r.id);
        return s.toString().trim();
    }

    private static void line(StringBuilder s, String label, String value) {
        if (value == null || value.isEmpty()) return;
        s.append(label).append(": ").append(value).append('\n');
    }

    /** photo가 있으면 사진과 글을 같이 보냅니다. */
    static void share(Activity a, Report r, String photo) {
        Intent send = new Intent(Intent.ACTION_SEND)
                .setType("text/plain")
                .putExtra(Intent.EXTRA_SUBJECT, "창의경영고 " + r.kindLabel() + " - " + r.name)
                .putExtra(Intent.EXTRA_TEXT, shareText(r));
        if (photo != null && !photo.isEmpty()) {
            try {
                Photos.writeBase64(photo, Photos.shareFile(a, "item"));
                Uri uri = Photos.shareUri(a, "item");
                send.setType("image/jpeg")
                        .putExtra(Intent.EXTRA_STREAM, uri)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                send.setClipData(ClipData.newRawUri("", uri));
            } catch (IOException | IllegalArgumentException ignored) {
                // 사진 없이 글만 보냅니다.
            }
        }
        try {
            a.startActivity(Intent.createChooser(send, a.getString(R.string.share)));
        } catch (ActivityNotFoundException e) {
            toast(a, "공유할 수 있는 앱이 없어요.");
        }
    }

    // ---- 사진 크게 보기 ----

    static void showPhoto(Activity a, Bitmap bitmap) {
        showPhoto(a, bitmap, null, null);
    }

    /** 사진을 크게 보여 줍니다. actionLabel이 있으면 아래에 버튼을 붙입니다. (받은 사진의 '사진 신고') */
    static void showPhoto(Activity a, Bitmap bitmap, String actionLabel, Runnable action) {
        if (bitmap == null) return;
        Dialog d = new Dialog(a, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        android.widget.FrameLayout root = new android.widget.FrameLayout(a);
        root.setBackgroundColor(Color.BLACK);
        ImageView v = new ImageView(a);
        v.setBackgroundColor(Color.BLACK);
        v.setScaleType(ImageView.ScaleType.FIT_CENTER);
        v.setImageBitmap(bitmap);
        v.setContentDescription("사진, 누르면 닫혀요");
        v.setOnClickListener(x -> d.dismiss());
        root.addView(v, new android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        if (actionLabel != null && action != null) {
            TextView b = new TextView(a);
            b.setText(actionLabel);
            b.setTextColor(Color.WHITE);
            b.setTextSize(15);
            b.setGravity(android.view.Gravity.CENTER);
            b.setPadding(dp(a, 20), 0, dp(a, 20), 0);
            android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
            bg.setColor(0x8C000000);
            bg.setStroke(dp(a, 1), 0x73FFFFFF);
            bg.setCornerRadius(dp(a, 8));
            b.setBackground(bg);
            b.setOnClickListener(x -> {
                d.dismiss();
                action.run();
            });
            android.widget.FrameLayout.LayoutParams p = new android.widget.FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, dp(a, 44), android.view.Gravity.BOTTOM | android.view.Gravity.CENTER_HORIZONTAL);
            p.bottomMargin = dp(a, 32);
            root.addView(b, p);
        }
        d.setContentView(root);
        if (d.getWindow() != null) d.getWindow().setBackgroundDrawable(new ColorDrawable(Color.BLACK));
        d.show();
    }

    // ---- 기타 ----

    static void openUrl(Activity a, String url) {
        try {
            a.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (ActivityNotFoundException e) {
            toast(a, "웹 브라우저를 열 수 없어요.");
        }
    }

    static void toast(Context c, CharSequence text) {
        Toast.makeText(c, text, Toast.LENGTH_SHORT).show();
    }

    static void hideKeyboard(View v) {
        InputMethodManager imm = (InputMethodManager) v.getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) imm.hideSoftInputFromWindow(v.getWindowToken(), 0);
    }
}
