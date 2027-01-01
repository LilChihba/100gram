package com.exteragram.messenger.pillstack.core;
public enum PillType {
    WEATHER, GRAM, BTC, USD, CACHE, PROXY;
    public int getId() { return ordinal() + 1; }
}
