package com.focuslock.app

import android.service.notification.NotificationListenerService

/** Empty on purpose. Having Notification access lets Focus Lock see and pause media sessions of blocked apps. */
class MediaGuard : NotificationListenerService()
