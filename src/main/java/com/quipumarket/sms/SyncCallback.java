package com.quipumarket.sms;

/**
 * Callback for SMS sync operations
 */
public interface SyncCallback {
    /**
     * Called when the sync operation is successful
     */
    void onSuccess();

    /**
     * Called when an error occurs during sync
     * @param e The exception that occurred
     */
    void onError(Exception e);
}
