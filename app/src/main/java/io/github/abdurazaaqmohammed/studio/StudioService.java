package io.github.abdurazaaqmohammed.studio;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;

import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;
import androidx.preference.PreferenceManager;

import io.github.abdurazaaqmohammed.MPManager.R;
import io.github.abdurazaaqmohammed.ui.main.MainActivity;
import io.github.abdurazaaqmohammed.util.misc.ForegroundServices;

/**
 * The one service Studio keeps in the background: it holds the crash capture
 * and the problems file open while the phone is doing other things.
 *
 * <p>Cost is deliberately small: one foreground notification, no wake lock, no
 * polling loop, no periodic wakeup. The only work is the upstream logcat
 * reader's own stream and a synchronized append when something crashes.
 */
public class StudioService extends Service {

    public static final String ACTION_STOP = "io.github.abdurazaaqmohammed.MPManager.STUDIO_STOP";
    public static final String PREF_ENABLED = "studio_background_enabled";
    public static final String PREF_CAPTURE = "studio_capture_enabled";

    private static final String CHANNEL_ID = "studio_background";
    private static final int NOTIFICATION_ID = 1002;

    private static volatile boolean running;

    public static boolean isRunning() {
        return running;
    }

    public static boolean captureEnabled(Context context) {
        return prefs(context).getBoolean(PREF_CAPTURE, true);
    }

    private static SharedPreferences prefs(Context context) {
        return PreferenceManager.getDefaultSharedPreferences(context.getApplicationContext());
    }

    /** Starts the background service; no-op while it already runs. */
    public static void start(Context context) {
        Intent intent = new Intent(context, StudioService.class);
        if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(intent);
        else context.startService(intent);
    }

    public static void stop(Context context) {
        context.stopService(new Intent(context, StudioService.class));
    }

    /** True when the user wants it running; used to restore it after a reboot or update. */
    public static boolean wantsToRun(Context context) {
        return prefs(context).getBoolean(PREF_ENABLED, true);
    }

    public static void setWantsToRun(Context context, boolean enabled) {
        prefs(context).edit().putBoolean(PREF_ENABLED, enabled).apply();
    }

    @Override
    public void onCreate() {
        super.onCreate();
        running = true;
        createChannel();
        ForegroundServices.start(this, NOTIFICATION_ID, buildNotification(),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        ProblemLog.installCrashHandler(getApplicationContext());
        ProblemLog.log(this, "SERVICE", "background service started");
        if (captureEnabled(this)) CrashCapture.start(this);
    }

    @Override
    public int onStartCommand(@Nullable Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            setWantsToRun(this, false);
            stopSelf();
            return START_NOT_STICKY;
        }
        setWantsToRun(this, true);
        // Re-post the notification: a restart after being killed must show it again.
        NotificationManager manager = getSystemService(NotificationManager.class);
        if (manager != null) manager.notify(NOTIFICATION_ID, buildNotification());
        if (captureEnabled(this) && !CrashCapture.isRunning()) CrashCapture.start(this);
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        running = false;
        CrashCapture.stop();
        ProblemLog.log(this, "SERVICE", "background service stopped");
        super.onDestroy();
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationManager manager = getSystemService(NotificationManager.class);
        if (manager == null) return;
        NotificationChannel channel = new NotificationChannel(CHANNEL_ID,
                getString(R.string.studio_channel_name), NotificationManager.IMPORTANCE_LOW);
        channel.setDescription(getString(R.string.studio_channel_desc));
        channel.setShowBadge(false);
        manager.createNotificationChannel(channel);
    }

    private Notification buildNotification() {
        PendingIntent open = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        PendingIntent problems = PendingIntent.getActivity(this, 1,
                new Intent(this, ProblemsActivity.class)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop = PendingIntent.getService(this, 2,
                new Intent(this, StudioService.class).setAction(ACTION_STOP),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        String text = getString(R.string.studio_notification_text,
                captureEnabled(this) ? CrashCapture.modeLabel(this) : getString(R.string.studio_capture_off));
        return new NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_inspect)
                .setContentTitle(getString(R.string.app_name))
                .setContentText(text)
                .setContentIntent(open)
                .setOngoing(true)
                .setSilent(true)
                .setShowWhen(false)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .addAction(0, getString(R.string.studio_open_problems), problems)
                .addAction(0, getString(R.string.studio_stop), stop)
                .build();
    }
}
