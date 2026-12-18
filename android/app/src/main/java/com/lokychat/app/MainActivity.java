package com.lokychat.app;

import android.Manifest;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.webkit.JavascriptInterface;
import android.webkit.PermissionRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import androidx.annotation.NonNull;
import androidx.core.app.ActivityCompat;
import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;
import com.getcapacitor.BridgeActivity;
import com.getcapacitor.BridgeWebChromeClient;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import com.google.android.gms.auth.api.signin.GoogleSignIn;
import com.google.android.gms.auth.api.signin.GoogleSignInAccount;
import com.google.android.gms.auth.api.signin.GoogleSignInClient;
import com.google.android.gms.auth.api.signin.GoogleSignInOptions;
import com.google.android.gms.common.ConnectionResult;
import com.google.android.gms.common.GoogleApiAvailability;
import com.google.android.gms.common.api.ApiException;
import com.google.android.gms.tasks.Task;
import android.os.Message;
import android.app.Dialog;
import android.webkit.WebViewClient;

public class MainActivity extends BridgeActivity {
    private static final int PERMISSIONS_REQUEST_CODE = 101;
    private static final String NOTIFICATION_CHANNEL_ID = "lokychat_channel_main";
    private static final int RC_SIGN_IN = 9001;
    private GoogleSignInClient mGoogleSignInClient;
    private final Handler audioResetHandler = new Handler(Looper.getMainLooper());

    @Override
    public void onCreate(Bundle savedInstanceState) {
        registerPlugin(PlayBillingPlugin.class);
        super.onCreate(savedInstanceState);
        createNotificationChannel();
        LokyNotificationJobService.schedulePeriodicSync(this);
        initFirebaseMessaging();
        initGoogleSignIn();
        setupWebViewGeoAndBridge();
        requestAppPermissions();
    }

    private void initFirebaseMessaging() {
        try {
            com.google.firebase.messaging.FirebaseMessaging.getInstance().subscribeToTopic("all_users")
                .addOnCompleteListener(task -> {
                    android.util.Log.d("LokyFCM", "Subscribed to all_users: " + task.isSuccessful());
                });
            com.google.firebase.messaging.FirebaseMessaging.getInstance().subscribeToTopic("broadcast");
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            CharSequence name = "إشعارات لوكي شات";
            String description = "تنبيهات الرسائل والاتصالات والمطابقات الفورية";
            int importance = NotificationManager.IMPORTANCE_HIGH;
            NotificationChannel channel = new NotificationChannel(NOTIFICATION_CHANNEL_ID, name, importance);
            channel.setDescription(description);
            channel.enableVibration(true);
            channel.enableLights(true);
            NotificationManager notificationManager = getSystemService(NotificationManager.class);
            if (notificationManager != null) {
                notificationManager.createNotificationChannel(channel);
            }
        }
    }

    public void triggerNativeNotification(String title, String message) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                    return;
                }
            }

            Intent intent = new Intent(this, MainActivity.class);
            intent.setFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            PendingIntent pendingIntent = PendingIntent.getActivity(
                this,
                (int) (System.currentTimeMillis() % 10000),
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M ? PendingIntent.FLAG_IMMUTABLE : 0)
            );

            NotificationCompat.Builder builder = new NotificationCompat.Builder(this, NOTIFICATION_CHANNEL_ID)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle(title)
                .setContentText(message)
                .setStyle(new NotificationCompat.BigTextStyle().bigText(message))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setDefaults(NotificationCompat.DEFAULT_ALL)
                .setAutoCancel(true)
                .setContentIntent(pendingIntent);

            NotificationManagerCompat notificationManager = NotificationManagerCompat.from(this);
            notificationManager.notify((int) (System.currentTimeMillis() % 100000), builder.build());
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    @Override
    public void onBackPressed() {
        if (getBridge() != null && getBridge().getWebView() != null) {
            getBridge().getWebView().evaluateJavascript(
                "(function() { return (typeof window.handleAppBackButton === 'function') ? window.handleAppBackButton() : false; })();",
                result -> {
                    if ("true".equals(result)) {
                        return;
                    }
                    runOnUiThread(() -> moveTaskToBack(true));
                }
            );
        } else {
            moveTaskToBack(true);
        }
    }

    @Override
    public void onResume() {
        super.onResume();
        setupWebViewGeoAndBridge();
        detectAndSendLocation();
        runOnUiThread(() -> {
            if (getBridge() != null && getBridge().getWebView() != null) {
                getBridge().getWebView().evaluateJavascript("if (window.initWelcomeCamera) window.initWelcomeCamera();", null);
            }
        });
    }

    @Override
    public void onPause() {
        super.onPause();
        triggerJsBackgroundCleanupAndResetAudio();
    }

    @Override
    public void onStop() {
        super.onStop();
        triggerJsBackgroundCleanupAndResetAudio();
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        audioResetHandler.removeCallbacksAndMessages(null);
        resetSystemAudioMode();
    }

    private void triggerJsBackgroundCleanupAndResetAudio() {
        try {
            if (getBridge() != null && getBridge().getWebView() != null) {
                getBridge().getWebView().evaluateJavascript(
                    "if (window.onAppBackgroundCleanup) window.onAppBackgroundCleanup();",
                    null
                );
            }
        } catch (Exception ignored) {}
        scheduleFullAudioReset();
    }

    private void scheduleFullAudioReset() {
        audioResetHandler.removeCallbacksAndMessages(null);
        resetSystemAudioMode();
        audioResetHandler.postDelayed(this::resetSystemAudioMode, 150);
        audioResetHandler.postDelayed(this::resetSystemAudioMode, 450);
        audioResetHandler.postDelayed(this::resetSystemAudioMode, 900);
    }

    private void resetSystemAudioMode() {
        try {
            android.media.AudioManager am = (android.media.AudioManager) getSystemService(Context.AUDIO_SERVICE);
            if (am != null) {
                am.setSpeakerphoneOn(false);
                am.setMode(android.media.AudioManager.MODE_NORMAL);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    try {
                        am.clearCommunicationDevice();
                    } catch (Exception ignored) {}
                }
                try {
                    am.abandonAudioFocus(null);
                } catch (Exception ignored) {}
            }
        } catch (Exception ignored) {}
    }

    private void initGoogleSignIn() {
        try {
            GoogleSignInOptions gso = new GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
                    .requestIdToken("962362893467-ffscheb8gaoe8pev4fkghcfvp6digb3o.apps.googleusercontent.com")
                    .requestEmail()
                    .requestProfile()
                    .build();
            mGoogleSignInClient = GoogleSignIn.getClient(this, gso);
            android.util.Log.d("LokyGoogleAuth", "Native Google Sign-In initialized successfully.");
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    @Override
    public void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == RC_SIGN_IN) {
            Task<GoogleSignInAccount> task = GoogleSignIn.getSignedInAccountFromIntent(data);
            handleSignInResult(task);
        } else if (requestCode == HuaweiAuthHelper.RC_HUAWEI_SIGN_IN) {
            HuaweiAuthHelper.handleActivityResult(data, new HuaweiAuthHelper.Callback() {
                @Override
                public void onSuccess(String email, String name, String picture, String idToken) {
                    runOnUiThread(() -> {
                        if (getBridge() != null && getBridge().getWebView() != null) {
                            String js = "window.applyHuaweiAccount && window.applyHuaweiAccount('"
                                + escapeJs(email) + "', '"
                                + escapeJs(name) + "', '"
                                + escapeJs(picture) + "', '"
                                + escapeJs(idToken) + "');";
                            getBridge().getWebView().evaluateJavascript(js, null);
                        }
                    });
                }

                @Override
                public void onError(int statusCode) {
                    runOnUiThread(() -> {
                        if (getBridge() != null && getBridge().getWebView() != null) {
                            getBridge().getWebView().evaluateJavascript("window.onNativeHuaweiSignInError && window.onNativeHuaweiSignInError(" + statusCode + ");", null);
                        }
                    });
                }
            });
        }
    }

    private void handleSignInResult(Task<GoogleSignInAccount> completedTask) {
        try {
            GoogleSignInAccount account = completedTask.getResult(ApiException.class);
            if (account != null) {
                String email = account.getEmail() != null ? account.getEmail() : "";
                String name = account.getDisplayName() != null ? account.getDisplayName() : "";
                String photo = account.getPhotoUrl() != null ? account.getPhotoUrl().toString() : "";
                String idToken = account.getIdToken() != null ? account.getIdToken() : "";
                android.util.Log.d("LokyGoogleAuth", "Native Google Sign-In Success: " + email);
                runOnUiThread(() -> {
                    if (getBridge() != null && getBridge().getWebView() != null) {
                        String js = "window.applyGoogleAccount && window.applyGoogleAccount('" 
                            + escapeJs(email) + "', '" 
                            + escapeJs(name) + "', '" 
                            + escapeJs(photo) + "', '" 
                            + escapeJs(idToken) + "');";
                        getBridge().getWebView().evaluateJavascript(js, null);
                    }
                });
            }
        } catch (ApiException e) {
            android.util.Log.e("LokyGoogleAuth", "Native Google Sign-In failed code=" + e.getStatusCode(), e);
            runOnUiThread(() -> {
                if (getBridge() != null && getBridge().getWebView() != null) {
                    getBridge().getWebView().evaluateJavascript("window.onNativeGoogleSignInError && window.onNativeGoogleSignInError(" + e.getStatusCode() + ");", null);
                }
            });
        }
    }

    private String escapeJs(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\").replace("'", "\\'").replace("\n", "").replace("\r", "");
    }

    private void setupWebViewGeoAndBridge() {
        try {
            if (getBridge() != null && getBridge().getWebView() != null) {
                WebView webView = getBridge().getWebView();
                WebSettings settings = webView.getSettings();
                settings.setGeolocationEnabled(false);
                settings.setJavaScriptEnabled(true);
                settings.setDomStorageEnabled(true);
                settings.setDatabaseEnabled(true);
                settings.setMediaPlaybackRequiresUserGesture(false);
                settings.setAllowFileAccess(true);
                settings.setAllowContentAccess(true);
                settings.setSaveFormData(true);
                settings.setSupportMultipleWindows(true);
                settings.setJavaScriptCanOpenWindowsAutomatically(true);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    webView.setImportantForAutofill(android.view.View.IMPORTANT_FOR_AUTOFILL_YES);
                }

                webView.setWebChromeClient(new BridgeWebChromeClient(getBridge()) {
                    @Override
                    public boolean onCreateWindow(WebView view, boolean isDialog, boolean isUserGesture, Message resultMsg) {
                        try {
                            WebView popupWebView = new WebView(MainActivity.this);
                            WebSettings popSettings = popupWebView.getSettings();
                            popSettings.setJavaScriptEnabled(true);
                            popSettings.setDomStorageEnabled(true);
                            popSettings.setSupportMultipleWindows(true);
                            popSettings.setJavaScriptCanOpenWindowsAutomatically(true);

                            final Dialog dialog = new Dialog(MainActivity.this, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
                            dialog.setContentView(popupWebView);
                            dialog.show();

                            popupWebView.setWebChromeClient(new android.webkit.WebChromeClient() {
                                @Override
                                public void onCloseWindow(WebView window) {
                                    try { dialog.dismiss(); } catch (Exception ignored) {}
                                }
                            });

                            popupWebView.setWebViewClient(new WebViewClient() {
                                @Override
                                public boolean shouldOverrideUrlLoading(WebView view, String url) {
                                    return false;
                                }
                            });

                            WebView.WebViewTransport transport = (WebView.WebViewTransport) resultMsg.obj;
                            transport.setWebView(popupWebView);
                            resultMsg.sendToTarget();
                            return true;
                        } catch (Exception e) {
                            e.printStackTrace();
                            return false;
                        }
                    }
                    @Override
                    public android.graphics.Bitmap getDefaultVideoPoster() {
                        return android.graphics.Bitmap.createBitmap(1, 1, android.graphics.Bitmap.Config.ARGB_8888);
                    }

                    @Override
                    public void onPermissionRequest(final PermissionRequest request) {
                        runOnUiThread(() -> {
                            try {
                                request.grant(request.getResources());
                            } catch (Exception e) {
                                e.printStackTrace();
                            }
                        });
                    }
                });

                webView.addJavascriptInterface(new Object() {
                    @JavascriptInterface
                    public void requestNativeLocation() {
                        runOnUiThread(() -> detectAndSendLocation());
                    }

                    @JavascriptInterface
                    public void showNativeNotification(String title, String message) {
                        runOnUiThread(() -> triggerNativeNotification(title, message));
                    }

                    @JavascriptInterface
                    public boolean isNotificationPermissionGranted() {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            return ContextCompat.checkSelfPermission(MainActivity.this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED;
                        }
                        return true;
                    }

                    @JavascriptInterface
                    public void minimizeApp() {
                        runOnUiThread(() -> moveTaskToBack(true));
                    }

                    @JavascriptInterface
                    public void setSpeakerphoneOn(boolean enable) {
                        runOnUiThread(() -> {
                            try {
                                android.media.AudioManager am = (android.media.AudioManager) getSystemService(Context.AUDIO_SERVICE);
                                if (am != null) {
                                    if (enable) {
                                        audioResetHandler.removeCallbacksAndMessages(null);
                                        am.setMode(android.media.AudioManager.MODE_IN_COMMUNICATION);
                                        am.setSpeakerphoneOn(true);
                                    } else {
                                        scheduleFullAudioReset();
                                    }
                                }
                            } catch (Exception ignored) {}
                        });
                    }

                    @JavascriptInterface
                    public void resetAudioToNormal() {
                        runOnUiThread(() -> scheduleFullAudioReset());
                    }

                    @JavascriptInterface
                    public void startNativeGoogleSignIn() {
                        runOnUiThread(() -> {
                            try {
                                int gmsStatus = GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(MainActivity.this);
                                if (gmsStatus != ConnectionResult.SUCCESS) {
                                    if (getBridge() != null && getBridge().getWebView() != null) {
                                        getBridge().getWebView().evaluateJavascript("window.onNativeGoogleSignInError && window.onNativeGoogleSignInError(-1);", null);
                                    }
                                    return;
                                }
                                if (mGoogleSignInClient == null) {
                                    initGoogleSignIn();
                                }
                                if (mGoogleSignInClient != null) {
                                    mGoogleSignInClient.signOut().addOnCompleteListener(task -> {
                                        Intent signInIntent = mGoogleSignInClient.getSignInIntent();
                                        startActivityForResult(signInIntent, RC_SIGN_IN);
                                    });
                                }
                            } catch (Exception e) {
                                e.printStackTrace();
                                if (getBridge() != null && getBridge().getWebView() != null) {
                                    getBridge().getWebView().evaluateJavascript("window.onNativeGoogleSignInError && window.onNativeGoogleSignInError(-1);", null);
                                }
                            }
                        });
                    }

                    @JavascriptInterface
                    public String getStoreFlavor() {
                        return BuildConfig.STORE_FLAVOR;
                    }

                    @JavascriptInterface
                    public void startNativeHuaweiSignIn() {
                        runOnUiThread(() -> HuaweiAuthHelper.startSignIn(MainActivity.this));
                    }

                    @JavascriptInterface
                    public void markNotificationSeen(String notifId) {
                        LokyNotificationJobService.markSeen(MainActivity.this, notifId);
                    }

                    @JavascriptInterface
                    public void requestNotificationPermissionNative() {
                        runOnUiThread(() -> {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                ActivityCompat.requestPermissions(MainActivity.this, new String[]{Manifest.permission.POST_NOTIFICATIONS}, PERMISSIONS_REQUEST_CODE);
                            }
                        });
                    }

                    @JavascriptInterface
                    public void openGooglePlayStore() {
                        runOnUiThread(() -> {
                            if ("huawei".equals(BuildConfig.STORE_FLAVOR)) {
                                try {
                                    Intent huaweiIntent = new Intent(Intent.ACTION_VIEW, android.net.Uri.parse("appmarket://details?id=com.lokychat.app"));
                                    huaweiIntent.setPackage("com.huawei.appmarket");
                                    huaweiIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                                    startActivity(huaweiIntent);
                                    return;
                                } catch (Exception ignored) {}
                            }
                            try {
                                Intent intent = new Intent(Intent.ACTION_VIEW, android.net.Uri.parse("market://details?id=com.lokychat.app"));
                                intent.setPackage("com.android.vending");
                                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                                startActivity(intent);
                            } catch (Exception e) {
                                try {
                                    // Huawei AppGallery fallback
                                    Intent huaweiIntent = new Intent(Intent.ACTION_VIEW, android.net.Uri.parse("appmarket://details?id=com.lokychat.app"));
                                    huaweiIntent.setPackage("com.huawei.appmarket");
                                    huaweiIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                                    startActivity(huaweiIntent);
                                } catch (Exception eHuawei) {
                                    try {
                                        Intent webIntent = new Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://play.google.com/store/apps/details?id=com.lokychat.app"));
                                        webIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                                        startActivity(webIntent);
                                    } catch (Exception ignored) {}
                                }
                            }
                        });
                    }
                }, "AndroidBridge");
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    private void requestAppPermissions() {
        List<String> permissions = new ArrayList<>();
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            permissions.add(Manifest.permission.CAMERA);
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            permissions.add(Manifest.permission.RECORD_AUDIO);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                permissions.add(Manifest.permission.POST_NOTIFICATIONS);
            }
        }

        if (!permissions.isEmpty()) {
            ActivityCompat.requestPermissions(this, permissions.toArray(new String[0]), PERMISSIONS_REQUEST_CODE);
        } else {
            detectAndSendLocation();
            runOnUiThread(() -> {
                if (getBridge() != null && getBridge().getWebView() != null) {
                    getBridge().getWebView().evaluateJavascript("if (window.initWelcomeCamera) window.initWelcomeCamera();", null);
                }
            });
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == PERMISSIONS_REQUEST_CODE) {
            detectAndSendLocation();
            runOnUiThread(() -> {
                if (getBridge() != null && getBridge().getWebView() != null) {
                    getBridge().getWebView().evaluateJavascript(
                        "if (window.initWelcomeCamera) window.initWelcomeCamera(); if (window.updateNotificationStatusUI) window.updateNotificationStatusUI();",
                        null
                    );
                }
            });
        }
    }

    private void detectAndSendLocation() {
        try {
            String code = "";
            android.telephony.TelephonyManager tm = (android.telephony.TelephonyManager) getSystemService(Context.TELEPHONY_SERVICE);
            if (tm != null) {
                String netIso = tm.getNetworkCountryIso();
                if (netIso != null && netIso.trim().length() == 2) {
                    code = netIso.trim().toUpperCase(Locale.US);
                } else {
                    String simIso = tm.getSimCountryIso();
                    if (simIso != null && simIso.trim().length() == 2) {
                        code = simIso.trim().toUpperCase(Locale.US);
                    }
                }
            }

            if (!code.isEmpty() && !code.equals("XX") && !code.equals("ZZ")) {
                final String finalCode = code;
                final String finalName = new Locale("", code).getDisplayCountry(new Locale("ar"));
                runOnUiThread(() -> {
                    if (getBridge() != null && getBridge().getWebView() != null) {
                        String js = String.format(Locale.US,
                            "if (window.onNativeLocationDetected) { window.onNativeLocationDetected('%s', '%s', 0, 0); }",
                            finalCode, escapeJs(finalName != null ? finalName : "")
                        );
                        getBridge().getWebView().evaluateJavascript(js, null);
                    }
                });
            }
        } catch (Exception ignored) {}
    }
}
