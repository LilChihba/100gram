package com.exteragram.messenger.utils.network;
import com.google.gson.Gson;
import okhttp3.OkHttpClient;
public final class Network {
    static final Gson JSON = new Gson();
    public static final OkHttpClient CLIENT = new OkHttpClient.Builder().build();
}
