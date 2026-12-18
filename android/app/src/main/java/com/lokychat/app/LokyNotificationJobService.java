package com.lokychat.app;

import android.Manifest;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.util.Log;

import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

public class LokyNotificationJobService extends JobService {
    private static final String TAG = "LokyNotifJob";
    private static final int JOB_ID = 7701;
    private static final String PREFS_NAME = "loky_notif_prefs";
    private static final String KEY_LAST_NOTIF_ID = "last_seen_notif_id";
    private static final String NOTIFICATION_CHANNEL_ID = "lokychat_channel_main";
    private static final String ENDPOINT = "https://liqaa-chat.onrender.com/api/latest-notification";
    private static final long MAX_NOTIFICATION_AGE_MS = 48L * 60L * 60L * 1000L; // 48 hours

    public static void schedulePeriodicSync(Context context) {
        try {
            JobScheduler scheduler = (JobScheduler) context.getSystemService(Context.JOB_SCHEDULER_SERVICE);
            if (scheduler == null) return;

            ComponentName serviceComponent = new ComponentName(context, LokyNotificationJobService.class);
            JobInfo.Builder builder = new JobInfo.Builder(JOB_ID, serviceComponent)
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setPersisted(true);

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                builder.setPeriodic(15L * 60L * 1000L, 5L * 60L * 1000L);
            } else {
                builder.setPeriodic(15L * 60L * 1000L);
            }

            scheduler.schedule(builder.build());
            Log.d(TAG, "Scheduled background notification sync job cleanly.");
        } catch (Exception e) {
            Log.w(TAG, "Could not schedule periodic job: " + e.getMessage());
        }
    }

    public static void markSeen(Context context, String notifId) {
        if (notifId == null || notifId.trim().isEmpty()) return;
        try {
            SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            prefs.edit().putString(KEY_LAST_NOTIF_ID, notifId.trim()).apply();
        } catch (Exception ignored) {}
    }

    public static boolean isAlreadySeen(Context context, String notifId) {
        if (notifId == null || notifId.trim().isEmpty()) return false;
        try {
            SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            String lastId = prefs.getString(KEY_LAST_NOTIF_ID, "");
            return notifId.trim().equals(lastId);
        } catch (Exception ignored) {
            return false;
        }
    }

    @Override
    public boolean onStartJob(JobParameters params) {
        new Thread(() -> {
            HttpURLConnection conn = null;
            try {
                URL url = new URL(ENDPOINT + "?t=" + System.currentTimeMillis());
                conn = (HttpURLConnection) url.openConnection();
                conn.setRequestMethod("GET");
                conn.setConnectTimeout(10000);
                conn.setReadTimeout(10000);

                if (conn.getResponseCode() == 200) {
                    BufferedReader reader = new BufferedReader(
                            new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8)
                    );
                    StringBuilder sb = new StringBuilder();
                    String line;
                    while ((line = reader.readLine()) != null) {
                        sb.append(line);
                    }
                    reader.close();

                    JSONObject json = new JSONObject(sb.toString());
                    if (json.optBoolean("success", false) && !json.isNull("notification")) {
                        JSONObject notif = json.getJSONObject("notification");
                        String id = notif.optString("id", "");
                        String title = notif.optString("title", "Loky Chat - لوكي شات 🚀");
                        String message = notif.optString("message", "");
                        long ts = notif.optLong("timestamp", 0L);

                        boolean isRecent = (ts <= 0L) || ((System.currentTimeMillis() - ts) <= MAX_NOTIFICATION_AGE_MS);
                        if (!id.isEmpty() && !message.isEmpty() && isRecent && !isAlreadySeen(getApplicationContext(), id)) {
                            markSeen(getApplicationContext(), id);
                            displaySystemNotification(getApplicationContext(), title, message);
                        }
                    }
                }
            } catch (Exception e) {
                Log.w(TAG, "Background notif check info: " + e.getMessage());
            } finally {
                if (conn != null) {
                    try { conn.disconnect(); } catch (Exception ignored) {}
                }
                jobFinished(params, false);
            }
        }).start();
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        return false;
    }

    public static void displaySystemNotification(Context context, String title, String message) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                    return;
                }
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                NotificationChannel channel = new NotificationChannel(
                        NOTIFICATION_CHANNEL_ID,
                        "إشعارات لوكي شات",
                        NotificationManager.IMPORTANCE_HIGH
                );
                channel.setDescription("تنبيهات ورسائل تطبيق لوكي شات الرسمية");
                channel.enableVibration(true);
                channel.enableLights(true);
                NotificationManager nm = context.getSystemService(NotificationManager.class);
                if (nm != null) nm.createNotificationChannel(channel);
            }

            Intent intent = new Intent(context, MainActivity.class);
            intent.setFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            PendingIntent pendingIntent = PendingIntent.getActivity(
                    context,
                    (int) (System.currentTimeMillis() % 10000),
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M ? PendingIntent.FLAG_IMMUTABLE : 0)
            );

            NotificationCompat.Builder builder = new NotificationCompat.Builder(context, NOTIFICATION_CHANNEL_ID)
                    .setSmallIcon(R.mipmap.ic_launcher)
                    .setContentTitle(title)
                    .setContentText(message)
                    .setStyle(new NotificationCompat.BigTextStyle().bigText(message))
                    .setPriority(NotificationCompat.PRIORITY_HIGH)
                    .setDefaults(NotificationCompat.DEFAULT_ALL)
                    .setAutoCancel(true)
                    .setContentIntent(pendingIntent);

            NotificationManagerCompat.from(context).notify((int) (System.currentTimeMillis() % 100000), builder.build());
        } catch (Exception e) {
            Log.e(TAG, "Display notification error", e);
        }
    }
}
