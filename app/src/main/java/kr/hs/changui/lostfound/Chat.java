package kr.hs.changui.lostfound;

import com.google.firebase.firestore.DocumentSnapshot;

import java.util.ArrayList;
import java.util.List;

/**
 * 물건 하나를 두고 등록한 사람(owner)과 연락한 사람(guest)이 나누는 대화 (Firestore chats/{itemId_guestUid})
 */
final class Chat {
    String id = "";
    String itemId = "";
    String itemName = "";
    String itemKind = Report.LOST;
    String itemThumb = "";
    String ownerUid = "";
    String ownerName = "";
    String guestUid = "";
    String guestName = "";
    String lastText = "";
    String lastSender = "";
    long lastAt;
    long ownerReadAt;
    long guestReadAt;
    String blockedBy = "";
    List<String> leftBy = new ArrayList<>();
    /** 그 사람이 이 대화에서 메시지를 보낸 적이 있는지 (상대가 보낸 대화에서만 사진을 보낼 수 있어요) */
    boolean ownerSent;
    boolean guestSent;

    static String idFor(String itemId, String guestUid) {
        return itemId + "_" + guestUid;
    }

    boolean isOwner(String uid) {
        return ownerUid.equals(uid);
    }

    String otherName(String uid) {
        return isOwner(uid) ? guestName : ownerName;
    }

    String otherUid(String uid) {
        return isOwner(uid) ? guestUid : ownerUid;
    }

    long myReadAt(String uid) {
        return isOwner(uid) ? ownerReadAt : guestReadAt;
    }

    String myReadField(String uid) {
        return isOwner(uid) ? "ownerReadAt" : "guestReadAt";
    }

    String mySentField(String uid) {
        return isOwner(uid) ? "ownerSent" : "guestSent";
    }

    boolean otherSent(String uid) {
        return isOwner(uid) ? guestSent : ownerSent;
    }

    boolean isUnread(String uid) {
        return !lastSender.isEmpty() && !lastSender.equals(uid) && lastAt > myReadAt(uid);
    }

    boolean leftByMe(String uid) {
        return leftBy.contains(uid);
    }

    boolean otherLeft(String uid) {
        return leftBy.contains(otherUid(uid));
    }

    /** 내가 이 대화에서 쓰는 역할 이름: 습득물의 주인은 '주운 사람'입니다. */
    String myRole(String uid) {
        boolean lostItem = Report.LOST.equals(itemKind);
        if (isOwner(uid)) return lostItem ? "잃어버린 사람" : "주운 사람";
        return lostItem ? "주운 사람" : "주인";
    }

    @SuppressWarnings("unchecked")
    static Chat from(DocumentSnapshot d) {
        if (!d.exists()) return null;
        Chat c = new Chat();
        c.id = d.getId();
        c.itemId = Report.str(d, "itemId");
        c.itemName = Report.str(d, "itemName");
        c.itemKind = Report.FOUND.equals(d.getString("itemKind")) ? Report.FOUND : Report.LOST;
        c.itemThumb = Report.str(d, "itemThumb");
        c.ownerUid = Report.str(d, "ownerUid");
        c.ownerName = Report.str(d, "ownerName");
        c.guestUid = Report.str(d, "guestUid");
        c.guestName = Report.str(d, "guestName");
        c.lastText = Report.str(d, "lastText");
        c.lastSender = Report.str(d, "lastSender");
        c.lastAt = Report.millis(d, "lastAt");
        c.ownerReadAt = Report.millis(d, "ownerReadAt");
        c.guestReadAt = Report.millis(d, "guestReadAt");
        c.blockedBy = Report.str(d, "blockedBy");
        c.ownerSent = Boolean.TRUE.equals(d.getBoolean("ownerSent"));
        c.guestSent = Boolean.TRUE.equals(d.getBoolean("guestSent"));
        Object left = d.get("leftBy");
        if (left instanceof List) {
            for (Object o : (List<Object>) left) if (o instanceof String) c.leftBy.add((String) o);
        }
        return c;
    }
}
