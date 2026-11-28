package com.focuslock.app

import android.app.admin.DeviceAdminReceiver

/** Registered as a device admin so Android refuses to uninstall Focus Lock until protection is switched off in the app. */
class AdminReceiver : DeviceAdminReceiver()
