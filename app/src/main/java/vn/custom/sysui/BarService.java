package vn.custom.sysui;

import android.accessibilityservice.AccessibilityService;
import android.app.*;
import android.content.*;
import android.content.res.Configuration;
import android.graphics.*;
import android.graphics.drawable.*;
import android.hardware.camera2.*;
import android.media.*;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.net.*;
import android.net.wifi.WifiManager;
import android.os.*;
import android.provider.*;
import android.service.notification.*;
import android.telephony.*;
import android.view.*;
import android.view.accessibility.AccessibilityEvent;
import android.view.animation.OvershootInterpolator;
import android.widget.*;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.function.Consumer;

public class BarService extends AccessibilityService {
    static BarService me;
    private WindowManager wm;
    private WindowManager.LayoutParams lp;
    private FrameLayout root;
    private View content;
    private LinearLayout bar, left;
    private View icons;
    private TextView clock;
    private float p, vel, downY, startP;
    private boolean dragging, notifMode, torch, charging;
    private int level, cell, gap;
    private Choreographer.FrameCallback anim;
    private VelocityTracker vt;

    private final CameraManager.TorchCallback torchCb = new CameraManager.TorchCallback() {
        @Override public void onTorchModeChanged(String id, boolean on) { if (id.equals("0")) torch = on; }
    };
    private final ConnectivityManager.NetworkCallback netCb = new ConnectivityManager.NetworkCallback() {
        @Override public void onCapabilitiesChanged(Network n, NetworkCapabilities c) { update(); }
        @Override public void onLost(Network n) { update(); }
    };
    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            String a = i.getAction();
            if (Intent.ACTION_BATTERY_CHANGED.equals(a)) {
                level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) * 100 / i.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
                charging = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0;
            }
            if (Intent.ACTION_SCREEN_OFF.equals(a)) { closePanel(); hideBar(); }
            else if (!getSystemService(KeyguardManager.class).isKeyguardLocked()) showBar();
            update();
        }
    };

    @Override protected void onServiceConnected() {
        me = this;
        wm = getSystemService(WindowManager.class);
        IntentFilter f = new IntentFilter(Intent.ACTION_BATTERY_CHANGED);
        for (String a : new String[]{Intent.ACTION_TIME_TICK, Intent.ACTION_TIMEZONE_CHANGED,
                Intent.ACTION_SCREEN_OFF, Intent.ACTION_SCREEN_ON, Intent.ACTION_USER_PRESENT}) f.addAction(a);
        registerReceiver(receiver, f);
        getSystemService(CameraManager.class).registerTorchCallback(torchCb, null);
        getSystemService(ConnectivityManager.class).registerDefaultNetworkCallback(netCb, new Handler(getMainLooper()));
        if (!getSystemService(KeyguardManager.class).isKeyguardLocked()) showBar();
    }

    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }
    private int pref(String k, int d) { return getSharedPreferences("ui", 0).getInt(k, d); }
    private void haptic(int type) {
        View v = root != null ? root : bar;
        if (v != null) v.performHapticFeedback(type);
    }

    private WindowManager.LayoutParams params(int height) {
        WindowManager.LayoutParams l = new WindowManager.LayoutParams(-1, height,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS, PixelFormat.TRANSLUCENT);
        l.gravity = Gravity.TOP;
        l.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        l.setFitInsetsTypes(0);
        return l;
    }

    private TextView text(String s, float sp, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(Color.WHITE);
        if (bold) t.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        return t;
    }

    private String now(String f) { return new SimpleDateFormat(f, new Locale("vi")).format(new Date()); }

    private void showBar() {
        if (bar != null || getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE) return;
        int id = getResources().getIdentifier("status_bar_height", "dimen", "android");
        bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(Color.BLACK);
        bar.setPadding(dp(24), 0, dp(18), 0);
        clock = text("", 15, true);
        left = new LinearLayout(this);
        icons = new StatusIcons();
        bar.addView(clock);
        bar.addView(left);
        bar.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
        bar.addView(icons, new LinearLayout.LayoutParams(dp(74), dp(16)));
        bar.setOnTouchListener((v, e) -> drag(e, true));
        bar.setOnApplyWindowInsetsListener((v, in) -> {
            v.setAlpha(in.isVisible(WindowInsets.Type.statusBars()) ? 1 : 0);
            return in;
        });
        wm.addView(bar, params(id > 0 ? getResources().getDimensionPixelSize(id) : dp(32)));
        update();
    }

    private void hideBar() { if (bar != null) { wm.removeView(bar); bar = null; } }

    private List<StatusBarNotification> notes() {
        List<StatusBarNotification> out = new ArrayList<>();
        if (Notes.me == null) return out;
        try {
            for (StatusBarNotification n : Notes.me.getActiveNotifications())
                if ((n.getNotification().flags & (Notification.FLAG_GROUP_SUMMARY | Notification.FLAG_ONGOING_EVENT)) == 0) out.add(n);
        } catch (Exception ignored) {}
        return out;
    }

    void update() {
        if (bar == null) return;
        clock.setText(now("HH:mm"));
        icons.invalidate();
        left.removeAllViews();
        Set<String> seen = new HashSet<>();
        for (StatusBarNotification n : notes()) {
            if (seen.size() >= 3 || !seen.add(n.getPackageName())) continue;
            try {
                ImageView i = new ImageView(this);
                i.setImageDrawable(getPackageManager().getApplicationIcon(n.getPackageName()));
                LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(dp(14), dp(14));
                l.leftMargin = dp(5);
                left.addView(i, l);
            } catch (Exception ignored) {}
        }
    }

    // Kéo bám ngón tay: nửa trái = thông báo, nửa phải = control center
    private boolean drag(MotionEvent e, boolean fromBar) {
        if (vt == null) vt = VelocityTracker.obtain();
        MotionEvent c = MotionEvent.obtain(e);
        c.setLocation(e.getRawX(), e.getRawY());
        vt.addMovement(c);
        c.recycle();
        int a = e.getActionMasked();
        if (a == MotionEvent.ACTION_DOWN) {
            downY = e.getRawY();
            dragging = false;
            if (fromBar) notifMode = e.getRawX() < getResources().getDisplayMetrics().widthPixels / 2f;
            else { stop(); startP = p; }
        } else if (a == MotionEvent.ACTION_MOVE) {
            float dy = e.getRawY() - downY;
            if (!dragging && (fromBar ? dy > dp(8) : dy < -dp(8))) {
                dragging = true;
                if (fromBar) { openPanel(); startP = 0; }
            }
            if (dragging && root != null) setP(Math.max(0, Math.min(1.08f, startP + dy / dp(320))));
        } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
            if (dragging && root != null) {
                vt.computeCurrentVelocity(1000);
                float v = vt.getYVelocity() / dp(320);
                spring(p + v * .15f > (fromBar ? .4f : .75f) ? 1 : 0, v);
                haptic(HapticFeedbackConstants.CONTEXT_CLICK);
            } else if (!fromBar && root != null) spring(a == MotionEvent.ACTION_UP ? 0 : 1, 0);
            vt.recycle();
            vt = null;
        }
        return true;
    }

    private void openPanel() {
        if (root != null) return;
        stop();
        p = 0;
        root = new FrameLayout(this);
        root.setOnTouchListener((v, e) -> drag(e, false));
        content = build();
        root.addView(content);
        lp = params(-1);
        lp.flags |= WindowManager.LayoutParams.FLAG_BLUR_BEHIND;
        wm.addView(root, lp);
        setP(0);
    }

    private void setP(float v) {
        p = v;
        float c = Math.max(0, Math.min(1, v));
        boolean blur = wm.isCrossWindowBlurEnabled();
        root.setBackgroundColor(Color.argb((int) (c * (blur ? 90 : 225)), 0, 0, 0));
        int r = blur ? (int) (c * pref("blur", 90)) : 0;
        if (lp.getBlurBehindRadius() != r) { lp.setBlurBehindRadius(r); wm.updateViewLayout(root, lp); }
        content.setAlpha(c);
        content.setTranslationY((v - 1) * dp(90));
        content.setPivotX(notifMode ? 0 : getResources().getDisplayMetrics().widthPixels);
        content.setPivotY(0);
        content.setScaleX(.86f + .14f * v);
        content.setScaleY(.86f + .14f * v);
    }

    private void spring(float to, float v0) {
        stop();
        vel = v0;
        anim = new Choreographer.FrameCallback() {
            long last;
            public void doFrame(long t) {
                if (root == null) return;
                float dt = last == 0 ? .016f : Math.min(.032f, (t - last) / 1e9f);
                last = t;
                vel += (-320 * (p - to) - 30 * vel) * dt;
                float n = p + vel * dt;
                if (Math.abs(n - to) < .003f && Math.abs(vel) < .03f) {
                    anim = null;
                    if (to == 0) closePanel(); else setP(1);
                    return;
                }
                setP(n);
                Choreographer.getInstance().postFrameCallback(this);
            }
        };
        Choreographer.getInstance().postFrameCallback(anim);
    }

    private void stop() { if (anim != null) Choreographer.getInstance().removeFrameCallback(anim); anim = null; }
    private void closePanel() { stop(); if (root != null) { wm.removeView(root); root = null; } }
    private void refresh() {
        if (root == null) return;
        root.removeView(content);
        content = build();
        root.addView(content);
    }
    private View build() { return notifMode ? notifications() : controls(); }

    private Drawable glass(float radius) {
        GradientDrawable d = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0x55FFFFFF, 0x1FFFFFFF, 0x33FFFFFF});
        d.setCornerRadius(dp(radius));
        d.setStroke(dp(1), 0x40FFFFFF);
        return d;
    }

    private void press(View v, Runnable action) {
        v.setOnClickListener(x -> { haptic(HapticFeedbackConstants.CONFIRM); action.run(); });
        v.setOnTouchListener((x, e) -> {
            int a = e.getActionMasked();
            if (a == MotionEvent.ACTION_DOWN) x.animate().scaleX(.88f).scaleY(.88f).setDuration(90).start();
            else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL)
                x.animate().scaleX(1).scaleY(1).setInterpolator(new OvershootInterpolator(3)).setDuration(300).start();
            return false;
        });
    }

    private void place(FrameLayout g, View v, int col, int row, int w, int h, int inset) {
        FrameLayout.LayoutParams l = new FrameLayout.LayoutParams(
                w * cell + (w - 1) * gap - 2 * inset, h * cell + (h - 1) * gap - 2 * inset);
        l.leftMargin = gap + col * (cell + gap) + inset;
        l.topMargin = dp(70) + row * (cell + gap) + inset;
        g.addView(v, l);
    }

    private ImageView icon(int res, boolean on, Runnable action) {
        ImageView i = new ImageView(this);
        i.setImageResource(res);
        int pad = (int) (cell * .28f);
        i.setPadding(pad, pad, pad, pad);
        GradientDrawable active = new GradientDrawable();
        active.setColor(pref("accent", 0xFF0A84FF));
        active.setCornerRadius(dp(pref("radius", 40)));
        i.setBackground(on ? active : glass(pref("radius", 40)));
        press(i, action);
        return i;
    }

    private boolean global(String k) { return Settings.Global.getInt(getContentResolver(), k, 0) != 0; }
    private int sys(String k, int d) { return Settings.System.getInt(getContentResolver(), k, d); }
    private boolean canWrite() {
        if (Settings.System.canWrite(this)) return true;
        Toast.makeText(this, "Chưa cấp quyền chỉnh cài đặt", Toast.LENGTH_SHORT).show();
        return false;
    }
    private void open(Intent i) {
        closePanel();
        startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }
    private void open(String action) { open(new Intent(action)); }
    private void later(Runnable r, int ms) { new Handler(getMainLooper()).postDelayed(r, ms); }

    private View controls() {
        FrameLayout g = new FrameLayout(this);
        gap = dp(12);
        cell = (Math.min(getResources().getDisplayMetrics().widthPixels, dp(420)) - gap * 5) / 4;

        View net = new View(this);
        net.setBackground(glass(30));
        place(g, net, 0, 0, 2, 2, 0);
        int in = dp(9);
        place(g, icon(R.drawable.ic_plane, global(Settings.Global.AIRPLANE_MODE_ON),
                () -> open(Settings.ACTION_AIRPLANE_MODE_SETTINGS)), 0, 0, 1, 1, in);
        place(g, icon(R.drawable.ic_data, global("mobile_data"),
                () -> open(Settings.Panel.ACTION_INTERNET_CONNECTIVITY)), 1, 0, 1, 1, in);
        place(g, icon(R.drawable.ic_wifi, getSystemService(WifiManager.class).isWifiEnabled(),
                () -> open(Settings.Panel.ACTION_WIFI)), 0, 1, 1, 1, in);
        place(g, icon(R.drawable.ic_bt, global("bluetooth_on"),
                () -> open(Settings.ACTION_BLUETOOTH_SETTINGS)), 1, 1, 1, 1, in);

        media(g);

        place(g, icon(R.drawable.ic_rotate, sys(Settings.System.ACCELEROMETER_ROTATION, 0) == 0, () -> {
            if (!canWrite()) return;
            Settings.System.putInt(getContentResolver(), Settings.System.ACCELEROMETER_ROTATION,
                    1 - sys(Settings.System.ACCELEROMETER_ROTATION, 0));
            refresh();
        }), 0, 2, 1, 1, 0);
        boolean dnd = Notes.me != null && Notes.me.getCurrentInterruptionFilter() != NotificationListenerService.INTERRUPTION_FILTER_ALL;
        place(g, icon(R.drawable.ic_moon, dnd, () -> {
            if (Notes.me == null) { open(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS); return; }
            Notes.me.requestInterruptionFilter(dnd ? NotificationListenerService.INTERRUPTION_FILTER_ALL
                    : NotificationListenerService.INTERRUPTION_FILTER_PRIORITY);
            later(this::refresh, 350);
        }), 1, 2, 1, 1, 0);

        place(g, new Slider((float) Math.sqrt(sys(Settings.System.SCREEN_BRIGHTNESS, 64) / 255f), R.drawable.ic_sun, v -> {
            if (!Settings.System.canWrite(this)) return;
            Settings.System.putInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS_MODE, 0);
            Settings.System.putInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, Math.max(1, (int) (v * v * 255)));
        }), 2, 2, 1, 2, 0);
        AudioManager am = getSystemService(AudioManager.class);
        int max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
        place(g, new Slider(am.getStreamVolume(AudioManager.STREAM_MUSIC) / (float) max, R.drawable.ic_vol,
                v -> am.setStreamVolume(AudioManager.STREAM_MUSIC, Math.round(v * max), 0)), 3, 2, 1, 2, 0);

        place(g, icon(R.drawable.ic_torch, torch, () -> {
            try { getSystemService(CameraManager.class).setTorchMode("0", !torch); } catch (Exception ignored) {}
            later(this::refresh, 250);
        }), 0, 3, 1, 1, 0);
        place(g, icon(R.drawable.ic_camera, false, () -> open(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)), 1, 3, 1, 1, 0);
        place(g, icon(R.drawable.ic_shot, false, () -> {
            closePanel();
            later(() -> performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT), 400);
        }), 0, 4, 1, 1, 0);
        place(g, icon(R.drawable.ic_lock, false, () -> { closePanel(); performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN); }), 1, 4, 1, 1, 0);
        place(g, icon(R.drawable.ic_power, false, () -> { closePanel(); performGlobalAction(GLOBAL_ACTION_POWER_DIALOG); }), 2, 4, 1, 1, 0);
        place(g, icon(R.drawable.ic_gear, false, () -> open(new Intent(this, MainActivity.class))), 3, 4, 1, 1, 0);
        return g;
    }

    private void media(FrameLayout g) {
        String title = "Không phát";
        try {
            List<MediaController> s = getSystemService(MediaSessionManager.class)
                    .getActiveSessions(new ComponentName(this, Notes.class));
            if (!s.isEmpty() && s.get(0).getMetadata() != null) {
                String t = s.get(0).getMetadata().getString(MediaMetadata.METADATA_KEY_TITLE);
                if (t != null) title = t;
            }
        } catch (SecurityException ignored) {}
        View card = new View(this);
        card.setBackground(glass(30));
        place(g, card, 2, 0, 2, 2, 0);
        TextView t = text(title, 14, true);
        t.setGravity(Gravity.CENTER);
        t.setMaxLines(2);
        place(g, t, 2, 0, 2, 1, dp(8));
        LinearLayout row = new LinearLayout(this);
        int[] res = {R.drawable.ic_prev, R.drawable.ic_play, R.drawable.ic_next};
        int[] keys = {KeyEvent.KEYCODE_MEDIA_PREVIOUS, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_NEXT};
        for (int k = 0; k < 3; k++) {
            final int key = keys[k];
            ImageView b = new ImageView(this);
            b.setImageResource(res[k]);
            b.setPadding(0, dp(18), 0, dp(18));
            press(b, () -> {
                AudioManager am = getSystemService(AudioManager.class);
                am.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, key));
                am.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, key));
                later(this::refresh, 500);
            });
            row.addView(b, new LinearLayout.LayoutParams(0, -1, 1));
        }
        place(g, row, 2, 1, 2, 1, dp(4));
    }

    private View notifications() {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(16), dp(56), dp(16), dp(48));
        TextView date = text(now("EEEE, d MMMM"), 16, true);
        date.setGravity(Gravity.CENTER);
        col.addView(date);
        TextView big = text(now("HH:mm"), 76, true);
        big.setGravity(Gravity.CENTER);
        col.addView(big);
        List<StatusBarNotification> all = notes();
        TextView clear = text(Notes.me == null ? "Cấp quyền đọc thông báo" : all.isEmpty() ? "Không có thông báo" : "✕  Xóa tất cả", 14, true);
        clear.setGravity(Gravity.END);
        clear.setPadding(dp(8), dp(12), dp(8), dp(12));
        press(clear, () -> {
            if (Notes.me == null) open(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS);
            else { Notes.me.cancelAllNotifications(); later(this::refresh, 250); }
        });
        col.addView(clear);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        for (StatusBarNotification n : all) list.addView(noteCard(n));
        ScrollView sc = new ScrollView(this);
        sc.addView(list);
        col.addView(sc);
        return col;
    }

    private View noteCard(StatusBarNotification n) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(glass(22));
        card.setPadding(dp(16), dp(12), dp(16), dp(12));
        String app = n.getPackageName();
        try { app = getPackageManager().getApplicationLabel(getPackageManager().getApplicationInfo(app, 0)).toString(); }
        catch (Exception ignored) {}
        Bundle x = n.getNotification().extras;
        TextView head = text(app, 12, false);
        head.setAlpha(.7f);
        card.addView(head);
        card.addView(text(String.valueOf(x.getCharSequence(Notification.EXTRA_TITLE, "")), 15, true));
        TextView body = text(String.valueOf(x.getCharSequence(Notification.EXTRA_TEXT, "")), 14, false);
        body.setMaxLines(3);
        card.addView(body);
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(-1, -2);
        l.bottomMargin = dp(10);
        card.setLayoutParams(l);
        final float[] s = new float[2];
        card.setOnTouchListener((v, e) -> {
            float dx = e.getRawX() - s[0], dy = e.getRawY() - s[1];
            int a = e.getActionMasked();
            if (a == MotionEvent.ACTION_DOWN) { s[0] = e.getRawX(); s[1] = e.getRawY(); }
            else if (a == MotionEvent.ACTION_MOVE && Math.abs(dx) > dp(10) && Math.abs(dx) > Math.abs(dy)) {
                v.getParent().requestDisallowInterceptTouchEvent(true);
                v.setTranslationX(dx);
            } else if (a == MotionEvent.ACTION_UP && Math.abs(v.getTranslationX()) > v.getWidth() / 3f && n.isClearable()) {
                haptic(HapticFeedbackConstants.CONFIRM);
                v.animate().translationX(Math.signum(dx) * v.getWidth() * 1.2f).alpha(0).setDuration(180)
                        .withEndAction(() -> { if (Notes.me != null) Notes.me.cancelNotification(n.getKey()); v.setVisibility(View.GONE); }).start();
            } else if (a == MotionEvent.ACTION_UP && Math.abs(dx) < dp(8) && Math.abs(dy) < dp(8)) {
                send(n.getNotification().contentIntent);
            } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
                v.animate().translationX(0).setInterpolator(new OvershootInterpolator(1.5f)).start();
            }
            return true;
        });
        return card;
    }

    private void send(PendingIntent pi) {
        if (pi == null) return;
        ActivityOptions o = ActivityOptions.makeBasic();
        o.setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED);
        try { pi.send(this, 0, null, null, null, null, o.toBundle()); closePanel(); }
        catch (PendingIntent.CanceledException ignored) {}
    }

    private class Slider extends View {
        private float val, lastY;
        private int step;
        private final Drawable ic;
        private final Consumer<Float> on;
        private final Paint paint = new Paint(1);

        Slider(float value, int res, Consumer<Float> change) {
            super(BarService.this);
            val = Math.min(1, value);
            ic = BarService.this.getDrawable(res).mutate();
            on = change;
            setBackground(glass(30));
            setClipToOutline(true);
        }

        @Override protected void onDraw(Canvas c) {
            int w = getWidth(), h = getHeight(), s = dp(26);
            paint.setColor(0xEEFFFFFF);
            c.drawRect(0, h * (1 - val), w, h, paint);
            ic.setBounds((w - s) / 2, h - s - dp(18), (w + s) / 2, h - dp(18));
            ic.setTint(val > .25f ? 0xFF555555 : Color.WHITE);
            ic.draw(c);
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            getParent().requestDisallowInterceptTouchEvent(true);
            if (e.getActionMasked() == MotionEvent.ACTION_MOVE) {
                val = Math.max(0, Math.min(1, val + (lastY - e.getY()) / getHeight()));
                if ((int) (val * 16) != step) { step = (int) (val * 16); haptic(HapticFeedbackConstants.CLOCK_TICK); }
                on.accept(val);
                invalidate();
            }
            lastY = e.getY();
            return true;
        }
    }

    private class StatusIcons extends View {
        private final Paint paint = new Paint(1);
        StatusIcons() { super(BarService.this); }

        @Override protected void onDraw(Canvas c) {
            float d = getResources().getDisplayMetrics().density;
            c.scale(d, d);
            SignalStrength s = getContext().getSystemService(TelephonyManager.class).getSignalStrength();
            int bars = s == null ? 0 : s.getLevel();
            for (int i = 0; i < 4; i++) {
                paint.setColor(i < bars ? Color.WHITE : 0x55FFFFFF);
                c.drawRoundRect(i * 5, 10 - i * 2.6f, i * 5 + 3.4f, 13, 1, 1, paint);
            }
            ConnectivityManager cm = getContext().getSystemService(ConnectivityManager.class);
            NetworkCapabilities nc = cm.getNetworkCapabilities(cm.getActiveNetwork());
            if (nc != null && nc.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
                Drawable w = getContext().getDrawable(R.drawable.ic_wifi);
                w.setBounds(23, 0, 39, 16);
                w.draw(c);
            }
            paint.setColor(0x66FFFFFF);
            c.drawRoundRect(43, 1.5f, 69, 14.5f, 4, 4, paint);
            c.drawRoundRect(70, 5.5f, 72, 10.5f, 1, 1, paint);
            c.save();
            c.clipRect(43, 0, 43 + 26 * level / 100f, 16);
            paint.setColor(charging ? 0xFF30D158 : level <= 20 ? 0xFFFF453A : Color.WHITE);
            c.drawRoundRect(43, 1.5f, 69, 14.5f, 4, 4, paint);
            c.restore();
            paint.setColor(Color.BLACK);
            paint.setTextSize(10);
            paint.setFakeBoldText(true);
            paint.setTextAlign(Paint.Align.CENTER);
            c.drawText(String.valueOf(level), 56, 11.6f, paint);
            paint.setFakeBoldText(false);
        }
    }

    @Override public void onConfigurationChanged(Configuration c) {
        closePanel();
        hideBar();
        if (!getSystemService(KeyguardManager.class).isKeyguardLocked()) showBar();
    }

    @Override public void onDestroy() {
        if (wm != null) {
            closePanel();
            hideBar();
            unregisterReceiver(receiver);
            getSystemService(CameraManager.class).unregisterTorchCallback(torchCb);
            getSystemService(ConnectivityManager.class).unregisterNetworkCallback(netCb);
        }
        me = null;
        super.onDestroy();
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent e) {}
    @Override public void onInterrupt() {}
}
