package com.quipumarket.sms;

import android.content.Context;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.List;
import java.util.Date;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

@RunWith(MockitoJUnitRunner.class)
public class SmsReaderImplTest {

    @Mock
    private Context mockContext;

    private SmsReaderImpl smsReader;
    private CountDownLatch latch;
    private boolean authSuccess;
    private Exception authError;

    @Before
    public void setUp() {
        when(mockContext.getPackageName()).thenReturn("com.quipumarket.test");
        smsReader = new SmsReaderImpl(mockContext);
        latch = new CountDownLatch(1);
        authSuccess = false;
        authError = null;
    }

    @Test
    public void testCompressionReducesPayloadSize() throws Exception {
        // Create a large payload to test compression
        List<SmsMessage> messages = new ArrayList<>();
        for (int i = 0; i < 100; i++) {
            messages.add(new SmsMessage(
                "Sender" + i,
                "This is a test message with some content to make it larger. " +
                "Repeating this text multiple times to create a substantial payload " +
                "that will benefit from compression. Message number " + i,
                new Date(),
                "app" + i
            ));
        }

        // Convert to JSON
        JSONObject payload = new JSONObject();
        payload.put("token", "test-token");
        payload.put("appId", "com.test.app");
        payload.put("userId", "test-user");
        payload.put("deviceId", "test-device");
        
        JSONArray messagesArray = new JSONArray();
        for (SmsMessage message : messages) {
            JSONObject jsonMessage = new JSONObject();
            jsonMessage.put("address", message.getAddress());
            jsonMessage.put("body", message.getBody());
            jsonMessage.put("date", message.getDate().getTime());
            if (message.getCreator() != null) {
                jsonMessage.put("creator", message.getCreator());
            }
            messagesArray.put(jsonMessage);
        }
        payload.put("messages", messagesArray);

        String originalJson = payload.toString();
        
        // Test compression using reflection to access private method
        java.lang.reflect.Method compressMethod = SmsReaderImpl.class.getDeclaredMethod("compressPayload", String.class);
        compressMethod.setAccessible(true);
        String compressedData = (String) compressMethod.invoke(smsReader, originalJson);
        
        // Verify compression worked
        assertNotNull("Compressed data should not be null", compressedData);
        assertTrue("Compressed data should be base64 encoded", compressedData.matches("^[A-Za-z0-9+/]*={0,2}$"));
        
        // Verify the compressed data is smaller than original (for large payloads)
        assertTrue("Compressed data should be smaller than original for large payloads", 
                   compressedData.length() < originalJson.length() * 0.9); // At least 10% reduction
        
        System.out.println("Original size: " + originalJson.length() + " bytes");
        System.out.println("Compressed size: " + compressedData.length() + " bytes");
        System.out.println("Compression ratio: " + String.format("%.1f%%", 
            (1 - (double)compressedData.length() / originalJson.length()) * 100));
    }

    @Test
    public void testNetworkConditionAnalysis() {
        // Test that network analysis doesn't throw exceptions
        try {
            // This should work even with mock context
            smsReader = new SmsReaderImpl(mockContext);
            assertTrue("SmsReader should be created successfully", smsReader != null);
        } catch (Exception e) {
            fail("Network condition analysis should not throw exceptions: " + e.getMessage());
        }
    }

    @Test
    public void testValidTokenAuthentication() {
        // This is a manual test that uses the built-in validation endpoint

        // Replace with a valid test token
        String testToken = "valid-test-token";

        // Call initialize with the test token
        smsReader.initialize(testToken, new AuthCallback() {
            @Override
            public void onAuthSuccess() {
                authSuccess = true;
                latch.countDown();
            }

            @Override
            public void onAuthError(Exception error) {
                authError = error;
                latch.countDown();
            }
        });

        try {
            // Wait for the async call to complete (with timeout)
            boolean completed = latch.await(10, TimeUnit.SECONDS);
            
            System.out.println("Auth test completed: " + completed);
            if (authSuccess) {
                System.out.println("Authentication successful!");
            } else if (authError != null) {
                System.out.println("Authentication failed: " + authError.getMessage());
                authError.printStackTrace();
            } else if (!completed) {
                System.out.println("Test timed out waiting for response");
            }
            
            // Note: This test doesn't assert anything as it's meant for manual verification
            // In a real unit test, you would mock the HTTP client and assert expected behavior
            
        } catch (InterruptedException e) {
            e.printStackTrace();
        }
    }

    @Test
    public void testInvalidTokenAuthentication() {
        // This is a manual test that uses the built-in validation endpoint

        // Use an invalid test token
        String testToken = "invalid-test-token";

        // Call initialize with the invalid token
        smsReader.initialize(testToken, new AuthCallback() {
            @Override
            public void onAuthSuccess() {
                authSuccess = true;
                latch.countDown();
            }

            @Override
            public void onAuthError(Exception error) {
                authError = error;
                latch.countDown();
            }
        });

        try {
            // Wait for the async call to complete (with timeout)
            boolean completed = latch.await(10, TimeUnit.SECONDS);
            
            System.out.println("Auth test completed: " + completed);
            if (authSuccess) {
                System.out.println("Authentication successful (unexpected with invalid token)!");
            } else if (authError != null) {
                System.out.println("Authentication failed as expected: " + authError.getMessage());
            } else if (!completed) {
                System.out.println("Test timed out waiting for response");
            }
            
            // Note: This test doesn't assert anything as it's meant for manual verification
            // In a real unit test, you would mock the HTTP client and assert expected behavior
            
        } catch (InterruptedException e) {
            e.printStackTrace();
        }
    }
}
