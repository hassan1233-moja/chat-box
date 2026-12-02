package com.chatex.app;

import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.os.Vibrator;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import org.json.JSONObject;

public class IncomingCallActivity extends AppCompatActivity {

    public static final String EXTRA_CALLER_NAME = "extra_caller_name";
    public static final String EXTRA_IS_VIDEO = "extra_is_video";
    private static final String DECLINE_ENDPOINT = "[https://chat-box-xaxz.onrender.com/api/call/decline](https://chat-box-xaxz.onrender.com/api/call/decline)";

    private static IncomingCallActivity activeInstance;

    private MediaPlayer ringMediaPlayer;
    private Ringtone fallbackRingtone;
    private Vibrator vibrator;
    private PowerManager.WakeLock wakeLock;
    private String currentCallerName = "Unknown Caller";
    private boolean callAcceptedOrHandled = false;

    public static void dismissActiveCall() {
        IncomingCallActivity instance = activeInstance;
        if (instance != null) {
            instance.runOnUiThread(() -> {
                instance.callAcceptedOrHandled = true;
                instance.stopRingtoneAndVibration();
                instance.releaseWakeLock();
                instance.cancelCallNotification();
                if (!instance.isFinishing() && !instance.isDestroyed()) {
                    instance.finish();
                }
            });
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        activeInstance = this;

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true);
            setTurnScreenOn(true);
        }
        getWindow().addFlags(
                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON |
                        WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED |
                        WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON);

        acquireWakeLock();

        String callerName = getIntent().getStringExtra(EXTRA_CALLER_NAME);
        if (callerName == null || callerName.isEmpty()) {
            callerName = "Unknown Caller";
        }
        currentCallerName = callerName;
        boolean isVideo = getIntent().getBooleanExtra(EXTRA_IS_VIDEO, false);

        startRingtoneAndVibration();
        buildCallUI(callerName, isVideo);
    }

    private void acquireWakeLock() {
        try {
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            if (pm != null && wakeLock == null) {
                wakeLock = pm.newWakeLock(
                        PowerManager.FULL_WAKE_LOCK | PowerManager.ACQUIRE_CAUSES_WAKEUP,
                        "Chatex:IncomingCallWakeLock");
                wakeLock.acquire(50000L);
            }
        } catch (Exception ignored) {
        }
    }

    private void releaseWakeLock() {
        try {
            if (wakeLock != null && wakeLock.isHeld()) {
                wakeLock.release();
            }
        } catch (Exception ignored) {
        }
        wakeLock = null;
    }

    private void buildCallUI(final String callerName, final boolean isVideo) {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER);
        root.setBackgroundColor(Color.parseColor("#141E26"));
        root.setPadding(48, 80, 48, 80);

        TextView typeView = new TextView(this);
        typeView.setText(isVideo ? "Incoming Video Call" : "Incoming Voice Call");
        typeView.setTextColor(Color.parseColor("#1ABC9C"));
        typeView.setTextSize(18f);
        typeView.setGravity(Gravity.CENTER);

        TextView nameView = new TextView(this);
        nameView.setText(callerName);
        nameView.setTextColor(Color.WHITE);
        nameView.setTextSize(30f);
        nameView.setGravity(Gravity.CENTER);
        nameView.setPadding(0, 24, 0, 120);

        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        btnRow.setGravity(Gravity.CENTER);

        Button declineBtn = new Button(this);
        declineBtn.setText("Decline");
        declineBtn.setBackgroundColor(Color.parseColor("#E74C3C"));
        declineBtn.setTextColor(Color.WHITE);
        declineBtn.setPadding(48, 24, 48, 24);

        LinearLayout.LayoutParams spacer = new LinearLayout.LayoutParams(48, LinearLayout.LayoutParams.WRAP_CONTENT);
        View gapView = new View(this);
        gapView.setLayoutParams(spacer);

        Button acceptBtn = new Button(this);
        acceptBtn.setText("Accept");
        acceptBtn.setBackgroundColor(Color.parseColor("#2ECC71"));
        acceptBtn.setTextColor(Color.WHITE);
        acceptBtn.setPadding(48, 24, 48, 24);

        declineBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                callAcceptedOrHandled = true;
                stopRingtoneAndVibration();
                releaseWakeLock();
                cancelCallNotification();
                notifyCallerDeclined(callerName);
                finish();
            }
        });

        acceptBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                callAcceptedOrHandled = true;
                stopRingtoneAndVibration();
                releaseWakeLock();
                cancelCallNotification();
                configureAudioAfterAccept(isVideo);
                Intent intent = new Intent(IncomingCallActivity.this, MainActivity.class);
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP
                        | Intent.FLAG_ACTIVITY_CLEAR_TOP);
                intent.putExtra("accepted_call_from", callerName);
                intent.putExtra("accepted_call_is_video", isVideo);
                startActivity(intent);
                finish();
            }
        });

        btnRow.addView(declineBtn);
        btnRow.addView(gapView);
        btnRow.addView(acceptBtn);

        root.addView(typeView);
        root.addView(nameView);
        root.addView(btnRow);

        setContentView(root);
    }

    private void configureAudioAfterAccept(boolean isVideo) {
        try {
            AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
            if (am != null) {
                am.setMode(AudioManager.MODE_IN_COMMUNICATION);
                am.setSpeakerphoneOn(isVideo);
            }
        } catch (Exception ignored) {
        }
    }

    private void notifyCallerDeclined(final String callerName) {
        if (callerName == null || callerName.isEmpty() || "Unknown Caller".equals(callerName)) {
            return;
        }
        new Thread(() -> {
            HttpURLConnection conn = null;
            try {
                URL url = new URL(DECLINE_ENDPOINT);
                conn = (HttpURLConnection) url.openConnection();
                conn.setRequestMethod("POST");
                conn.setRequestProperty("Content-Type", "application/json");
                conn.setConnectTimeout(8000);
                conn.setReadTimeout(8000);
                conn.setDoOutput(true);

                JSONObject payload = new JSONObject();
                payload.put("callerName", callerName);

                try (OutputStream os = conn.getOutputStream()) {
                    os.write(payload.toString().getBytes(StandardCharsets.UTF_8));
                }
                conn.getResponseCode();
            } catch (Exception ignored) {
            } finally {
                if (conn != null) {
                    conn.disconnect();
                }
            }
        }).start();
    }

    private void cancelCallNotification() {
        try {
            NotificationManager manager = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (manager != null) {
                manager.cancel(ChatexMessagingService.CALL_NOTIFICATION_ID);
            }
        } catch (Exception ignored) {
        }
    }

    private void startRingtoneAndVibration() {
        try {
            AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
            if (am != null) {
                am.setMode(AudioManager.MODE_RINGTONE);
                am.setSpeakerphoneOn(true);
            }
        } catch (Exception ignored) {
        }

        Uri ringUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE);
        if (ringUri == null) {
            ringUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM);
        }
        if (ringUri == null) {
            ringUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION);
        }

        try {
            if (ringUri != null) {
                ringMediaPlayer = new MediaPlayer();
                ringMediaPlayer.setDataSource(getApplicationContext(), ringUri);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                    ringMediaPlayer.setAudioAttributes(
                            new AudioAttributes.Builder()
                                    .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                                    .build());
                } else {
                    ringMediaPlayer.setAudioStreamType(AudioManager.STREAM_RING);
                }
                ringMediaPlayer.setLooping(true);
                ringMediaPlayer.prepare();
                ringMediaPlayer.start();
            }
        } catch (Exception e) {
            try {
                fallbackRingtone = RingtoneManager.getRingtone(getApplicationContext(), ringUri);
                if (fallbackRingtone != null) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                        fallbackRingtone.setAudioAttributes(
                                new AudioAttributes.Builder()
                                        .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                                        .build());
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        fallbackRingtone.setLooping(true);
                    }
                    fallbackRingtone.play();
                }
            } catch (Exception ignored) {
            }
        }

        try {
            vibrator = (Vibrator) getSystemService(Context.VIBRATOR_SERVICE);
            if (vibrator != null && vibrator.hasVibrator()) {
                long[] pattern = { 0, 800, 600 };
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    vibrator.vibrate(android.os.VibrationEffect.createWaveform(pattern, 0));
                } else {
                    vibrator.vibrate(pattern, 0);
                }
            }
        } catch (Exception ignored) {
        }
    }

    private void stopRingtoneAndVibration() {
        try {
            if (ringMediaPlayer != null) {
                if (ringMediaPlayer.isPlaying()) {
                    ringMediaPlayer.stop();
                }
                ringMediaPlayer.reset();
                ringMediaPlayer.release();
                ringMediaPlayer = null;
            }
        } catch (Exception ignored) {
            ringMediaPlayer = null;
        }
        try {
            if (fallbackRingtone != null && fallbackRingtone.isPlaying()) {
                fallbackRingtone.stop();
            }
        } catch (Exception ignored) {
        }
        try {
            if (vibrator != null) {
                vibrator.cancel();
            }
        } catch (Exception ignored) {
        }
    }

    @Override
    protected void onDestroy() {
        if (!callAcceptedOrHandled && isFinishing()) {
            notifyCallerDeclined(currentCallerName);
        }
        stopRingtoneAndVibration();
        releaseWakeLock();
        if (activeInstance == this) {
            activeInstance = null;
        }
        super.onDestroy();
    }
}