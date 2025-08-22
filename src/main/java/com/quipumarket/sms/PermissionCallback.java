package com.quipumarket.sms;
 
public interface PermissionCallback {
    void onPermissionGranted();
    void onPermissionDenied();
} 