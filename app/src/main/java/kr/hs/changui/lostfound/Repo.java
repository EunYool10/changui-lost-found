package kr.hs.changui.lostfound;

import android.content.Context;
import android.content.SharedPreferences;
import android.widget.Toast;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.DocumentReference;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FieldValue;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.ListenerRegistration;
import com.google.firebase.firestore.Query;
import com.google.firebase.firestore.WriteBatch;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;

/**
 * 서버(Firebase) 연결. 로그인하지 않아도 앱을 열면 익명 계정이 자동으로 만들어져
 * 물건 등록과 채팅을 바로 쓸 수 있습니다. 앱 전체에서 하나만 씁니다.
 */
final class Repo {
    interface Listener {
        void onRepoChanged();
    }

    interface Callback<T> {
        void done(T value, String error);
    }

    static final int ITEM_LIMIT = 150;
    private static final String PREFS = "lost_found";
    /** 1.0은 Activity.getPreferences()를 써서 MainActivity.xml에 저장했습니다. */
    private static final String V1_PREFS = "MainActivity";
    private static final String V1_KEY = "reports";

    private static Repo instance;

    private final Context app;
    private final FirebaseAuth auth;
    private final FirebaseFirestore db;
    private final SharedPreferences prefs;
    private final List<Listener> listeners = new ArrayList<>();
    private final List<Runnable> afterSignIn = new ArrayList<>();
    private boolean signingIn;

    private List<Report> items = new ArrayList<>();
    private List<Chat> chats = new ArrayList<>();
    private boolean itemsLoaded;
    private ListenerRegistration itemsReg;
    private ListenerRegistration chatsReg;
    private String problem;

    static synchronized Repo get(Context context) {
        if (instance == null) instance = new Repo(context.getApplicationContext());
        return instance;
    }

    private Repo(Context context) {
        app = context;
        auth = FirebaseAuth.getInstance();
        db = FirebaseFirestore.getInstance();
        prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    // ---- 계정 ----

    String uid() {
        FirebaseUser u = auth.getCurrentUser();
        return u == null ? null : u.getUid();
    }

    String nickname() {
        String n = prefs.getString("nickname", null);
        if (n == null) {
            n = "익명" + (1000 + new Random().nextInt(9000));
            prefs.edit().putString("nickname", n).apply();
        }
        return n;
    }

    void setNickname(String n) {
        prefs.edit().putString("nickname", n).apply();
        notifyListeners();
    }

    /** 화면이 보일 때마다 부릅니다. 처음이면 익명 로그인 후 목록과 채팅을 구독합니다. */
    void start() {
        whenSignedIn(() -> {
            if (itemsReg == null) listenItems();
            if (chatsReg == null) listenChats();
        });
    }

    private void whenSignedIn(Runnable r) {
        if (auth.getCurrentUser() != null) {
            r.run();
            return;
        }
        afterSignIn.add(r);
        if (signingIn) return;
        signingIn = true;
        auth.signInAnonymously().addOnCompleteListener(task -> {
            signingIn = false;
            List<Runnable> run = new ArrayList<>(afterSignIn);
            afterSignIn.clear();
            if (task.isSuccessful()) {
                problem = null;
                for (Runnable x : run) x.run();
            } else {
                problem = "서버에 연결하지 못했어요. 인터넷 연결을 확인한 뒤 다시 열어 주세요.";
            }
            notifyListeners();
        });
    }

    String problem() {
        return problem;
    }

    // ---- 변경 알림 ----

    void addListener(Listener l) {
        if (!listeners.contains(l)) listeners.add(l);
    }

    void removeListener(Listener l) {
        listeners.remove(l);
    }

    private void notifyListeners() {
        for (Listener l : new ArrayList<>(listeners)) l.onRepoChanged();
    }

    // ---- 물건 ----

    private void listenItems() {
        itemsReg = db.collection("items")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .limit(ITEM_LIMIT)
                .addSnapshotListener((snap, e) -> {
                    if (e != null || snap == null) {
                        problem = "목록을 불러오지 못했어요. 인터넷 연결을 확인해 주세요.";
                        notifyListeners();
                        return;
                    }
                    List<Report> list = new ArrayList<>();
                    for (DocumentSnapshot d : snap.getDocuments()) {
                        Report r = Report.from(d);
                        if (r != null) list.add(r);
                    }
                    items = list;
                    itemsLoaded = true;
                    problem = null;
                    notifyListeners();
                });
    }

    boolean itemsLoaded() {
        return itemsLoaded;
    }

    /** 최근 등록순 */
    List<Report> items() {
        return items;
    }

    Report item(String id) {
        if (id == null) return null;
        for (Report r : items) if (r.id.equals(id)) return r;
        return null;
    }

    /** 목록(최근 150건) 밖의 물건도 상세 화면에서 열 수 있게 한 건만 가져옵니다. */
    void loadItem(String id, Callback<Report> cb) {
        whenSignedIn(() -> db.collection("items").document(id).get()
                .addOnSuccessListener(d -> cb.done(Report.from(d), null))
                .addOnFailureListener(e -> cb.done(null, "불러오지 못했어요.")));
    }

    int count(String kind, boolean resolved) {
        int n = 0;
        for (Report r : items) {
            if (kind != null && !kind.equals(r.kind)) continue;
            if (r.isResolved() == resolved) n++;
        }
        return n;
    }

    String newItemId() {
        return db.collection("items").document().getId();
    }

    /**
     * 물건 저장. 서버 응답을 기다리지 않고 바로 화면에 반영되며(오프라인이면 연결될 때 올라갑니다),
     * 서버가 거절하면 알려 줍니다.
     * @param photo null이면 사진 그대로, ""이면 사진 삭제, 그 밖에는 새 사진(base64)
     */
    void saveItem(Report r, boolean isNew, String photo) {
        whenSignedIn(() -> {
            DocumentReference ref = db.collection("items").document(r.id);
            Map<String, Object> m = r.toMap();
            m.put("updatedAt", FieldValue.serverTimestamp());
            WriteBatch batch = db.batch();
            if (isNew) {
                m.put("ownerUid", uid());
                m.put("createdAt", FieldValue.serverTimestamp());
                batch.set(ref, m);
            } else {
                batch.update(ref, m);
            }
            DocumentReference photoRef = ref.collection("photo").document("main");
            if (photo != null && photo.isEmpty()) {
                batch.delete(photoRef);
            } else if (photo != null) {
                Map<String, Object> p = new HashMap<>();
                p.put("data", photo);
                batch.set(photoRef, p);
            }
            batch.commit().addOnFailureListener(e -> fail("저장하지 못했어요. 다시 시도해 주세요."));
        });
    }

    void setResolved(Report r, boolean resolved) {
        Map<String, Object> m = new HashMap<>();
        m.put("status", resolved ? Report.RESOLVED : Report.OPEN);
        m.put("resolvedAt", resolved ? System.currentTimeMillis() : 0L);
        m.put("updatedAt", FieldValue.serverTimestamp());
        db.collection("items").document(r.id).update(m)
                .addOnFailureListener(e -> fail("상태를 바꾸지 못했어요."));
    }

    void deleteItem(Report r) {
        DocumentReference ref = db.collection("items").document(r.id);
        WriteBatch batch = db.batch();
        batch.delete(ref.collection("photo").document("main"));
        batch.delete(ref);
        batch.commit().addOnFailureListener(e -> fail("삭제하지 못했어요."));
    }

    void loadPhoto(String itemId, Callback<String> cb) {
        db.collection("items").document(itemId).collection("photo").document("main").get()
                .addOnSuccessListener(d -> cb.done(Report.str(d, "data"), null))
                .addOnFailureListener(e -> cb.done(null, "사진을 불러오지 못했어요."));
    }

    /** 분실물이면 비슷한 습득물을, 습득물이면 비슷한 분실물을 찾습니다. */
    List<Report> matches(Report target) {
        List<Report> found = new ArrayList<>();
        List<Integer> scores = new ArrayList<>();
        for (Report other : items) {
            if (other.id.equals(target.id) || other.kind.equals(target.kind) || other.isResolved()) continue;
            int score = 0;
            if (!target.category.isEmpty() && target.category.equals(other.category)) score += 2;
            score += 3 * sharedWords(target.name, other.name);
            if (sharedWords(target.place, other.place) > 0) score += 1;
            Report lost = target.isLost() ? target : other;
            Report kept = target.isLost() ? other : target;
            Long gap = Dates.daysBetween(lost.date, kept.date);
            if (gap != null) {
                if (gap >= -1 && gap <= 14) score += 1;
                else if (gap < -1) score -= 3; // 잃어버리기 전에 주운 물건
            }
            if (score < 3) continue;
            int at = 0;
            while (at < found.size() && scores.get(at) >= score) at++;
            found.add(at, other);
            scores.add(at, score);
        }
        return found.size() > 5 ? new ArrayList<>(found.subList(0, 5)) : found;
    }

    private static int sharedWords(String a, String b) {
        if (a == null || b == null || a.isEmpty() || b.isEmpty()) return 0;
        String[] left = words(a);
        String[] right = words(b);
        int n = 0;
        for (String x : left) {
            if (x.length() < 2) continue;
            for (String y : right) {
                if (y.length() < 2) continue;
                if (x.contains(y) || y.contains(x)) {
                    n++;
                    break;
                }
            }
        }
        return n;
    }

    private static String[] words(String s) {
        return s.toLowerCase(Locale.ROOT).split("[\\s,./·()\\[\\]-]+");
    }

    // ---- 채팅 ----

    private void listenChats() {
        String me = uid();
        chatsReg = db.collection("chats")
                .whereArrayContains("members", me)
                .addSnapshotListener((snap, e) -> {
                    if (e != null || snap == null) return;
                    List<Chat> list = new ArrayList<>();
                    for (DocumentSnapshot d : snap.getDocuments()) {
                        Chat c = Chat.from(d);
                        if (c != null && !c.leftByMe(me)) list.add(c);
                    }
                    Collections.sort(list, (a, b) -> Long.compare(b.lastAt, a.lastAt));
                    chats = list;
                    notifyListeners();
                });
    }

    List<Chat> chats() {
        return chats;
    }

    List<Chat> chatsFor(String itemId) {
        List<Chat> list = new ArrayList<>();
        for (Chat c : chats) if (c.itemId.equals(itemId)) list.add(c);
        return list;
    }

    int unreadChats() {
        String me = uid();
        int n = 0;
        for (Chat c : chats) if (c.isUnread(me)) n++;
        return n;
    }

    DocumentReference chatRef(String chatId) {
        return db.collection("chats").document(chatId);
    }

    /** 물건을 올린 사람과의 대화를 엽니다. 처음이면 대화방을 만듭니다. */
    void openChat(Report item, Callback<String> cb) {
        whenSignedIn(() -> {
            String me = uid();
            if (item.isMine(me)) {
                cb.done(null, "내가 올린 물건이에요.");
                return;
            }
            String id = Chat.idFor(item.id, me);
            DocumentReference ref = chatRef(id);
            ref.get().addOnSuccessListener(d -> {
                if (d.exists()) {
                    Chat c = Chat.from(d);
                    if (c != null && c.leftByMe(me)) {
                        // 나갔던 대화에 다시 들어오면 목록에 다시 보이게 합니다.
                        ref.update("leftBy", FieldValue.arrayRemove(me));
                    }
                    cb.done(id, null);
                    return;
                }
                Map<String, Object> m = new HashMap<>();
                m.put("itemId", item.id);
                m.put("itemName", item.name);
                m.put("itemKind", item.kind);
                m.put("itemThumb", item.thumb);
                m.put("ownerUid", item.ownerUid);
                m.put("ownerName", item.ownerName);
                m.put("guestUid", me);
                m.put("guestName", nickname());
                m.put("members", Arrays.asList(item.ownerUid, me));
                m.put("createdAt", FieldValue.serverTimestamp());
                m.put("lastText", "");
                m.put("lastSender", "");
                m.put("lastAt", FieldValue.serverTimestamp());
                m.put("ownerReadAt", FieldValue.serverTimestamp());
                m.put("guestReadAt", FieldValue.serverTimestamp());
                m.put("blockedBy", "");
                m.put("leftBy", new ArrayList<String>());
                ref.set(m).addOnFailureListener(e -> fail("대화방을 만들지 못했어요."));
                cb.done(id, null);
            }).addOnFailureListener(e -> cb.done(null, "인터넷 연결을 확인해 주세요."));
        });
    }

    void send(Chat chat, String type, String text, String image) {
        String me = uid();
        DocumentReference ref = chatRef(chat.id);
        Map<String, Object> msg = new HashMap<>();
        msg.put("sender", me);
        msg.put("type", type);
        msg.put("text", text);
        msg.put("image", image);
        msg.put("at", FieldValue.serverTimestamp());
        Message preview = new Message();
        preview.type = type;
        preview.text = text;
        String last = preview.preview();
        if (last.length() > 100) last = last.substring(0, 100);
        Map<String, Object> update = new HashMap<>();
        update.put("lastText", last);
        update.put("lastSender", me);
        update.put("lastAt", FieldValue.serverTimestamp());
        update.put(chat.myReadField(me), FieldValue.serverTimestamp());
        WriteBatch batch = db.batch();
        batch.set(ref.collection("messages").document(), msg);
        batch.update(ref, update);
        batch.commit().addOnFailureListener(e -> fail("메시지를 보내지 못했어요."));
    }

    void markRead(Chat chat) {
        String me = uid();
        if (me == null || !chat.isUnread(me)) return;
        chatRef(chat.id).update(chat.myReadField(me), FieldValue.serverTimestamp());
    }

    void setBlocked(Chat chat, boolean block) {
        chatRef(chat.id).update("blockedBy", block ? uid() : "")
                .addOnFailureListener(e -> fail("바꾸지 못했어요."));
    }

    void leave(Chat chat) {
        chatRef(chat.id).update("leftBy", FieldValue.arrayUnion(uid()))
                .addOnFailureListener(e -> fail("나가지 못했어요."));
    }

    /** 신고는 운영자만 Firebase 콘솔에서 볼 수 있습니다. */
    void report(String targetUid, String itemId, String chatId, String reason, String detail) {
        Map<String, Object> m = new HashMap<>();
        m.put("reporterUid", uid());
        m.put("targetUid", targetUid);
        m.put("itemId", itemId);
        m.put("chatId", chatId);
        m.put("reason", reason);
        m.put("detail", detail);
        m.put("at", FieldValue.serverTimestamp());
        db.collection("abuseReports").add(m).addOnFailureListener(e -> fail("신고를 보내지 못했어요."));
    }

    private void fail(String message) {
        Toast.makeText(app, message, Toast.LENGTH_LONG).show();
    }

    // ---- 1.0에서 기기에 저장한 신고 ----

    List<Report> legacyReports() {
        List<Report> list = new ArrayList<>();
        String raw = app.getSharedPreferences(V1_PREFS, Context.MODE_PRIVATE).getString(V1_KEY, null);
        if (raw == null) return list;
        try {
            JSONArray array = new JSONArray(raw);
            for (int i = 0; i < array.length(); i++) {
                JSONObject o = array.optJSONObject(i);
                if (o == null) continue;
                Report r = new Report();
                r.kind = "습득물".equals(o.optString("kind")) ? Report.FOUND : Report.LOST;
                r.name = clip(o.optString("name"), 40);
                r.category = clip(o.optString("category"), 20);
                r.place = clip(o.optString("place"), 40);
                r.detail = clip(o.optString("detail"), 300);
                String date = o.optString("date").trim();
                String iso = Dates.parseLegacy(date);
                r.date = iso != null ? iso : clip(date, 10);
                if (!r.name.isEmpty()) list.add(r);
            }
        } catch (JSONException ignored) {
            // 손상된 값은 건너뜁니다.
        }
        return list;
    }

    void uploadLegacy(List<Report> list) {
        for (Report r : list) {
            r.id = newItemId();
            r.ownerName = nickname();
            if (r.category.isEmpty()) r.category = "기타";
            saveItem(r, true, null);
        }
        clearLegacy();
    }

    void clearLegacy() {
        app.getSharedPreferences(V1_PREFS, Context.MODE_PRIVATE).edit().remove(V1_KEY).apply();
    }

    private static String clip(String s, int max) {
        s = s == null ? "" : s.trim();
        return s.length() > max ? s.substring(0, max) : s;
    }
}
