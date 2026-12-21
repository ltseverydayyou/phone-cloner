package com.vyperia.phonecloner;
import android.os.ParcelFileDescriptor;
interface IFileAccess {
    String list(String path, int offset) = 0;
    ParcelFileDescriptor open(String path) = 1;
    String restore(String from, String to) = 2;
    void destroy() = 16777114;
}
