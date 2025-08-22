package com.quipumarket.sms;

import java.util.List;
 
public interface SmsCallback {
    void onSuccess(List<SmsMessage> messages);
    void onError(Exception error);
} 