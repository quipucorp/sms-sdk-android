package com.quipumarket.sms;

import java.util.List;

/**
 * Callback for combined read and sync operations
 */
public interface CombinedCallback {
    /**
     * Called when both read and sync operations are successful
     * @param messages The SMS messages that were read and synced
     */
    void onSuccess(List<SmsMessage> messages);

    /**
     * Called when an error occurs during SMS reading
     * @param e The exception that occurred
     */
    void onReadError(Exception e);

    /**
     * Called when SMS read was successful but sync failed
     * @param messages The SMS messages that were read
     * @param e The exception that occurred during sync
     */
    void onSyncError(List<SmsMessage> messages, Exception e);
}
