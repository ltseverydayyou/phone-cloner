package com.vyperia.phonecloner;
class Privilege { static IFileAccess get(){ return null; } }
interface IFileAccess { android.os.ParcelFileDescriptor open(String f) throws Exception; }
