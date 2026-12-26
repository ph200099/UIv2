package vn.custom.sysui;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.*;

public class MainActivity extends Activity {
    private TextView status;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(48, 160, 48, 48);
        status = new TextView(this);
        status.setTextSize(16);
        box.addView(status);
        Uri self = Uri.parse("package:" + getPackageName());
        button(box, "1. Bật dịch vụ Trợ năng", new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
        button(box, "2. Cho phép chỉnh cài đặt (độ sáng, xoay)",
                new Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, self));
        button(box, "Thông tin app (mở khóa cài đặt bị hạn chế)",
                new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, self));
        button(box, "3. Cho phép đọc thông báo", new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
        slider(box, "Độ mờ nền", "blur", 150, 90);
        slider(box, "Độ bo góc nút", "radius", 40, 40);
        String[] names = {"Xanh dương", "Xanh lá", "Cam", "Tím"};
        int[] colors = {0xFF0A84FF, 0xFF30D158, 0xFFFF9F0A, 0xFFBF5AF2};
        for (int i = 0; i < 4; i++) {
            int color = colors[i];
            Button c = new Button(this);
            c.setText("Màu nhấn: " + names[i]);
            c.setTextColor(color);
            c.setOnClickListener(v -> getSharedPreferences("ui", 0).edit().putInt("accent", color).apply());
            box.addView(c);
        }
        ScrollView scroll = new ScrollView(this);
        scroll.addView(box);
        setContentView(scroll);
    }

    private void slider(LinearLayout box, String label, String key, int max, int def) {
        TextView t = new TextView(this);
        t.setText(label);
        box.addView(t);
        SeekBar s = new SeekBar(this);
        s.setMax(max);
        s.setProgress(getSharedPreferences("ui", 0).getInt(key, def));
        s.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar b, int v, boolean u) {
                getSharedPreferences("ui", 0).edit().putInt(key, v).apply();
            }
            public void onStartTrackingTouch(SeekBar b) {}
            public void onStopTrackingTouch(SeekBar b) {}
        });
        box.addView(s);
    }

    private void button(LinearLayout box, String label, Intent intent) {
        Button btn = new Button(this);
        btn.setText(label);
        btn.setOnClickListener(v -> startActivity(intent));
        box.addView(btn);
    }

    @Override protected void onResume() {
        super.onResume();
        String on = Settings.Secure.getString(getContentResolver(),
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        boolean service = on != null && on.contains(getPackageName() + "/");
        status.setText("Trợ năng: " + (service ? "đã bật" : "chưa bật")
                + "\nChỉnh cài đặt: " + (Settings.System.canWrite(this) ? "đã cấp" : "chưa cấp"));
    }
}
