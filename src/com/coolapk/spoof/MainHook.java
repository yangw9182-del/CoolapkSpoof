package com.coolapk.spoof;

import android.util.Log;

import java.lang.reflect.Field;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

public class MainHook implements IXposedHookLoadPackage {
    static final String TAG = "CoolapkSpoof";

    // Version we pretend to be for the replyList API.
    // Auto-refreshed from vivo app store when network is available.
    static volatile String APP_VERSION = "16.7.5";
    static volatile int APP_CODE = 2612081;
    static final String API_VERSION = "16";
    static final String PKG = "com.coolapk.market";
    static final String JSON_UA = "Dalvik/2.1.0 (Linux; U; Android 13; Redmi K20 Pro Premium Edition Build/TKQ1.221114.001) (#Build; Xiaomi; Redmi K20 Pro Premium Edition; TKQ1.221114.001; 13) +CoolMarket/16.7.5-2612081-community";

    // Which header set to use; replyList needs matching v3 token + 16.x version headers.
    static volatile boolean sHooked = false;

    // Headers captured for the request currently being built (OkHttp builds one request at a time per thread).
    static final ThreadLocal<Map<String, String>> HEADERS = new ThreadLocal<Map<String, String>>() {
        @Override
        protected Map<String, String> initialValue() {
            return new HashMap<String, String>();
        }
    };
    // URL of the request currently being built (set when header calls happen; builder's url field is also readable)
    static final ThreadLocal<String> URL = new ThreadLocal<String>();

    @Override
    public void handleLoadPackage(final XC_LoadPackage.LoadPackageParam lpparam) throws Throwable {
        if (!PKG.equals(lpparam.packageName)) return;
        try {
            XposedBridge.log(TAG + ": loaded in " + lpparam.packageName + " process=" + lpparam.processName);
        } catch (Throwable ignored) {
        }
        try {
            Class<?> builder = null;
            ClassLoader[] loaders = new ClassLoader[]{
                    lpparam.classLoader,
                    MainHook.class.getClassLoader()
            };
            for (ClassLoader cl : loaders) {
                if (cl == null) continue;
                try {
                    builder = Class.forName("okhttp3.Request$Builder", false, cl);
                    if (builder != null) break;
                } catch (Throwable ignored) {
                }
            }
            if (builder == null) {
                try {
                    Object app = XposedHelpers.callStaticMethod(
                            XposedHelpers.findClass("android.app.ActivityThread", lpparam.classLoader), "currentApplication");
                    if (app != null) {
                        Object cl = XposedHelpers.callMethod(app, "getClassLoader");
                        if (cl != null) builder = Class.forName("okhttp3.Request$Builder", false, (ClassLoader) cl);
                    }
                } catch (Throwable ignored) {
                }
            }
            if (builder == null) {
                XposedBridge.log(TAG + ": okhttp3.Request$Builder not found yet, retrying in background");
            }
            install(builder, lpparam);
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": hook install error " + Log.getStackTraceString(t));
        }
    }

    private static void install(final Class<?> builder, final XC_LoadPackage.LoadPackageParam lpparam) {
        if (builder == null) {
            // retry loop on a background thread (class may not be loaded yet)
            Thread th = new Thread(new Runnable() {
                @Override
                public void run() {
                    for (int i = 0; i < 120 && !sHooked; i++) {
                        try {
                            Thread.sleep(500);
                        } catch (InterruptedException e) {
                            break;
                        }
                        try {
                            Class<?> b = Class.forName("okhttp3.Request$Builder", false, lpparam.classLoader);
                            if (b != null) {
                                install(b, lpparam);
                                return;
                            }
                        } catch (Throwable ignored) {
                        }
                    }
                }
            }, "CoolapkSpoofWait");
            th.setDaemon(true);
            th.start();
            return;
        }
        if (sHooked) return;
        synchronized (MainHook.class) {
            if (sHooked) return;
            XC_MethodHook hook = new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) throws Throwable {
                    try {
                        Object[] args = param.args;
                        if (args == null || args.length < 2) return;
                        if (!(args[0] instanceof String) || !(args[1] instanceof String)) return;
                        String name = (String) args[0];
                        String value = (String) args[1];
                        String lname = name.toLowerCase();
                        String url = urlOf(param.thisObject);
                        if (url == null) url = URL.get();
                        // Record header and URL for this builder
                        Map<String, String> h = HEADERS.get();
                        if (url != null) URL.set(url);
                        // Always learn the device id, even on requests we leave untouched, so the
                        // very first replyList call already has a device to sign the v3 token with.
                        if ("x-app-device".equals(lname)) {
                            h.put(lname, value);
                            currentDevice = value;
                            return;
                        }
                        // Only rewrite the endpoints that actually reject the old 13.x generation headers.
                        // Spoofing everything makes the server return 16.x-format payloads that the old
                        // 13.3.6 client cannot parse (topic pages then fail with "获取信息失败，请重试").
                        boolean api = url != null && url.contains("api.coolapk.com") && url.contains("/feed/replyList");
                        if (!api) {
                            h.put(lname, value);
                            return;
                        }
                        if ("x-app-version".equals(lname)) {
                            args[1] = APP_VERSION;
                            h.put(lname, APP_VERSION);
                            return;
                        }
                        if ("x-app-code".equals(lname)) {
                            args[1] = String.valueOf(APP_CODE);
                            h.put(lname, String.valueOf(APP_CODE));
                            return;
                        }
                        if ("x-api-version".equals(lname)) {
                            args[1] = API_VERSION;
                            h.put(lname, API_VERSION);
                            return;
                        }
                        if ("x-app-supported".equals(lname)) {
                            args[1] = String.valueOf(APP_CODE);
                            h.put(lname, String.valueOf(APP_CODE));
                            return;
                        }
                        if ("user-agent".equals(lname)) {
                            String nv = value.replaceFirst("(\\+CoolMarket/)[^-]*-\\d+-", "$1" + APP_VERSION + "-" + APP_CODE + "-");
                            args[1] = nv;
                            h.put(lname, nv);
                            return;
                        }
                        if ("x-app-token".equals(lname)) {
                            String dev = h.get("x-app-device");
                            if (dev == null || dev.length() == 0) {
                                dev = currentDevice;
                            }
                            if (dev != null && dev.length() > 0) {
                                Object[] r = V3Token.getToken(dev, APP_CODE);
                                if (r != null) {
                                    String tok = (String) r[0];
                                    args[1] = tok;
                                    h.put(lname, tok);
                                    XposedBridge.log(TAG + ": token replaced for " + url + " dev=" + dev.substring(0, Math.min(16, dev.length())) + ".. ts=" + r[1]);
                                    return;
                                }
                            }
                            XposedBridge.log(TAG + ": token NOT replaced (no device) for " + url);
                            return;
                        }
                        h.put(lname, value);
                    } catch (Throwable t) {
                        XposedBridge.log(TAG + ": hook error " + Log.getStackTraceString(t));
                    }
                }
            };
            Set<XC_MethodHook.Unhook> hooked = XposedBridge.hookAllMethods(builder, "header", hook);
            Set<XC_MethodHook.Unhook> hooked2 = XposedBridge.hookAllMethods(builder, "addHeader", hook);
            if ((hooked != null && !hooked.isEmpty()) || (hooked2 != null && !hooked2.isEmpty())) {
                sHooked = true;
                XposedBridge.log(TAG + ": hooked okhttp3.Request$Builder (" + (hooked == null ? 0 : hooked.size()) + "+" + (hooked2 == null ? 0 : hooked2.size()) + ") version=" + APP_VERSION + "/" + APP_CODE);
            }
        }
    }

    // Device identifier used for the v3 token. Must be stable for the lifetime of the process.
    static volatile String currentDevice = null;

    private static String urlOf(Object builder) {
        if (builder == null) return null;
        try {
            // Walk class hierarchy looking for an okhttp3.HttpUrl field ("url")
            for (Class<?> c = builder.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
                try {
                    Field f = c.getDeclaredField("url");
                    f.setAccessible(true);
                    Object v = f.get(builder);
                    if (v != null) return v.toString();
                } catch (NoSuchFieldException ignored) {
                }
            }
        } catch (Throwable ignored) {
        }
        try {
            return String.valueOf(XposedHelpers.callMethod(builder, "toString"));
        } catch (Throwable ignored) {
        }
        return null;
    }

    static {
        // get device id early via reflection using the app's SharedPreferences? Keep simple:
        // try to read from system properties (ro.serialno etc.) not needed: header X-App-Device is captured by hook.
        try {
            // no-op
        } catch (Throwable ignored) {
        }
    }
}
