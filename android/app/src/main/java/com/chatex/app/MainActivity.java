package com.chatex.app;

import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.media.AudioManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;
import com.getcapacitor.BridgeActivity;
import org.json.JSONObject;

public class MainActivity extends BridgeActivity {

    private static final int CALL_NOTIFICATION_ID = 2026;
    private static final int MAX_DISPATCH_RETRIES = 25;
    private static final long RETRY_DELAY_MS = 500L;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        attachNativeAudioBridge();
        handleIncomingCallIntent(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        attachNativeAudioBridge();
        handleIncomingCallIntent(intent);
    }

    private void attachNativeAudioBridge() {
        mainHandler.post(() -> {
            if (getBridge() != null && getBridge().getWebView() != null) {
                WebView webView = getBridge().getWebView();
                webView.addJavascriptInterface(new NativeAudioBridge(), "ChatexNativeAudio");
            }
        });
    }

    private class NativeAudioBridge {
        @JavascriptInterface
        public void setRoute(String route) {
            runOnUiThread(() -> {
                try {
                    AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
                    if (am == null)
                        return;
                    if ("speaker".equalsIgnoreCase(route)) {
                        am.setMode(AudioManager.MODE_IN_COMMUNICATION);
                        am.setSpeakerphoneOn(true);
                    } else {
                        am.setMode(AudioManager.MODE_IN_COMMUNICATION);
                        am.setSpeakerphoneOn(false);
                    }
                } catch (Exception ignored) {
                }
            });
        }
    }

    private void handleIncomingCallIntent(Intent intent) {
        if (intent == null) {
            return;
        }

        String callerName = intent.getStringExtra("accepted_call_from");
        if (callerName == null || callerName.isEmpty()) {
            return;
        }

        boolean isVideo = intent.getBooleanExtra("accepted_call_is_video", false);

        // একই কল যেন দুবার ট্রিগার না হয় তাই এক্সট্রা ক্লিয়ার করা হচ্ছে
        intent.removeExtra("accepted_call_from");
        intent.removeExtra("accepted_call_is_video");

        cancelCallNotification();
        dispatchAcceptedCallToWebView(callerName, isVideo, 0);
    }

    private void cancelCallNotification() {
        NotificationManager manager = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager != null) {
            manager.cancel(CALL_NOTIFICATION_ID);
        }
    }

    private void dispatchAcceptedCallToWebView(final String callerName, final boolean isVideo, final int attempt) {
        if (attempt > MAX_DISPATCH_RETRIES) {
            return;
        }

        mainHandler.postDelayed(() -> {
            if (getBridge() == null || getBridge().getWebView() == null) {
                dispatchAcceptedCallToWebView(callerName, isVideo, attempt + 1);
                return;
            }

            WebView webView = getBridge().getWebView();
            String safeCaller = JSONObject.quote(callerName);
            String js = "(function() {" +
                    "  var payload = { from: " + safeCaller + ", isVideo: " + isVideo + " };" +
                    "  window.__pendingNativeCall = payload;" +
                    "  if (typeof window.onNativeCallAccepted === 'function') {" +
                    "    window.onNativeCallAccepted(payload);" +
                    "    window.__pendingNativeCall = null;" +
                    "    return 'DELIVERED';" +
                    "  }" +
                    "  return 'WAITING';" +
                    "})();";

            webView.evaluateJavascript(js, result -> {
                if (result == null || !result.contains("DELIVERED")) {
                    dispatchAcceptedCallToWebView(callerName, isVideo, attempt + 1);
                }
            });
        }, attempt == 0 ? 300L : RETRY_DELAY_MS);
    }
}