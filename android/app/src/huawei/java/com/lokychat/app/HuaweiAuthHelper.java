package com.lokychat.app;

import android.app.Activity;
import android.content.Intent;
import android.util.Log;

import com.huawei.hmf.tasks.Task;
import com.huawei.hms.common.ApiException;
import com.huawei.hms.support.account.AccountAuthManager;
import com.huawei.hms.support.account.request.AccountAuthParams;
import com.huawei.hms.support.account.request.AccountAuthParamsHelper;
import com.huawei.hms.support.account.result.AuthAccount;
import com.huawei.hms.support.account.service.AccountAuthService;

public class HuaweiAuthHelper {
    public static final int RC_HUAWEI_SIGN_IN = 9002;
    private static final String TAG = "LokyHuaweiAuth";

    public interface Callback {
        void onSuccess(String email, String name, String picture, String idToken);
        void onError(int statusCode);
    }

    public static void startSignIn(Activity activity) {
        try {
            AccountAuthParams authParams = new AccountAuthParamsHelper(AccountAuthParams.DEFAULT_AUTH_REQUEST_PARAM)
                    .setEmail()
                    .setIdToken()
                    .setProfile()
                    .createParams();
            AccountAuthService service = AccountAuthManager.getService(activity, authParams);
            activity.startActivityForResult(service.getSignInIntent(), RC_HUAWEI_SIGN_IN);
        } catch (Exception e) {
            Log.e(TAG, "Failed to start Huawei ID sign-in", e);
        }
    }

    public static void handleActivityResult(Intent data, Callback callback) {
        Task<AuthAccount> authAccountTask = AccountAuthManager.parseAuthResultFromIntent(data);
        if (authAccountTask.isSuccessful()) {
            AuthAccount authAccount = authAccountTask.getResult();
            if (authAccount != null) {
                String email = authAccount.getEmail() != null ? authAccount.getEmail().trim() : "";
                if (email.isEmpty()) {
                    String uid = authAccount.getUnionId() != null ? authAccount.getUnionId() : (authAccount.getOpenId() != null ? authAccount.getOpenId() : String.valueOf(System.currentTimeMillis()));
                    String safeUid = uid.replaceAll("[^a-zA-Z0-9_-]", "");
                    email = "hw_" + safeUid + "@huawei.lokychat.app";
                }
                String name = authAccount.getDisplayName() != null ? authAccount.getDisplayName() : "مستخدم هواوي";
                String picture = authAccount.getAvatarUriString() != null ? authAccount.getAvatarUriString() : "";
                String idToken = authAccount.getIdToken() != null ? authAccount.getIdToken() : "";
                Log.d(TAG, "Huawei ID Sign-In Success: " + email);
                callback.onSuccess(email, name, picture, idToken);
                return;
            }
            callback.onError(-1);
        } else {
            Exception ex = authAccountTask.getException();
            int code = -1;
            if (ex instanceof ApiException) {
                code = ((ApiException) ex).getStatusCode();
            }
            Log.e(TAG, "Huawei ID Sign-In failed code=" + code, ex);
            callback.onError(code);
        }
    }
}
