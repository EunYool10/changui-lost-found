package kr.hs.changui.lostfound;

import android.content.Context;
import android.content.SharedPreferences;
import android.widget.Toast;

import com.google.firebase.FirebaseNetworkException;
import com.google.firebase.Timestamp;
import com.google.firebase.FirebaseTooManyRequestsException;
import com.google.firebase.auth.AuthCredential;
import com.google.firebase.auth.AuthResult;
import com.google.firebase.auth.EmailAuthProvider;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException;
import com.google.firebase.auth.FirebaseAuthInvalidUserException;
import com.google.firebase.auth.FirebaseAuthRecentLoginRequiredException;
import com.google.firebase.auth.FirebaseAuthUserCollisionException;
import com.google.firebase.auth.FirebaseAuthWeakPasswordException;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.auth.GoogleAuthProvider;
import com.google.firebase.auth.UserInfo;
import com.google.firebase.firestore.DocumentReference;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FieldValue;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.FirebaseFirestoreException;
import com.google.firebase.firestore.ListenerRegistration;
import com.google.firebase.firestore.Query;
import com.google.firebase.firestore.SetOptions;
import com.google.firebase.firestore.Transaction;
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
    private ListenerRegistration banReg;
    private ListenerRegistration limitsReg;
    /** 도배 방지용 내 사용 기록 (limits/{uid}) */
    private Map<String, Object> limits = new HashMap<>();
    /** 운영자가 이용을 제한했으면 그 사유, 아니면 빈 문자열 */
    private String banned = "";
    /** 제한이 끝나는 시각(ms). 0이면 운영자가 풀 때까지 */
    private long bannedUntil = 0;
    /** 제한 단계: '1d' | '7d' | 'perm'(영구 추방) | 'auto' */
    private String bannedLevel = "";
    /** 지금 계정의 제한 정보를 서버에서 한 번이라도 받았는지 */
    private boolean banKnown;
    /** 영구 추방 번호 (A-000001), 없으면 "" */
    private String bannedCase = "";
    private ListenerRegistration sanctionReg;
    /** 운영자가 보낸 경고 [사유, 시각(ms)] (오래된 것부터) */
    private final List<Object[]> warns = new ArrayList<>();
    private String listenedUid;
    private String problem;
    /** 앱을 처음 설치해 열었는지 (저장된 계정이 하나도 없었는지) */
    private final boolean freshInstall;

    static synchronized Repo get(Context context) {
        if (instance == null) instance = new Repo(context.getApplicationContext());
        return instance;
    }

    private Repo(Context context) {
        app = context;
        auth = FirebaseAuth.getInstance();
        db = FirebaseFirestore.getInstance();
        prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        freshInstall = auth.getCurrentUser() == null;
        auth.addAuthStateListener(a -> onAuthChanged());
    }

    /** Google 로그인/로그아웃으로 계정이 바뀌면 채팅 목록을 새 계정 것으로 다시 받습니다. */
    private void onAuthChanged() {
        String uid = uid();
        if (uid == null) {
            if (chatsReg != null) chatsReg.remove();
            chatsReg = null;
            stopBan();
            listenedUid = null;
            chats = new ArrayList<>();
            notifyListeners();
            start(); // 로그아웃하면 새 익명 계정으로 이어서 씁니다.
            return;
        }
        if (itemsReg == null) listenItems();
        if (!uid.equals(listenedUid)) {
            if (chatsReg != null) chatsReg.remove();
            chatsReg = null;
            chats = new ArrayList<>();
            listenChats();
        }
        if (noticeReg == null) listenNotice();
        if (pushEnabled()) {
            if (pushToken == null) {
                com.google.firebase.messaging.FirebaseMessaging.getInstance().getToken()
                        .addOnSuccessListener(this::onPushToken);
            } else savePushToken();
        }
        notifyListeners();
    }

    // ---- Google 로그인 (선택) ----

    /** 연결된 Google 계정 이메일. 익명으로만 쓰는 중이면 null */
    String googleEmail() {
        FirebaseUser u = auth.getCurrentUser();
        if (u == null) return null;
        for (UserInfo info : u.getProviderData()) {
            if (GoogleAuthProvider.PROVIDER_ID.equals(info.getProviderId())) {
                return info.getEmail() == null ? "Google 계정" : info.getEmail();
            }
        }
        return null;
    }

    private AuthCredential pendingGoogle;

    /**
     * 지금 익명 계정에 Google 계정을 연결합니다. 글과 대화가 그대로 남습니다.
     * 이미 다른 기기에서 쓰던 Google 계정이면 "collision"을 돌려주고, switchToGoogle()로 바꿀 수 있습니다.
     */
    void linkGoogle(String idToken, Callback<String> cb) {
        AuthCredential cred = GoogleAuthProvider.getCredential(idToken, null);
        pendingGoogle = cred;
        FirebaseUser u = auth.getCurrentUser();
        if (u == null) {
            auth.signInWithCredential(cred)
                    .addOnSuccessListener(r -> cb.done("signed_in", null))
                    .addOnFailureListener(e -> cb.done(null, "로그인하지 못했어요."));
            return;
        }
        u.linkWithCredential(cred)
                .addOnSuccessListener(r -> {
                    notifyListeners();
                    cb.done("linked", null);
                })
                .addOnFailureListener(e -> {
                    if (e instanceof FirebaseAuthUserCollisionException) cb.done("collision", null);
                    else cb.done(null, "로그인하지 못했어요. 잠시 뒤 다시 해 주세요.");
                });
    }

    void switchToGoogle(Callback<String> cb) {
        if (pendingGoogle == null) {
            cb.done(null, "다시 로그인해 주세요.");
            return;
        }
        auth.signInWithCredential(pendingGoogle)
                .addOnSuccessListener(r -> cb.done("signed_in", null))
                .addOnFailureListener(e -> cb.done(null, "로그인하지 못했어요."));
    }

    void signOut() {
        prefs.edit().remove("kakao_uid").apply();
        // 로그아웃한 계정의 알림이 이 휴대폰에 오지 않게 알림 주소를 먼저 지웁니다.
        dropPushToken(auth::signOut);
    }

    // ---- 카카오 로그인 (server/ 의 로그인 서버를 거칩니다) ----

    boolean kakaoLinked() {
        String uid = uid();
        return uid != null && uid.equals(prefs.getString("kakao_uid", null));
    }

    String lastLogin() {
        return prefs.getString("last_login", "");
    }

    void setLastLogin(String method) {
        prefs.edit().putString("last_login", method).apply();
    }

    /**
     * 카카오 액세스 토큰을 로그인 서버에 보내 Firebase 커스텀 토큰을 받아 로그인합니다.
     * 처음이면 지금 계정에 카카오가 연결되고("ok"), 다른 기기에서 쓰던 카카오 계정이면 그 계정으로 바뀝니다("switched").
     */
    void signInKakao(String kakaoAccessToken, Callback<String> cb) {
        FirebaseUser u = auth.getCurrentUser();
        com.google.android.gms.tasks.Task<String> idToken = u == null
                ? com.google.android.gms.tasks.Tasks.forResult("")
                : u.getIdToken(false).continueWith(t -> t.isSuccessful() && t.getResult() != null
                        ? t.getResult().getToken() : "");
        android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
        idToken.addOnCompleteListener(t -> new Thread(() -> {
            String error = null;
            JSONObject reply = null;
            try {
                JSONObject body = new JSONObject();
                body.put("accessToken", kakaoAccessToken);
                body.put("idToken", t.isSuccessful() && t.getResult() != null ? t.getResult() : "");
                reply = postJson(app.getString(R.string.auth_server_url) + "/auth/kakao", body);
            } catch (Exception e) {
                error = "카카오 로그인 서버에 연결하지 못했어요. 잠시 뒤 다시 해 주세요.";
            }
            JSONObject r = reply;
            String err = error;
            main.post(() -> {
                if (err != null || r == null || r.optString("customToken").isEmpty()) {
                    cb.done(null, err != null ? err : "카카오 계정을 확인하지 못했어요.");
                    return;
                }
                auth.signInWithCustomToken(r.optString("customToken"))
                        .addOnSuccessListener(x -> {
                            prefs.edit().putString("kakao_uid", uid()).apply();
                            setLastLogin("kakao");
                            notifyListeners();
                            cb.done(r.optBoolean("switched") ? "switched" : "ok", null);
                        })
                        .addOnFailureListener(e -> cb.done(null, "로그인하지 못했어요."));
            });
        }).start());
    }

    // ---- 서버 호출 (server/): 알림 보내기, 계정 삭제 ----

    /** 로그인 토큰을 붙여 서버를 부릅니다. cb는 화면 스레드에서 불립니다. */
    void callServer(String path, JSONObject body, Callback<JSONObject> cb) {
        FirebaseUser u = auth.getCurrentUser();
        String base = app.getString(R.string.auth_server_url);
        if (u == null || base.isEmpty()) {
            if (cb != null) cb.done(null, "서버에 연결하지 못했어요.");
            return;
        }
        android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
        u.getIdToken(false).addOnCompleteListener(t -> {
            String token = t.isSuccessful() && t.getResult() != null ? t.getResult().getToken() : null;
            if (token == null) {
                if (cb != null) cb.done(null, "서버에 연결하지 못했어요.");
                return;
            }
            new Thread(() -> {
                JSONObject reply = null;
                try {
                    JSONObject b = body == null ? new JSONObject() : new JSONObject(body.toString());
                    b.put("idToken", token);
                    reply = postJson(base + path, b);
                } catch (Exception ignored) {
                    // 아래에서 실패로 알립니다.
                }
                JSONObject r = reply;
                if (cb != null) main.post(() -> cb.done(r, r == null ? "서버에 연결하지 못했어요." : null));
            }).start();
        });
    }

    /** 새 메시지나 새 글을 상대·비슷한 글 주인에게 알려 달라고 서버에 부탁합니다. 실패해도 괜찮습니다. */
    private void notifyServer(String path, String key, String id) {
        try {
            callServer(path, new JSONObject().put(key, id), null);
        } catch (JSONException ignored) {
            // 문자열만 넣으므로 생기지 않습니다.
        }
    }

    /** 계정 삭제: 서버가 글·사진·보낸 메시지·문의·알림 주소와 계정을 지운 뒤, 이 휴대폰에서도 로그아웃합니다. */
    void deleteAccount(Callback<Boolean> cb) {
        callServer("/account/delete", null, (r, e) -> {
            if (r == null || !r.optBoolean("ok")) {
                cb.done(false, "삭제하지 못했어요. 잠시 뒤 다시 해 주세요.");
                return;
            }
            prefs.edit().remove("kakao_uid").remove("last_login").putBoolean("push_on", false).apply();
            try {
                com.google.firebase.messaging.FirebaseMessaging.getInstance().deleteToken();
            } catch (Exception ignored) {
                // 알림 주소는 서버에서 이미 지웠습니다.
            }
            pushToken = null;
            auth.signOut();
            cb.done(true, null);
        });
    }

    // ---- 알림 (사용자가 켰을 때만 이 휴대폰의 알림 주소를 pushTokens/{uid}에 저장) ----

    private String pushToken;
    /** 알림 주소를 저장해 둔 계정 */
    private String pushSavedFor;

    boolean pushEnabled() {
        return prefs.getBoolean("push_on", false);
    }

    /** 알림 켜기를 물어봤는지 (한 번만 물어봅니다) */
    boolean pushAsked() {
        return prefs.getBoolean("push_asked", false);
    }

    void setPushAsked() {
        prefs.edit().putBoolean("push_asked", true).apply();
    }

    void setPushEnabled(boolean on) {
        prefs.edit().putBoolean("push_on", on).putBoolean("push_asked", true).apply();
        if (on) {
            com.google.firebase.messaging.FirebaseMessaging.getInstance().getToken()
                    .addOnSuccessListener(this::onPushToken);
        } else {
            dropPushToken(() -> {
                try {
                    com.google.firebase.messaging.FirebaseMessaging.getInstance().deleteToken();
                } catch (Exception ignored) {
                    // 다음에 켜면 새 주소를 받습니다.
                }
                pushToken = null;
            });
        }
        notifyListeners();
    }

    /** 새 알림 주소를 받았거나 계정이 바뀌었을 때 지금 계정에 저장합니다. */
    void onPushToken(String token) {
        if (token == null || token.isEmpty()) return;
        pushToken = token;
        savePushToken();
    }

    private void savePushToken() {
        String me = uid();
        if (!pushEnabled() || pushToken == null || me == null) return;
        if (me.equals(pushSavedFor)) return;
        Map<String, Object> m = new HashMap<>();
        m.put("tokens", FieldValue.arrayUnion(pushToken));
        m.put("at", FieldValue.serverTimestamp());
        pushSavedFor = me;
        db.collection("pushTokens").document(me).set(m, SetOptions.merge())
                .addOnFailureListener(e -> {
                    if (me.equals(pushSavedFor)) pushSavedFor = null;
                });
    }

    /** 지금 계정에서 이 휴대폰의 알림 주소를 지운 뒤 then을 부릅니다. (3초 안에 안 끝나면 그냥 진행) */
    private void dropPushToken(Runnable then) {
        String me = uid();
        String token = pushToken;
        pushSavedFor = null;
        if (me == null || token == null) {
            then.run();
            return;
        }
        boolean[] done = {false};
        Runnable once = () -> {
            if (done[0]) return;
            done[0] = true;
            then.run();
        };
        android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
        main.postDelayed(once, 3000);
        db.collection("pushTokens").document(me).update("tokens", FieldValue.arrayRemove(token))
                .addOnCompleteListener(t -> main.post(once));
    }

    // ---- 공지 (config/notice, 관리자 페이지에서 올림) ----

    private ListenerRegistration noticeReg;
    private String noticeText = "";
    private long noticeAt;

    private void listenNotice() {
        noticeReg = db.collection("config").document("notice").addSnapshotListener((d, e) -> {
            if (e != null || d == null) {
                if (noticeReg != null) noticeReg.remove();
                noticeReg = null;
                return;
            }
            String text = d.exists() ? d.getString("text") : null;
            Timestamp at = d.exists() ? d.getTimestamp("at", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) : null;
            noticeText = text == null ? "" : text.trim();
            noticeAt = at == null ? 0 : at.toDate().getTime();
            notifyListeners();
        });
    }

    /** 올라와 있는 공지. 없으면 빈 문자열 */
    String notice() {
        return noticeText;
    }

    long noticeAt() {
        return noticeAt;
    }

    /** 아직 읽지 않은 새 공지가 있는지 */
    boolean hasNewNotice() {
        return !noticeText.isEmpty() && prefs.getLong("notice_seen", -1) != noticeAt;
    }

    void markNoticeSeen() {
        if (prefs.getLong("notice_seen", -1) == noticeAt) return;
        prefs.edit().putLong("notice_seen", noticeAt).apply();
        notifyListeners();
    }

    // ---- 문의하기 ----

    static final String[] INQUIRY_KINDS = {"질문", "계정 삭제 요청", "신고·제한 관련", "기타"};

    Query myInquiries() {
        return db.collection("inquiries").whereEqualTo("uid", uid());
    }

    /** 문의를 보냅니다. 도배 방지 한도에 걸리면 알리고 false */
    boolean sendInquiry(String kind, String text) {
        if (uid() == null) {
            fail("서버에 연결하는 중이에요. 잠시 뒤 다시 눌러 주세요.");
            return false;
        }
        Map<String, Object> lim;
        try {
            lim = limitUpdate("inq");
        } catch (LimitException e) {
            fail(e.getMessage());
            return false;
        }
        Map<String, Object> m = new HashMap<>();
        m.put("uid", uid());
        m.put("name", nickname());
        m.put("kind", kind);
        m.put("text", text);
        m.put("at", FieldValue.serverTimestamp());
        m.put("status", "open");
        WriteBatch batch = db.batch();
        batch.set(db.collection("inquiries").document(), m);
        batch.set(limitsRef(), lim, SetOptions.merge());
        batch.commit().addOnFailureListener(e -> fail("보내지 못했어요. 다시 시도해 주세요."));
        return true;
    }

    // ---- 오래된 내 글 확인 (30일) ----

    static final int OLD_DAYS = 30;

    /** 올린 지 30일이 지났는데 아직 '찾는 중/보관 중'인 내 글. 없으면 null */
    Report oldOwnItem() {
        String me = uid();
        long now = System.currentTimeMillis();
        for (Report r : items) {
            if (!r.isMine(me) || r.isResolved() || r.createdAt <= 0) continue;
            if (now - r.createdAt <= OLD_DAYS * DAY_MS) continue;
            if (prefs.getLong("old_" + r.id, 0) > now) continue;
            return r;
        }
        return null;
    }

    /** '아직이에요'를 누르면 2주 뒤에 다시 물어봅니다. */
    void snoozeOld(Report r) {
        prefs.edit().putLong("old_" + r.id, System.currentTimeMillis() + 14 * DAY_MS).apply();
        notifyListeners();
    }

    private static JSONObject postJson(String url, JSONObject body) throws Exception {
        java.net.HttpURLConnection c = (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
        // 무료 서버가 잠들어 있으면 깨어나는 데 30초 넘게 걸릴 수 있습니다.
        c.setConnectTimeout(70_000);
        c.setReadTimeout(70_000);
        c.setRequestMethod("POST");
        c.setDoOutput(true);
        c.setRequestProperty("content-type", "application/json");
        try (java.io.OutputStream out = c.getOutputStream()) {
            out.write(body.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }
        int code = c.getResponseCode();
        java.io.InputStream in = code < 400 ? c.getInputStream() : c.getErrorStream();
        StringBuilder s = new StringBuilder();
        if (in != null) {
            try (java.io.BufferedReader r = new java.io.BufferedReader(
                    new java.io.InputStreamReader(in, java.nio.charset.StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null) s.append(line);
            }
        }
        c.disconnect();
        if (code >= 400) throw new java.io.IOException("HTTP " + code);
        return new JSONObject(s.toString());
    }

    /** 처음 설치해 연 사람에게 한 번만 로그인 창을 보여 줍니다. 이미 쓰던 사람은 건너뜁니다. */
    boolean takeFirstRunLogin() {
        if (prefs.getBoolean("first_login_shown", false)) return false;
        prefs.edit().putBoolean("first_login_shown", true).apply();
        return freshInstall;
    }

    // ---- 이메일 계정 (자체 가입) ----

    /** 이메일 계정 주소. 이메일로 가입하지 않았으면 null */
    String accountEmail() {
        FirebaseUser u = auth.getCurrentUser();
        if (u == null) return null;
        for (UserInfo info : u.getProviderData()) {
            if (EmailAuthProvider.PROVIDER_ID.equals(info.getProviderId())) return u.getEmail();
        }
        return null;
    }

    boolean emailVerified() {
        FirebaseUser u = auth.getCurrentUser();
        return u != null && u.isEmailVerified();
    }

    /** 지금 계정에 이메일과 비밀번호를 연결해 가입하고 인증 메일을 보냅니다. 글과 대화는 그대로 남습니다. */
    void signUpEmail(String email, String password, Callback<String> cb) {
        auth.setLanguageCode("ko");
        FirebaseUser u = auth.getCurrentUser();
        com.google.android.gms.tasks.Task<AuthResult> task = u != null
                ? u.linkWithCredential(EmailAuthProvider.getCredential(email, password))
                : auth.createUserWithEmailAndPassword(email, password);
        task.addOnSuccessListener(r -> {
            FirebaseUser user = r.getUser();
            if (user != null) user.sendEmailVerification();
            notifyListeners();
            cb.done("sent", null);
        }).addOnFailureListener(e -> cb.done(null, authError(e)));
    }

    /**
     * 다른 기기에서 가입한 이메일 계정으로 로그인합니다. 인증을 마치지 않은 계정이면
     * 인증 메일을 다시 보내고 로그인하지 않습니다("unverified").
     */
    void signInEmail(String email, String password, Callback<String> cb) {
        auth.setLanguageCode("ko");
        auth.signInWithEmailAndPassword(email, password).addOnSuccessListener(r -> {
            FirebaseUser user = r.getUser();
            if (user != null && !user.isEmailVerified()) {
                user.sendEmailVerification();
                auth.signOut();
                cb.done("unverified", null);
            } else {
                cb.done("ok", null);
            }
        }).addOnFailureListener(e -> cb.done(null, authError(e)));
    }

    void resendVerification(Callback<String> cb) {
        FirebaseUser u = auth.getCurrentUser();
        if (u == null) return;
        auth.setLanguageCode("ko");
        u.sendEmailVerification()
                .addOnSuccessListener(x -> cb.done("sent", null))
                .addOnFailureListener(e -> cb.done(null, authError(e)));
    }

    /** 메일의 인증 링크를 눌렀는지 서버에서 다시 확인합니다. */
    void checkVerified(Callback<Boolean> cb) {
        FirebaseUser u = auth.getCurrentUser();
        if (u == null) return;
        u.reload().addOnCompleteListener(t -> {
            FirebaseUser fresh = auth.getCurrentUser();
            boolean ok = fresh != null && fresh.isEmailVerified();
            if (ok) fresh.getIdToken(true);
            notifyListeners();
            cb.done(ok, t.isSuccessful() ? null : "인터넷 연결을 확인해 주세요.");
        });
    }

    void changePassword(String current, String next, Callback<String> cb) {
        FirebaseUser u = auth.getCurrentUser();
        String email = accountEmail();
        if (u == null || email == null) return;
        u.reauthenticate(EmailAuthProvider.getCredential(email, current))
                .addOnSuccessListener(x -> u.updatePassword(next)
                        .addOnSuccessListener(y -> cb.done("ok", null))
                        .addOnFailureListener(e -> cb.done(null, authError(e))))
                .addOnFailureListener(e -> cb.done(null, e instanceof FirebaseTooManyRequestsException
                        ? authError(e) : "지금 비밀번호가 맞지 않아요."));
    }

    /** 가입 여부를 알려 주지 않도록, 결과와 상관없이 같은 안내를 보여 줍니다. */
    void sendPasswordReset(String email, Callback<String> cb) {
        auth.setLanguageCode("ko");
        auth.sendPasswordResetEmail(email).addOnCompleteListener(t -> {
            Exception e = t.getException();
            if (e instanceof FirebaseNetworkException || e instanceof FirebaseTooManyRequestsException) {
                cb.done(null, authError(e));
            } else {
                cb.done("sent", null);
            }
        });
    }

    static String authError(Exception e) {
        if (e instanceof FirebaseAuthUserCollisionException) return "이미 가입된 이메일이에요. '이메일로 로그인'을 눌러 주세요.";
        if (e instanceof FirebaseAuthWeakPasswordException) return "비밀번호가 너무 쉬워요. 8자 이상, 영문과 숫자를 섞어 주세요.";
        if (e instanceof FirebaseAuthInvalidCredentialsException || e instanceof FirebaseAuthInvalidUserException) {
            return "이메일이나 비밀번호가 맞지 않아요.";
        }
        if (e instanceof FirebaseTooManyRequestsException) return "너무 여러 번 시도했어요. 잠시 뒤 다시 해 주세요.";
        if (e instanceof FirebaseNetworkException) return "인터넷 연결을 확인해 주세요.";
        if (e instanceof FirebaseAuthRecentLoginRequiredException) return "보안을 위해 다시 로그인한 뒤 해 주세요.";
        return "처리하지 못했어요. 잠시 뒤 다시 해 주세요.";
    }

    // ---- 계정 ----

    String uid() {
        FirebaseUser u = auth.getCurrentUser();
        return u == null ? null : u.getUid();
    }

    /** 운영진처럼 보이는 이름. 관리자만 쓸 수 있어요. (서버 규칙도 같은 목록으로 막습니다) */
    private static final java.util.regex.Pattern RESERVED_NAME = java.util.regex.Pattern.compile("관리|운영|스태프|스탭|staff|admin|manager|moderator|operator|official|system|root|매니저|개발자|개발팀|공식|분실물센터|시스템|선생님|교사|교무");
    /** 욕설·성적인 말. 아무도 이름에 쓸 수 없어요. */
    private static final java.util.regex.Pattern BAD_NAME = java.util.regex.Pattern.compile("씨발|시발|씨바|씨빨|씨팔|시팔|ㅅㅂ|ㅆㅂ|병신|븅신|빙신|ㅂㅅ|개새끼|개새기|개색기|개색끼|새끼|색끼|좆|존나|졸라|ㅈㄴ|지랄|ㅈㄹ|미친|또라이|닥쳐|꺼져|엿먹어|염병|등신|썅|개같|니미|느금마|니애미|애미|애비|fuck|shit|bitch|섹스|쎅스|섹쓰|쎅쓰|ㅅㅅ|야동|자위|보지|자지|성기|음경|질싸|강간|성폭행|몸캠|꼬추|젖꼭지|sex|porn|dick|pussy|boob|nude|xxx");
    static final String BAD_NAME_MSG = "욕설이나 성적인 말이 들어간 이름은 쓸 수 없어요.";
    static final String RESERVED_NAME_MSG = "'관리자', '운영자', 'STAFF'처럼 운영진으로 보일 수 있는 이름은 쓸 수 없어요.";

    private static String normName(String n) {
        return n.toLowerCase(Locale.ROOT).replaceAll("[\\s\\d._~!@#*·-]", "");
    }

    static boolean isReservedName(String n) {
        return n != null && RESERVED_NAME.matcher(normName(n)).find();
    }

    static boolean isBadName(String n) {
        return n != null && BAD_NAME.matcher(normName(n)).find();
    }

    String nickname() {
        String n = prefs.getString("nickname", null);
        // 예전에 저장한 닉네임이 운영진 이름이면 새 익명 닉네임으로 바꿉니다.
        if (n != null && (isBadName(n) || (auth.getCurrentUser() != null && !isAdmin() && isReservedName(n)))) n = null;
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
            if (noticeReg == null) listenNotice();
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
                        // 오류가 나면 구독이 끊기므로 다음 start()에서 다시 엽니다.
                        if (itemsReg != null) itemsReg.remove();
                        itemsReg = null;
                        if (uid() != null) problem = "목록을 불러오지 못했어요. 인터넷 연결을 확인해 주세요.";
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
    /** 글 저장. 도배 방지 한도를 넘거나 사진 한도를 다 쓰면 cb에 안내 문구를 넘깁니다. */
    void saveItem(Report r, boolean isNew, String photo, Callback<Boolean> cb) {
        whenSignedIn(() -> {
            boolean upload = photo != null && !photo.isEmpty();
            List<String> kinds = new ArrayList<>();
            if (isNew) kinds.add("item");
            if (upload) kinds.add("pic");
            Map<String, Object> lim;
            try {
                lim = kinds.isEmpty() ? null : limitUpdate(kinds.toArray(new String[0]));
            } catch (LimitException e) {
                cb.done(false, e.getMessage());
                return;
            }
            DocumentReference ref = db.collection("items").document(r.id);
            Map<String, Object> m = r.toMap();
            m.put("updatedAt", FieldValue.serverTimestamp());
            if (isNew) {
                m.put("ownerUid", uid());
                m.put("createdAt", FieldValue.serverTimestamp());
            }
            DocumentReference photoRef = ref.collection("photo").document("main");
            if (upload) {
                // 사진은 서비스 전체 사진 수를 확인해야 해서 트랜잭션으로 씁니다.
                Map<String, Object> p = new HashMap<>();
                p.put("data", photo);
                commitWithPhoto(lim, tx -> {
                    if (isNew) tx.set(ref, m);
                    else tx.update(ref, m);
                    tx.set(photoRef, p);
                }, (ok, err) -> {
                    if (isNew && Boolean.TRUE.equals(ok)) notifyServer("/notify/item", "itemId", r.id);
                    cb.done(ok, err);
                });
                return;
            }
            WriteBatch batch = db.batch();
            if (isNew) batch.set(ref, m);
            else batch.update(ref, m);
            if (photo != null) batch.delete(photoRef);
            if (lim != null) batch.set(limitsRef(), lim, SetOptions.merge());
            batch.commit()
                    .addOnSuccessListener(x -> {
                        if (isNew) notifyServer("/notify/item", "itemId", r.id);
                    })
                    .addOnFailureListener(e -> fail("저장하지 못했어요. 다시 시도해 주세요."));
            cb.done(true, null);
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
        if (me == null) return;
        listenedUid = me;
        listenBan(me);
        chatsReg = db.collection("chats")
                .whereArrayContains("members", me)
                .addSnapshotListener((snap, e) -> {
                    if (e != null || snap == null || !me.equals(uid())) return;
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
                Map<String, Object> lim;
                try {
                    lim = limitUpdate("chat");
                } catch (LimitException ex) {
                    cb.done(null, ex.getMessage());
                    return;
                }
                // 서버에 대화방이 생긴 뒤에 열어야 메시지 목록을 볼 권한이 생깁니다.
                WriteBatch batch = db.batch();
                batch.set(ref, m);
                batch.set(limitsRef(), lim, SetOptions.merge());
                batch.commit()
                        .addOnSuccessListener(x -> cb.done(id, null))
                        .addOnFailureListener(e -> cb.done(null, "대화방을 만들지 못했어요. 인터넷 연결을 확인해 주세요."));
            }).addOnFailureListener(e -> cb.done(null, "인터넷 연결을 확인해 주세요."));
        });
    }

    /** 메시지를 보냅니다. 도배 방지 한도에 걸리면 알리고 false를 돌려줍니다. */
    boolean send(Chat chat, String type, String text, String image) {
        boolean photo = Message.IMAGE.equals(type);
        String bad = photo ? "" : badWordIn(text);
        if (!bad.isEmpty()) {
            fail(badWordMsg(bad, false));
            return false;
        }
        Map<String, Object> lim;
        try {
            lim = photo ? limitUpdate("msg", "pic") : limitUpdate("msg");
        } catch (LimitException e) {
            fail(e.getMessage());
            return false;
        }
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
        // 내가 메시지를 보냈다고 표시하면 상대도 이 대화에서 사진을 보낼 수 있어요. (자동 안내는 빼고)
        if (!Message.NOTICE.equals(type)) update.put(chat.mySentField(me), true);
        DocumentReference msgRef = ref.collection("messages").document();
        if (photo) {
            commitWithPhoto(lim, tx -> {
                tx.set(msgRef, msg);
                tx.update(ref, update);
            }, (ok, err) -> {
                if (!Boolean.TRUE.equals(ok)) fail(err != null ? err : "사진을 보내지 못했어요.");
                else notifyServer("/notify/message", "chatId", chat.id);
            });
            return true;
        }
        WriteBatch batch = db.batch();
        batch.set(msgRef, msg);
        batch.update(ref, update);
        batch.set(limitsRef(), lim, SetOptions.merge());
        batch.commit()
                .addOnSuccessListener(x -> notifyServer("/notify/message", "chatId", chat.id))
                .addOnFailureListener(e -> fail("메시지를 보내지 못했어요."));
        return true;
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

    /** 고른 대화에서 한 번에 나갑니다. (대화 정리) */
    void leaveAll(List<Chat> list, Callback<Boolean> cb) {
        WriteBatch batch = db.batch();
        for (Chat c : list) batch.update(chatRef(c.id), "leftBy", FieldValue.arrayUnion(uid()));
        batch.commit()
                .addOnSuccessListener(x -> cb.done(true, null))
                .addOnFailureListener(e -> cb.done(false, "나가지 못했어요. 잠시 뒤 다시 해 주세요."));
    }

    // ---- 운영자: 경고·제한·영구 추방, 글 삭제 (서버 규칙이 관리자 계정만 허용) ----

    /** 그 계정이 받은 경고·제한 기록 (오래된 것부터) */
    void loadSanctions(String targetUid, Callback<List<Map<String, Object>>> cb) {
        db.collection("sanctions").document(targetUid).get()
                .addOnSuccessListener(d -> {
                    List<Map<String, Object>> log = new ArrayList<>();
                    Object raw = d.exists() ? d.get("log") : null;
                    if (raw instanceof List) {
                        for (Object x : (List<?>) raw) {
                            if (!(x instanceof Map)) continue;
                            Map<String, Object> m = new HashMap<>();
                            for (Map.Entry<?, ?> e : ((Map<?, ?>) x).entrySet()) m.put(String.valueOf(e.getKey()), e.getValue());
                            log.add(m);
                        }
                    }
                    cb.done(log, null);
                })
                .addOnFailureListener(e -> cb.done(null, "기록을 불러오지 못했어요. 관리자 계정으로 로그인했는지 확인해 주세요."));
    }

    /**
     * 경고나 제한을 기록하고(본인에게 보임), 제한이면 bans 문서도 씁니다. level: warn | 1d | 7d | perm(영구 추방)
     * 영구 추방이면 추방 번호(A-000001부터 차례로)를 붙이고 추방 명단(expulsions)에 남겨요. 성공하면 추방 번호(아니면 "")를 돌려줍니다.
     */
    void applySanction(String targetUid, String level, String reason, List<Map<String, Object>> log, String nick, Callback<String> cb) {
        List<Map<String, Object>> next = new ArrayList<>(log.subList(Math.max(0, log.size() - 49), log.size()));
        Map<String, Object> entry = new HashMap<>();
        entry.put("kind", level);
        entry.put("reason", reason);
        entry.put("at", System.currentTimeMillis());
        entry.put("by", uid());
        next.add(entry);
        Map<String, Object> sanc = new HashMap<>();
        sanc.put("log", next);
        sanc.put("at", FieldValue.serverTimestamp());
        if ("perm".equals(level)) {
            DocumentReference counter = db.collection("config").document("expelCounter");
            String me = uid();
            db.runTransaction(tx -> {
                DocumentSnapshot c = tx.get(counter);
                Long cur = c.exists() ? c.getLong("n") : null;
                long n = (cur == null ? 0 : cur) + 1;
                String caseId = String.format(Locale.ROOT, "A-%06d", n);
                Map<String, Object> cnt = new HashMap<>();
                cnt.put("n", n);
                tx.set(counter, cnt);
                Map<String, Object> rec = new HashMap<>();
                rec.put("n", n);
                rec.put("uid", targetUid);
                rec.put("name", nick == null ? "" : nick.length() > 40 ? nick.substring(0, 40) : nick);
                rec.put("reason", reason);
                rec.put("at", FieldValue.serverTimestamp());
                rec.put("by", me);
                tx.set(db.collection("expulsions").document(caseId), rec);
                entry.put("caseId", caseId);
                tx.set(db.collection("sanctions").document(targetUid), sanc);
                Map<String, Object> ban = new HashMap<>();
                ban.put("reason", reason);
                ban.put("at", FieldValue.serverTimestamp());
                ban.put("by", me);
                ban.put("level", level);
                ban.put("caseId", caseId);
                tx.set(db.collection("bans").document(targetUid), ban);
                return caseId;
            }).addOnSuccessListener(caseId -> cb.done(caseId, null))
                    .addOnFailureListener(e -> cb.done(null, "처리하지 못했어요."));
            return;
        }
        WriteBatch batch = db.batch();
        batch.set(db.collection("sanctions").document(targetUid), sanc);
        if (!"warn".equals(level)) {
            Map<String, Object> ban = new HashMap<>();
            ban.put("reason", reason);
            ban.put("at", FieldValue.serverTimestamp());
            ban.put("by", uid());
            ban.put("level", level);
            long days = "1d".equals(level) ? 1 : 7;
            ban.put("until", new Timestamp(new java.util.Date(System.currentTimeMillis() + days * 86_400_000L)));
            batch.set(db.collection("bans").document(targetUid), ban);
        }
        batch.commit()
                .addOnSuccessListener(x -> cb.done("", null))
                .addOnFailureListener(e -> cb.done(null, "처리하지 못했어요."));
    }

    /** 관리자가 글을 지웁니다. 지우기 전에 글과 사진을 운영자 보관함(vault)에 남겨요. (웹 관리자 페이지와 같은 모양) */
    void adminDeleteItem(Report r, Callback<Boolean> cb) {
        DocumentReference vault = db.collection("vault").document("i_" + r.id);
        DocumentReference ref = db.collection("items").document(r.id);
        Runnable delete = () -> {
            WriteBatch batch = db.batch();
            batch.delete(ref.collection("photo").document("main"));
            batch.delete(ref);
            batch.commit()
                    .addOnSuccessListener(x -> cb.done(true, null))
                    .addOnFailureListener(e -> cb.done(false, "삭제하지 못했어요."));
        };
        vault.get().addOnSuccessListener(v -> {
            if (v.exists()) {
                vault.update("whys", FieldValue.arrayUnion("item-deleted"))
                        .addOnSuccessListener(x -> delete.run())
                        .addOnFailureListener(e -> cb.done(false, "보관함에 남기지 못해서 지우지 않았어요."));
                return;
            }
            loadPhoto(r.id, (photo, err) -> {
                if (err != null && r.hasPhoto) {
                    cb.done(false, "사진을 불러오지 못해서 지우지 않았어요.");
                    return;
                }
                String image = photo == null ? "" : photo;
                Map<String, Object> e = new HashMap<>();
                e.put("kind", "item");
                e.put("cat", "item");
                e.put("hasImage", !image.isEmpty());
                e.put("whys", Collections.singletonList("item-deleted"));
                e.put("itemId", r.id);
                e.put("itemName", r.name);
                e.put("itemKind", r.kind);
                e.put("sender", r.ownerUid);
                e.put("senderName", r.ownerName);
                StringBuilder text = new StringBuilder();
                if (!r.place.isEmpty()) text.append(r.placeTitle()).append(": ").append(r.place).append('\n');
                if (!r.date.isEmpty()) text.append(r.dateTitle()).append(": ").append(r.date).append('\n');
                if (!r.storage.isEmpty()) text.append("맡긴 곳: ").append(r.storage).append('\n');
                if (!r.detail.isEmpty()) text.append("특징: ").append(r.detail);
                e.put("text", text.toString().trim());
                e.put("image", image);
                e.put("at", r.createdAt);
                Map<String, Object> item = new HashMap<>();
                item.put("category", r.category);
                item.put("place", r.place);
                item.put("date", r.date);
                item.put("storage", r.storage);
                item.put("detail", r.detail);
                item.put("status", r.status);
                e.put("item", item);
                e.put("savedAt", FieldValue.serverTimestamp());
                e.put("savedBy", uid());
                vault.set(e)
                        .addOnSuccessListener(x -> delete.run())
                        .addOnFailureListener(ex -> cb.done(false, "보관함에 남기지 못해서 지우지 않았어요."));
            });
        }).addOnFailureListener(e -> cb.done(false, "보관함을 확인하지 못해서 지우지 않았어요."));
    }

    // ---- 이용 제한, 관리자 ----

    static final String BANNED_TEXT = "운영자가 이 계정의 이용을 제한했어요. 글을 올리거나 채팅할 수 없어요.";
    /** 관리자 계정(인증된 이메일)의 해시. 실제 권한은 서버 규칙이 확인하고, 앱은 관리자 메뉴를 보일지만 정합니다. */
    private static final String[] ADMIN_HASHES = {"45f11a86004acc099565e8f3462b54ead74a417eeaeb31146d917a5d6f2c4be6"};
    static final String ADMIN_URL = "https://eunyool10.github.io/changui-lost-found/app/#/admin";

    private void listenBan(String me) {
        stopBan();
        limitsReg = db.collection("limits").document(me).addSnapshotListener((d, e) -> {
            if (e != null || d == null || !me.equals(uid())) return;
            Map<String, Object> m = d.exists() ? d.getData(DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) : null;
            limits = m == null ? new HashMap<>() : m;
        });
        banReg = db.collection("bans").document(me).addSnapshotListener((d, e) -> {
            if (e != null || d == null || !me.equals(uid())) return;
            String reason = d.exists() ? d.getString("reason") : null;
            String next = d.exists() ? (reason == null || reason.isEmpty() ? "운영 정책 위반" : reason) : "";
            com.google.firebase.Timestamp until = d.exists() ? d.getTimestamp("until") : null;
            long nextUntil = until == null ? 0 : until.toDate().getTime();
            String level = d.exists() ? d.getString("level") : null;
            String nextLevel = d.exists() ? (level == null || level.isEmpty() ? "perm" : level) : "";
            String cid = d.exists() ? d.getString("caseId") : null;
            String nextCase = cid == null ? "" : cid;
            boolean first = !banKnown;
            banKnown = true;
            if (!first && next.equals(banned) && nextUntil == bannedUntil && nextLevel.equals(bannedLevel)
                    && nextCase.equals(bannedCase)) return;
            boolean wasExpelled = expelled();
            banned = next;
            bannedUntil = nextUntil;
            bannedLevel = nextLevel;
            bannedCase = nextCase;
            // 영구 추방이면 다른 화면을 모두 닫고 '영구 추방되었습니다.' 화면만 보여 줍니다.
            if (expelled() && !wasExpelled) ExpelledActivity.show(app);
            // 기간이 끝나면 화면을 다시 그려 제한 안내를 없앱니다.
            long left = bannedUntil - System.currentTimeMillis();
            if (left > 0 && left < 7L * 86_400_000L) new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(this::notifyListeners, left + 1000);
            notifyListeners();
        });
        sanctionReg = db.collection("sanctions").document(me).addSnapshotListener((d, e) -> {
            if (e != null || d == null || !me.equals(uid())) return;
            warns.clear();
            Object log = d.exists() ? d.get("log") : null;
            if (log instanceof List) {
                for (Object x : (List<?>) log) {
                    if (!(x instanceof Map)) continue;
                    Map<?, ?> m = (Map<?, ?>) x;
                    if (!"warn".equals(m.get("kind"))) continue;
                    Object reason = m.get("reason"), at = m.get("at");
                    warns.add(new Object[] {reason instanceof String && !((String) reason).isEmpty() ? reason : "운영 정책 위반",
                            at instanceof Number ? ((Number) at).longValue() : 0L});
                }
            }
            notifyListeners();
        });
    }

    private void stopBan() {
        if (banReg != null) banReg.remove();
        banReg = null;
        banned = "";
        bannedUntil = 0;
        bannedLevel = "";
        banKnown = false;
        bannedCase = "";
        if (sanctionReg != null) sanctionReg.remove();
        sanctionReg = null;
        warns.clear();
        if (limitsReg != null) limitsReg.remove();
        limitsReg = null;
        limits = new HashMap<>();
    }

    /** 이용 제한 사유. 제한되지 않았거나 기간이 끝났으면 빈 문자열 */
    String bannedReason() {
        if (bannedUntil > 0 && System.currentTimeMillis() >= bannedUntil) return "";
        return banned;
    }

    /** 제한이 끝나는 시각(ms). 운영자가 풀 때까지면 0 */
    long bannedUntil() {
        return bannedUntil;
    }

    /** 영구 추방된 계정인지 (기간 없는 'perm' 제한). 앱 화면을 아예 볼 수 없어요. */
    boolean expelled() {
        return !banned.isEmpty() && "perm".equals(bannedLevel) && bannedUntil == 0;
    }

    /** 추방 사유 */
    String bannedReasonText() {
        return banned;
    }

    boolean banKnown() {
        return banKnown;
    }

    /** 영구 추방 번호 (이의신청할 때 적는 번호), 없으면 "" */
    String bannedCase() {
        return bannedCase;
    }

    static String whenText(long millis) {
        return Dates.brief(millis) + " " + Ui.clock(millis);
    }

    /** 제한 안내 문장. 기간이 있으면 언제까지인지 알려 줍니다. */
    String bannedText() {
        return bannedUntil > 0
                ? "운영자가 이 계정의 이용을 " + whenText(bannedUntil) + "까지 제한했어요. 그때까지 글을 올리거나 채팅할 수 없어요."
                : BANNED_TEXT;
    }

    /** 이용이 제한된 계정이면 알리고 true를 돌려줍니다. */
    boolean blockedByBan() {
        if (bannedReason().isEmpty()) return false;
        fail(bannedText());
        return true;
    }

    /** 최근 30일 안에 받은 마지막 경고 [사유, 시각], 없으면 null */
    Object[] recentWarning() {
        if (warns.isEmpty()) return null;
        Object[] w = warns.get(warns.size() - 1);
        return System.currentTimeMillis() - (long) w[1] < 30L * 86_400_000L ? w : null;
    }

    /** 아직 보여 주지 않은 새 경고가 있으면 돌려주고 본 것으로 표시합니다. */
    Object[] takeNewWarning() {
        if (warns.isEmpty() || uid() == null) return null;
        Object[] w = warns.get(warns.size() - 1);
        String key = "warn_seen_" + uid();
        if ((long) w[1] <= prefs.getLong(key, 0)) return null;
        prefs.edit().putLong(key, (long) w[1]).apply();
        return w;
    }

    // ---- 욕설 자동 차단, 채팅 사진은 로그인한 계정만 ----

    /** 메시지와 글에 쓸 수 없는 말 (서버 규칙 hasBadWord와 같은 목록). 띄어쓰기는 그대로 둬서 '보지 마', '새끼손가락' 같은 말은 통과 */
    private static final java.util.regex.Pattern BAD_WORD = java.util.regex.Pattern.compile("씨발|씨빨|씨팔|시팔|시발[^점]|ㅅㅂ|ㅆㅂ|병신|븅신|빙신|ㅂㅅ|ㅄ|개새끼|개새기|개색기|개색끼|새끼[^손발줄]|색끼|좆|존나|ㅈㄴ|지랄|ㅈㄹ|미친놈|미친년|또라이|엿먹어|염병|등신|썅|개같|느금마|니애미|fuck|shit|bitch|섹스|쎅스|섹쓰|쎅쓰|야동|질싸|강간|성폭행|몸캠|꼬추|젖꼭지|porn|pussy");

    /** 쓸 수 없는 말이 있으면 그 말을, 없으면 빈 문자열을 돌려줍니다. */
    static String badWordIn(String... texts) {
        for (String t : texts) {
            if (t == null || t.isEmpty()) continue;
            String n = t.toLowerCase(Locale.ROOT).replaceAll("[\\d._~!@#%&*+=,?/|:;·ㆍ-]", "").replaceAll("\\s+", " ") + " ";
            java.util.regex.Matcher m = BAD_WORD.matcher(n);
            if (m.find()) {
                String w = m.group();
                return w.startsWith("시발") || w.startsWith("새끼") ? w.substring(0, 2) : w;
            }
        }
        return "";
    }

    static String badWordMsg(String word, boolean post) {
        return "'" + word + "' 같은 욕설이나 성적인 말은 " + (post ? "올릴 수 없어요. 고쳐서 다시 올려 주세요." : "보낼 수 없어요. 고쳐서 다시 보내 주세요.");
    }

    /** 채팅 사진을 보낼 수 있는지: 0 보낼 수 있음, 1 로그인 필요, 2 이메일 인증 필요 */
    int photoGate() {
        FirebaseUser u = auth.getCurrentUser();
        if (u == null || u.isAnonymous()) return 1;
        if (u.isEmailVerified() || googleEmail() != null || accountEmail() == null) return 0;
        return 2;
    }

    /** 다른 곳에서 인증 메일의 링크를 눌렀을 수 있어, 계정 정보를 새로 받아 사진을 보낼 수 있는지 다시 확인합니다. */
    void recheckPhotoGate(Callback<Integer> cb) {
        FirebaseUser u = auth.getCurrentUser();
        if (u == null) {
            cb.done(1, null);
            return;
        }
        u.reload().addOnCompleteListener(t -> {
            FirebaseUser f = auth.getCurrentUser();
            if (f != null && f.isEmailVerified()) f.getIdToken(true).addOnCompleteListener(x -> cb.done(photoGate(), null));
            else cb.done(photoGate(), null);
        });
    }

    boolean isAdmin() {
        FirebaseUser u = auth.getCurrentUser();
        if (u == null || u.isAnonymous() || !u.isEmailVerified() || u.getEmail() == null) return false;
        try {
            byte[] h = java.security.MessageDigest.getInstance("SHA-256")
                    .digest(("lostfound:" + u.getEmail().toLowerCase(Locale.ROOT)).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();
            for (byte b : h) hex.append(String.format(Locale.ROOT, "%02x", b));
            for (String a : ADMIN_HASHES) if (a.equals(hex.toString())) return true;
        } catch (java.security.NoSuchAlgorithmException ignored) {
            // 모든 Android 기기에 SHA-256이 있습니다.
        }
        return false;
    }

    /** 신고는 관리자 페이지에서 처리합니다. 대화 신고면 관리자 페이지에 '신고됨'으로 보이게 표시도 남깁니다. */
    boolean report(String targetUid, String itemId, String chatId, String reason, String detail) {
        return report(targetUid, itemId, chatId, reason, detail, null);
    }

    /** hidePhoto: 받은 사진을 신고하면서 바로 가릴 메시지 id (없으면 null) */
    boolean report(String targetUid, String itemId, String chatId, String reason, String detail, String hidePhoto) {
        Map<String, Object> lim;
        try {
            lim = limitUpdate("rep");
        } catch (LimitException e) {
            fail(e.getMessage());
            return false;
        }
        Map<String, Object> m = new HashMap<>();
        m.put("reporterUid", uid());
        m.put("targetUid", targetUid);
        m.put("itemId", itemId);
        m.put("chatId", chatId);
        m.put("reason", reason);
        m.put("detail", detail);
        m.put("at", FieldValue.serverTimestamp());
        WriteBatch batch = db.batch();
        DocumentReference repRef = db.collection("abuseReports").document();
        batch.set(repRef, m);
        batch.set(limitsRef(), lim, SetOptions.merge());
        if (hidePhoto != null && chatId != null && !chatId.isEmpty()) {
            Map<String, Object> hide = new HashMap<>();
            hide.put("hidden", true);
            hide.put("hiddenBy", uid());
            hide.put("hiddenAt", FieldValue.serverTimestamp());
            batch.update(chatRef(chatId).collection("messages").document(hidePhoto), hide);
        }
        // 서버가 신고된 글·사진을 운영자 보관함에 남기고, 대화 신고면 여러 명의 신고가 쌓였는지 확인합니다.
        // (서로 다른 3명이면 24시간 자동 제한)
        batch.commit()
                .addOnSuccessListener(x -> notifyServer("/report/check", "reportId", repRef.getId()))
                .addOnFailureListener(e -> fail("신고를 보내지 못했어요."));
        if (chatId != null && !chatId.isEmpty()) {
            Map<String, Object> mark = new HashMap<>();
            mark.put("at", FieldValue.serverTimestamp());
            // 이미 표시된 대화면 서버가 거절하지만 괜찮습니다.
            db.collection("reportedChats").document(chatId).set(mark);
        }
        return true;
    }

    /** 가입·첫 로그인 때 동의한 약관 버전을 남깁니다. (기록에 실패해도 가입은 그대로) */
    void recordConsent(String method) {
        String me = uid();
        if (me == null) return;
        DocumentReference ref = db.collection("consents").document(me);
        ref.get().addOnSuccessListener(d -> {
            if (d.exists() && Legal.VERSION.equals(d.getString("terms"))) return;
            Map<String, Object> m = new HashMap<>();
            m.put("terms", Legal.VERSION);
            m.put("privacy", Legal.VERSION);
            m.put("age14", "email".equals(method));
            m.put("method", method);
            m.put("at", FieldValue.serverTimestamp());
            ref.set(m);
        });
    }

    // ---- 도배 방지: 계정별 사용 기록 (서버 규칙과 같은 값) ----

    static final class LimitException extends Exception {
        LimitException(String message) {
            super(message);
        }
    }

    interface TxWrites {
        void write(Transaction tx);
    }

    private static final long DAY_MS = 86_400_000L;
    /** 휴대폰 시계가 조금 틀려도 되게 두는 여유 */
    private static final long CLOCK_SKEW = 120_000L;
    private static final int PHOTO_CAP = 200;
    static final String PHOTO_CAP_MSG = "오늘은 학교 전체 사진 한도를 다 썼어요. 사진 없이 올리거나 내일 다시 올려 주세요.";
    /** 종류별 {간격 ms, 하루 횟수, 간격 안내, 횟수 안내} */
    private static final Map<String, Object[]> LIMITS = new HashMap<>();
    static {
        LIMITS.put("item", new Object[] {30_000L, 10, "글은 30초에 한 번 올릴 수 있어요. 잠시 뒤 다시 올려 주세요.", "글은 하루에 10개까지 올릴 수 있어요."});
        LIMITS.put("chat", new Object[] {5_000L, 30, "잠시 뒤 다시 눌러 주세요.", "새 대화는 하루에 30개까지 시작할 수 있어요."});
        LIMITS.put("msg", new Object[] {0L, 500, "", "메시지는 하루에 500개까지 보낼 수 있어요."});
        LIMITS.put("pic", new Object[] {10_000L, 30, "사진은 10초에 한 장씩 올릴 수 있어요.", "사진은 하루에 30장까지 올릴 수 있어요."});
        LIMITS.put("rep", new Object[] {10_000L, 20, "신고는 10초에 한 번 할 수 있어요.", "신고는 하루에 20번까지 할 수 있어요."});
        LIMITS.put("inq", new Object[] {30_000L, 5, "문의는 30초에 한 번 보낼 수 있어요.", "문의는 하루에 5번까지 보낼 수 있어요."});
    }

    private static long ms(Object v) {
        return v instanceof Timestamp ? ((Timestamp) v).toDate().getTime() : 0L;
    }

    private DocumentReference limitsRef() {
        return db.collection("limits").document(uid());
    }

    /** kinds 기록을 1씩 올리는 값. 간격이나 하루 횟수를 넘으면 LimitException */
    Map<String, Object> limitUpdate(String... kinds) throws LimitException {
        long now = System.currentTimeMillis();
        Map<String, Object> data = new HashMap<>();
        for (String k : kinds) {
            Object[] c = LIMITS.get(k);
            long gap = (Long) c[0];
            int cap = (Integer) c[1];
            long at = ms(limits.get(k + "At"));
            long win = ms(limits.get(k + "Win"));
            Object nv = limits.get(k + "N");
            long n = nv instanceof Number ? ((Number) nv).longValue() : 0;
            if (at > 0 && gap > 0 && now < at + gap) throw new LimitException((String) c[2]);
            data.put(k + "At", FieldValue.serverTimestamp());
            if (win == 0 || now > win + DAY_MS + CLOCK_SKEW) {
                data.put(k + "Win", FieldValue.serverTimestamp());
                data.put(k + "N", 1);
            } else if (n >= cap) {
                throw new LimitException((String) c[3]);
            } else {
                data.put(k + "N", FieldValue.increment(1));
            }
        }
        return data;
    }

    /** 사진을 올리는 쓰기: 서비스 전체 사진 수를 확인해 1 올리고, 내 기록과 나머지를 함께 씁니다. */
    private void commitWithPhoto(Map<String, Object> lim, TxWrites writes, Callback<Boolean> cb) {
        DocumentReference stats = db.collection("stats").document("photos");
        db.runTransaction((Transaction.Function<Void>) tx -> {
            DocumentSnapshot s = tx.get(stats);
            long win = s.exists() ? ms(s.getTimestamp("win")) : 0;
            Object nv = s.exists() ? s.get("n") : null;
            long n = nv instanceof Number ? ((Number) nv).longValue() : 0;
            if (win == 0 || System.currentTimeMillis() > win + DAY_MS + CLOCK_SKEW) {
                Map<String, Object> fresh = new HashMap<>();
                fresh.put("win", FieldValue.serverTimestamp());
                fresh.put("n", 1);
                tx.set(stats, fresh);
            } else if (n >= PHOTO_CAP) {
                throw new FirebaseFirestoreException(PHOTO_CAP_MSG, FirebaseFirestoreException.Code.OUT_OF_RANGE);
            } else {
                tx.update(stats, "n", n + 1);
            }
            tx.set(limitsRef(), lim, SetOptions.merge());
            writes.write(tx);
            return null;
        }).addOnSuccessListener(x -> cb.done(true, null))
                .addOnFailureListener(e -> cb.done(false, PHOTO_CAP_MSG.equals(e.getMessage()) ? PHOTO_CAP_MSG : null));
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

    /** 1.0 신고를 올립니다. 도배 방지 간격 때문에 한 번에 하나씩 올리고, 남은 것은 다음에 다시 물어봅니다. */
    void uploadLegacy(List<Report> list) {
        if (list.isEmpty()) {
            clearLegacy();
            return;
        }
        Report r = list.get(0);
        r.id = newItemId();
        r.ownerName = nickname();
        if (r.category.isEmpty()) r.category = "기타";
        saveItem(r, true, null, (ok, err) -> {
            if (!Boolean.TRUE.equals(ok)) {
                if (err != null) fail(err);
                return;
            }
            SharedPreferences p = app.getSharedPreferences(V1_PREFS, Context.MODE_PRIVATE);
            try {
                JSONArray a = new JSONArray(p.getString(V1_KEY, "[]"));
                a.remove(0);
                if (a.length() == 0) p.edit().remove(V1_KEY).apply();
                else p.edit().putString(V1_KEY, a.toString()).apply();
            } catch (JSONException e) {
                clearLegacy();
            }
        });
    }

    void clearLegacy() {
        app.getSharedPreferences(V1_PREFS, Context.MODE_PRIVATE).edit().remove(V1_KEY).apply();
    }

    private static String clip(String s, int max) {
        s = s == null ? "" : s.trim();
        return s.length() > max ? s.substring(0, max) : s;
    }
}
