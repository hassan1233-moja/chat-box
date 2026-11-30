package com.chatex.app;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Intent;
import android.os.Build;
import androidx.annotation.NonNull;
import androidx.core.app.NotificationCompat;
import com.google.firebase.messaging.FirebaseMessagingService;
import com.google.firebase.messaging.RemoteMessage;
import java.util.Map;

public class ChatexMessagingService extends FirebaseMessagingService {

    private static final String CHANNEL_ID = "chatex_incoming_call_channel";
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
        Intent callIntent = new Intent(this, IncomingCallActivity.class);
        callIntent.putExtra(IncomingCallActivity.EXTRA_CALLER_NAME, callerName);
        callIntent.putExtra(IncomingCallActivity.EXTRA_IS_VIDEO, isVideo);
        callIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);

        try {
            startActivity(callIntent);
        } catch (Exception ignored) {
        }

        createNotificationChannel();

        PendingIntent fullScreenPendingIntent = PendingIntent.getActivity(
                this,
                1001,
                callIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        NotificationCompat.Builder builder = new NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.sym_call_incoming)
                .setContentTitle(isVideo ? "Incoming Video Call" : "Incoming Voice Call")
                .setContentText(callerName + " is calling you...")
                .setPriority(NotificationCompat.PRIORITY_MAX)
                .setCategory(NotificationCompat.CATEGORY_CALL)
                .setAutoCancel(true)
                .setFullScreenIntent(fullScreenPendingIntent, true);

        NotificationManager manager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (manager != null) {
            manager.notify(CALL_NOTIFICATION_ID, builder.build());
        }
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID,
                    "Incoming Calls",
                    NotificationManager.IMPORTANCE_HIGH);
            channel.setDescription("Full screen incoming call alerts");
            channel.setLockscreenVisibility(android.app.Notification.VISIBILITY_PUBLIC);

            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager != null) {
                manager.createNotificationChannel(channel);
            }
        }
    }
}