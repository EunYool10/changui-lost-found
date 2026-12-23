package kr.hs.changui.lostfound;

import android.app.Application;

public class LostFoundApp extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        PushService.createChannels(this);
    }
}
