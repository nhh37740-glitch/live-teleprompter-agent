package com.teleprompter.interaction;

public record OnlineUsers(int value) {

    public OnlineUsers {
        if (value < 0) {
            throw new IllegalArgumentException("onlineUsers must be >= 0");
        }
    }
}
