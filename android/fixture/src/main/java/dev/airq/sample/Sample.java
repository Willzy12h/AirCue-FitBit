package dev.airq.sample;

import android.Manifest;
import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.pm.PackageManager;
import android.os.Bundle;

/** Emulator-only stimulus. No dependency from the shipping app to this test application. */
public final class Sample extends Activity {
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) {
            NotificationManager manager = getSystemService(NotificationManager.class);
            int id = getIntent().getIntExtra("event", 1);
            String type = getIntent().getStringExtra("type");
            if ("clear".equals(type)) {
                manager.cancelAll();
            } else {
                boolean quiet = "silent".equals(type);
                String key = quiet ? "quiet" : "normal";
                manager.createNotificationChannel(new NotificationChannel(key, "Synthetic events",
                    quiet ? NotificationManager.IMPORTANCE_LOW : NotificationManager.IMPORTANCE_DEFAULT));
                manager.notify(id, new Notification.Builder(this, key)
                    .setSmallIcon(android.R.drawable.ic_dialog_info)
                    .setContentTitle("Sample")
                    .setContentText("Synthetic event " + id)
                    .setOnlyAlertOnce("update".equals(type))
                    .setOngoing("ongoing".equals(type))
                    .setCategory("call".equals(type) ? Notification.CATEGORY_CALL : Notification.CATEGORY_MESSAGE)
                    .build());
            }
        }
        finish();
    }
}
