package kr.hs.changui.lostfound;

import com.google.firebase.firestore.DocumentSnapshot;

/** 채팅 메시지 (chats/{id}/messages/{msgId}) */
final class Message {
    static final String TEXT = "text";
    static final String IMAGE = "image";
    /** 약속 잡기: text에 "장소\n시간" */
    static final String MEET = "meet";
    /** 돌려받음 같은 안내. 가운데 회색 글씨로 보입니다. */
    static final String NOTICE = "notice";

    String id = "";
    String sender = "";
    String type = TEXT;
    String text = "";
    String image = "";
    long at;
    boolean pending;
    /** 운영자가 개인정보 같은 부분을 가린 메시지 */
    boolean masked;
    /** 받은 사람이 신고하면서 가린 사진 (두 사람 모두에게 가려져 보임) */
    boolean hidden;

    static Message from(DocumentSnapshot d) {
        Message m = new Message();
        m.id = d.getId();
        m.sender = Report.str(d, "sender");
        String t = d.getString("type");
        m.type = IMAGE.equals(t) || MEET.equals(t) || NOTICE.equals(t) ? t : TEXT;
        m.text = Report.str(d, "text");
        m.image = Report.str(d, "image");
        m.at = Report.millis(d, "at");
        m.pending = d.getMetadata().hasPendingWrites();
        m.masked = Boolean.TRUE.equals(d.getBoolean("masked"));
        m.hidden = Boolean.TRUE.equals(d.getBoolean("hidden"));
        return m;
    }

    String preview() {
        switch (type) {
            case IMAGE: return "사진";
            case MEET: return "약속: " + text.replace('\n', ' ');
            default: return text;
        }
    }
}
