package com.moviro.app.fixtures;

import android.content.Context;
import com.lagradost.cloudstream3.CloudStreamApp;
import com.lagradost.cloudstream3.MainAPI;
import com.lagradost.cloudstream3.plugins.Plugin;
import com.lagradost.cloudstream3.utils.DataStore;
import java.util.Collections;

public final class CloudStreamAbiPlugin extends Plugin {
    @Override public void load(Context context) {
        Context host = CloudStreamApp.Companion.getContext();
        if (host != context.getApplicationContext()) throw new IllegalStateException("Host context not initialized");
        String key = "fixture/abi/round-trip";
        CloudStreamApp.Companion.setKey(key, Collections.singletonMap("value", 42));
        String stored = DataStore.INSTANCE.getSharedPrefs(host).getString(key, null);
        if (!"{\"value\":42}".equals(stored)) throw new IllegalStateException("ABI preference write not visible");
        CloudStreamApp.Companion.setKey(key, null);
        if (DataStore.INSTANCE.getSharedPrefs(host).contains(key)) throw new IllegalStateException("Null did not remove the key");
        registerMainAPI(new Provider("Fixture provider"));
    }

    public static final class Broken extends Plugin {
        @Override public void load(Context context) {
            registerMainAPI(new Provider("Partial provider"));
            throw new NoClassDefFoundError("Failed resolution of: Lcom/moviro/app/fixtures/UnsupportedDependency;");
        }
    }

    private static final class Provider extends MainAPI {
        private final String name;

        Provider(String name) { this.name = name; }

        @Override public String getName() { return name; }
    }
}
