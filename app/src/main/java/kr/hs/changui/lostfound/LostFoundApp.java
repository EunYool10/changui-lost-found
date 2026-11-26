package kr.hs.changui.lostfound;

import android.app.Application;

import com.kakao.sdk.common.KakaoSdk;

public class LostFoundApp extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        String kakaoKey = getString(R.string.kakao_native_app_key);
        if (!kakaoKey.isEmpty()) KakaoSdk.init(this, kakaoKey);
        PushService.createChannels(this);
    }

    static boolean kakaoReady(android.content.Context c) {
        return !c.getString(R.string.kakao_native_app_key).isEmpty()
                && !c.getString(R.string.auth_server_url).isEmpty();
    }
}
