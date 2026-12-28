package com.example.gearmarket;

import android.os.ParcelFileDescriptor;

interface IInstallService {
    // Shizuku calls this transaction code to stop the service.
    void destroy() = 16777114;

    // Returns the output of "pm install".
    String install(in ParcelFileDescriptor apk, long size) = 1;
}
