package kr.hs.changui.lostfound;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.NotificationManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.provider.Settings;

/** 알림 켜기: 먼저 무엇을 저장하는지 설명하고, 동의하면 Android 13부터는 알림 권한도 요청합니다. */
final class Push {
    static final int REQ_NOTIFY = 41;
    private static final String PERMISSION = "android.permission.POST_NOTIFICATIONS";

    private Push() {}

    /** 아직 물어본 적이 없으면 한 번만 알림을 켤지 물어봅니다. why: 지금 알림이 쓸모 있는 이유 */
    static void offer(Activity a, String why) {
        Repo repo = Repo.get(a);
        if (repo.pushAsked() || repo.pushEnabled()) return;
        repo.setPushAsked();
        ask(a, why);
    }

    static void ask(Activity a, String why) {
        if (a.isFinishing() || a.isDestroyed()) return;
        new AlertDialog.Builder(a)
                .setTitle("알림을 받을까요?")
                .setMessage((why == null ? "" : why + "\n\n")
                        + "새 메시지, 내 글과 비슷한 물건, 문의 답변이 오면 알려 드려요. "
                        + "알림을 켜면 이 휴대폰의 알림 주소를 저장하고, 끄거나 로그아웃하면 지워요. "
                        + "'이용 방법' 탭에서 언제든 바꿀 수 있어요.")
                .setPositiveButton("켜기", (d, w) -> turnOn(a))
                .setNegativeButton("나중에", null)
                .show();
    }

    private static void turnOn(Activity a) {
        if (Build.VERSION.SDK_INT >= 33 && a.checkSelfPermission(PERMISSION) != PackageManager.PERMISSION_GRANTED) {
            a.requestPermissions(new String[] {PERMISSION}, REQ_NOTIFY);
            return;
        }
        enabled(a);
    }

    private static void enabled(Activity a) {
        Repo.get(a).setPushEnabled(true);
        changed(a);
        if (systemOff(a)) {
            Ui.toast(a, "휴대폰 설정에서 이 앱의 알림이 꺼져 있어요. 설정에서 켜 주세요.");
            openSettings(a);
        } else {
            Ui.toast(a, "알림을 켰어요.");
        }
    }

    /** 각 화면의 onRequestPermissionsResult에서 부릅니다. */
    static void onResult(Activity a, int requestCode, int[] results) {
        if (requestCode != REQ_NOTIFY) return;
        if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) {
            enabled(a);
        } else {
            Ui.toast(a, "알림을 허용하지 않았어요. 나중에 '이용 방법' 탭의 '새 메시지 알림'에서 다시 켤 수 있어요.");
        }
    }

    /** 앱에서는 켰지만 휴대폰 설정에서 이 앱 알림이 꺼져 있는지 */
    static boolean systemOff(Activity a) {
        NotificationManager nm = a.getSystemService(NotificationManager.class);
        return nm != null && !nm.areNotificationsEnabled();
    }

    static void openSettings(Activity a) {
        try {
            Intent i = Build.VERSION.SDK_INT >= 26
                    ? new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, a.getPackageName())
                    : new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:" + a.getPackageName()));
            a.startActivity(i);
        } catch (Exception ignored) {
            // 설정 화면이 없는 기기
        }
    }

    /** 켜고 끈 뒤 '이용 방법' 탭의 스위치를 바로 맞춥니다. */
    private static void changed(Activity a) {
        if (a instanceof MainActivity) ((MainActivity) a).onPushChanged();
    }

    /** 이용 방법 탭의 '새 메시지 알림' 줄을 눌렀을 때 */
    static void toggle(Activity a) {
        Repo repo = Repo.get(a);
        if (!repo.pushEnabled()) {
            ask(a, null);
            return;
        }
        if (systemOff(a)) {
            openSettings(a);
            return;
        }
        new AlertDialog.Builder(a)
                .setTitle("알림을 끌까요?")
                .setMessage("새 메시지와 비슷한 물건, 문의 답변 알림이 오지 않아요. 이 휴대폰의 알림 주소도 지워요.")
                .setPositiveButton("끄기", (d, w) -> {
                    repo.setPushEnabled(false);
                    changed(a);
                    Ui.toast(a, "알림을 껐어요.");
                })
                .setNegativeButton("취소", null)
                .show();
    }

    /** '이용 방법' 탭에 보일 지금 상태 */
    static String status(Activity a) {
        if (!Repo.get(a).pushEnabled()) return "꺼짐";
        return systemOff(a) ? "휴대폰 설정에서 꺼짐" : "켜짐";
    }
}
