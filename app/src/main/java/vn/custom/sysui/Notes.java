package vn.custom.sysui;

import android.service.notification.*;

public class Notes extends NotificationListenerService {
    static Notes me;
    @Override public void onListenerConnected() { me = this; changed(); }
    @Override public void onListenerDisconnected() { me = null; }
    @Override public void onNotificationPosted(StatusBarNotification n) { changed(); }
    @Override public void onNotificationRemoved(StatusBarNotification n) { changed(); }
    private void changed() { if (BarService.me != null) BarService.me.update(); }
}
