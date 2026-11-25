package kr.hs.changui.lostfound;

import java.util.Calendar;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 날짜는 yyyy-MM-dd 문자열로 저장하고, 화면에는 한국어로 보여 줍니다. */
final class Dates {
    private static final String[] DAYS = {"일", "월", "화", "수", "목", "금", "토"};
    private static final Pattern YMD =
            Pattern.compile("(\\d{4})\\s*[.\\-/년]\\s*(\\d{1,2})\\s*[.\\-/월]\\s*(\\d{1,2})");
    private static final Pattern MD =
            Pattern.compile("(\\d{1,2})\\s*(?:월|[.\\-/])\\s*(\\d{1,2})");

    private Dates() {}

    static String today() {
        return iso(Calendar.getInstance());
    }

    static String iso(Calendar c) {
        return iso(c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH));
    }

    /** month는 Calendar처럼 0부터 셉니다. */
    static String iso(int year, int month, int day) {
        return String.format(Locale.US, "%04d-%02d-%02d", year, month + 1, day);
    }

    static Calendar parse(String iso) {
        if (iso == null || iso.length() != 10) return null;
        try {
            int y = Integer.parseInt(iso.substring(0, 4));
            int m = Integer.parseInt(iso.substring(5, 7));
            int d = Integer.parseInt(iso.substring(8, 10));
            return calendar(y, m, d);
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** 2026년 11월 25일 (수) */
    static String full(String iso) {
        Calendar c = parse(iso);
        if (c == null) return "";
        return c.get(Calendar.YEAR) + "년 " + (c.get(Calendar.MONTH) + 1) + "월 "
                + c.get(Calendar.DAY_OF_MONTH) + "일 (" + DAYS[c.get(Calendar.DAY_OF_WEEK) - 1] + ")";
    }

    /** 올해면 11월 25일, 다른 해면 2025. 11. 25. */
    static String brief(String iso) {
        Calendar c = parse(iso);
        if (c == null) return "";
        int year = c.get(Calendar.YEAR);
        int month = c.get(Calendar.MONTH) + 1;
        int day = c.get(Calendar.DAY_OF_MONTH);
        if (year == Calendar.getInstance().get(Calendar.YEAR)) return month + "월 " + day + "일";
        return year + ". " + month + ". " + day + ".";
    }

    static String brief(long millis) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(millis);
        return brief(iso(c));
    }

    /** b - a (일). 둘 중 하나라도 해석할 수 없으면 null. */
    static Long daysBetween(String a, String b) {
        Calendar ca = parse(a);
        Calendar cb = parse(b);
        if (ca == null || cb == null) return null;
        return Math.round((cb.getTimeInMillis() - ca.getTimeInMillis()) / 86_400_000d);
    }

    /** 1.0에서 자유롭게 적은 날짜("11월 25일", "2026.11.25", "어제")를 해석합니다. */
    static String parseLegacy(String text) {
        if (text == null) return null;
        String t = text.trim();
        if (t.isEmpty()) return null;
        Calendar now = Calendar.getInstance();
        if (t.equals("오늘")) return iso(now);
        if (t.equals("어제")) {
            now.add(Calendar.DAY_OF_MONTH, -1);
            return iso(now);
        }
        Matcher m = YMD.matcher(t);
        if (m.find()) {
            Calendar c = calendar(Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)),
                    Integer.parseInt(m.group(3)));
            return c == null ? null : iso(c);
        }
        m = MD.matcher(t);
        if (m.find()) {
            int month = Integer.parseInt(m.group(1));
            int day = Integer.parseInt(m.group(2));
            Calendar c = calendar(now.get(Calendar.YEAR), month, day);
            if (c == null) return null;
            // 앞으로 올 날짜면 작년에 적은 것으로 봅니다.
            if (c.after(now)) c = calendar(now.get(Calendar.YEAR) - 1, month, day);
            return c == null ? null : iso(c);
        }
        return null;
    }

    private static Calendar calendar(int year, int month, int day) {
        if (month < 1 || month > 12 || day < 1 || day > 31) return null;
        Calendar c = Calendar.getInstance();
        c.clear();
        c.setLenient(false);
        c.set(year, month - 1, day, 12, 0, 0);
        try {
            c.getTimeInMillis();
        } catch (IllegalArgumentException e) {
            return null;
        }
        return c;
    }
}
