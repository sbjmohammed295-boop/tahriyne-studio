package io.github.abdurazaaqmohammed.agent;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.IBinder;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.ImageView;

import androidx.core.app.NotificationCompat;

import io.github.abdurazaaqmohammed.MPManager.R;

/**
 * Keeps the assistant visible while it works: a floating icon when the phone allows one, and a
 * notification that always works.
 *
 * The service owns nothing of the work. The turn runs in the chat's own thread, so dismissing the
 * icon, closing the panel or leaving the chat cannot stop it; the icon is a way back to the log,
 * nothing more. Both entry points open {@link AgentLogActivity}.
 */
public class AgentActivityService extends Service {

    public static final String ACTION_START = "io.github.abdurazaaqmohammed.agent.LOG_START";
    public static final String ACTION_STOP = "io.github.abdurazaaqmohammed.agent.LOG_STOP";
    private static final String CHANNEL = "studio_agent_activity";
    private static final int NOTIFICATION_ID = 4711;

    private WindowManager windowManager;
    private ImageView icon;
    private WindowManager.LayoutParams iconParams;

    public static void start(Context context) {
        Intent intent = new Intent(context, AgentActivityService.class).setAction(ACTION_START);
        try {
            if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(intent);
            else context.startService(intent);
        } catch (RuntimeException ignored) {
            // A background start can be refused; the chat still shows its own rows.
        }
    }

    public static void stop(Context context) {
        try {
            context.stopService(new Intent(context, AgentActivityService.class));
        } catch (RuntimeException ignored) {
            // Nothing to stop.
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }
        startForeground(NOTIFICATION_ID, notification());
        showIcon();
        return START_NOT_STICKY;
    }

    private Notification notification() {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager != null && manager.getNotificationChannel(CHANNEL) == null) {
                manager.createNotificationChannel(new NotificationChannel(CHANNEL,
                        getString(R.string.agent_log_channel), NotificationManager.IMPORTANCE_LOW));
            }
        }
        PendingIntent open = PendingIntent.getActivity(this, 0,
                new Intent(this, AgentLogActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        return new NotificationCompat.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_studio_mark)
                .setContentTitle(getString(R.string.agent_log_title))
                .setContentText(getString(R.string.agent_log_running))
                .setContentIntent(open)
                .setOngoing(true)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .build();
    }

    /** The floating icon: only when the user has allowed overlays, and removed again on stop. */
    private void showIcon() {
        if (Build.VERSION.SDK_INT >= 23 && !Settings.canDrawOverlays(this)) return;
        if (icon != null) return;
        windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
        if (windowManager == null) return;
        icon = new ImageView(this);
        icon.setImageResource(R.drawable.ic_studio_mark);
        icon.setContentDescription(getString(R.string.agent_log_open));
        icon.setAlpha(0.92f);
        int type = Build.VERSION.SDK_INT >= 26
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
        iconParams = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT);
        iconParams.gravity = Gravity.TOP | Gravity.START;
        iconParams.x = 16;
        iconParams.y = 240;
        icon.setOnClickListener(v -> {
            try {
                startActivity(new Intent(this, AgentLogActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } catch (RuntimeException ignored) {
                // Nothing to open; the notification is still there.
            }
        });
        try {
            windowManager.addView(icon, iconParams);
        } catch (RuntimeException e) {
            icon = null;
        }
    }

    private void hideIcon() {
        if (icon == null || windowManager == null) return;
        try {
            windowManager.removeView(icon);
        } catch (RuntimeException ignored) {
            // Already gone.
        }
        icon = null;
    }

    @Override
    public void onDestroy() {
        hideIcon();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
