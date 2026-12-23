package com.discord.socialsdk;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.content.res.Resources;
import android.os.Bundle;
import com.discord.org.webrtc.ContextUtils;

/**
 * SDK initializer that leaves native loading to Kizzy's verified runtime downloader.
 * The method signatures are used by the Discord SDK's Java and native code.
 */
public final class DiscordSocialSdkInit {
    private static final Object LOCK = new Object();

    private static volatile Context applicationContext;
    private static Context nativeContext;
    private static volatile Activity engineActivity;
    private static volatile Activity proxyActivity;

    private DiscordSocialSdkInit() {
    }

    /**
     * Sets the application context used by the SDK when no Activity is attached.
     * Must only be called after the native SDK library has been loaded.
     */
    public static void initialize(Context context) {
        setApplicationContext(context);
    }

    /**
     * Sets the application context used by the SDK when no Activity is attached.
     * Must only be called after the native SDK library has been loaded.
     */
    public static void setApplicationContext(Context context) {
        if (context == null) return;
        Context appContext = context.getApplicationContext();
        if (appContext == null) appContext = context;
        synchronized (LOCK) {
            if (applicationContext != appContext) {
                applicationContext = appContext;
                proxyActivity = null;
            }
            ensureNativeContextLocked();
        }
    }

    public static void setEngineActivity(Activity activity) {
        if (activity == null) {
            synchronized (LOCK) {
                engineActivity = null;
            }
            return;
        }
        Context appContext = activity.getApplicationContext();
        synchronized (LOCK) {
            if (appContext != null && applicationContext != appContext) {
                applicationContext = appContext;
                proxyActivity = null;
            }
            engineActivity = activity;
            ensureNativeContextLocked();
        }
    }

    /**
     * Detaches a real Activity before it is destroyed so the SDK falls back to
     * the application context instead of retaining the Activity.
     */
    public static void releaseEngineActivity(Activity activity) {
        if (activity == null) return;
        synchronized (LOCK) {
            if (engineActivity == activity) {
                engineActivity = null;
            }
        }
    }

    public static Context getApplicationContext() {
        Context context = applicationContext;
        if (context != null) return context;
        Activity activity = engineActivity;
        return activity != null ? activity.getApplicationContext() : null;
    }

    public static Activity getEngineActivity() {
        Activity activity = engineActivity;
        if (activity != null) return activity;
        synchronized (LOCK) {
            if (engineActivity != null) return engineActivity;
            if (proxyActivity == null && applicationContext != null) {
                proxyActivity = new ContextProxyActivity(applicationContext);
            }
            return proxyActivity;
        }
    }

    private static void ensureNativeContextLocked() {
        Context context = applicationContext;
        if (context == null || context == nativeContext) return;
        nativeContext = context;
        ContextUtils.initialize(context);
        nativeSetContext(context);
    }

    private static native void nativeSetContext(Context context);

    /**
     * Activity used only when the SDK is initialized from a service or other
     * component without an Activity. Activity overrides several Context methods
     * in ways that require a fully attached window/instrumentation, so every SDK
     * entry point is delegated to the application context instead.
     */
    private static final class ContextProxyActivity extends Activity {
        private final Context delegate;

        ContextProxyActivity(Context context) {
            delegate = context;
            attachBaseContext(context);
        }

        @Override
        public Context getApplicationContext() {
            return delegate.getApplicationContext();
        }

        @Override
        public String getPackageName() {
            return delegate.getPackageName();
        }

        @Override
        public PackageManager getPackageManager() {
            return delegate.getPackageManager();
        }

        @Override
        public Resources getResources() {
            return delegate.getResources();
        }

        @Override
        public Object getSystemService(String name) {
            return delegate.getSystemService(name);
        }

        @Override
        public int checkSelfPermission(String permission) {
            return delegate.checkSelfPermission(permission);
        }

        @Override
        public void startActivity(Intent intent) {
            startActivity(intent, null);
        }

        @Override
        public void startActivity(Intent intent, Bundle options) {
            Intent launch = new Intent(intent);
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            if (options != null) {
                delegate.startActivity(launch, options);
            } else {
                delegate.startActivity(launch);
            }
        }

        @Override
        public void startActivityForResult(Intent intent, int requestCode) {
            startActivity(intent, null);
        }

        @Override
        public void startActivityForResult(Intent intent, int requestCode, Bundle options) {
            startActivity(intent, options);
        }

        @Override
        public boolean startActivityIfNeeded(Intent intent, int requestCode) {
            startActivity(intent, null);
            return true;
        }

        @Override
        public boolean startActivityIfNeeded(Intent intent, int requestCode, Bundle options) {
            startActivity(intent, options);
            return true;
        }

        @Override
        public ComponentName startService(Intent service) {
            return delegate.startService(service);
        }

        @Override
        public ComponentName startForegroundService(Intent service) {
            return delegate.startForegroundService(service);
        }

        @Override
        public boolean stopService(Intent service) {
            return delegate.stopService(service);
        }

        @Override
        public boolean bindService(Intent service, ServiceConnection conn, int flags) {
            return delegate.bindService(service, conn, flags);
        }

        @Override
        public void unbindService(ServiceConnection conn) {
            delegate.unbindService(conn);
        }
    }
}
