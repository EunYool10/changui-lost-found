package kr.hs.changui.lostfound;

import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

import com.google.firebase.messaging.FirebaseMessagingService;
import com.google.firebase.messaging.RemoteMessage;

import java.util.Map;

/**
 * 서버(server/)가 보내는 알림을 받습니다.
 * 앱이 꺼져 있거나 뒤에 있으면 휴대폰이 알림을 직접 띄우고, 앱을 보고 있을 때만 여기서 띄웁니다.
 */
public class PushService extends FirebaseMessagingService {
    static final String CH_CHAT = "chat";
    static final String CH_MATCH = "match";
    static final String CH_INQUIRY = "inquiry";

    /** 알림을 누르면 MainActivity가 받는 값 (서버가 보내는 data와 같은 이름) */
    static final String EXTRA_TYPE = "type";
    static final String EXTRA_CHAT_ID = "chatId";
    static final String EXTRA_ITEM_ID = "itemId";
    static final String EXTRA_INQUIRY_ID = "inquiryId";

    @Override
    public void onNewToken(String token) {
        Repo.get(this).onPushToken(token);
    }

    @Override
    public void onMessageReceived(RemoteMessage message) {
        Map<String, String> data = message.getData();
        String type = data.get(EXTRA_TYPE);
        String chatId = data.get(EXTRA_CHAT_ID);
        // 지금 그 대화방을 보고 있으면 알림을 띄우지 않습니다.
        if (chatId != null && chatId.equals(ChatActivity.openChatId)) return;
        if (!Repo.get(this).pushEnabled()) return;
        RemoteMessage.Notification n = message.getNotification();
        String title = n != null && n.getTitle() != null ? n.getTitle() : getString(R.string.app_name);
        String body = n != null && n.getBody() != null ? n.getBody() : "";
        String channel = data.get("channel");
        if (channel == null) channel = CH_CHAT;
        String tag = data.get("tag");
        show(this, channel, tag, title, body, data);
    }

    @SuppressWarnings("deprecation")
    static void show(Context c, String channel, String tag, String title, String body, Map<String, String> data) {
        Intent open = new Intent(c, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        for (String k : new String[] {EXTRA_TYPE, EXTRA_CHAT_ID, EXTRA_ITEM_ID, EXTRA_INQUIRY_ID}) {
            if (data.get(k) != null) open.putExtra(k, data.get(k));
        }
        int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0);
        PendingIntent pi = PendingIntent.getActivity(c, (tag == null ? title : tag).hashCode(), open, flags);
        android.app.Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new android.app.Notification.Builder(c, channel)
                : new android.app.Notification.Builder(c);
        b.setSmallIcon(R.drawable.ic_notify)
                .setColor(c.getColor(R.color.accent))
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(new android.app.Notification.BigTextStyle().bigText(body))
                .setAutoCancel(true)
                .setContentIntent(pi);
        if (Build.VERSION.SDK_INT < 26) b.setPriority(android.app.Notification.PRIORITY_HIGH)
                .setDefaults(android.app.Notification.DEFAULT_ALL);
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (nm == null) return;
        try {
            nm.notify(tag, 0, b.build());
        } catch (SecurityException ignored) {
            // 알림 권한이 없으면 띄우지 않습니다.
        }
    }

    /** 대화방을 열면 그 대화의 알림을 지웁니다. 서버 알림도 같은 tag(대화방 id)로 옵니다. */
    static void cancel(Context c, String tag) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (nm != null) nm.cancel(tag, 0);
    }

    /** 알림 종류. Android 8.0부터는 설정에서 종류별로 켜고 끌 수 있습니다. */
    static void createChannels(Context c) {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (nm == null) return;
        nm.createNotificationChannel(channel(CH_CHAT, "채팅 메시지", "내 대화방에 새 메시지가 오면 알려요.", NotificationManager.IMPORTANCE_HIGH));
        nm.createNotificationChannel(channel(CH_MATCH, "비슷한 물건", "내 글과 비슷한 분실물·습득물이 올라오면 알려요.", NotificationManager.IMPORTANCE_DEFAULT));
        nm.createNotificationChannel(channel(CH_INQUIRY, "문의 답변", "보낸 문의에 답변이 오면 알려요.", NotificationManager.IMPORTANCE_DEFAULT));
    }

    private static android.app.NotificationChannel channel(String id, String name, String desc, int importance) {
        android.app.NotificationChannel ch = new android.app.NotificationChannel(id, name, importance);
        ch.setDescription(desc);
        return ch;
    }
}
