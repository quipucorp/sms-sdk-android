package com.quipumarket.sms;

import java.util.List;
 
public interface SmsReader {
    /**
     * Initialize the SDK with client Id and token for authentication
     * @param clientId The client identifier
     * @param token The authentication token
     * @param callback Callback to handle success/failure
     */
    void initialize(String clientId, String token, AuthCallback callback);
    
    /**
     * Check if the SDK is initialized with a valid token
     * @return true if initialized, false otherwise
     */
    boolean isInitialized();
    
    /**
     * Read SMS messages from the device
     * @param callback Callback to receive SMS messages or error
     */
    void readSms(SmsCallback callback);
    
    /**
     * Send SMS messages to the backend server
     * @param messages List of SMS messages to sync
     * @param callback Callback to handle success/failure of sync operation
     */
    void syncSms(List<SmsMessage> messages, SyncCallback callback);
    
    /**
     * Send SMS messages to the backend server with user and device identifiers
     * @param messages List of SMS messages to sync
     * @param userId The user identifier to associate with these SMS messages
     * @param deviceId The device identifier to associate with these SMS messages
     * @param callback Callback to handle success/failure of sync operation
     */
    void syncSms(List<SmsMessage> messages, String userId, String deviceId, SyncCallback callback);
    
    /**
     * Send SMS messages to the backend server with user, device, and identity identifiers
     * @param messages List of SMS messages to sync
     * @param userId The user identifier to associate with these SMS messages
     * @param deviceId The device identifier to associate with these SMS messages
     * @param identityNumber The identity number (optional)
     * @param identityType The identity type (optional)
     * @param callback Callback to handle success/failure of sync operation
     */
    void syncSms(List<SmsMessage> messages, String userId, String deviceId, String identityNumber, String identityType, SyncCallback callback);
    
    /**
     * Collect and sync SMS messages in a single operation
     * @param deviceId The device identifier to associate with these SMS messages
     * @param callback Callback to handle various states of the operation
     */
    void collectAndSync(String deviceId, CombinedCallback callback);

    /**
     * Collect and sync SMS messages in a single operation
     * @param deviceId The device identifier to associate with these SMS messages
     * @param userId The user identifier to associate with these SMS messages (optional)
     * @param callback Callback to handle various states of the operation
     */
    void collectAndSync(String deviceId, String userId, CombinedCallback callback);
    
    /**
     * Collect and sync SMS messages in a single operation with identity information
     * @param deviceId The device identifier to associate with these SMS messages
     * @param userId The user identifier to associate with these SMS messages (optional)
     * @param identityNumber The identity number (optional)
     * @param identityType The identity type (optional)
     * @param callback Callback to handle various states of the operation
     */
    void collectAndSync(String deviceId, String userId, String identityNumber, String identityType, CombinedCallback callback);
    
    /**
     * Configure a custom endpoint for SMS synchronization
     * @param endpoint The URL endpoint to send SMS data to
     */
    void setSyncEndpoint(String endpoint);
    
    /**
     * Set the batch size for SMS synchronization
     * @param batchSize Number of messages per batch
     */
    void setBatchSize(int batchSize);
    
    /**
     * Link a user ID with a device ID
     * @param userId The user identifier to link
     * @param deviceId The device identifier to link with the user
     * @param callback Callback to handle success/failure of the link operation
     */
    void linkUserIdWithDevice(String userId, String deviceId, SyncCallback callback);
} 