package com.ticketflow.notificationservice.service;

import com.ticketflow.notificationservice.entity.Notification;

public interface NotificationSender {

    String channel();

    void send(Notification notification);
}