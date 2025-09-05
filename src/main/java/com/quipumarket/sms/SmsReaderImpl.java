package com.quipumarket.sms;

import android.content.ContentResolver;
import android.database.Cursor;
import android.net.Uri;
import android.provider.Telephony;
import android.content.Context;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.net.NetworkCapabilities;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.concurrent.TimeUnit;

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
import java.util.zip.GZIPOutputStream;
import java.io.ByteArrayOutputStream;
import java.util.Base64;

public class SmsReaderImpl implements SmsReader {

    private final Context context;
    private boolean isInitialized = false;
    private String currentToken;
    private String currentClientId;
    private int batchSize = 500; // Default batch size
    
    // Dynamic timeout configurations based on network conditions
    private int connectTimeout = 30;
    private int readTimeout = 120;
    private int writeTimeout = 120;
    

    
    // For local testing with Android emulator (10.0.2.2 is localhost from emulator)
    private final String validationEndpoint = "https://dev.quipubank.com.co/api/sms-sdk/token-validation";
    // private final String validationEndpoint = "http://10.0.2.2:8080/api/sms-sdk/token-validation";
    private String syncEndpoint = "https://dev.quipubank.com.co/api/sms-sdk/sync-sms";
    // private String syncEndpoint = "http://10.0.2.2:8080/api/sms-sdk/sync-sms";

    public SmsReaderImpl(Context context) {
        this.context = context;
        // Analyze network conditions on initialization
        analyzeNetworkConditions();
    }

    /**
     * Analyzes current network conditions and adjusts timeout parameters accordingly
     */
    private void analyzeNetworkConditions() {
        ConnectivityManager connectivityManager = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
        if (connectivityManager == null) {
            // android.util.Log.w("SmsReaderImpl", "Could not access ConnectivityManager, using default timeouts");
            return;
        }

        NetworkInfo activeNetwork = connectivityManager.getActiveNetworkInfo();
        if (activeNetwork == null || !activeNetwork.isConnected()) {
            // android.util.Log.w("SmsReaderImpl", "No network connection detected, using conservative timeouts");
            setConservativeTimeouts();
            return;
        }

        // Check network type and adjust timeouts
        switch (activeNetwork.getType()) {
            case ConnectivityManager.TYPE_WIFI:
                // android.util.Log.i("SmsReaderImpl", "WiFi connection detected, using optimized timeouts");
                setOptimizedTimeouts();
                break;
            case ConnectivityManager.TYPE_MOBILE:
                // Check mobile network generation
                NetworkCapabilities capabilities = connectivityManager.getNetworkCapabilities(connectivityManager.getActiveNetwork());
                if (capabilities != null) {
                    if (capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
                        // android.util.Log.i("SmsReaderImpl", "Mobile WiFi detected, using optimized timeouts");
                        setOptimizedTimeouts();
                    } else if (capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_CONGESTED)) {
                        // android.util.Log.i("SmsReaderImpl", "Good mobile connection detected, using moderate timeouts");
                        setModerateTimeouts();
                    } else {
                        // android.util.Log.i("SmsReaderImpl", "Poor mobile connection detected, using conservative timeouts");
                        setConservativeTimeouts();
                    }
                } else {
                    // android.util.Log.i("SmsReaderImpl", "Mobile connection detected, using moderate timeouts");
                    setModerateTimeouts();
                }
                break;
            default:
                // android.util.Log.i("SmsReaderImpl", "Unknown network type, using conservative timeouts");
                setConservativeTimeouts();
                break;
        }
    }

    /**
     * Set optimized timeouts for fast connections (WiFi, good mobile)
     */
    private void setOptimizedTimeouts() {
        this.connectTimeout = 15;
        this.readTimeout = 60;
        this.writeTimeout = 60;
        // android.util.Log.d("SmsReaderImpl", "Set optimized timeouts - Connect: " + connectTimeout + "s, Read: " + readTimeout + "s, Write: " + writeTimeout + "s");
    }

    /**
     * Set moderate timeouts for average connections
     */
    private void setModerateTimeouts() {
        this.connectTimeout = 30;
        this.readTimeout = 90;
        this.writeTimeout = 90;
        // android.util.Log.d("SmsReaderImpl", "Set moderate timeouts - Connect: " + connectTimeout + "s, Read: " + readTimeout + "s, Write: " + writeTimeout + "s");
    }

    /**
     * Set conservative timeouts for slow/poor connections
     */
    private void setConservativeTimeouts() {
        this.connectTimeout = 45;
        this.readTimeout = 180;
        this.writeTimeout = 180;
        // android.util.Log.d("SmsReaderImpl", "Set conservative timeouts - Connect: " + connectTimeout + "s, Read: " + readTimeout + "s, Write: " + writeTimeout + "s");
    }

    /**
     * Creates an OkHttpClient with dynamic timeout configurations based on network conditions
     */
    private OkHttpClient createHttpClient() {
        return new OkHttpClient.Builder()
            .connectTimeout(connectTimeout, TimeUnit.SECONDS)
            .readTimeout(readTimeout, TimeUnit.SECONDS)
            .writeTimeout(writeTimeout, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build();
    }

    /**
     * Compresses JSON payload using GZIP and returns base64 encoded string
     */
    private String compressPayload(String jsonPayload) throws IOException {
        ByteArrayOutputStream byteStream = new ByteArrayOutputStream();
        GZIPOutputStream gzipStream = new GZIPOutputStream(byteStream);
        
        try {
            gzipStream.write(jsonPayload.getBytes("UTF-8"));
            gzipStream.finish();
        } finally {
            gzipStream.close();
        }
        
        byte[] compressed = byteStream.toByteArray();
        String base64Compressed = Base64.getEncoder().encodeToString(compressed);
        
        // android.util.Log.d("SmsReaderImpl", "Payload compression: Original: " + jsonPayload.length() + 
        //                    " bytes, Compressed: " + compressed.length + " bytes, " +
        //                    String.format("%.1f%% reduction", (1 - (double)compressed.length / jsonPayload.length()) * 100));
        
        return base64Compressed;
    }



    @Override
    public void initialize(String clientId, String token, AuthCallback callback) {
        String appId = context.getPackageName();
        this.currentToken = token;
        this.currentClientId = clientId;
        
        OkHttpClient client = createHttpClient();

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
                            // android.util.Log.d("SmsReaderImpl", "Token validation successful: " + responseBody);
                            
                            // Parse the response to check for environment info
                            try {
                                JSONObject jsonResponse = new JSONObject(responseBody);
                                // Check if environment is specified in the response
                                if (jsonResponse.has("environment")) {
                                    String environment = jsonResponse.getString("environment");
                                    configureEnvironment(environment);
                                    // android.util.Log.i("SmsReaderImpl", "Environment set from token: " + environment);
                                }
                            } catch (JSONException e) {
                                // If parsing fails, just log it but continue
                                // android.util.Log.w("SmsReaderImpl", "Could not parse environment from response: " + e.getMessage());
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
            // Query SMS messages ordered by date (newest first by default)
            Cursor cursor = context.getContentResolver().query(uri, null, null, null, Telephony.Sms.DATE + " DESC");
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
        // Call the overloaded method with null identity parameters
        syncSms(messages, userId, deviceId, null, null, callback);
    }
    
    @Override
    public void syncSms(List<SmsMessage> messages, String userId, String deviceId, String identityNumber, String identityType, SyncCallback callback) {
        if (!isInitialized()) {
            callback.onError(new SecurityException("SDK not initialized. Please call initialize() with a valid token first."));
            return;
        }
        
        if (messages == null || messages.isEmpty()) {
            // Nothing to sync, consider it a success
            callback.onSuccess();
            return;
        }
        
        // Re-analyze network conditions before sync to ensure optimal settings
        analyzeNetworkConditions();
        
        // Optimize batch size based on total message count
        optimizeBatchSize(messages.size());
        
        // If message count is less than batch size, use regular sync
        if (messages.size() <= batchSize) {
            syncSingleBatch(messages, userId, deviceId, identityNumber, identityType, callback);
            return;
        }
        
        // For large collections, use batch processing
        // android.util.Log.d("SmsReaderImpl", "Using batch processing for " + messages.size() + " messages with optimized batch size: " + batchSize);
        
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
        
        // android.util.Log.i("SmsReaderImpl", "Starting batch processing: " + totalBatches + " batches of ~" + batchSize + " messages each");
        
        // Process each batch sequentially
        processNextBatch(batches, 0, totalBatches, userId, deviceId, identityNumber, identityType, errors, new SyncCallback() {
            @Override
            public void onSuccess() {
                if (errors.isEmpty()) {
                    // android.util.Log.d("SmsReaderImpl", "All " + totalBatches + " batches synced successfully");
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
                                  String userId, String deviceId, String identityNumber, String identityType, List<Exception> errors, SyncCallback finalCallback) {
        if (currentIndex >= batches.size()) {
            // All batches processed
            // android.util.Log.i("SmsReaderImpl", "Batch processing completed. " + errors.size() + " errors out of " + totalBatches + " batches");
            finalCallback.onSuccess();
            return;
        }
        
        List<SmsMessage> currentBatch = batches.get(currentIndex);
        // android.util.Log.i("SmsReaderImpl", "Processing batch " + (currentIndex + 1) + " of " + totalBatches + 
        //                    " (" + currentBatch.size() + " messages) - " + 
        //                    String.format("%.1f%% complete", (currentIndex * 100.0) / totalBatches));
        
        syncSingleBatch(currentBatch, userId, deviceId, identityNumber, identityType, new SyncCallback() {
            @Override
            public void onSuccess() {
                // android.util.Log.d("SmsReaderImpl", "Batch " + (currentIndex + 1) + " of " + totalBatches + " completed successfully");
                // Process next batch
                processNextBatch(batches, currentIndex + 1, totalBatches, userId, deviceId, identityNumber, identityType, errors, finalCallback);
            }
            
            @Override
            public void onError(Exception e) {
                android.util.Log.e("SmsReaderImpl", "Batch " + (currentIndex + 1) + " of " + totalBatches + " failed: " + e.getMessage());
                // Record the error but continue processing batches
                errors.add(e);
                // Add a small delay before processing next batch to avoid overwhelming the server
                try {
                    Thread.sleep(1000); // 1 second delay
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                }
                processNextBatch(batches, currentIndex + 1, totalBatches, userId, deviceId, identityNumber, identityType, errors, finalCallback);
            }
        });
    }
    
    /**
     * Sync a single batch of SMS messages
     */
    private void syncSingleBatch(List<SmsMessage> messages, String userId, String deviceId, String identityNumber, String identityType, SyncCallback callback) {
        try {
            OkHttpClient client = createHttpClient();
                
            // Create the JSON payload - only include fields expected by server
            JSONObject payload = new JSONObject();
            
            // Validate token before sending
            if (currentToken == null || currentToken.isEmpty()) {
                android.util.Log.e("SmsReaderImpl", "Token is null or empty, cannot sync SMS");
                callback.onError(new SecurityException("Invalid token: token is null or empty"));
                return;
            }
            
            // Validate clientId before sending
            if (currentClientId == null || currentClientId.isEmpty()) {
                android.util.Log.e("SmsReaderImpl", "Client ID is null or empty, cannot sync SMS");
                callback.onError(new SecurityException("Invalid client ID: client ID is null or empty"));
                return;
            }
            
            payload.put("token", currentToken);
            payload.put("clientId", currentClientId);
            payload.put("messages", convertMessagesToJson(messages));
            
            // Add userId and deviceId if provided
            if (userId != null && !userId.isEmpty()) {
                payload.put("userId", userId);
            }
            
            if (deviceId != null && !deviceId.isEmpty()) {
                payload.put("deviceId", deviceId);
            }

            if (identityNumber != null && !identityNumber.isEmpty()) {
                payload.put("identityNumber", identityNumber);
            }

            if (identityType != null && !identityType.isEmpty()) {
                payload.put("identityType", identityType);
            }
            
            payload.put("messages", convertMessagesToJson(messages));
            
            String jsonPayload = payload.toString();
            
            // DEBUG: Log the original payload before compression
            // android.util.Log.d("SmsReaderImpl", "Original payload before compression: " + jsonPayload);
            
            String compressedPayload = compressPayload(jsonPayload);
            
            // Create compressed payload JSON
            JSONObject compressedRequest = new JSONObject();
            compressedRequest.put("compressed", true);
            compressedRequest.put("data", compressedPayload);
            
            // DEBUG: Log what we're about to send
            // android.util.Log.d("SmsReaderImpl", "About to send compressed request structure: " + compressedRequest.toString());
            
            RequestBody body = RequestBody.create(compressedRequest.toString(), MediaType.get("application/json; charset=utf-8"));
            
            Request request = new Request.Builder()
                .url(syncEndpoint)
                .post(body)
                .header("Content-Type", "application/json")
                .build();
                
            // android.util.Log.d("SmsReaderImpl", "Syncing compressed batch of " + messages.size() + " SMS messages to " + syncEndpoint);
            
            client.newCall(request).enqueue(new Callback() {
                @Override
                public void onResponse(Call call, Response response) throws IOException {
                    try {
                        if (response.isSuccessful()) {
                            // android.util.Log.d("SmsReaderImpl", "Batch sync successful");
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
        } catch (IOException e) {
            android.util.Log.e("SmsReaderImpl", "Compression error preparing batch sync payload: " + e.getMessage());
            callback.onError(e);
        }
    }
    
    @Override
    public void collectAndSync(String deviceId, CombinedCallback callback) {
        // Call the overloaded method with null identity parameters
        collectAndSync(deviceId, null, null, null, callback);
    }
    
    @Override
    public void collectAndSync(String deviceId, String userId, CombinedCallback callback) {
        // Call the overloaded method with null identity parameters
        collectAndSync(deviceId, userId, null, null, callback);
    }
    
    @Override
    public void collectAndSync(String deviceId, String userId, String identityNumber, String identityType, CombinedCallback callback) {
        // android.util.Log.d("SmsReaderImpl", "Collecting and syncing SMS with userId: " + userId + ", deviceId: " + deviceId + 
        //                    ", identityNumber: " + (identityNumber != null ? identityNumber : "null") + 
        //                    ", identityType: " + (identityType != null ? identityType : "null"));
        
        // Analyze network conditions before starting the operation
        analyzeNetworkConditions();
        
        readSms(new SmsCallback() {
            @Override
            public void onSuccess(List<SmsMessage> messages) {
                // android.util.Log.i("SmsReaderImpl", "Successfully read " + messages.size() + " SMS messages, starting sync with optimized settings");
                
                // Use the new syncSms method that includes identity parameters
                syncSms(messages, userId, deviceId, identityNumber, identityType, new SyncCallback() {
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
            // android.util.Log.d("SmsReaderImpl", "SMS sync endpoint updated to: " + endpoint);
        } else {
            android.util.Log.e("SmsReaderImpl", "Invalid sync endpoint provided");
        }
    }
    
    @Override
    public void setBatchSize(int batchSize) {
        if (batchSize > 0) {
            this.batchSize = batchSize;
            // android.util.Log.d("SmsReaderImpl", "SMS batch size updated to: " + batchSize);
        } else {
            android.util.Log.e("SmsReaderImpl", "Invalid batch size provided, must be greater than 0");
        }
    }
    
    /**
     * Optimize batch size based on message count for better performance
     * @param totalMessages Total number of messages to process
     */
    private void optimizeBatchSize(int totalMessages) {
        if (totalMessages > 10000) {
            // For very large datasets, use smaller batches to avoid timeouts
            this.batchSize = 500;
            // android.util.Log.i("SmsReaderImpl", "Large dataset detected (" + totalMessages + " messages), reducing batch size to " + this.batchSize);
        } else if (totalMessages > 5000) {
            // For medium-large datasets, use moderate batch size
            this.batchSize = 700;
            // android.util.Log.i("SmsReaderImpl", "Medium-large dataset detected (" + totalMessages + " messages), setting batch size to " + this.batchSize);
        } else {
            // For smaller datasets, use default batch size
            this.batchSize = 900;
            // android.util.Log.i("SmsReaderImpl", "Standard dataset size (" + totalMessages + " messages), using default batch size: " + this.batchSize);
        }
    }
    
    @Override
    public void linkUserIdWithDevice(String userId, String deviceId, SyncCallback callback) {
        if (!isInitialized()) {
            callback.onError(new SecurityException("SDK not initialized. Please call initialize() with a valid token first."));
            return;
        }
        
        if (userId == null || userId.isEmpty()) {
            callback.onError(new IllegalArgumentException("userId cannot be null or empty"));
            return;
        }
        
        if (deviceId == null || deviceId.isEmpty()) {
            callback.onError(new IllegalArgumentException("deviceId cannot be null or empty"));
            return;
        }
        
        try {
            OkHttpClient client = createHttpClient();
            
            // Create the JSON payload
            JSONObject payload = new JSONObject();
            payload.put("token", currentToken);
            payload.put("clientId", currentClientId);
            payload.put("userId", userId);
            payload.put("deviceId", deviceId);
            
            String jsonPayload = payload.toString();
            
            // DEBUG: Log the payload
            // android.util.Log.d("SmsReaderImpl", "Link user payload: " + jsonPayload);
            
            RequestBody body = RequestBody.create(jsonPayload, MediaType.get("application/json; charset=utf-8"));
            
            // Build the endpoint URL for linking user with device
            String linkEndpoint = buildLinkEndpoint();
            
            Request request = new Request.Builder()
                .url(linkEndpoint)
                .post(body)
                .header("Content-Type", "application/json")
                .build();
                
            // android.util.Log.d("SmsReaderImpl", "Linking userId: " + userId + " with device: " + deviceId + " to " + linkEndpoint);
            
            client.newCall(request).enqueue(new Callback() {
                @Override
                public void onResponse(Call call, Response response) throws IOException {
                    try {
                        if (response.isSuccessful()) {
                            // android.util.Log.d("SmsReaderImpl", "User-device link successful");
                            callback.onSuccess();
                        } else {
                            String errorBody = response.body() != null ? response.body().string() : "";
                            android.util.Log.e("SmsReaderImpl", "User-device link failed with code: " + response.code() + ", body: " + errorBody);
                            callback.onError(new IOException("Link failed with code: " + response.code() + ", message: " + errorBody));
                        }
                    } catch (Exception e) {
                        android.util.Log.e("SmsReaderImpl", "Error processing link response: " + e.getMessage());
                        callback.onError(e);
                    } finally {
                        response.close();
                    }
                }
                
                @Override
                public void onFailure(Call call, IOException e) {
                    String errorMessage = "Network failure during user-device link";
                    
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
            android.util.Log.e("SmsReaderImpl", "JSON error preparing link payload: " + e.getMessage());
            callback.onError(e);
        }
    }
    
    /**
     * Build the link endpoint URL based on the current environment
     * @return The complete URL for the link endpoint
     */
    private String buildLinkEndpoint() {
        // Extract base URL from sync endpoint
        String baseUrl = syncEndpoint.replace("/sync-sms", "");
        return baseUrl + "/link-userid-with-device";
    }
    
    /**
     * Configure the SDK based on the environment identified from the token
     * @param environment "sandbox" or "production"
     */
    private void configureEnvironment(String environment) {
        if ("sandbox".equalsIgnoreCase(environment)) {
            // Configure for sandbox environment
            this.syncEndpoint = "https://dev.quipubank.com.co/api/sms-sdk/sync-sms";
            // this.syncEndpoint = "http://10.0.2.2:8080/api/sms-sdk/sync-sms";
            // android.util.Log.i("SmsReaderImpl", "Configured for SANDBOX environment");
        } else if ("production".equalsIgnoreCase(environment)) {
            // Configure for production environment
            this.syncEndpoint = "https://prod.quipubank.com.co/api/sms-sdk/sync-sms";
            // android.util.Log.i("SmsReaderImpl", "Configured for PRODUCTION environment");
        } else {
            // Unknown environment, default to production
            this.syncEndpoint = "https://prod.quipubank.com.co/api/sms-sdk/sync-sms";
            // android.util.Log.w("SmsReaderImpl", "Unknown environment: " + environment + ", defaulting to PRODUCTION");
        }
    }
} 