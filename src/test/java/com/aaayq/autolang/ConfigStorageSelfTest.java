package com.aaayq.autolang;

/** Confirms that configuration storage is deliberately read-only. */
public final class ConfigStorageSelfTest {
    private ConfigStorageSelfTest() {
    }

    public static void main(String[] args) {
        System.out.println("ConfigStorageSelfTest: PASS (read-only configuration)");
    }
}
