package com.quipumarket.sms;

public interface AuthCallback {
    void onAuthSuccess();
    void onAuthError(Exception error);
} 