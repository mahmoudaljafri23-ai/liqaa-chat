package com.lokychat.app;

import android.app.Activity;
import android.content.Intent;

public class HuaweiAuthHelper {
    public static final int RC_HUAWEI_SIGN_IN = 9002;

    public interface Callback {
        void onSuccess(String email, String name, String picture, String idToken);
        void onError(int statusCode);
    }

    public static void startSignIn(Activity activity) {
        // Not used on Google Play build
    }

    public static void handleActivityResult(Intent data, Callback callback) {
        // Not used on Google Play build
    }
}
