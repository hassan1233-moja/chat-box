package com.chatex.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Intent;
import android.media.AudioAttributes;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import androidx.annotation.NonNull;
import androidx.core.app.NotificationCompat;
import com.google.firebase.messaging.FirebaseMessagingService;
import com.google.firebase.messaging.RemoteMessage;
import java.util.Map;

public class ChatexMessagingService extends FirebaseMessagingService {

    private static final String CHANNEL_ID = "chatex_incoming_call_channel_v3";
    public static final int CALL_NOTIFICATION_ID = 2026;

    @Override
    public void onMessageReceived(@NonNull RemoteMessage remoteMessage) {
        super.onMessageReceived(remoteMessage);

        Map<String, String> data = remoteMessage.getData();
        if (data == null || data.isEmpty()) {
            return;
        }

        String type = data.get("type");
        if ("incoming_call".equals(type)) {
            String from = data.get("callerName");
            if (from == null || from.isEmpty()) {
                from = data.get("fromUser");
            }
            if (from == null || from.isEmpty()) {
                from = "Friend";
            }
            boolean isVideo = "true".equalsIgnoreCase(data.get("isVideo"));

            showIncomingCallScreen(from, isVideo);
        } else if ("call_cancelled".equals(type) || "end_call".equals(type)) {
            IncomingCallActivity.dismissActiveCall();
            NotificationManager manager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (manager != null) {
                manager.cancel(CALL_NOTIFICATION_ID);
            }
        }
    }

    private void showIncomingCallScreen(String callerName, boolean isVideo) {
        createNotificationChannel();

        Intent callIntent = new Intent(this, IncomingCallActivity.class);
        callIntent.putExtra(IncomingCallActivity.EXTRA_CALLER_NAME, callerName);
        callIntent.putExtra(IncomingCallActivity.EXTRA_IS_VIDEO, isVideo);
        callIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);

        PendingIntent fullScreenPendingIntent = PendingIntent.getActivity(
                this,
                1001,
                callIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Uri ringUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE);
        if (ringUri == null) {
            ringUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION);
        }

        NotificationCompat.Builder builder = new NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.sym_call_incoming)
                .setContentTitle(isVideo ? "Incoming Video Call" : "Incoming Voice Call")
                .setContentText(callerName + " is calling you...")
                .setPriority(NotificationCompat.PRIORITY_MAX)
                .setCategory(NotificationCompat.CATEGORY_CALL)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setSound(ringUri)
                .setAutoCancel(true)
                .setFullScreenIntent(fullScreenPendingIntent, true);

        NotificationManager manager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (manager != null) {
            manager.notify(CALL_NOTIFICATION_ID, builder.build());
        }

        try {
            startActivity(callIntent);
        } catch (Exception ignored) {
        }
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Uri ringUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE);
            AudioAttributes audioAttributes = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build();

            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID,
                    "Incoming Calls",
                    NotificationManager.IMPORTANCE_HIGH);
            channel.setDescription("Full screen incoming call alerts");
            channel.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
            channel.setSound(ringUri, audioAttributes);
            channel.enableVibration(true);

            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager != null) {
                manager.createNotificationChannel(channel);
            }
        }
    }
}