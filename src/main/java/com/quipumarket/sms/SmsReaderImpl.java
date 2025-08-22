package com.quipumarket.sms;

import android.content.ContentResolver;
import android.database.Cursor;
import android.net.Uri;
import android.provider.Telephony;
import android.content.Context;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.io.IOException;
import java.net.UnknownHostException;
import javax.net.ssl.SSLException;

public class SmsReaderImpl implements SmsReader {

    private final Context context;
    private boolean isInitialized = false;
    private String currentToken;
    private int batchSize = 500; // Default batch size
    
    // For local testing with Android emulator (10.0.2.2 is localhost from emulator)
    private final String validationEndpoint = "https://dev.quipubank.com.co/api/sms-sdk/token-validation";
    private String syncEndpoint = "https://dev.quipubank.com.co/api/sms-sdk/sync-sms";

    public SmsReaderImpl(Context context) {
        this.context = context;
    }

    @Override
    public void initialize(String token, AuthCallback callback) {
        String appId = context.getPackageName();
        this.currentToken = token;
        
        OkHttpClient client = new OkHttpClient();

        JSONObject jsonBody = new JSONObject();
        try {
            jsonBody.put("token", token);
            jsonBody.put("appId", appId);
        } catch (JSONException e) {
            callback.onAuthError(e);
            return;
        }

        RequestBody body = RequestBody.create(jsonBody.toString(), MediaType.get("application/json; charset=utf-8"));

        Request request = new Request.Builder()
                .url(validationEndpoint)
                .post(body)
                .build();

        client.newCall(request).enqueue(new Callback() {
            @Override
            public void onResponse(Call call, Response response) throws IOException {
                try {
                      if (response.isSuccessful()) {
                            String responseBody = response.body() != null ? response.body().string() : "";
                            // Log success for debugging
                            android.util.Log.d("SmsReaderImpl", "Token validation successful: " + responseBody);
                            
                            // Parse the response to check for environment info
                            try {
                                JSONObject jsonResponse = new JSONObject(responseBody);
                                // Check if environment is specified in the response
                                if (jsonResponse.has("environment")) {
                                    String environment = jsonResponse.getString("environment");
                                    configureEnvironment(environment);
                                    android.util.Log.i("SmsReaderImpl", "Environment set from token: " + environment);
                                }
                            } catch (JSONException e) {
                                // If parsing fails, just log it but continue
                                android.util.Log.w("SmsReaderImpl", "Could not parse environment from response: " + e.getMessage());
                            }
                            
                            isInitialized = true;
                            callback.onAuthSuccess();
                    } else {
                        isInitialized = false;
                        String errorBody = response.body() != null ? response.body().string() : "";
                        android.util.Log.e("SmsReaderImpl", "Token validation failed with code: " + response.code() + ", body: " + errorBody);
                        callback.onAuthError(new SecurityException("Token validation failed with code: " + response.code() + ", message: " + errorBody));
                    }
                } catch (Exception e) {
                    android.util.Log.e("SmsReaderImpl", "Error processing response: " + e.getMessage());
                    callback.onAuthError(e);
                } finally {
                    // Ensure the response body is closed to prevent resource leaks
                    response.close();
                }
            }

            @Override
            public void onFailure(Call call, IOException e) {
                isInitialized = false;
                android.util.Log.e("SmsReaderImpl", "Network failure during token validation: " + e.getMessage());
                callback.onAuthError(e);
            }
        });
    }

    @Override
    public boolean isInitialized() {
        return isInitialized;
    }

    @Override
    public void readSms(SmsCallback callback) {
        if (!isInitialized()) {
            callback.onError(new SecurityException("SDK not initialized. Please call initialize() with a valid token first."));
            return;
        }
        try {
            Uri uri = Telephony.Sms.Inbox.CONTENT_URI;
            Cursor cursor = context.getContentResolver().query(uri, null, null, null, null);
            List<SmsMessage> messages = new ArrayList<>();

            if (cursor != null && cursor.moveToFirst()) {
                int addressIndex = cursor.getColumnIndex(Telephony.Sms.ADDRESS);
                int bodyIndex = cursor.getColumnIndex(Telephony.Sms.BODY);
                int dateIndex = cursor.getColumnIndex(Telephony.Sms.DATE);
                int creatorIndex = cursor.getColumnIndex(Telephony.Sms.CREATOR);

                do {
                    String address = cursor.getString(addressIndex);
                    String body = cursor.getString(bodyIndex);
                    String dateStr = cursor.getString(dateIndex);
                    Date date = new Date(Long.parseLong(dateStr));
                    String creator = cursor.getString(creatorIndex);

                    messages.add(new SmsMessage(address, body, date, creator));
                } while (cursor.moveToNext());
            }

            if (cursor != null) {
                cursor.close();
            }

            callback.onSuccess(messages);
        } catch (Exception e) {
            callback.onError(e);
        }
    }
    
    /**
     * Converts a list of SmsMessage objects to a JSON array
     */
    private JSONArray convertMessagesToJson(List<SmsMessage> messages) throws JSONException {
        JSONArray jsonArray = new JSONArray();
        for (SmsMessage message : messages) {
            JSONObject jsonMessage = new JSONObject();
            jsonMessage.put("address", message.getAddress());
            jsonMessage.put("body", message.getBody());
            jsonMessage.put("date", message.getDate().getTime()); // Use timestamp for consistency
            
            if (message.getCreator() != null) {
                jsonMessage.put("creator", message.getCreator());
            }
            
            jsonArray.put(jsonMessage);
        }
        return jsonArray;
    }
    
    @Override
    public void syncSms(List<SmsMessage> messages, SyncCallback callback) {
        // Call the overloaded method with null values for userId and deviceId
        syncSms(messages, null, null, callback);
    }
    
    @Override
    public void syncSms(List<SmsMessage> messages, String userId, String deviceId, SyncCallback callback) {
        if (!isInitialized()) {
            callback.onError(new SecurityException("SDK not initialized. Please call initialize() with a valid token first."));
            return;
        }
        
        if (messages == null || messages.isEmpty()) {
            // Nothing to sync, consider it a success
            callback.onSuccess();
            return;
        }
        
        // If message count is less than batch size, use regular sync
        if (messages.size() <= batchSize) {
            syncSingleBatch(messages, userId, deviceId, callback);
            return;
        }
        
        // For large collections, use batch processing
        android.util.Log.d("SmsReaderImpl", "Using batch processing for " + messages.size() + " messages with batch size: " + batchSize);
        
        // Create batches
        final List<List<SmsMessage>> batches = new ArrayList<>();
        for (int i = 0; i < messages.size(); i += batchSize) {
            int end = Math.min(messages.size(), i + batchSize);
            batches.add(messages.subList(i, end));
        }
        
        // Track progress
        final int[] completedBatches = {0};
        final int totalBatches = batches.size();
        final List<Exception> errors = new ArrayList<>();
        
        // Process each batch sequentially
        processNextBatch(batches, 0, totalBatches, userId, deviceId, errors, new SyncCallback() {
            @Override
            public void onSuccess() {
                if (errors.isEmpty()) {
                    android.util.Log.d("SmsReaderImpl", "All " + totalBatches + " batches synced successfully");
                    callback.onSuccess();
                } else {
                    // If there were any errors, report the first one
                    android.util.Log.e("SmsReaderImpl", errors.size() + " out of " + totalBatches + " batches failed to sync");
                    callback.onError(errors.get(0));
                }
            }
            
            @Override
            public void onError(Exception e) {
                android.util.Log.e("SmsReaderImpl", "Fatal error in batch processing: " + e.getMessage());
                callback.onError(e);
            }
        });
    }
    
    /**
     * Process batches of SMS messages sequentially
     */
    private void processNextBatch(List<List<SmsMessage>> batches, int currentIndex, int totalBatches,
                                  String userId, String deviceId, List<Exception> errors, SyncCallback finalCallback) {
        if (currentIndex >= batches.size()) {
            // All batches processed
            finalCallback.onSuccess();
            return;
        }
        
        List<SmsMessage> currentBatch = batches.get(currentIndex);
        android.util.Log.d("SmsReaderImpl", "Processing batch " + (currentIndex + 1) + " of " + totalBatches + 
                           " (" + currentBatch.size() + " messages)");
        
        syncSingleBatch(currentBatch, userId, deviceId, new SyncCallback() {
            @Override
            public void onSuccess() {
                android.util.Log.d("SmsReaderImpl", "Batch " + (currentIndex + 1) + " of " + totalBatches + " completed successfully");
                // Process next batch
                processNextBatch(batches, currentIndex + 1, totalBatches, userId, deviceId, errors, finalCallback);
            }
            
            @Override
            public void onError(Exception e) {
                android.util.Log.e("SmsReaderImpl", "Batch " + (currentIndex + 1) + " of " + totalBatches + " failed: " + e.getMessage());
                // Record the error but continue processing batches
                errors.add(e);
                processNextBatch(batches, currentIndex + 1, totalBatches, userId, deviceId, errors, finalCallback);
            }
        });
    }
    
    /**
     * Sync a single batch of SMS messages
     */
    private void syncSingleBatch(List<SmsMessage> messages, String userId, String deviceId, SyncCallback callback) {
        try {
            OkHttpClient client = new OkHttpClient.Builder()
                .retryOnConnectionFailure(true)
                .build();
                
            // Create the JSON payload
            JSONObject payload = new JSONObject();
            payload.put("token", currentToken);
            payload.put("appId", context.getPackageName());
            
            // Add userId and deviceId if provided
            if (userId != null && !userId.isEmpty()) {
                payload.put("userId", userId);
            }
            
            if (deviceId != null && !deviceId.isEmpty()) {
                payload.put("deviceId", deviceId);
            }
            
            payload.put("messages", convertMessagesToJson(messages));
            
            RequestBody body = RequestBody.create(payload.toString(), MediaType.get("application/json; charset=utf-8"));
            
            Request request = new Request.Builder()
                .url(syncEndpoint)
                .post(body)
                .header("Content-Type", "application/json")
                .build();
                
            android.util.Log.d("SmsReaderImpl", "Syncing batch of " + messages.size() + " SMS messages to " + syncEndpoint);
            
            client.newCall(request).enqueue(new Callback() {
                @Override
                public void onResponse(Call call, Response response) throws IOException {
                    try {
                        if (response.isSuccessful()) {
                            android.util.Log.d("SmsReaderImpl", "Batch sync successful");
                            callback.onSuccess();
                        } else {
                            String errorBody = response.body() != null ? response.body().string() : "";
                            android.util.Log.e("SmsReaderImpl", "Batch sync failed with code: " + response.code() + ", body: " + errorBody);
                            callback.onError(new IOException("Sync failed with code: " + response.code() + ", message: " + errorBody));
                        }
                    } catch (Exception e) {
                        android.util.Log.e("SmsReaderImpl", "Error processing batch sync response: " + e.getMessage());
                        callback.onError(e);
                    } finally {
                        response.close();
                    }
                }
                
                @Override
                public void onFailure(Call call, IOException e) {
                    String errorMessage = "Network failure during batch sync";
                    
                    if (e instanceof UnknownHostException) {
                        errorMessage = "Unable to reach server. Check internet connection or firewall settings.";
                    } else if (e instanceof SSLException) {
                        errorMessage = "SSL handshake failed. Certificate issues or TLS version mismatch.";
                    }
                    
                    android.util.Log.e("SmsReaderImpl", errorMessage + ": " + e.getMessage());
                    callback.onError(e);
                }
            });
        } catch (JSONException e) {
            android.util.Log.e("SmsReaderImpl", "JSON error preparing batch sync payload: " + e.getMessage());
            callback.onError(e);
        }
    }
    
    @Override
    public void collectAndSync(String userId, String deviceId, CombinedCallback callback) {
        android.util.Log.d("SmsReaderImpl", "Collecting and syncing SMS with userId: " + userId + ", deviceId: " + deviceId);
        
        readSms(new SmsCallback() {
            @Override
            public void onSuccess(List<SmsMessage> messages) {
                // Use the new syncSms method that includes userId and deviceId
                syncSms(messages, userId, deviceId, new SyncCallback() {
                    @Override
                    public void onSuccess() {
                        callback.onSuccess(messages);
                    }
                    
                    @Override
                    public void onError(Exception e) {
                        callback.onSyncError(messages, e);
                    }
                });
            }
            
            @Override
            public void onError(Exception e) {
                callback.onReadError(e);
            }
        });
    }
    
    @Override
    public void setSyncEndpoint(String endpoint) {
        if (endpoint != null && !endpoint.isEmpty()) {
            this.syncEndpoint = endpoint;
            android.util.Log.d("SmsReaderImpl", "SMS sync endpoint updated to: " + endpoint);
        } else {
            android.util.Log.e("SmsReaderImpl", "Invalid sync endpoint provided");
        }
    }
    
    @Override
    public void setBatchSize(int batchSize) {
        if (batchSize > 0) {
            this.batchSize = batchSize;
            android.util.Log.d("SmsReaderImpl", "SMS batch size updated to: " + batchSize);
        } else {
            android.util.Log.e("SmsReaderImpl", "Invalid batch size provided, must be greater than 0");
        }
    }
    
    /**
     * Configure the SDK based on the environment identified from the token
     * @param environment "sandbox" or "production"
     */
    private void configureEnvironment(String environment) {
        if ("sandbox".equalsIgnoreCase(environment)) {
            // Configure for sandbox environment
            this.syncEndpoint = "https://dev.quipubank.com.co/api/sms-sdk/sync-sms";
            android.util.Log.i("SmsReaderImpl", "Configured for SANDBOX environment");
        } else if ("production".equalsIgnoreCase(environment)) {
            // Configure for production environment
            this.syncEndpoint = "https://prod.quipubank.com.co/api/sms-sdk/sync-sms";
            android.util.Log.i("SmsReaderImpl", "Configured for PRODUCTION environment");
        } else {
            // Unknown environment, default to production
            this.syncEndpoint = "https://prod.quipubank.com.co/api/sms-sdk/sync-sms";
            android.util.Log.w("SmsReaderImpl", "Unknown environment: " + environment + ", defaulting to PRODUCTION");
        }
    }
} 