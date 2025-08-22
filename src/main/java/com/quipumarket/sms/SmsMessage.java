package com.quipumarket.sms;

import java.util.Date;

public class SmsMessage {
    private final String address;
    private final String body;
    private final Date date;
    private final String creator;

    public SmsMessage(String address, String body, Date date, String creator) {
        this.address = address;
        this.body = body;
        this.date = date;
        this.creator = creator;
    }

    public String getAddress() {
        return address;
    }

    public String getBody() {
        return body;
    }

    public Date getDate() {
        return date;
    }

    public String getCreator() {
        return creator;
    }
} 