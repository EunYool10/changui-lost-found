package kr.hs.changui.lostfound;

import com.google.firebase.Timestamp;
import com.google.firebase.firestore.DocumentSnapshot;

import java.util.HashMap;
import java.util.Map;

/** 분실물 신고 또는 습득물 등록 한 건 (Firestore items/{id}) */
final class Report {
    static final String LOST = "lost";
    static final String FOUND = "found";
    static final String OPEN = "open";
    static final String RESOLVED = "resolved";

    String id = "";
    String ownerUid = "";
    String ownerName = "";
    String kind = LOST;
    String name = "";
    String category = "";
    String place = "";
    /** yyyy-MM-dd 또는 1.0에서 옮겨 온 자유 입력 날짜 */
    String date = "";
    /** 습득물을 맡겨 둔 곳 */
    String storage = "";
    String detail = "";
    String status = OPEN;
    /** 목록용 정사각 썸네일 (JPEG base64), 없으면 "" */
    String thumb = "";
    boolean hasPhoto;
    long createdAt;
    long updatedAt;
    long resolvedAt;

    boolean isLost() {
        return LOST.equals(kind);
    }

    boolean isResolved() {
        return RESOLVED.equals(status);
    }

    boolean isMine(String uid) {
        return uid != null && uid.equals(ownerUid);
    }

    String kindLabel() {
        return isLost() ? "분실물" : "습득물";
    }

    String statusLabel() {
        if (isLost()) return isResolved() ? "찾음" : "찾는 중";
        return isResolved() ? "돌려줌" : "보관 중";
    }

    String placeTitle() {
        return isLost() ? "잃어버린 곳" : "주운 곳";
    }

    String dateTitle() {
        return isLost() ? "잃어버린 날" : "주운 날";
    }

    String dateText() {
        String full = Dates.full(date);
        return full.isEmpty() ? date : full;
    }

    String dateBrief() {
        String brief = Dates.brief(date);
        return brief.isEmpty() ? date : brief;
    }

    /** 서버에 쓰는 내용 (ownerUid, createdAt, updatedAt은 Repo가 넣습니다) */
    Map<String, Object> toMap() {
        Map<String, Object> m = new HashMap<>();
        m.put("ownerName", ownerName);
        m.put("kind", kind);
        m.put("name", name);
        m.put("category", category);
        m.put("place", place);
        m.put("date", date);
        m.put("storage", storage);
        m.put("detail", detail);
        m.put("status", status);
        m.put("thumb", thumb);
        m.put("hasPhoto", hasPhoto);
        m.put("resolvedAt", resolvedAt);
        return m;
    }

    static Report from(DocumentSnapshot d) {
        if (!d.exists()) return null;
        Report r = new Report();
        r.id = d.getId();
        r.ownerUid = str(d, "ownerUid");
        r.ownerName = str(d, "ownerName");
        r.kind = FOUND.equals(d.getString("kind")) ? FOUND : LOST;
        r.name = str(d, "name");
        r.category = str(d, "category");
        r.place = str(d, "place");
        r.date = str(d, "date");
        r.storage = str(d, "storage");
        r.detail = str(d, "detail");
        r.status = RESOLVED.equals(d.getString("status")) ? RESOLVED : OPEN;
        r.thumb = str(d, "thumb");
        r.hasPhoto = Boolean.TRUE.equals(d.getBoolean("hasPhoto"));
        r.createdAt = millis(d, "createdAt");
        r.updatedAt = millis(d, "updatedAt");
        Long resolved = d.getLong("resolvedAt");
        r.resolvedAt = resolved == null ? 0 : resolved;
        return r;
    }

    static String str(DocumentSnapshot d, String field) {
        String s = d.getString(field);
        return s == null ? "" : s;
    }

    static long millis(DocumentSnapshot d, String field) {
        Timestamp t = d.getTimestamp(field, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE);
        return t == null ? System.currentTimeMillis() : t.toDate().getTime();
    }
}
